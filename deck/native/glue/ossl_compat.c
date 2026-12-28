/* Deck: see ossl_compat.h. GPLv3. */
#include "ossl_compat.h"

#include <stdlib.h>
#include <string.h>

#include "mbedtls/aes.h"
#include "mbedtls/bignum.h"
#include "mbedtls/md.h"
#include "mbedtls/platform_util.h"

struct bignum_st { mbedtls_mpi n; };
struct bignum_ctx { int unused; };
struct evp_md_st { mbedtls_md_type_t type; };
struct evp_md_ctx_st { mbedtls_md_context_t c; int set; };
struct evp_cipher_st { int unused; };
struct evp_cipher_ctx_st { mbedtls_aes_context aes; };

/* ---- random ---- */
int RAND_bytes(unsigned char *buf, int num) {
    if (num < 0) return 0;
    arc4random_buf(buf, (size_t) num);
    return 1;
}
void RAND_seed(const void *buf, int num) { (void) buf; (void) num; }

static int deck_rng(void *ctx, unsigned char *out, size_t len) {
    (void) ctx;
    arc4random_buf(out, len);
    return 0;
}

/* ---- bignum ---- */
BIGNUM *BN_new(void) {
    BIGNUM *b = malloc(sizeof(*b));
    if (b) mbedtls_mpi_init(&b->n);
    return b;
}
void BN_free(BIGNUM *a) {
    if (!a) return;
    mbedtls_mpi_free(&a->n);
    free(a);
}
BN_CTX *BN_CTX_new(void) { return calloc(1, sizeof(BN_CTX)); }
void BN_CTX_free(BN_CTX *c) { free(c); }
BIGNUM *BN_bin2bn(const unsigned char *s, int len, BIGNUM *ret) {
    BIGNUM *b = ret ? ret : BN_new();
    if (b && mbedtls_mpi_read_binary(&b->n, s, len < 0 ? 0 : (size_t) len)) {
        if (!ret) BN_free(b);
        return NULL;
    }
    return b;
}
int BN_num_bytes(const BIGNUM *a) { return (int) mbedtls_mpi_size(&a->n); }
int BN_bn2bin(const BIGNUM *a, unsigned char *to) {
    size_t len = mbedtls_mpi_size(&a->n);
    if (len && mbedtls_mpi_write_binary(&a->n, to, len)) return 0;
    return (int) len;
}
int BN_hex2bn(BIGNUM **a, const char *str) {
    if (!*a) *a = BN_new();
    if (!*a || mbedtls_mpi_read_string(&(*a)->n, 16, str)) return 0;
    return (int) strlen(str);
}
int BN_is_zero(const BIGNUM *a) { return mbedtls_mpi_cmp_int(&a->n, 0) == 0; }
int BN_add(BIGNUM *r, const BIGNUM *a, const BIGNUM *b) {
    return !mbedtls_mpi_add_mpi(&r->n, &a->n, &b->n);
}
int BN_sub(BIGNUM *r, const BIGNUM *a, const BIGNUM *b) {
    return !mbedtls_mpi_sub_mpi(&r->n, &a->n, &b->n);
}
int BN_mul(BIGNUM *r, const BIGNUM *a, const BIGNUM *b, BN_CTX *ctx) {
    (void) ctx;
    return !mbedtls_mpi_mul_mpi(&r->n, &a->n, &b->n);
}
int BN_mod(BIGNUM *r, const BIGNUM *a, const BIGNUM *m, BN_CTX *ctx) {
    (void) ctx;
    return !mbedtls_mpi_mod_mpi(&r->n, &a->n, &m->n);
}
int BN_mod_add(BIGNUM *r, const BIGNUM *a, const BIGNUM *b, const BIGNUM *m, BN_CTX *ctx) {
    (void) ctx;
    return !mbedtls_mpi_add_mpi(&r->n, &a->n, &b->n) && !mbedtls_mpi_mod_mpi(&r->n, &r->n, &m->n);
}
int BN_mod_mul(BIGNUM *r, const BIGNUM *a, const BIGNUM *b, const BIGNUM *m, BN_CTX *ctx) {
    (void) ctx;
    return !mbedtls_mpi_mul_mpi(&r->n, &a->n, &b->n) && !mbedtls_mpi_mod_mpi(&r->n, &r->n, &m->n);
}
int BN_mod_exp(BIGNUM *r, const BIGNUM *a, const BIGNUM *p, const BIGNUM *m, BN_CTX *ctx) {
    (void) ctx;
    return !mbedtls_mpi_exp_mod(&r->n, &a->n, &p->n, &m->n, NULL);
}
/* Only the form srp.c uses: top -1 and bottom 0, a plain random number of up to `bits` bits. */
int BN_rand(BIGNUM *rnd, int bits, int top, int bottom) {
    (void) top;
    (void) bottom;
    if (bits <= 0) return 0;
    size_t bytes = ((size_t) bits + 7) / 8;
    if (mbedtls_mpi_fill_random(&rnd->n, bytes, deck_rng, NULL)) return 0;
    if (bits % 8) return !mbedtls_mpi_shift_r(&rnd->n, 8 - bits % 8);
    return 1;
}

/* ---- digests ---- */
#define DECK_MD(fn, id) \
    const EVP_MD *fn(void) { static const EVP_MD md = { id }; return &md; }
