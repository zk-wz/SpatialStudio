#define _GNU_SOURCE
#include "request-frame.h"
#include <assert.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/wait.h>
#include <unistd.h>

static int cases;
static void join_child(pid_t pid) {
    int status;
    pid_t result;
    do { result = waitpid(pid, &status, 0); } while (result < 0 && errno == EINTR);
    assert(result == pid && WIFEXITED(status) && WEXITSTATUS(status) == 0);
}

static void check_bytes(const void *bytes, size_t size, int expected) {
    int pair[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    size_t sent = 0;
    while (sent < size) {
        ssize_t n = send(pair[1], (const char *)bytes + sent, size - sent, MSG_NOSIGNAL);
        assert(n > 0); sent += (size_t)n;
    }
    assert(shutdown(pair[1], SHUT_WR) == 0);
    struct request_deadline budget;
    struct request_reader reader = {0};
    char out[REQUEST_BODY_BYTES + 1];
    assert(request_deadline_start(&budget, 150) == 0);
    int flags = fcntl(pair[0], F_GETFL);
    assert(request_frame_read(pair[0], &reader, &budget, out) == expected);
    assert(fcntl(pair[0], F_GETFL) == flags);
    if (expected >= 0) assert(!memcmp(out, bytes, (size_t)expected) && out[expected] == 0);
    close(pair[0]); close(pair[1]); cases++;
}

static void no_signal_action(int signo) { (void)signo; }

static void timed_peer(int mode) {
    int pair[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    struct sigaction action = {0}, old;
    action.sa_handler = no_signal_action;
    sigemptyset(&action.sa_mask);
    assert(sigaction(SIGUSR1, &action, &old) == 0);
    pid_t parent = getpid(), child = -1;
    if (mode) {
        child = fork(); assert(child >= 0);
        if (!child) {
            close(pair[0]);
            for (int i = 0; i < 12; i++) {
                usleep(30000);
                if (mode == 1) {
                    if (send(pair[1], "x", 1, MSG_NOSIGNAL) != 1) break;
                } else assert(kill(parent, SIGUSR1) == 0);
            }
            close(pair[1]); _exit(0);
        }
        close(pair[1]);
    }
    struct request_reader reader = {0};
    struct request_deadline budget;
    char out[REQUEST_BODY_BYTES + 1];
    assert(request_deadline_start(&budget, 150) == 0);
    assert(request_frame_read(pair[0], &reader, &budget, out) == REQUEST_TIMEOUT);
    struct timespec now;
    assert(clock_gettime(CLOCK_MONOTONIC, &now) == 0);
    long elapsed = (now.tv_sec - budget.started.tv_sec) * 1000 + (now.tv_nsec - budget.started.tv_nsec) / 1000000;
    assert(elapsed >= 130 && elapsed < 1000);
    printf("request budget mode=%d elapsedMs=%ld PASS\n", mode, elapsed);
    close(pair[0]);
    if (child > 0) join_child(child); else close(pair[1]);
    assert(sigaction(SIGUSR1, &old, NULL) == 0);
    cases++;
}

int main(void) {
    const char *valid[] = {"{}\n", "\n", "{\"name\":\"中🙂\"}\n", "\xc2\x80\xe0\xa0\x80\xf0\x90\x80\x80\xf4\x8f\xbf\xbf\n"};
    for (size_t i = 0; i < sizeof(valid) / sizeof(valid[0]); i++) check_bytes(valid[i], strlen(valid[i]), (int)strlen(valid[i]) - 1);
    const char *invalid[] = {"\xc0\xaf\n", "\xe0\x80\xaf\n", "\xed\xa0\x80\n", "\xf4\x90\x80\x80\n", "\x80\n", "\xc2\n", "\xf5\x80\x80\x80\n", "{\"v\":5}"};
    for (size_t i = 0; i < sizeof(invalid) / sizeof(invalid[0]); i++) check_bytes(invalid[i], strlen(invalid[i]), REQUEST_INVALID);
    check_bytes("{\"v\":5}\0ignored\n", sizeof("{\"v\":5}\0ignored\n") - 1, REQUEST_INVALID);
    check_bytes("", 0, REQUEST_EOF);
    char *large = malloc(REQUEST_BODY_BYTES + 2); assert(large);
    memset(large, 'x', REQUEST_BODY_BYTES); large[REQUEST_BODY_BYTES] = '\n';
    check_bytes(large, REQUEST_BODY_BYTES + 1, REQUEST_BODY_BYTES);
    large[REQUEST_BODY_BYTES] = 'x'; large[REQUEST_BODY_BYTES + 1] = '\n';
    check_bytes(large, REQUEST_BODY_BYTES + 2, REQUEST_INVALID);
    free(large);
    timed_peer(0); timed_peer(1); timed_peer(2);

    int pair[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    const char *two = "first\nsecond\n";
    assert(send(pair[1], two, strlen(two), MSG_NOSIGNAL) == (ssize_t)strlen(two));
    struct request_reader reader = {0};
    struct request_deadline budget;
    char out[REQUEST_BODY_BYTES + 1];
    assert(request_deadline_start(&budget, 150) == 0);
    assert(request_frame_read(pair[0], &reader, &budget, out) == 5 && !strcmp(out, "first"));
    assert(request_frame_read(pair[0], &reader, &budget, out) == 6 && !strcmp(out, "second"));
    close(pair[0]); close(pair[1]); cases++;

    /* UTF-8 may be split at every byte, including before a peer half-close. */
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    pid_t child = fork(); assert(child >= 0);
    if (!child) {
        close(pair[0]);
        const char *body = valid[2];
        for (size_t i = 0; i < strlen(body); i++) {
            assert(send(pair[1], body + i, 1, MSG_NOSIGNAL) == 1);
            usleep(1000);
        }
        close(pair[1]); _exit(0);
    }
    close(pair[1]); reader = (struct request_reader){0};
    assert(request_deadline_start(&budget, 150) == 0);
    assert(request_frame_read(pair[0], &reader, &budget, out) == (int)strlen(valid[2]) - 1);
    assert(!memcmp(out, valid[2], strlen(valid[2]) - 1));
    close(pair[0]); join_child(child); cases++;

    /* A new frame cannot renew the shared connection budget, even if queued. */
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    assert(send(pair[1], two, strlen(two), MSG_NOSIGNAL) == (ssize_t)strlen(two));
    reader = (struct request_reader){0};
    assert(request_deadline_start(&budget, 20) == 0);
    assert(request_frame_read(pair[0], &reader, &budget, out) == 5);
    usleep(40000);
    assert(request_frame_read(pair[0], &reader, &budget, out) == REQUEST_TIMEOUT);
    close(pair[0]); close(pair[1]); cases++;
    printf("request framing: %d real socket cases PASS\n", cases);
    return 0;
}
