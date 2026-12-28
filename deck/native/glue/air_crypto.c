/*
 * Deck: UxPlay's crypto.h on mbedTLS (AES, SHA-512, MD5) and Monocypher (X25519, Ed25519).
 * Replaces UxPlay's lib/crypto.c, which needs OpenSSL. Behaviour follows that file,
 * with one difference: a saved pairing key is stored as its 32 byte seed, not as PEM.
 * GPLv3.
 */
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

#include "crypto.h"
#include "utils.h"

#include "mbedtls/aes.h"
#include "mbedtls/gcm.h"
#include "mbedtls/md.h"
#include "mbedtls/platform_util.h"
#include "monocypher.h"
#include "monocypher-ed25519.h"

#define SALT_PK "UxPlay-Persistent-Not-Secure-Public-Key"

/* ---- AES ---- */
struct aes_ctx_s {
    mbedtls_aes_context aes;
    uint8_t iv[AES_128_BLOCK_SIZE];     /* as given, for reset */
    uint8_t chain[AES_128_BLOCK_SIZE];  /* CTR counter or CBC chaining value */
    uint8_t stream[AES_128_BLOCK_SIZE];
    size_t offset;
    aes_direction_t direction;
};

static aes_ctx_t *aes_new(const uint8_t *key, const uint8_t *iv, aes_direction_t direction, int enc_key) {
    aes_ctx_t *ctx = calloc(1, sizeof(*ctx));
    assert(ctx);
    mbedtls_aes_init(&ctx->aes);
    if (enc_key) mbedtls_aes_setkey_enc(&ctx->aes, key, 128);
    else mbedtls_aes_setkey_dec(&ctx->aes, key, 128);
    memcpy(ctx->iv, iv, AES_128_BLOCK_SIZE);
    memcpy(ctx->chain, iv, AES_128_BLOCK_SIZE);
    ctx->direction = direction;
    return ctx;
}

static void aes_free(aes_ctx_t *ctx) {
    if (!ctx) return;
    mbedtls_aes_free(&ctx->aes);
    mbedtls_platform_zeroize(ctx, sizeof(*ctx));
    free(ctx);
}

aes_ctx_t *aes_ctr_init(const uint8_t *key, const uint8_t *iv) {
    return aes_new(key, iv, AES_ENCRYPT, 1);
}
void aes_ctr_encrypt(aes_ctx_t *ctx, const uint8_t *in, uint8_t *out, int len) {
    if (len > 0) mbedtls_aes_crypt_ctr(&ctx->aes, (size_t) len, &ctx->offset, ctx->chain, ctx->stream, in, out);
}
void aes_ctr_decrypt(aes_ctx_t *ctx, const uint8_t *in, uint8_t *out, int len) {
    aes_ctr_encrypt(ctx, in, out, len);
}
void aes_ctr_start_fresh_block(aes_ctx_t *ctx) {
    ctx->offset = 0; /* the counter has already moved past the used block */
}
void aes_ctr_reset(aes_ctx_t *ctx) {
    memcpy(ctx->chain, ctx->iv, AES_128_BLOCK_SIZE);
    ctx->offset = 0;
}
void aes_ctr_destroy(aes_ctx_t *ctx) { aes_free(ctx); }

aes_ctx_t *aes_cbc_init(const uint8_t *key, const uint8_t *iv, aes_direction_t direction) {
    return aes_new(key, iv, direction, direction == AES_ENCRYPT);
}
void aes_cbc_encrypt(aes_ctx_t *ctx, const uint8_t *in, uint8_t *out, int len) {
    assert(ctx->direction == AES_ENCRYPT);
    if (len >= 16) mbedtls_aes_crypt_cbc(&ctx->aes, MBEDTLS_AES_ENCRYPT, (size_t) (len & ~15), ctx->chain, in, out);
}
void aes_cbc_decrypt(aes_ctx_t *ctx, const uint8_t *in, uint8_t *out, int len) {
    assert(ctx->direction == AES_DECRYPT);
    if (len >= 16) mbedtls_aes_crypt_cbc(&ctx->aes, MBEDTLS_AES_DECRYPT, (size_t) (len & ~15), ctx->chain, in, out);
}
void aes_cbc_reset(aes_ctx_t *ctx) { memcpy(ctx->chain, ctx->iv, AES_128_BLOCK_SIZE); }
void aes_cbc_destroy(aes_ctx_t *ctx) { aes_free(ctx); }

int gcm_encrypt(const unsigned char *plaintext, int plaintext_len, unsigned char *ciphertext,
                unsigned char *key, unsigned char *iv, unsigned char *tag) {
    mbedtls_gcm_context g;
    mbedtls_gcm_init(&g);
    int bad = mbedtls_gcm_setkey(&g, MBEDTLS_CIPHER_ID_AES, key, 128)
            || mbedtls_gcm_crypt_and_tag(&g, MBEDTLS_GCM_ENCRYPT, (size_t) plaintext_len, iv, 16,
                                         NULL, 0, plaintext, ciphertext, 16, tag);
    mbedtls_gcm_free(&g);
    return bad ? -1 : plaintext_len;
}

