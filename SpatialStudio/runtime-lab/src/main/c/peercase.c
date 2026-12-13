#define _GNU_SOURCE
#include <sys/prctl.h>
#include <stdio.h>
#include <unistd.h>
#include <fcntl.h>
#include <errno.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/wait.h>

#define CHECK(x) do { if (!(x)) { fprintf(stderr, "peer line %d errno %d\n", __LINE__, errno); return 1; } } while (0)
static int closed_streams(void) {
    for (int fd = 0; fd <= 2; ++fd)
        if (fcntl(fd, F_GETFD) != -1 || errno != EBADF) return fd + 1;
    return 0;
}

static int check_streams(char *program) {
    pid_t child = fork();
    CHECK(child >= 0);
    if (!child) {
        for (int fd = 0; fd <= 2; ++fd) close(fd);
        execl(program, program, "streams", NULL);
        _exit(20);
    }
    int status;
    CHECK(waitpid(child, &status, 0) == child);
    if (status) fprintf(stderr, "standard streams status %d\n", status);
    CHECK(!status);
    return 0;
}

int main(int argc, char **argv) {
    if (argc > 1 && argv[1][0] == 's') {
        int rc = closed_streams();
        if (rc) return rc;
        for (int fd = 3; fd < 32; ++fd) close(fd);
        if (setresgid(1010, 1010, 1010)) return 21;
        rc = closed_streams();
        if (rc) return 10 + rc;
        int fd = open("/dev/null", O_RDONLY);
        return fd == 0 ? 0 : 22;
    }
    if (argc == 1) CHECK(!check_streams(argv[0]));
    struct sockaddr_un addr = { .sun_family = AF_UNIX, .sun_path = "/fixture/peer.sock" };
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    CHECK(fd >= 0);
    if (argc > 1) {
        CHECK(getuid() == 1000 && getgid() == 1010);
        CHECK(!prctl(PR_SET_DUMPABLE, 0, 0, 0, 0));
        CHECK(!connect(fd, (void *)&addr, sizeof addr));
        struct ucred server;
        socklen_t len = sizeof server;
        CHECK(!getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &server, &len));
        CHECK(server.uid == 0 && server.gid == 0 && server.pid == getppid());
        CHECK(write(fd, "x", 1) == 1);
        char ack;
        CHECK(read(fd, &ack, 1) == 1);
        return 0;
    }
    unlink(addr.sun_path);
    CHECK(!bind(fd, (void *)&addr, sizeof addr) && !listen(fd, 1));
    int limit = 3000;
    struct timeval tv = {.tv_sec = limit / 1000};
    CHECK(!setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof tv));
    pid_t pid = fork();
    CHECK(pid >= 0);
    if (!pid) {
        CHECK(!setresgid(1010,1010,1010) && !setresuid(1000,1000,1000));
        execl(argv[0], argv[0], "client", NULL);
        _exit(2);
    }
    int client = accept(fd, NULL, NULL);
    CHECK(client >= 0);
    struct ucred peer;
    socklen_t len = sizeof peer;
    CHECK(!getsockopt(client, SOL_SOCKET, SO_PEERCRED, &peer, &len));
    char c;
    int status;
    int bytes = read(client, &c, 1);
    if (bytes == 1) CHECK(write(client, "y", 1) == 1);
    CHECK(waitpid(pid, &status, 0) == pid);
    unlink(addr.sun_path);
    CHECK(peer.uid == 1000 && peer.gid == 1010 && peer.pid == pid);
    CHECK(!status && bytes == 1 && c == 'x');
    puts("peers ok");
    return 0;
}
