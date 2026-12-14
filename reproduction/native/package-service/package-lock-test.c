#define _GNU_SOURCE
#include "package-lock.h"
#include <assert.h>
#include <sys/wait.h>
#include <sys/socket.h>
#include <sys/eventfd.h>

static int repair(const char *path) {
    const char *detail;
    int code = package_release_unused_lock(path, getuid(), &detail);
    if (code == 7002) assert(!strcmp(detail, "lock_in_use"));
    return code;
}

int main(int argc, char **argv) {
    assert(argc == 2);
    const char *path = argv[1];
    int lock = open(path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0000);
    assert(lock >= 0);
    assert(repair(path) == 7002);
    assert(access(path, F_OK) == 0);
    int release[2];
    assert(pipe(release) == 0);
    pid_t child = fork();
    assert(child >= 0);
    if (!child) {
        close(release[1]);
        char ready;
        assert(read(release[0], &ready, 1) == 1);
        close(lock);
        _exit(0);
    }
    close(release[0]);
    close(lock);
    assert(repair(path) == 7002);
    assert(access(path, F_OK) == 0);
    assert(write(release[1], "x", 1) == 1);
    close(release[1]);
    int status;
    assert(waitpid(child, &status, 0) == child && WIFEXITED(status) && WEXITSTATUS(status) == 0);
    int sockets[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, sockets) == 0);
    int anonymous = eventfd(0, EFD_CLOEXEC);
    assert(anonymous >= 0);
    int device = open("/dev/null", O_RDONLY | O_CLOEXEC);
    assert(device >= 0);
    assert(repair(path) == 0);
    close(device); close(anonymous); close(sockets[0]); close(sockets[1]);
    assert(access(path, F_OK) != 0 && errno == ENOENT);
    assert(repair(path) == 0);
    puts("package lock: own/child owner preserved, unused lock released, missing lock idempotent");
    return 0;
}