DECK_MD(EVP_md5, MBEDTLS_MD_MD5)
DECK_MD(EVP_sha1, MBEDTLS_MD_SHA1)
DECK_MD(EVP_sha224, MBEDTLS_MD_SHA224)
DECK_MD(EVP_sha256, MBEDTLS_MD_SHA256)
DECK_MD(EVP_sha384, MBEDTLS_MD_SHA384)
DECK_MD(EVP_sha512, MBEDTLS_MD_SHA512)

EVP_MD_CTX *EVP_MD_CTX_new(void) {
    EVP_MD_CTX *c = calloc(1, sizeof(*c));
    if (c) mbedtls_md_init(&c->c);
    return c;
}
int EVP_MD_CTX_reset(EVP_MD_CTX *c) {
    mbedtls_md_free(&c->c);
    mbedtls_md_init(&c->c);
    c->set = 0;
    return 1;
}
void EVP_MD_CTX_free(EVP_MD_CTX *c) {
    if (!c) return;
    mbedtls_md_free(&c->c);
    free(c);
}
int EVP_DigestInit_ex(EVP_MD_CTX *c, const EVP_MD *type, void *engine) {
    (void) engine;
    const mbedtls_md_info_t *info = mbedtls_md_info_from_type(type->type);
    if (!info) return 0;
    EVP_MD_CTX_reset(c);
    if (mbedtls_md_setup(&c->c, info, 0) || mbedtls_md_starts(&c->c)) return 0;
    c->set = 1;
    return 1;
}
int EVP_DigestUpdate(EVP_MD_CTX *c, const void *d, size_t n) {
    return c->set && !mbedtls_md_update(&c->c, d, n);
}
int EVP_DigestFinal_ex(EVP_MD_CTX *c, unsigned char *md, unsigned int *s) {
    if (!c->set || mbedtls_md_finish(&c->c, md)) return 0;
    if (s) *s = mbedtls_md_get_size(mbedtls_md_info_from_ctx(&c->c));
    c->set = 0;
    return 1;
}
#define DECK_SHA(fn, id) \
    unsigned char *fn(const unsigned char *d, size_t n, unsigned char *md) { \
        return mbedtls_md(mbedtls_md_info_from_type(id), d, n, md) ? NULL : md; \
    }
DECK_SHA(SHA1, MBEDTLS_MD_SHA1)
DECK_SHA(SHA224, MBEDTLS_MD_SHA224)
DECK_SHA(SHA256, MBEDTLS_MD_SHA256)
DECK_SHA(SHA384, MBEDTLS_MD_SHA384)
DECK_SHA(SHA512, MBEDTLS_MD_SHA512)

unsigned char *HMAC(const EVP_MD *type, const void *key, int key_len, const unsigned char *d,
                    size_t n, unsigned char *md, unsigned int *md_len) {
    const mbedtls_md_info_t *info = mbedtls_md_info_from_type(type->type);
    if (!info || mbedtls_md_hmac(info, key, (size_t) key_len, d, n, md)) return NULL;
    if (md_len) *md_len = mbedtls_md_get_size(info);
    return md;
}

/* ---- AES-128-ECB decrypt ---- */
const EVP_CIPHER *EVP_aes_128_ecb(void) { static const EVP_CIPHER c = { 0 }; return &c; }
EVP_CIPHER_CTX *EVP_CIPHER_CTX_new(void) {
    EVP_CIPHER_CTX *c = calloc(1, sizeof(*c));
    if (c) mbedtls_aes_init(&c->aes);
    return c;
}
void EVP_CIPHER_CTX_free(EVP_CIPHER_CTX *c) {
    if (!c) return;
    mbedtls_aes_free(&c->aes);
    free(c);
}
int EVP_CIPHER_CTX_set_padding(EVP_CIPHER_CTX *c, int pad) { (void) c; return pad == 0; }
int EVP_DecryptInit_ex(EVP_CIPHER_CTX *c, const EVP_CIPHER *type, void *engine,
                       const unsigned char *key, const unsigned char *iv) {
    (void) type;
    (void) engine;
    (void) iv;
    return !mbedtls_aes_setkey_dec(&c->aes, key, 128);
}
int EVP_DecryptUpdate(EVP_CIPHER_CTX *c, unsigned char *out, int *outl,
                      const unsigned char *in, int inl) {
    if (inl % 16) return 0;
    for (int i = 0; i < inl; i += 16) {
        if (mbedtls_aes_crypt_ecb(&c->aes, MBEDTLS_AES_DECRYPT, in + i, out + i)) return 0;
    }
    *outl = inl;
    return 1;
}
int EVP_DecryptFinal_ex(EVP_CIPHER_CTX *c, unsigned char *out, int *outl) {
    (void) c;
    (void) out;
    *outl = 0;
    return 1;
}

/* ---- odds and ends ---- */
unsigned long ERR_get_error(void) { return 0; }
char *ERR_error_string(unsigned long e, char *buf) {
    static char text[] = "crypto error";
    (void) e;
    (void) buf;
    return text;
}
void OPENSSL_cleanse(void *p, size_t len) { mbedtls_platform_zeroize(p, len); }
int CRYPTO_memcmp(const void *a, const void *b, size_t len) {
    const volatile unsigned char *x = a, *y = b;
    unsigned char diff = 0;
    for (size_t i = 0; i < len; i++) diff |= x[i] ^ y[i];
    return diff;
}
