/* Deck: see air_alac.h. No C++ runtime: built with -fno-exceptions -fno-rtti, and no new/delete. */
#include <stdlib.h>
#include <string.h>

#include "ALACBitUtilities.h"
#include "ALACDecoder.h"
#include "air_alac.h"

/* A damaged packet makes the decoder read past its end, so it reads from a padded copy. */
#define IN_MAX 8192
#define IN_PAD 8192

/* Apple's decoder is a plain class with no virtual methods; placement new keeps libc++ out. */
inline void *operator new(size_t, void *p, int) noexcept { return p; }

struct air_alac {
    ALACDecoder decoder;
    uint8_t in[IN_MAX + IN_PAD];
};

/* The "magic cookie" for AirPlay's fixed ALAC format, big endian as the decoder expects. */
static const uint8_t COOKIE[24] = {
    0x00, 0x00, 0x01, 0x60,     /* frame length 352 */
    0x00, 0x10, 0x28, 0x0a,     /* version 0, 16 bit, pb 40, mb 10 */
    0x0e, 0x02, 0x00, 0xff,     /* kb 14, 2 channels, max run 255 */
    0x00, 0x00, 0x00, 0x00,     /* max frame bytes */
    0x00, 0x00, 0x00, 0x00,     /* average bit rate */
    0x00, 0x00, 0xac, 0x44,     /* 44100 Hz */
};

extern "C" air_alac_t *air_alac_new(void) {
    void *mem = calloc(1, sizeof(air_alac));
    if (!mem) return NULL;
    air_alac *a = static_cast<air_alac *>(mem);
    new (&a->decoder, 0) ALACDecoder();
    uint8_t cookie[sizeof(COOKIE)];
    memcpy(cookie, COOKIE, sizeof(COOKIE));
    if (a->decoder.Init(cookie, sizeof(cookie)) != 0) {
        air_alac_free(a);
        return NULL;
    }
    return a;
}

extern "C" int air_alac_decode(air_alac_t *a, const unsigned char *in, int in_len,
                               unsigned char *out, int out_cap) {
    if (!a || in_len <= 0 || in_len > IN_MAX || out_cap < AIR_ALAC_PCM_BYTES) return -1;
    memcpy(a->in, in, (size_t) in_len);
    memset(a->in + in_len, 0, IN_PAD);
    BitBuffer bits;
    BitBufferInit(&bits, a->in, (uint32_t) in_len);
    uint32_t frames = 0;
    if (a->decoder.Decode(&bits, out, AIR_ALAC_FRAMES, 2, &frames) != 0) return -1;
    if (frames > AIR_ALAC_FRAMES) return -1;
    return (int) (frames * 4);
}

extern "C" void air_alac_free(air_alac_t *a) {
    if (!a) return;
    a->decoder.~ALACDecoder();
    free(a);
}
