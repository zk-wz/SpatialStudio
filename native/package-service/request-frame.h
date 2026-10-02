#ifndef SPATIAL_REQUEST_FRAME_H
#define SPATIAL_REQUEST_FRAME_H

#include <errno.h>
#include <poll.h>
#include <stdint.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>

#define REQUEST_BODY_BYTES 65534
enum { REQUEST_EOF = -1, REQUEST_TIMEOUT = -2, REQUEST_INVALID = -3, REQUEST_IO = -4 };
struct request_reader { unsigned char bytes[REQUEST_BODY_BYTES + 1]; size_t used; };
struct request_deadline { struct timespec started; int timeout_ms; };

static inline int request_deadline_start(struct request_deadline *budget, int timeout_ms) {
    if (timeout_ms <= 0 || clock_gettime(CLOCK_MONOTONIC, &budget->started)) return -1;
    budget->timeout_ms = timeout_ms;
    return 0;
}

static inline int request_remaining_ms(const struct request_deadline *budget) {
    struct timespec now;
    if (clock_gettime(CLOCK_MONOTONIC, &now)) return 0;
    int64_t elapsed = (int64_t)(now.tv_sec - budget->started.tv_sec) * 1000000000 + now.tv_nsec - budget->started.tv_nsec;
    int64_t remaining = (int64_t)budget->timeout_ms * 1000000 - elapsed;
    return remaining > 0 ? (int)((remaining + 999999) / 1000000) : 0;
}

static inline int request_utf8_valid(const unsigned char *bytes, size_t n) {
    for (size_t i = 0; i < n;) {
        unsigned lead = bytes[i++], trailing;
        uint32_t value, minimum;
        if (lead < 0x80) { if (!lead) return 0; continue; }
        if (lead >= 0xc2 && lead <= 0xdf) { trailing = 1; value = lead & 0x1f; minimum = 0x80; }
        else if (lead >= 0xe0 && lead <= 0xef) { trailing = 2; value = lead & 0x0f; minimum = 0x800; }
        else if (lead >= 0xf0 && lead <= 0xf4) { trailing = 3; value = lead & 7; minimum = 0x10000; }
        else return 0;
        if (trailing > n - i) return 0;
        while (trailing--) {
            unsigned next = bytes[i++];
            if (next < 0x80 || next > 0xbf) return 0;
            value = (value << 6) | (next & 0x3f);
        }
        if (value < minimum || value > 0x10ffff || (value >= 0xd800 && value <= 0xdfff)) return 0;
    }
    return 1;
}

/* A budget spans refills and frames; caller may also share it across peers.
 * Buffered bytes after LF remain available for the next bounded request. */
static inline int request_frame_read(int fd, struct request_reader *reader,
        const struct request_deadline *budget, char out[REQUEST_BODY_BYTES + 1]) {
    for (;;) {
        int remaining = request_remaining_ms(budget);
        if (!remaining) return REQUEST_TIMEOUT;
        unsigned char *lf = memchr(reader->bytes, '\n', reader->used);
        if (lf) {
            size_t n = (size_t)(lf - reader->bytes);
            if (n > REQUEST_BODY_BYTES || !request_utf8_valid(reader->bytes, n)) return REQUEST_INVALID;
            if (!request_remaining_ms(budget)) return REQUEST_TIMEOUT;
            memcpy(out, reader->bytes, n);
            out[n] = 0;
            reader->used -= n + 1;
            memmove(reader->bytes, lf + 1, reader->used);
            return (int)n;
        }
        if (reader->used == sizeof(reader->bytes)) return REQUEST_INVALID;
        ssize_t n = recv(fd, reader->bytes + reader->used, sizeof(reader->bytes) - reader->used, MSG_DONTWAIT);
        if (n > 0) { reader->used += (size_t)n; continue; }
        if (!n) return reader->used ? REQUEST_INVALID : REQUEST_EOF;
        if (errno == EINTR) continue;
        if (errno != EAGAIN && errno != EWOULDBLOCK) return REQUEST_IO;
        struct pollfd pfd = { .fd = fd, .events = POLLIN };
        int pr = poll(&pfd, 1, remaining);
        if (pr < 0 && errno == EINTR) continue;
        if (!pr) return REQUEST_TIMEOUT;
        if (pr < 0 || (pfd.revents & (POLLERR | POLLNVAL))) return REQUEST_IO;
        /* POLLHUP can accompany final buffered bytes; recv must drain them. */
    }
}

#endif
