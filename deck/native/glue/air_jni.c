/*
 * Deck: the bridge between UxPlay's library and Java (com.nokoding.deck.AirNative).
 * Written for Deck. The shape of the job (which callbacks to forward, how to drive raop)
 * follows UxPlay's uxplay.cpp, and jqssun/android-airplay-server showed that the same
 * library runs behind JNI on Android. No code is copied from that app. GPLv3.
 *
 * Nothing here allocates per frame: video and audio go to Java in two direct buffers,
 * and the calls carry plain numbers.
 */
#include <jni.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "air_alac.h"
#include "dnssd.h"
#include "logger.h"
#include "raop.h"
#include "stream.h"

#define VIDEO_BUF_START (768 * 1024)
#define VIDEO_BUF_MAX (8 * 1024 * 1024)
#define AUDIO_BUF (64 * 1024)
#define BLOB_MAX (4 * 1024 * 1024)
#define CT_PCM 0

static JavaVM *g_vm;
static pthread_key_t g_key;

static jobject g_cb;            /* the AirNative.Callbacks object */
static raop_t *g_raop;
static dnssd_t *g_dnssd;
static unsigned short g_port;

static unsigned char *g_video;
static int g_video_cap;
static jobject g_video_obj;     /* video thread only */
static unsigned char g_audio[AUDIO_BUF];
static jobject g_audio_obj;

static air_alac_t *g_alac;
static int g_decode_alac;
static int g_want_h265;

/* HLS playback as Java last reported it, so the sender's polls never wait on Java. */
static pthread_mutex_t g_hls_lock = PTHREAD_MUTEX_INITIALIZER;
static struct {
    double duration, position, seek_start, seek_duration;
    float rate;
    int empty, full, finished, known;
    int64_t at_ms;
} g_hls;

static struct {
    jmethodID log, connect, disconnect, client, pin, isRegistered, registerClient, feedback,
            reset, videoReset, videoSize, videoBuffer, video, videoPause, videoResume, videoFlush,
            mirrorRunning, audioFormat, audio, audioFlush, volume, clientVolume, metadata, cover,
            coverStop, progress, play, seek, rate, stop;
} m;

static int64_t mono_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (int64_t) t.tv_sec * 1000 + t.tv_nsec / 1000000;
}

/* raop_ntp's local clock is the wall clock in nanoseconds */
static uint64_t wall_ns(void) {
    struct timespec t;
    clock_gettime(CLOCK_REALTIME, &t);
    return (uint64_t) t.tv_sec * 1000000000ULL + (uint64_t) t.tv_nsec;
}

static void detach(void *unused) {
    (void) unused;
    (*g_vm)->DetachCurrentThread(g_vm);
}

static JNIEnv *env_get(void) {
    JNIEnv *env = NULL;
    if ((*g_vm)->GetEnv(g_vm, (void **) &env, JNI_VERSION_1_6) == JNI_OK) return env;
#ifdef __ANDROID__
    if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) return NULL;
#else
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **) &env, NULL) != JNI_OK) return NULL;
#endif
    pthread_setspecific(g_key, env);
    return env;
}

/* A Java exception in a callback must not stay pending on a native thread. */
static void check(JNIEnv *env) {
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }
}

#define UP(...) do { JNIEnv *env = env_get(); \
        if (env && g_cb) { __VA_ARGS__; check(env); } } while (0)
#define VOID(method, ...) UP((*env)->CallVoidMethod(env, g_cb, m.method, ##__VA_ARGS__))

/* Text from the sender is not trusted to be valid UTF-8: keep plain ASCII, drop the rest. */
static jstring ascii_string(JNIEnv *env, const char *s) {
    char out[512];
    size_t n = 0;
    for (; s && *s && n + 1 < sizeof(out); s++) {
        unsigned char c = (unsigned char) *s;
        out[n++] = (c >= 0x20 && c < 0x7f) ? (char) c : (c == '\n' ? ' ' : '?');
    }
    out[n] = 0;
    return (*env)->NewStringUTF(env, out);
}

static jbyteArray bytes(JNIEnv *env, const void *data, int len) {
    if (!data || len < 0 || len > BLOB_MAX) return NULL;
    jbyteArray a = (*env)->NewByteArray(env, len);
    if (a && len) (*env)->SetByteArrayRegion(env, a, 0, len, data);
    return a;
}

/* ---- callbacks from the library ---- */

