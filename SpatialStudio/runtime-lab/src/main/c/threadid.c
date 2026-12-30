#define _GNU_SOURCE
#include <errno.h>
#include <grp.h>
#include <pthread.h>
#include <spawn.h>
#include <stdio.h>
#include <sys/auxv.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <unistd.h>

#define CHECK(x) do { if (!(x)) { fprintf(stderr, "thread identity line %d errno %d\n", __LINE__, errno); return 1; } } while (0)
static pthread_barrier_t sync_point;
static char *program;

static int matches(unsigned uid, unsigned group) {
    uid_t r, e, s;
    gid_t groups[2];
    struct stat st;
    return !getresuid(&r, &e, &s) && r == uid && e == uid && s == uid &&
        getgid() == uid && getegid() == uid &&
        getgroups(2, groups) == 1 && groups[0] == group &&
        // The regular file has a stable owner; the symlink uses the task's saved IDs.
        !stat("/fixture/file", &st) && st.st_uid == 0 && st.st_gid == 0 &&
        !lstat("/fixture/link", &st) && S_ISLNK(st.st_mode) && st.st_uid == uid && st.st_gid == uid;
}
static void *nested(void *arg) {
    return matches(1000, 44) ? arg : NULL;
}
static int local_change(void) {
    gid_t group = 44;
    CHECK(!syscall(SYS_setgroups, 1, &group));
    CHECK(!syscall(SYS_setresgid, 1000, 1000, 1000));
    CHECK(!syscall(SYS_setresuid, 1000, 1000, 1000));
    CHECK(matches(1000, 44));
    pthread_barrier_wait(&sync_point);
    pthread_barrier_wait(&sync_point);
    pthread_t t;
    void *result;
    CHECK(!pthread_create(&t, NULL, nested, &group));
    CHECK(!pthread_join(t, &result) && result == &group);
    pid_t pid = fork();
    CHECK(pid >= 0);
    if (!pid) {
        if (!matches(1000, 44)) _exit(2);
        execl(program, program, "child", NULL);
        _exit(3);
    }
    int status;
    CHECK(waitpid(pid, &status, 0) == pid && !status);
    return 0;
}
static void *worker(void *arg) {
    if (local_change()) _exit(1);
    return arg;
}
static void *synchronized_worker(void *arg) {
    pthread_barrier_wait(&sync_point);
    pthread_barrier_wait(&sync_point);
    return matches(1000, 55) ? arg : NULL;
}
int main(int argc, char **argv) {
    if (argc > 1 && argv[1][0] == 'r') return !matches(0, 7);
    if (argc > 1) return !(matches(1000, 44) && getauxval(AT_EUID) == 1000);
    alarm(8);
    program = argv[0];
    gid_t group = 7;
    CHECK(!setgroups(1, &group));
    pthread_t t;
    void *result;
    CHECK(!pthread_barrier_init(&sync_point, NULL, 2));
    CHECK(!pthread_create(&t, NULL, worker, &group));
    pthread_barrier_wait(&sync_point);
    CHECK(matches(0, 7));
    pthread_barrier_wait(&sync_point);
    CHECK(!pthread_join(t, &result) && result == &group);
    CHECK(matches(0, 7));
    // POSIX_SPAWN_RESETIDS runs before exec, with shared VM on glibc.
    CHECK(!setresgid(0, 1000, 0) && !setresuid(0, 1000, 0));
    posix_spawnattr_t attr;
    CHECK(!posix_spawnattr_init(&attr));
    CHECK(!posix_spawnattr_setflags(&attr, POSIX_SPAWN_RESETIDS));
    char *args[] = {program, "reset", NULL};
    pid_t child;
    CHECK(!posix_spawn(&child, program, NULL, &attr, args, environ));
    posix_spawnattr_destroy(&attr);
    int status;
    CHECK(waitpid(child, &status, 0) == child && !status);
    CHECK(geteuid() == 1000 && getegid() == 1000);
    CHECK(!setresuid(0, 0, 0) && !setresgid(0, 0, 0));
    CHECK(!pthread_create(&t, NULL, synchronized_worker, &group));
    pthread_barrier_wait(&sync_point);
    group = 55;
    CHECK(!setgroups(1, &group) && !setresgid(1000, 1000, 1000) && !setresuid(1000, 1000, 1000));
    pthread_barrier_wait(&sync_point);
    CHECK(!pthread_join(t, &result) && result == &group);
    CHECK(matches(1000, 55));
    puts("thread identity ok");
    return 0;
}