int gcm_decrypt(unsigned char *ciphertext, int ciphertext_len, unsigned char *plaintext,
                unsigned char *key, unsigned char *iv, unsigned char *tag) {
    mbedtls_gcm_context g;
    mbedtls_gcm_init(&g);
    int bad = mbedtls_gcm_setkey(&g, MBEDTLS_CIPHER_ID_AES, key, 128)
            || mbedtls_gcm_auth_decrypt(&g, (size_t) ciphertext_len, iv, 16, NULL, 0, tag, 16,
                                        ciphertext, plaintext);
    mbedtls_gcm_free(&g);
    return bad ? -1 : ciphertext_len;
}

/* ---- X25519 ---- */
struct x25519_key_s {
    uint8_t secret[X25519_KEY_SIZE];
    uint8_t pub[X25519_KEY_SIZE];
};

x25519_key_t *x25519_key_generate(void) {
    x25519_key_t *key = calloc(1, sizeof(*key));
    assert(key);
    arc4random_buf(key->secret, sizeof(key->secret));
    crypto_x25519_public_key(key->pub, key->secret);
    return key;
}
x25519_key_t *x25519_key_from_raw(const unsigned char data[X25519_KEY_SIZE]) {
    x25519_key_t *key = calloc(1, sizeof(*key));
    assert(key);
    memcpy(key->pub, data, X25519_KEY_SIZE);
    return key;
}
void x25519_key_get_raw(unsigned char data[X25519_KEY_SIZE], const x25519_key_t *key) {
    memcpy(data, key->pub, X25519_KEY_SIZE);
}
void x25519_key_destroy(x25519_key_t *key) {
    if (!key) return;
    mbedtls_platform_zeroize(key, sizeof(*key));
    free(key);
}
void x25519_derive_secret(unsigned char secret[X25519_KEY_SIZE], const x25519_key_t *ours,
                          const x25519_key_t *theirs) {
    crypto_x25519(secret, ours->secret, theirs->pub);
}

int get_random_bytes(unsigned char *buf, int num) {
    if (num < 0) return 0;
    arc4random_buf(buf, (size_t) num);
    return 1;
}

/* ---- Ed25519 ---- */
struct ed25519_key_s {
    uint8_t secret[64];
    uint8_t pub[ED25519_KEY_SIZE];
};

ed25519_key_t *ed25519_key_generate(const char *device_id, const char *keyfile, int *result) {
    ed25519_key_t *key = calloc(1, sizeof(*key));
    assert(key);
    uint8_t seed[32];
    *result = 0;
    if (keyfile && keyfile[0]) {
        FILE *f = fopen(keyfile, "rb");
        size_t got = f ? fread(seed, 1, sizeof(seed), f) : 0;
        if (f) fclose(f);
        if (got != sizeof(seed)) {
            arc4random_buf(seed, sizeof(seed));
            f = fopen(keyfile, "wb");
            if (f) {
                fchmod(fileno(f), 0600);
                if (fwrite(seed, 1, sizeof(seed), f) == sizeof(seed)) *result = 1;
                fclose(f);
            }
        }
    } else {
        /* persistent but not secret, derived from the device id (UxPlay's default) */
        uint8_t hash[64];
        sha_ctx_t *ctx = sha_init();
        sha_update(ctx, (const uint8_t *) SALT_PK, (int) strlen(SALT_PK));
        sha_update(ctx, (const uint8_t *) device_id, (int) strlen(device_id));
        sha_final(ctx, hash, NULL);
        sha_destroy(ctx);
        memcpy(seed, hash, sizeof(seed));
    }
    crypto_ed25519_key_pair(key->secret, key->pub, seed);
    return key;
}
ed25519_key_t *ed25519_key_from_raw(const unsigned char data[ED25519_KEY_SIZE]) {
    ed25519_key_t *key = calloc(1, sizeof(*key));
    assert(key);
    memcpy(key->pub, data, ED25519_KEY_SIZE);
    return key;
}
void ed25519_key_get_raw(unsigned char data[ED25519_KEY_SIZE], const ed25519_key_t *key) {
    memcpy(data, key->pub, ED25519_KEY_SIZE);
}
ed25519_key_t *ed25519_key_copy(const ed25519_key_t *key) {
    ed25519_key_t *copy = malloc(sizeof(*copy));
    assert(copy);
    memcpy(copy, key, sizeof(*copy));
    return copy;
}
void ed25519_key_destroy(ed25519_key_t *key) {
    if (!key) return;
    mbedtls_platform_zeroize(key, sizeof(*key));
    free(key);
}
void ed25519_sign(unsigned char *signature, size_t signature_len,
                  const unsigned char *data, size_t data_len, const ed25519_key_t *key) {
    assert(signature_len >= 64);
    crypto_ed25519_sign(signature, key->secret, data, data_len);
}
int ed25519_verify(const unsigned char *signature, size_t signature_len,
                   const unsigned char *data, size_t data_len, const ed25519_key_t *key) {
    if (signature_len != 64) return 0;
    return crypto_ed25519_check(signature, key->pub, data, data_len) == 0;
}