static void cb_log(void *cls, int level, const char *msg) {
    (void) cls;
    UP(jstring s = ascii_string(env, msg);
       if (s) { (*env)->CallVoidMethod(env, g_cb, m.log, level, s); (*env)->DeleteLocalRef(env, s); });
}

static void cb_conn_init(void *cls) { (void) cls; VOID(connect); }
static void cb_conn_destroy(void *cls) { (void) cls; VOID(disconnect); }
static void cb_feedback(void *cls) { (void) cls; VOID(feedback); }
static void cb_conn_reset(void *cls, int reason) { (void) cls; VOID(reset, reason); }

static void cb_video_reset(void *cls, reset_type_t type) {
    (void) cls;
    /* the same library calls uxplay.cpp makes, from the same thread */
    if (type == RESET_TYPE_NOHOLD || type == RESET_TYPE_HLS_SHUTDOWN) raop_destroy_airplay_video(g_raop, -1);
    if (type == RESET_TYPE_HLS_SHUTDOWN) raop_remove_hls_connections(g_raop);
    VOID(videoReset, (jint) type);
}

static void cb_client(void *cls, char *deviceid, char *model, char *name, bool *admit) {
    (void) cls;
    (void) deviceid;
    *admit = true; /* access is controlled by the on screen code, when it is on */
    UP(jstring n = ascii_string(env, name); jstring md = ascii_string(env, model);
       if (n && md) (*env)->CallVoidMethod(env, g_cb, m.client, n, md);
       if (n) (*env)->DeleteLocalRef(env, n);
       if (md) (*env)->DeleteLocalRef(env, md));
}

static void cb_pin(void *cls, char *pin) {
    (void) cls;
    UP(jstring s = ascii_string(env, pin);
       if (s) { (*env)->CallVoidMethod(env, g_cb, m.pin, s); (*env)->DeleteLocalRef(env, s); });
}

static bool cb_check_register(void *cls, const char *pk) {
    (void) cls;
    jboolean known = JNI_FALSE;
    UP(jstring s = ascii_string(env, pk);
       if (s) {
           known = (*env)->CallBooleanMethod(env, g_cb, m.isRegistered, s);
           if ((*env)->ExceptionCheck(env)) known = JNI_FALSE;
           (*env)->DeleteLocalRef(env, s);
       });
    return known == JNI_TRUE;
}

static void cb_register(void *cls, const char *device_id, const char *pk, const char *name) {
    (void) cls;
    (void) device_id;
    (void) name;
    UP(jstring s = ascii_string(env, pk);
       if (s) { (*env)->CallVoidMethod(env, g_cb, m.registerClient, s); (*env)->DeleteLocalRef(env, s); });
}

static int cb_codec_and_size(void *cls, video_codec_t codec, unsigned short sw, unsigned short sh,
                             unsigned short x, unsigned short y, unsigned short w, unsigned short h) {
    (void) cls;
    (void) x;
    (void) y;
    if (codec == VIDEO_CODEC_H265 && !g_want_h265) return -1;
    VOID(videoSize, (jboolean) (codec == VIDEO_CODEC_H265), (jint) sw, (jint) sh, (jint) w, (jint) h);
    return 0;
}

static void cb_video(void *cls, raop_ntp_t *ntp, video_decode_struct *d) {
    (void) cls;
    (void) ntp;
    if (!d->data || d->data_len <= 4 || d->data_len > VIDEO_BUF_MAX) return;
    if (d->data[0] != 0) return; /* not a NAL start code: decryption failed */
    JNIEnv *env = env_get();
    if (!env || !g_cb) return;
    if (d->data_len > g_video_cap || !g_video_obj) {
        int cap = g_video_cap ? g_video_cap : VIDEO_BUF_START;
        while (cap < d->data_len) cap *= 2;
        unsigned char *grown = malloc((size_t) cap);
        if (!grown) return;
        jobject local = (*env)->NewDirectByteBuffer(env, grown, cap);
        if (!local) {
            check(env);
            free(grown);
            return;
        }
        /* Java drops the old buffer here, before the memory under it goes */
        (*env)->CallVoidMethod(env, g_cb, m.videoBuffer, local);
        check(env);
        if (g_video_obj) (*env)->DeleteGlobalRef(env, g_video_obj);
        free(g_video);
        g_video = grown;
        g_video_cap = cap;
        g_video_obj = (*env)->NewGlobalRef(env, local);
        (*env)->DeleteLocalRef(env, local);
    }
    memcpy(g_video, d->data, (size_t) d->data_len);
    (*env)->CallVoidMethod(env, g_cb, m.video, (jint) d->data_len, (jboolean) d->is_h265,
                           (jlong) (d->ntp_time_remote / 1000));
    check(env);
}

