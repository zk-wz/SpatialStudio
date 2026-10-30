/* A tracer must preserve real netlink descriptors and host-policy failures. */
#define _GNU_SOURCE
#include <errno.h>
#include <linux/filter.h>
#include <linux/netlink.h>
#include <linux/rtnetlink.h>
#include <linux/seccomp.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <unistd.h>

static int checks, failed;
static void check(int ok, const char *name) {
    ++checks;
    failed += !ok;
    printf("NETLINK %s %s\n", name, ok ? "PASS" : "FAIL");
}

static void install_denial(int deny_socket) {
    struct sock_filter filter[] = {
        BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, nr)),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K,
                 deny_socket ? SYS_socket : SYS_sendto, 0, 3),
        BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, args[0])),
        /* Only AF_NETLINK socket creation; send denial covers this fixture's
         * single read-only request, never a network configuration operation. */
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, AF_NETLINK,
                 0, deny_socket ? 1 : 0),
        BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ERRNO | EACCES),
        BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),
    };
    struct sock_fprog program = {sizeof(filter) / sizeof(filter[0]), filter};
    if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) ||
        prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &program)) {
        perror("install fixture policy");
        exit(2);
    }
}

int main(int argc, char **argv) {
    if (argc >= 4 && !strcmp(argv[1], "--install")) {
        install_denial(!strcmp(argv[2], "socket"));
        execvp(argv[3], argv + 3);
        perror("exec fixture command");
        return 2;
    }
    if (argc != 2) return 2;
    int deny_socket = !strcmp(argv[1], "socket");
    int fd = socket(AF_NETLINK, SOCK_RAW | SOCK_CLOEXEC | SOCK_NONBLOCK, NETLINK_ROUTE);
    if (deny_socket) {
        check(fd == -1 && errno == EACCES, "socket retains EACCES");
        if (fd >= 0) close(fd);
    } else {
        check(fd >= 0, "read-only route socket created");
        if (fd >= 0) {
            int domain = -1;
            socklen_t size = sizeof(domain);
            check(!getsockopt(fd, SOL_SOCKET, SO_DOMAIN, &domain, &size) &&
                      domain == AF_NETLINK, "descriptor remains AF_NETLINK");
            struct sockaddr_nl address = {.nl_family = AF_NETLINK};
            struct {
                struct nlmsghdr header;
                struct ifaddrmsg message;
            } request = {.header = {.nlmsg_len = NLMSG_LENGTH(sizeof(struct ifaddrmsg)),
                                     .nlmsg_type = RTM_GETADDR,
                                     .nlmsg_flags = NLM_F_ROOT | NLM_F_REQUEST}};
            ssize_t n = sendto(fd, &request, request.header.nlmsg_len, 0,
                               (struct sockaddr *)&address, sizeof(address));
            check(n == -1 && errno == EACCES, "send retains EACCES");
            char buffer[256];
            n = recv(fd, buffer, sizeof(buffer), MSG_DONTWAIT);
            check(n == -1 && (errno == EAGAIN || errno == EWOULDBLOCK),
                  "no synthesized success reply");
            close(fd);
        }
    }
    fd = socket(AF_UNIX, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    check(fd >= 0, "unrelated Unix sockets preserved");
    if (fd >= 0) close(fd);
    printf("PROOT_NETLINK_RESULTS_COMPLETE checks=%d failed=%d\n", checks, failed);
    return failed ? 1 : 0;
}
