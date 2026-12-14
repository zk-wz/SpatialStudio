#ifndef SPATIAL_PACKAGE_REQUEST_H
#define SPATIAL_PACKAGE_REQUEST_H

#include <limits.h>
#include <stdint.h>
#include <string.h>
#include "request-frame.h"

/* v5 requests are a flat object with known typed fields, not arbitrary JSON.
 * Parse completely into caller-owned state before touching the transaction. */
enum request_field { RF_V, RF_ID, RF_OP, RF_QUERY, RF_OFFSET, RF_GENERATION,
    RF_EPOCH, RF_NAME, RF_TX, RF_HASH, RF_PACKAGES, RF_COUNT };
static const char *const request_keys[RF_COUNT] = {
    "v", "id", "op", "query", "offset", "generation", "epoch", "name", "tx", "planHash", "packages"
};
struct package_request {
    unsigned present;
    int number[RF_COUNT];
    char text[RF_COUNT][96];
    char packages[16][64];
    int package_count;
};

static inline void request_space(const char **p) {
    while (**p == ' ' || **p == '\t' || **p == '\r' || **p == '\n') (*p)++;
}

static inline int request_hex4(const char **p, uint32_t *value) {
    *value = 0;
    for (int i = 0; i < 4; i++) {
        unsigned char c = (unsigned char)**p;
        unsigned digit;
        if (c >= '0' && c <= '9') digit = c - '0';
        else if (c >= 'a' && c <= 'f') digit = c - 'a' + 10;
        else if (c >= 'A' && c <= 'F') digit = c - 'A' + 10;
        else return -1;
        (*p)++; *value = (*value << 4) | digit;
    }
    return 0;
}

static inline int request_text(const char **p, char *out, size_t capacity) {
    if (**p != '"' || !capacity) return -1;
    (*p)++;
    size_t used = 0;
    while (**p != '"') {
        unsigned char c = (unsigned char)**p;
        if (c < 0x20) return -1; /* includes premature EOF */
        (*p)++;
        unsigned char bytes[4] = {c}; size_t n = 1;
        if (c == '\\') {
            char escape = **p;
            if (!escape) return -1;
            (*p)++;
            switch (escape) {
            case '"': case '\\': case '/': bytes[0] = (unsigned char)escape; break;
            case 'b': bytes[0] = '\b'; break;
            case 'f': bytes[0] = '\f'; break;
            case 'n': bytes[0] = '\n'; break;
            case 'r': bytes[0] = '\r'; break;
            case 't': bytes[0] = '\t'; break;
            case 'u': {
                uint32_t value;
                if (request_hex4(p, &value)) return -1;
                if (value >= 0xd800 && value <= 0xdbff) {
                    if (**p != '\\') return -1;
                    (*p)++; if (**p != 'u') return -1; (*p)++;
                    uint32_t low;
                    if (request_hex4(p, &low) || low < 0xdc00 || low > 0xdfff) return -1;
                    value = 0x10000 + ((value - 0xd800) << 10) + low - 0xdc00;
                } else if (value >= 0xdc00 && value <= 0xdfff) return -1;
                if (!value) return -1; /* C string identity must never contain NUL */
                if (value < 0x80) bytes[0] = (unsigned char)value;
                else if (value < 0x800) {
                    bytes[0] = 0xc0 | (value >> 6); bytes[1] = 0x80 | (value & 63); n = 2;
                } else if (value < 0x10000) {
                    bytes[0] = 0xe0 | (value >> 12); bytes[1] = 0x80 | ((value >> 6) & 63);
                    bytes[2] = 0x80 | (value & 63); n = 3;
                } else {
                    bytes[0] = 0xf0 | (value >> 18); bytes[1] = 0x80 | ((value >> 12) & 63);
                    bytes[2] = 0x80 | ((value >> 6) & 63); bytes[3] = 0x80 | (value & 63); n = 4;
                }
                break;
            }
            default: return -1;
            }
        }
        if (n >= capacity - used) return -1;
        memcpy(out + used, bytes, n); used += n;
    }
    (*p)++; out[used] = 0;
    return request_utf8_valid((const unsigned char *)out, used) ? 0 : -1;
}