static void cb_video_pause(void *cls) { (void) cls; VOID(videoPause); }
static void cb_video_resume(void *cls) { (void) cls; VOID(videoResume); }
static void cb_video_flush(void *cls) { (void) cls; VOID(videoFlush); }
static void cb_mirror_running(void *cls, bool on) { (void) cls; VOID(mirrorRunning, (jboolean) on); }

static void cb_audio_format(void *cls, unsigned char *ct, unsigned short *spf, bool *screen,
                            bool *media, uint64_t *format) {
    (void) cls;
    (void) format;
    VOID(audioFormat, (jint) *ct, (jint) *spf, (jboolean) *screen, (jboolean) *media);
}

static void cb_audio(void *cls, raop_ntp_t *ntp, audio_decode_struct *d) {
    (void) cls;
    (void) ntp;
    if (!d->data || d->data_len <= 0 || d->data_len > AUDIO_BUF) return;
    /* how far in the future this packet is meant to be heard */
    int64_t ahead = 0;
    if (d->ntp_time_local) ahead = (int64_t) (d->ntp_time_local - wall_ns());
    int len = d->data_len, ct = d->ct;
    if (ct == 2 && g_decode_alac) {
        if (!g_alac) g_alac = air_alac_new();
        len = air_alac_decode(g_alac, d->data, d->data_len, g_audio, AUDIO_BUF);
        ct = CT_PCM;
        if (len <= 0) return;
    } else {
        memcpy(g_audio, d->data, (size_t) len);
    }
    VOID(audio, (jint) len, (jint) ct, (jlong) ahead);
}

static void cb_audio_flush(void *cls) { (void) cls; VOID(audioFlush); }
static void cb_volume(void *cls, float db) { (void) cls; VOID(volume, (jfloat) db); }

static double cb_client_volume(void *cls) {
    (void) cls;
    double v = 0.0;
    UP(v = (*env)->CallDoubleMethod(env, g_cb, m.clientVolume);
       if ((*env)->ExceptionCheck(env)) v = 0.0);
    return v;
}

static void cb_metadata(void *cls, const void *buf, int len) {
    (void) cls;
    UP(jbyteArray a = bytes(env, buf, len);
       if (a) { (*env)->CallVoidMethod(env, g_cb, m.metadata, a); (*env)->DeleteLocalRef(env, a); });
}

static void cb_cover(void *cls, const void *buf, int len) {
    (void) cls;
    UP(jbyteArray a = bytes(env, buf, len);
       if (a) { (*env)->CallVoidMethod(env, g_cb, m.cover, a); (*env)->DeleteLocalRef(env, a); });
}

static void cb_cover_stop(void *cls) { (void) cls; VOID(coverStop); }

static void cb_progress(void *cls, uint32_t *start, uint32_t *curr, uint32_t *end) {
    (void) cls;
    VOID(progress, (jlong) *start, (jlong) *curr, (jlong) *end);
}

static void hls_clear(void) {
    pthread_mutex_lock(&g_hls_lock);
    memset(&g_hls, 0, sizeof(g_hls));
    pthread_mutex_unlock(&g_hls_lock);
}

static double hls_position_locked(void) {
    double p = g_hls.position;
    if (g_hls.rate > 0) p += (double) (mono_ms() - g_hls.at_ms) / 1000.0 * g_hls.rate;
    if (g_hls.duration > 0 && p > g_hls.duration) p = g_hls.duration;
    return p;
}

static void cb_play(void *cls, const char *location, const float start) {
    (void) cls;
    hls_clear();
    UP(jstring s = ascii_string(env, location);
       if (s) { (*env)->CallVoidMethod(env, g_cb, m.play, s, (jfloat) start); (*env)->DeleteLocalRef(env, s); });
}

static void cb_scrub(void *cls, const float position) {
    (void) cls;
    pthread_mutex_lock(&g_hls_lock);
    g_hls.position = position;
    g_hls.at_ms = mono_ms();
    pthread_mutex_unlock(&g_hls_lock);
    VOID(seek, (jfloat) position);
}

