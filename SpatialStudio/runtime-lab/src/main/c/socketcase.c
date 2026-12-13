#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <stddef.h>
#include <stdio.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <unistd.h>

static int connection(const char *path) {
    struct sockaddr_un addr = { .sun_family = AF_UNIX };
    strcpy(addr.sun_path, path);
    socklen_t len = offsetof(struct sockaddr_un, sun_path) + strlen(path) + 1;
    int server = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    int client = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    unlink(path);
    if (bind(server, (void *)&addr, len) || listen(server, 1)) return 1;
    if (!bind(client, (void *)&addr, len) || errno != EADDRINUSE) return 2;
    pid_t pid = fork();
    if (pid < 0) return 3;
    if (pid == 0) {
        close(server);
        if (connect(client, (void *)&addr, len)) _exit(4);
        _exit(write(client, "x", 1) == 1 ? 0 : 5);
    }
    int status;
    if (waitpid(pid, &status, 0) != pid || status) return 6;
    int accepted = accept(server, NULL, NULL);
    char byte;
    if (accepted < 0 || fcntl(accepted, F_GETFD) != 0 || read(accepted, &byte, 1) != 1 || byte != 'x') return 7;
    close(accepted);
    close(server);
    if (unlink(path) || !connect(client, (void *)&addr, len) || errno != ENOENT) return 8;
    close(client);
    return 0;
}

int main(void) {
    int rc = connection("/fixture/a.sock");
    if (!rc) rc = connection("/fixture/abcdefghijklmnopqrstuvwxyz-abcdefghijklmnopqrstuvwxyz-0123456789.sock");
    if (rc) fprintf(stderr, "stage=%d errno=%d\n", rc, errno);
    else puts("local-ipc-ok");
    return rc;
}