/* Only integer JSON lexemes are allowed for v/offset/generation. */
static inline int request_integer(const char **p, int *out) {
    int negative = **p == '-';
    if (negative) (*p)++;
    if (**p < '0' || **p > '9') return -1;
    if (**p == '0' && (*p)[1] >= '0' && (*p)[1] <= '9') return -1;
    uint32_t limit = negative ? (uint32_t)INT_MAX + 1 : (uint32_t)INT_MAX;
    uint32_t value = 0;
    while (**p >= '0' && **p <= '9') {
        unsigned digit = (unsigned)(*(*p)++ - '0');
        if (value > (limit - digit) / 10) return -1;
        value = value * 10 + digit;
    }
    request_space(p);
    if (**p != ',' && **p != '}') return -1;
    *out = negative ? (value == (uint32_t)INT_MAX + 1 ? INT_MIN : -(int)value) : (int)value;
    return 0;
}

static inline int request_packages(const char **p, struct package_request *r) {
    if (**p != '[') return -1;
    (*p)++; request_space(p);
    if (**p == ']') return -1;
    for (;;) {
        if (r->package_count == 16 || request_text(p, r->packages[r->package_count], 64)) return -1;
        r->package_count++;
        request_space(p);
        if (**p == ']') { (*p)++; return 0; }
        if (**p != ',') return -1;
        (*p)++; request_space(p);
    }
}

static inline int package_request_parse(const char *json, struct package_request *r) {
    memset(r, 0, sizeof(*r));
    size_t size = strnlen(json, REQUEST_BODY_BYTES + 1);
    if (size > REQUEST_BODY_BYTES || !request_utf8_valid((const unsigned char *)json, size)) return -1;
    const char *p = json;
    request_space(&p);
    if (*p++ != '{') return -1;
    request_space(&p);
    if (*p == '}') { p++; request_space(&p); return *p ? -1 : 0; }
    for (;;) {
        char key[32];
        if (request_text(&p, key, sizeof(key))) return -1;
        int field;
        for (field = 0; field < RF_COUNT && strcmp(key, request_keys[field]); field++) {}
        if (field == RF_COUNT || (r->present & (1u << field))) return -1;
        r->present |= 1u << field;
        request_space(&p); if (*p++ != ':') return -1; request_space(&p);
        if (field == RF_V || field == RF_OFFSET || field == RF_GENERATION) {
            if (request_integer(&p, &r->number[field])) return -1;
        } else if (field == RF_PACKAGES) {
            if (request_packages(&p, r)) return -1;
        } else if (request_text(&p, r->text[field], sizeof(r->text[field]))) return -1;
        request_space(&p);
        if (*p == '}') { p++; request_space(&p); return *p ? -1 : 0; }
        if (*p++ != ',') return -1;
        request_space(&p);
    }
}

static inline int request_string_field(const struct package_request *r, const char *key, char *out, size_t capacity) {
    for (int i = RF_ID; i < RF_PACKAGES; i++) {
        if (i == RF_OFFSET || i == RF_GENERATION) continue;
        if (!strcmp(key, request_keys[i]) && (r->present & (1u << i))) {
            size_t size = strlen(r->text[i]);
            if (size >= capacity) return -1;
            memcpy(out, r->text[i], size + 1); return 0;
        }
    }
    return -1;
}

static inline int request_int_field(const struct package_request *r, const char *key, int *out) {
    const int fields[] = {RF_V, RF_OFFSET, RF_GENERATION};
    for (size_t i = 0; i < sizeof(fields) / sizeof(fields[0]); i++) {
        int field = fields[i];
        if (!strcmp(key, request_keys[field]) && (r->present & (1u << field))) {
            *out = r->number[field]; return 0;
        }
    }
    return -1;
}

#endif