static void cb_rate(void *cls, const float rate) {
    (void) cls;
    pthread_mutex_lock(&g_hls_lock);
    g_hls.position = hls_position_locked();
    g_hls.at_ms = mono_ms();
    g_hls.rate = rate;
    pthread_mutex_unlock(&g_hls_lock);
    VOID(rate, (jfloat) rate);
}

static void cb_stop(void *cls) { (void) cls; VOID(stop); }

static float cb_playlist_remove(void *cls) {
    (void) cls;
    pthread_mutex_lock(&g_hls_lock);
    double p = hls_position_locked();
    g_hls.position = p;
    g_hls.rate = 0;
    pthread_mutex_unlock(&g_hls_lock);
    VOID(rate, (jfloat) 0);
    return (float) p;
}

static void cb_playback_info(void *cls, playback_info_t *info) {
    (void) cls;
    pthread_mutex_lock(&g_hls_lock);
    if (g_hls.finished) {
        info->duration = -1.0;
        info->position = -1.0;
    } else if (!g_hls.known) {
        info->duration = 0.0;
        info->position = -1.0; /* nothing to report yet */
    } else {
        info->duration = g_hls.duration;
        info->position = hls_position_locked();
    }
    info->rate = g_hls.rate;
    info->seek_start = g_hls.seek_start;
    info->seek_duration = g_hls.seek_duration;
    info->playback_buffer_empty = g_hls.empty;
    info->playback_buffer_full = g_hls.full;
    info->ready_to_play = true;
    info->playback_likely_to_keep_up = !g_hls.empty;
    pthread_mutex_unlock(&g_hls_lock);
}

/* ---- calls from Java ---- */

static int lookup(JNIEnv *env) {
    jclass c = (*env)->FindClass(env, "com/nokoding/deck/AirNative$Callbacks");
    if (!c) return -1;
#define M(field, name, sig) if (!(m.field = (*env)->GetMethodID(env, c, name, sig))) return -1;
    M(log, "onLog", "(ILjava/lang/String;)V")
    M(connect, "onConnect", "()V")
    M(disconnect, "onDisconnect", "()V")
    M(client, "onClient", "(Ljava/lang/String;Ljava/lang/String;)V")
    M(pin, "onPin", "(Ljava/lang/String;)V")
    M(isRegistered, "isRegistered", "(Ljava/lang/String;)Z")
    M(registerClient, "onRegister", "(Ljava/lang/String;)V")
    M(feedback, "onFeedback", "()V")
    M(reset, "onReset", "(I)V")
    M(videoReset, "onVideoReset", "(I)V")
    M(videoSize, "onVideoSize", "(ZIIII)V")
    M(videoBuffer, "onVideoBuffer", "(Ljava/nio/ByteBuffer;)V")
    M(video, "onVideo", "(IZJ)V")
    M(videoPause, "onVideoPause", "()V")
    M(videoResume, "onVideoResume", "()V")
    M(videoFlush, "onVideoFlush", "()V")
    M(mirrorRunning, "onMirrorRunning", "(Z)V")
    M(audioFormat, "onAudioFormat", "(IIZZ)V")
    M(audio, "onAudio", "(IIJ)V")
    M(audioFlush, "onAudioFlush", "()V")
    M(volume, "onVolume", "(F)V")
    M(clientVolume, "clientVolume", "()D")
    M(metadata, "onMetadata", "([B)V")
    M(cover, "onCover", "([B)V")
    M(coverStop, "onCoverStop", "()V")
    M(progress, "onProgress", "(JJJ)V")
    M(play, "onPlay", "(Ljava/lang/String;F)V")
    M(seek, "onSeek", "(F)V")
    M(rate, "onRate", "(F)V")
    M(stop, "onStop", "()V")
#undef M
    (*env)->DeleteLocalRef(env, c);
    return 0;
}

static void teardown(JNIEnv *env) {
    if (g_raop) {
        raop_destroy(g_raop); /* stops and joins the server threads */
        g_raop = NULL;
    }
    if (g_dnssd) {
        dnssd_destroy(g_dnssd);
        g_dnssd = NULL;
    }
    if (g_video_obj) (*env)->DeleteGlobalRef(env, g_video_obj);
    if (g_audio_obj) (*env)->DeleteGlobalRef(env, g_audio_obj);
    if (g_cb) (*env)->DeleteGlobalRef(env, g_cb);
    g_video_obj = g_audio_obj = g_cb = NULL;
    free(g_video);
    g_video = NULL;
    g_video_cap = 0;
    air_alac_free(g_alac);
    g_alac = NULL;
    hls_clear();
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) reserved;
    g_vm = vm;
    if (pthread_key_create(&g_key, detach)) return JNI_ERR;
    return JNI_VERSION_1_6;
}

