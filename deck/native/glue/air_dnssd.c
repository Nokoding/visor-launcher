/*
 * Deck: the back end of UxPlay's dnssd.c, in place of dns_sd/dns_sd.c (which needs Apple's or
 * Avahi's mDNS library). Nothing is sent from here. It builds the same two TXT records, and
 * Java registers them with Android's NsdManager.
 * The record contents follow UxPlay's dns_sd.c (LGPL 2.1 or later).
 */
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "dnssd.h"
#include "dnssdint.h"
#include "utils.h"

#define TXT_MAX 1024

typedef struct {
    char raop[TXT_MAX];
    int raop_len;
    char airplay[TXT_MAX];
    int airplay_len;
} air_dnssd_t;

static void put(char *buf, int *len, const char *key, const char *value) {
    size_t k = strlen(key), v = strlen(value), n = k + 1 + v;
    if (n > 255 || *len + 1 + (int) n > TXT_MAX) return;
    buf[(*len)++] = (char) n;
    memcpy(buf + *len, key, k);
    buf[*len + k] = '=';
    memcpy(buf + *len + k + 1, value, v);
    *len += (int) n;
}

void *dnssd_private_init(dnssd_t *dnssd_public, int *error) {
    (void) dnssd_public;
    if (error) *error = DNSSD_ERROR_NOERROR;
    void *p = calloc(1, sizeof(air_dnssd_t));
    if (!p && error) *error = DNSSD_ERROR_OUTOFMEM;
    return p;
}

void dnssd_private_unregister(void *p) {
    air_dnssd_t *d = p;
    if (d) d->raop_len = d->airplay_len = 0;
}

void dnssd_private_destroy(void *p) { free(p); }

int dnssd_register_raop(dnssd_t *pub, unsigned short port) {
    (void) port;
    air_dnssd_t *d = pub->dnssd_private;
    char features[22];
    snprintf(features, sizeof(features), "0x%X,0x%X", pub->features1, pub->features2);
    d->raop_len = 0;
#define R(k, v) put(d->raop, &d->raop_len, k, v)
    R("ch", RAOP_CH);
    R("cn", RAOP_CN);
    R("da", RAOP_DA);
    R("et", RAOP_ET);
    R("vv", RAOP_VV);
    R("ft", features);
    R("am", GLOBAL_MODEL);
    R("md", RAOP_MD);
    R("rhd", RAOP_RHD);
    R("pw", pub->pin_pw ? "true" : "false");
    R("sf", pub->pin_pw == 1 ? "0x8c" : pub->pin_pw ? "0x84" : RAOP_SF);
    R("sr", RAOP_SR);
    R("ss", RAOP_SS);
    R("sv", RAOP_SV);
    R("tp", RAOP_TP);
    R("txtvers", RAOP_TXTVERS);
    R("vs", RAOP_VS);
    R("vn", RAOP_VN);
    R("pk", pub->pk ? pub->pk : "");
#undef R
    return 0;
}

int dnssd_register_airplay(dnssd_t *pub, unsigned short port) {
    (void) port;
    air_dnssd_t *d = pub->dnssd_private;
    char features[22];
    char device_id[3 * MAX_HWADDR_LEN];
    snprintf(features, sizeof(features), "0x%X,0x%X", pub->features1, pub->features2);
    if (utils_hwaddr_airplay(device_id, sizeof(device_id), pub->hw_addr, pub->hw_addr_len) < 0) return -1;
    d->airplay_len = 0;
#define A(k, v) put(d->airplay, &d->airplay_len, k, v)
    A("deviceid", device_id);
    A("features", features);
    A("pw", pub->pin_pw ? "true" : "false");
    A("flags", "0x4");
    A("model", GLOBAL_MODEL);
    A("pk", pub->pk ? pub->pk : "");
    A("pi", AIRPLAY_PI);
    A("srcvers", AIRPLAY_SRCVERS);
    A("vv", AIRPLAY_VV);
#undef A
    return 0;
}

const char *dnssd_get_raop_txt(dnssd_t *pub, int *length) {
    air_dnssd_t *d = pub->dnssd_private;
    *length = d->raop_len;
    return d->raop;
}

const char *dnssd_get_airplay_txt(dnssd_t *pub, int *length) {
    air_dnssd_t *d = pub->dnssd_private;
    *length = d->airplay_len;
    return d->airplay;
}

void dnssd_unregister_raop(dnssd_t *pub) { ((air_dnssd_t *) pub->dnssd_private)->raop_len = 0; }
void dnssd_unregister_airplay(dnssd_t *pub) { ((air_dnssd_t *) pub->dnssd_private)->airplay_len = 0; }
int dnssd_get_service_fd(dnssd_t *pub, int service) { (void) pub; (void) service; return -1; }
int dnssd_process_service(dnssd_t *pub, int service) { (void) pub; (void) service; return 0; }
void dnssd_error_text(int *error, const char *appname) { (void) error; (void) appname; }
