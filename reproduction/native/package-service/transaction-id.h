#ifndef SPATIAL_PACKAGE_TRANSACTION_ID_H
#define SPATIAL_PACKAGE_TRANSACTION_ID_H

#include <errno.h>
#include <stddef.h>
#include <string.h>
#include <sys/random.h>

/* Opaque 128-bit identity; no wall-clock or PID fallback on entropy failure. */
static inline int package_transaction_id(
        char out[64], ssize_t (*read_random)(void *, size_t, unsigned int)) {
    unsigned char bytes[16];
    size_t offset = 0;
    out[0] = '\0';
    while (offset < sizeof(bytes)) {
        ssize_t count = read_random(bytes + offset, sizeof(bytes) - offset, GRND_NONBLOCK);
        if (count < 0 && errno == EINTR) continue;
        if (count <= 0 || (size_t)count > sizeof(bytes) - offset) return -1;
        offset += (size_t)count;
    }
    static const char hex[] = "0123456789abcdef";
    memcpy(out, "tx-", 3);
    for (size_t i = 0; i < sizeof(bytes); i++) {
        out[3 + i * 2] = hex[bytes[i] >> 4];
        out[4 + i * 2] = hex[bytes[i] & 15];
    }
    out[35] = '\0';
    return 0;
}

#endif
