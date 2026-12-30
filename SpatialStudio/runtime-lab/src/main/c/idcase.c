#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <grp.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/auxv.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <linux/netlink.h>
#include <sys/wait.h>
#include <unistd.h>

#define CHECK(x) do { if (!(x)) { fprintf(stderr, "identity line %d errno %d\n", __LINE__, errno); return 1; } } while (0)

static int audit_status(void) {
    int fd = socket(AF_NETLINK, SOCK_RAW | SOCK_CLOEXEC, NETLINK_AUDIT);
    if (fd < 0) return errno;
    close(fd);
    return 0;
}

int main(int argc, char **argv) {
    const char owned[] = "/fixture/id-owner";
    printf("audit uid=%u errno=%d\n", geteuid(), audit_status());
    fflush(stdout);
    CHECK(syscall(SYS_keyctl, -1, 0, 0, 0, 0) == -1 && errno == ENOSYS);
    gid_t groups[] = {44, 1000};
    if (argc > 1) {
        uid_t r, e, s;
        CHECK(!getresuid(&r, &e, &s) && r == 1000 && e == r && s == r);
        CHECK(getgid() == 1000 && getegid() == 1000);
        CHECK(getauxval(AT_UID) == r && getauxval(AT_EGID) == 1000);
        CHECK(prctl(PR_GET_KEEPCAPS) == 0);
        {
            gid_t actual[2];
            CHECK(getgroups(0, NULL) == 2 && getgroups(2, actual) == 2);
            CHECK(actual[0] == groups[0] && actual[1] == groups[1]);
        }
        int fd = open(owned, O_RDONLY);
        struct stat st;
        struct statx sx;
        CHECK(fd >= 0 && !fstat(fd, &st) && st.st_uid == r && st.st_gid == 1000);
        CHECK(!stat(owned, &st) && st.st_uid == r && st.st_gid == 1000);
        CHECK(!statx(fd, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &sx) && sx.stx_uid == r && sx.stx_gid == 1000);
        close(fd);
        // Without a stored owner this system file stays root-owned across exec.
        CHECK(!stat("/fixture/file", &st) && st.st_uid == 0 && st.st_gid == 0);
        CHECK(!stat("/run/sudo/ts", &st) && st.st_uid == 0 && st.st_gid == 0);
        CHECK(!stat("/run/user/1000", &st) && st.st_uid == 1000 && st.st_gid == 1000);
        CHECK(!stat("/run/user/10001", &st) && st.st_uid == 0 && st.st_gid == 0);
        CHECK(open("/fixture/file", O_WRONLY) == -1 && errno == EACCES);
        CHECK(chmod("/fixture/file", 0600) == -1 && errno == EPERM);
        CHECK(!setgroups(0, NULL) && !setresgid(0, 0, 0) && !setresuid(0, 0, 0));
        CHECK(geteuid() == 0 && getgid() == 0);
        return 0;
    }
    CHECK(getuid() == 0 && geteuid() == 0 && getgid() == 0);
    int fd = open(owned, O_CREAT | O_TRUNC | O_WRONLY, 0600);
    CHECK(fd >= 0 && !fchown(fd, 1000, 1000));
    close(fd);
    pid_t child = fork();
    CHECK(child >= 0);
    if (!child) {
        CHECK(!prctl(PR_SET_KEEPCAPS, 1L, 0L, 0L, 0L));
        CHECK(!setgroups(2, groups));
        CHECK(!setresgid(1000, 1000, 1000) && !setresuid(1000, 1000, 1000));
        CHECK(getuid() == 1000 && getgid() == 1000);
        execl(argv[0], argv[0], "child", NULL);
        return 2;
    }
    int status;
    CHECK(waitpid(child, &status, 0) == child && status == 0);
    struct stat st;
    CHECK(!stat(owned, &st) && st.st_uid == 1000 && st.st_gid == 1000);
    CHECK(!unlink(owned));
    CHECK(getuid() == 0 && getgid() == 0);
    puts("identity ok");
    return 0;
}
