/* Exercise production input/dispatch using real sockets; no package mutation. */
#define main package_service_entry
#include "package-service.c"
#undef main
#include <assert.h>

static int cases;
static const char *query = "{\"v\":5,\"id\":\"input-test\",\"op\":\"get_tx\"}\n";

static int exchange(const void *bytes, size_t size, int half_close) {
    int pair[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    assert(send(pair[1], bytes, size, MSG_NOSIGNAL) == (ssize_t)size);
    if (half_close) assert(shutdown(pair[1], SHUT_WR) == 0);
    struct timespec started, ended;
    assert(clock_gettime(CLOCK_MONOTONIC, &started) == 0);
    serve_client(pair[0]);
    assert(clock_gettime(CLOCK_MONOTONIC, &ended) == 0);
    if (!half_close) {
        long elapsed = (ended.tv_sec - started.tv_sec) * 1000 + (ended.tv_nsec - started.tv_nsec) / 1000000;
        assert(elapsed >= REQUEST_READ_TIMEOUT_MS - 1 && elapsed < REQUEST_READ_TIMEOUT_MS + 2000);
        printf("idle-after-response elapsedMs=%ld PASS\n", elapsed);
    }
    shutdown(pair[0], SHUT_RDWR); close(pair[0]);
    char out[MAX_LINE];
    size_t used = 0;
    ssize_t n;
    while ((n = read(pair[1], out + used, sizeof(out) - used)) > 0) used += (size_t)n;
    close(pair[1]);
    int lines = 0;
    for (size_t i = 0; i < used; i++) if (out[i] == '\n') lines++;
    cases++;
    return lines;
}

static int connect_control(const char *path) {
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    assert(fd >= 0);
    struct sockaddr_un address = {.sun_family = AF_UNIX};
    assert(strlen(path) < sizeof(address.sun_path));
    strcpy(address.sun_path, path);
    assert(connect(fd, (struct sockaddr *)&address, sizeof(address)) == 0);
    return fd;
}

static void control_reply(int fd) {
    char out[1024];
    ssize_t n = read(fd, out, sizeof(out) - 1);
    assert(n > 0); out[n] = 0;
    assert(strstr(out, "\"tx\":\"control-known-tx\"") && strstr(out, "\"busy\":true"));
    close(fd);
    assert(busy && !cancel_requested && !strcmp(plan_tx, "control-known-tx"));
    cases++;
}

static int schema_cases;
static void reject_without_state_change(const char *request) {
    int pair[2]; assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    phase = PHASE_AWAITING; busy = 0; cancel_requested = 0;
    strcpy(plan_tx, "existing-confirmation-tx"); strcpy(plan_hash, "existing-plan-hash");
    plan_generation = 42; plan_npkgs = 1; strcpy(plan_pkgs[0], "existing-package");
    event_fd = pair[1];
    handle_line(pair[0], request);
    char out[1024]; ssize_t n = recv(pair[1], out, sizeof(out) - 1, MSG_DONTWAIT);
    assert(n > 0); out[n] = 0;
    assert(strstr(out, "\"errorCode\":7001") && !strstr(out, "\"ok\":true"));
    assert(phase == PHASE_AWAITING && !busy && !cancel_requested && event_fd == pair[1]);
    assert(!strcmp(plan_tx, "existing-confirmation-tx") && !strcmp(plan_hash, "existing-plan-hash"));
    assert(plan_generation == 42 && plan_npkgs == 1 && !strcmp(plan_pkgs[0], "existing-package"));
    close(pair[0]); close(pair[1]); event_fd = -1; schema_cases++;
}

static void schema_state_tests(void) {
    const char *bad[] = {
        "{\"v\":5,\"id\":\"nested\",\"meta\":{\"op\":\"cancel\",\"tx\":\"existing-confirmation-tx\"}}",
        "{\"v\":5,\"id\":\"duplicate\",\"op\":\"get_tx\",\"op\":\"cancel\"}",
        "{\"v\":5,\"id\":\"invalid-packages\",\"op\":\"plan_remove\",\"packages\":[\"foot\",17]}",
        "{\"v\":5,\"id\":\"trailing\",\"op\":\"cancel\",\"tx\":\"existing-confirmation-tx\"}{}",
        "{\"v\":5,\"id\":\"nul\\u0000tail\",\"op\":\"get_tx\"}",
        "{\"v\":5,\"id\":\"missing-packages\",\"op\":\"plan_install\"}",
        "{\"v\":5,\"id\":\"extra\",\"op\":\"get_tx\",\"tx\":\"existing-confirmation-tx\"}",
        "{\"v\":5,\"id\":\"control\\nidentity\",\"op\":\"get_tx\"}",
        "{\"v\":5,\"id\":\"non-ascii-package\",\"op\":\"plan_remove\",\"packages\":[\"中\"]}",
        "{\"v\":5,\"id\":\"long-offset\",\"op\":\"list_installed\",\"offset\":100001}",
        "{\"v\":5,\"id\":\"float\",\"op\":\"list_installed\",\"offset\":0.0}",
        "{\"v\":5,\"id\":\"nested-op\",\"op\":{\"op\":\"cancel\"},\"tx\":\"existing-confirmation-tx\"}",
        "{\"v\":5,\"id\":\"\",\"op\":\"get_tx\"}",
        "{\"v\":5,\"op\":\"get_tx\"}"
    };
    for (size_t i = 0; i < sizeof(bad) / sizeof(bad[0]); i++) reject_without_state_change(bad[i]);
    char many[1024] = "{\"v\":5,\"id\":\"too-many\",\"op\":\"plan_remove\",\"packages\":[";
    for (int i = 0; i < 17; i++) strcat(many, i ? ",\"foot\"" : "\"foot\"");
    strcat(many, "]}"); reject_without_state_change(many);
    /* Maximum-length escaped id must be echoed completely, without truncation. */
    char request[512] = "{\"v\":5,\"id\":\"";
    for (int i = 0; i < 79; i++) strcat(request, "\\\"");
    strcat(request, "\",\"op\":\"get_tx\"}");
    int pair[2]; assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    phase = PHASE_IDLE; plan_tx[0] = 0;
    handle_line(pair[0], request);
    char response[1024]; ssize_t n = recv(pair[1], response, sizeof(response) - 1, MSG_DONTWAIT);
    assert(n > 0); response[n] = 0;
    char identity[256] = "\"id\":\"";
    for (int i = 0; i < 79; i++) strcat(identity, "\\\"");
    strcat(identity, "\"");
    assert(strstr(response, identity) && strstr(response, "\"ok\":true"));
    close(pair[0]); close(pair[1]); schema_cases++;
    printf("request schema: %d production state cases PASS\n", schema_cases);
}

static void postprocessing_state_tests(void) {
    strcpy(plan_tx, "installed-tx"); strcpy(post_tx, plan_tx);
    post_npkgs = 1; strcpy(post_pkgs[0], "installed-package");
    phase = PHASE_FAILED;
    const char *requests[] = {
        "{\"v\":5,\"id\":\"post-wrong\",\"op\":\"retry_postprocessing\",\"tx\":\"other-tx\"}",
        "{\"v\":5,\"id\":\"post-busy\",\"op\":\"retry_postprocessing\",\"tx\":\"installed-tx\"}",
        "{\"v\":5,\"id\":\"post-status\",\"op\":\"get_tx\"}",
        "{\"v\":5,\"id\":\"post-repeat\",\"op\":\"retry_postprocessing\",\"tx\":\"installed-tx\"}",
    };
    const char *expected[] = {"\"errorCode\":7003", "\"errorCode\":7002", "PostProcessingFailed", "\"ok\":true"};
    for (int i = 0; i < 4; i++) {
        busy = i == 1;
        if (i == 3) { post_npkgs = 0; phase = PHASE_COMPLETED; }
        int pair[2]; assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        handle_line(pair[0], requests[i]);
        char out[2048]; ssize_t n = recv(pair[1], out, sizeof(out) - 1, MSG_DONTWAIT);
        assert(n > 0); out[n] = 0;
        assert(strstr(out, expected[i]));
        assert(!strcmp(plan_tx, "installed-tx"));
        if (i < 3) assert(post_npkgs == 1 && !strcmp(post_pkgs[0], "installed-package"));
        close(pair[0]); close(pair[1]);
    }
    clear_tx(PHASE_IDLE);
    puts("postprocessing RPC: ownership, busy, retained result and idempotent reply");
}

int main(int argc, char **argv) {
    assert(argc == 2);
    signal(SIGPIPE, SIG_IGN);
    schema_state_tests();
    postprocessing_state_tests();
    assert(exchange(query, strlen(query), 1) == 1);
    assert(exchange(query, strlen(query), 0) == 1);
    /* Idle peer expiry must leave later connections available. */
    assert(exchange(query, strlen(query), 1) == 1);
    char pipeline[8192] = {0};
    for (int i = 0; i < MAX_CONNECTION_REQUESTS + 3; i++) strcat(pipeline, query);
    assert(exchange(pipeline, strlen(pipeline), 1) == MAX_CONNECTION_REQUESTS);
    assert(exchange("{\"v\":5}", strlen("{\"v\":5}"), 1) == 0);
    const char nul[] = "{\"v\":5,\"op\":\"get_tx\"}\0junk\n";
    assert(exchange(nul, sizeof(nul) - 1, 1) == 0);
    assert(exchange("\xc0\xaf\n", 3, 1) == 0);
    char *overlong = malloc(MAX_LINE + strlen(query) + 1); assert(overlong);
    memset(overlong, 'x', MAX_LINE); overlong[MAX_LINE] = '\n';
    memcpy(overlong + MAX_LINE + 1, query, strlen(query));
    assert(exchange(overlong, MAX_LINE + 1 + strlen(query), 1) == 0);
    free(overlong);

    /* Production pump gets one shared budget, rather than 200ms per refill/peer. */
    unlink(argv[1]);
    listen_fd = socket(AF_UNIX, SOCK_STREAM | SOCK_NONBLOCK, 0);
    assert(listen_fd >= 0);
    struct sockaddr_un address = {.sun_family = AF_UNIX};
    assert(strlen(argv[1]) < sizeof(address.sun_path)); strcpy(address.sun_path, argv[1]);
    assert(bind(listen_fd, (struct sockaddr *)&address, sizeof(address)) == 0 && listen(listen_fd, 8) == 0);
    busy = 1; phase = PHASE_DOWNLOADING;
    strcpy(plan_tx, "control-known-tx");
    int event_pair[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, event_pair) == 0);
    event_fd = event_pair[0];
    int slow = connect_control(argv[1]), good = connect_control(argv[1]);
    assert(peer_ok(slow) && peer_ok(good)); /* production main warms this before callbacks */
    assert(send(good, query, strlen(query), MSG_NOSIGNAL) == (ssize_t)strlen(query));
    pid_t child = fork(); assert(child >= 0);
    if (!child) {
        close(listen_fd); close(good); close(event_pair[0]); close(event_pair[1]);
        for (int i = 0; i < 20; i++) {
            usleep(30000);
            if (send(slow, "x", 1, MSG_NOSIGNAL) != 1) break;
        }
        close(slow); _exit(0);
    }
    close(slow);
    struct timespec started, ended;
    assert(clock_gettime(CLOCK_MONOTONIC, &started) == 0);
    pump_control();
    assert(clock_gettime(CLOCK_MONOTONIC, &ended) == 0);
    long elapsed = (ended.tv_sec - started.tv_sec) * 1000 + (ended.tv_nsec - started.tv_nsec) / 1000000;
    fprintf(stderr, "control pump elapsedMs=%ld\n", elapsed);
    assert(elapsed >= CONTROL_READ_BUDGET_MS - 1 && elapsed < CONTROL_READ_BUDGET_MS + 500);
    assert(event_fd == event_pair[0] && busy && !cancel_requested);
    printf("control drip elapsedMs=%ld PASS\n", elapsed);
    pump_control(); control_reply(good);
    int status;
    assert(waitpid(child, &status, 0) == child && WIFEXITED(status) && WEXITSTATUS(status) == 0);

    int partial = connect_control(argv[1]);
    assert(send(partial, "{\"v\":5}", 7, MSG_NOSIGNAL) == 7 && shutdown(partial, SHUT_WR) == 0);
    good = connect_control(argv[1]);
    assert(send(good, query, strlen(query), MSG_NOSIGNAL) == (ssize_t)strlen(query));
    pump_control(); control_reply(good); close(partial);
    close(event_pair[0]); close(event_pair[1]); event_fd = -1;
    close(listen_fd); listen_fd = -1; unlink(argv[1]);
    printf("request service: %d production socket cases PASS\n", cases);
    return 0;
}
