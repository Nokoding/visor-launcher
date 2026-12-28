/* Deck: a C face for Apple's ALAC reference decoder. */
#ifndef DECK_AIR_ALAC_H
#define DECK_AIR_ALAC_H
#ifdef __cplusplus
extern "C" {
#endif
/* AirPlay's ALAC: 44100 Hz, 16 bit stereo, 352 frames per packet. */
#define AIR_ALAC_FRAMES 352
#define AIR_ALAC_PCM_BYTES (AIR_ALAC_FRAMES * 2 * 2)
typedef struct air_alac air_alac_t;
air_alac_t *air_alac_new(void);
/* Decodes one packet to interleaved PCM. Returns the number of bytes written, or -1. */
int air_alac_decode(air_alac_t *a, const unsigned char *in, int in_len, unsigned char *out, int out_cap);
void air_alac_free(air_alac_t *a);
#ifdef __cplusplus
}
#endif
#endif