/*
 * Starts the server. Returns the port it listens on, or a negative number:
 * -1 already running or bad arguments, -2 dnssd, -3 raop, -4 server socket.
 * pin: 0 no code, 1 show a random code.
 */
JNIEXPORT jint JNICALL Java_com_nokoding_deck_AirNative_start(
        JNIEnv *env, jclass cls, jobject callbacks, jbyteArray name, jbyteArray hw, jstring device_id,
        jstring key_file, jint pin, jint width, jint height, jint fps, jint delay_us,
        jboolean h265, jboolean decode_alac, jint log_level) {
    (void) cls;
    if (g_raop || !callbacks || !name || !hw || (*env)->GetArrayLength(env, hw) != 6) return -1;
    int name_len = (*env)->GetArrayLength(env, name);
    if (name_len < 1 || name_len > 63) return -1;
    char cname[64] = { 0 };
    char chw[6];
    (*env)->GetByteArrayRegion(env, name, 0, name_len, (jbyte *) cname);
    (*env)->GetByteArrayRegion(env, hw, 0, 6, (jbyte *) chw);
    if (lookup(env)) return -1;
    g_cb = (*env)->NewGlobalRef(env, callbacks);
    g_want_h265 = h265;
    g_decode_alac = decode_alac;

    jobject audio = (*env)->NewDirectByteBuffer(env, g_audio, AUDIO_BUF);
    jmethodID set_audio = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, callbacks),
                                              "onAudioBuffer", "(Ljava/nio/ByteBuffer;)V");
    if (!audio || !set_audio) {
        teardown(env);
        return -1;
    }
    g_audio_obj = (*env)->NewGlobalRef(env, audio);
    (*env)->CallVoidMethod(env, callbacks, set_audio, audio);
    check(env);

    int err = 0;
    g_dnssd = dnssd_init(cname, (int) strlen(cname), chw, 6, (unsigned char) (pin ? 1 : 0), &err);
    if (!g_dnssd || err) {
        teardown(env);
        return -2;
    }
    /* uxplay.cpp's feature set, with video (bits 0 and 4) on and H.265 (bit 42) as asked */
    static const char on[] = { 0, 1, 2, 4, 5, 6, 7, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20,
                               21, 22, 25, 27, 28, 30 };
    for (int bit = 0; bit < 64; bit++) dnssd_set_airplay_features(g_dnssd, bit, 0);
    for (size_t i = 0; i < sizeof(on); i++) dnssd_set_airplay_features(g_dnssd, on[i], 1);
    dnssd_set_airplay_features(g_dnssd, 42, h265 ? 1 : 0);

    raop_callbacks_t c;
    memset(&c, 0, sizeof(c));
    c.conn_init = cb_conn_init;
    c.conn_destroy = cb_conn_destroy;
    c.conn_reset = cb_conn_reset;
    c.conn_feedback = cb_feedback;
    c.audio_process = cb_audio;
    c.video_process = cb_video;
    c.audio_flush = cb_audio_flush;
    c.video_flush = cb_video_flush;
    c.video_pause = cb_video_pause;
    c.video_resume = cb_video_resume;
    c.audio_set_client_volume = cb_client_volume;
    c.audio_set_volume = cb_volume;
    c.audio_get_format = cb_audio_format;
    c.audio_set_metadata = cb_metadata;
    c.audio_set_coverart = cb_cover;
    c.audio_stop_coverart_rendering = cb_cover_stop;
    c.audio_set_progress = cb_progress;
    c.report_client_request = cb_client;
    c.display_pin = cb_pin;
    c.register_client = cb_register;
    c.check_register = cb_check_register;
    c.video_reset = cb_video_reset;
    c.video_set_codec_and_size = cb_codec_and_size;
    c.mirror_video_running = cb_mirror_running;
    c.on_video_play = cb_play;
    c.on_video_scrub = cb_scrub;
    c.on_video_rate = cb_rate;
    c.on_video_stop = cb_stop;
    c.on_video_playlist_remove = cb_playlist_remove;
    c.on_video_acquire_playback_info = cb_playback_info;

    g_raop = raop_init(&c);
    if (!g_raop) {
        teardown(env);
        return -3;
    }
    raop_set_log_callback(g_raop, cb_log, NULL);
    raop_set_log_level(g_raop, log_level);
    const char *id = (*env)->GetStringUTFChars(env, device_id, NULL);
    const char *key = (*env)->GetStringUTFChars(env, key_file, NULL);
    int bad = !id || !key || raop_init2(g_raop, 0, id, key);
    if (id) (*env)->ReleaseStringUTFChars(env, device_id, id);
    if (key) (*env)->ReleaseStringUTFChars(env, key_file, key);
    if (bad) {
        free(g_raop); /* as uxplay.cpp does: raop_destroy would use what init2 never made */
        g_raop = NULL;
        teardown(env);
        return -3;
    }
    raop_set_plist(g_raop, "width", width);
    raop_set_plist(g_raop, "height", height);
    raop_set_plist(g_raop, "refreshRate", 60);
    raop_set_plist(g_raop, "maxFPS", fps);
    raop_set_plist(g_raop, "audio_delay_micros", delay_us);
    if (pin) raop_set_plist(g_raop, "pin", 0); /* a new random code at each pairing */
    raop_set_plist(g_raop, "hls", 1);

    g_port = 0;
    if (raop_start_httpd(g_raop, &g_port) < 0 || !g_port) {
        teardown(env);
        return -4;
    }
    raop_set_port(g_raop, g_port);
    raop_set_dnssd(g_raop, g_dnssd);
    dnssd_register_raop(g_dnssd, g_port);
    dnssd_register_airplay(g_dnssd, g_port);
    return g_port;
}