/* ---- SHA-512 and MD5 ---- */
struct sha_ctx_s { mbedtls_md_context_t md; };
struct md5_ctx_s { mbedtls_md_context_t md; };

static void md_begin(mbedtls_md_context_t *md, mbedtls_md_type_t type) {
    mbedtls_md_init(md);
    if (mbedtls_md_setup(md, mbedtls_md_info_from_type(type), 0) || mbedtls_md_starts(md)) abort();
}
static void md_end(mbedtls_md_context_t *md, uint8_t *out, unsigned int *len) {
    mbedtls_md_finish(md, out);
    if (len) *len = mbedtls_md_get_size(mbedtls_md_info_from_ctx(md));
}

sha_ctx_t *sha_init() {
    sha_ctx_t *ctx = calloc(1, sizeof(*ctx));
    assert(ctx);
    md_begin(&ctx->md, MBEDTLS_MD_SHA512);
    return ctx;
}
void sha_update(sha_ctx_t *ctx, const uint8_t *in, int len) { mbedtls_md_update(&ctx->md, in, (size_t) len); }
void sha_final(sha_ctx_t *ctx, uint8_t *out, unsigned int *len) { md_end(&ctx->md, out, len); }
void sha_reset(sha_ctx_t *ctx) { mbedtls_md_starts(&ctx->md); }
void sha_destroy(sha_ctx_t *ctx) {
    if (!ctx) return;
    mbedtls_md_free(&ctx->md);
    free(ctx);
}

md5_ctx_t *md5_init() {
    md5_ctx_t *ctx = calloc(1, sizeof(*ctx));
    assert(ctx);
    md_begin(&ctx->md, MBEDTLS_MD_MD5);
    return ctx;
}
void md5_update(md5_ctx_t *ctx, const uint8_t *in, int len) { mbedtls_md_update(&ctx->md, in, (size_t) len); }
void md5_final(md5_ctx_t *ctx, uint8_t *out, unsigned int *len) { md_end(&ctx->md, out, len); }
void md5_reset(md5_ctx_t *ctx) { mbedtls_md_starts(&ctx->md); }
void md5_destroy(md5_ctx_t *ctx) {
    if (!ctx) return;
    mbedtls_md_free(&ctx->md);
    free(ctx);
}

char *get_md5(char *string) {
    unsigned char hash[16] = { 0 };
    md5_ctx_t *ctx = md5_init();
    md5_update(ctx, (const unsigned char *) string, (int) strlen(string));
    md5_final(ctx, hash, NULL);
    md5_destroy(ctx);
    return utils_hex_to_string(hash, 16); /* caller frees */
}

/* ---- base64 ---- */
static const char B64[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

void pk_to_base64(const unsigned char *pk, int pk_len, char *out, int len) {
    memset(out, 0, (size_t) len);
    assert(len > 4 * ((pk_len + 2) / 3));
    int o = 0;
    for (int i = 0; i < pk_len; i += 3) {
        uint32_t v = (uint32_t) pk[i] << 16;
        if (i + 1 < pk_len) v |= (uint32_t) pk[i + 1] << 8;
        if (i + 2 < pk_len) v |= pk[i + 2];
        out[o++] = B64[v >> 18];
        out[o++] = B64[(v >> 12) & 63];
        out[o++] = i + 1 < pk_len ? B64[(v >> 6) & 63] : '=';
        out[o++] = i + 2 < pk_len ? B64[v & 63] : '=';
    }
}

/* Stops at the first whitespace and allows the '=' padding to be left off, like UxPlay. */
int airplay_b64_decode(const char *in, unsigned char *out, size_t out_cap) {
    if (!in || !out) return -1;
    size_t len = strcspn(in, "\r\n \t");
    if (len == 0 || len >= 256) return -1;
    while (len && in[len - 1] == '=') len--;
    if (len % 4 == 1) return -1;
    uint32_t acc = 0;
    int bits = 0;
    size_t n = 0;
    for (size_t i = 0; i < len; i++) {
        const char *p = memchr(B64, in[i], 64);
        if (!p) return -1;
        acc = ((acc << 6) | (uint32_t) (p - B64)) & 0xffffff;
        bits += 6;
        if (bits >= 8) {
            bits -= 8;
            if (n >= out_cap) return -1;
            out[n++] = (unsigned char) (acc >> bits);
        }
    }
    return (int) n;
}