JNIEXPORT void JNICALL Java_com_nokoding_deck_AirNative_stop(JNIEnv *env, jclass cls) {
    (void) cls;
    teardown(env);
}

/* Drops every client and starts listening again. Never call this from a callback. */
JNIEXPORT void JNICALL Java_com_nokoding_deck_AirNative_reset(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
    if (!g_raop) return;
    raop_stop_httpd(g_raop);
    raop_destroy_airplay_video(g_raop, -1);
    hls_clear();
    raop_start_httpd(g_raop, &g_port);
    raop_set_port(g_raop, g_port);
}

/* A TXT record as DNS sends it: a length byte, then "key=value", repeated. */
JNIEXPORT jbyteArray JNICALL Java_com_nokoding_deck_AirNative_txt(JNIEnv *env, jclass cls, jboolean airplay) {
    (void) cls;
    if (!g_dnssd) return NULL;
    int len = 0;
    const char *t = airplay ? dnssd_get_airplay_txt(g_dnssd, &len) : dnssd_get_raop_txt(g_dnssd, &len);
    return bytes(env, t, len);
}

JNIEXPORT void JNICALL Java_com_nokoding_deck_AirNative_hlsState(
        JNIEnv *env, jclass cls, jdouble duration, jdouble position, jfloat rate, jdouble seek_start,
        jdouble seek_duration, jboolean empty, jboolean full, jboolean finished) {
    (void) env;
    (void) cls;
    pthread_mutex_lock(&g_hls_lock);
    g_hls.duration = duration;
    g_hls.position = position;
    g_hls.rate = rate;
    g_hls.seek_start = seek_start;
    g_hls.seek_duration = seek_duration;
    g_hls.empty = empty;
    g_hls.full = full;
    g_hls.finished = finished;
    g_hls.known = duration > 0;
    g_hls.at_ms = mono_ms();
    pthread_mutex_unlock(&g_hls_lock);
}

/* For tests: run one packet through the bundled ALAC decoder. */
JNIEXPORT jint JNICALL Java_com_nokoding_deck_AirNative_alacDecode(
        JNIEnv *env, jclass cls, jbyteArray in, jbyteArray out) {
    (void) cls;
    unsigned char src[8192], dst[AIR_ALAC_PCM_BYTES];
    int n = (*env)->GetArrayLength(env, in);
    if (n <= 0 || n > (int) sizeof(src) || (*env)->GetArrayLength(env, out) < AIR_ALAC_PCM_BYTES) return -1;
    (*env)->GetByteArrayRegion(env, in, 0, n, (jbyte *) src);
    air_alac_t *a = air_alac_new();
    if (!a) return -1;
    int got = air_alac_decode(a, src, n, dst, sizeof(dst));
    air_alac_free(a);
    if (got > 0) (*env)->SetByteArrayRegion(env, out, 0, got, (jbyte *) dst);
    return got;
}
