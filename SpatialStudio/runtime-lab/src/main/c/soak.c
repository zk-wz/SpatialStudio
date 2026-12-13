#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <spawn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/shm.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

enum { BATCH = 500, ROUNDS = 5000 };
#define CHECK(x) do { if (!(x)) { fprintf(stderr, "line=%d errno=%d\n", __LINE__, errno); return 1; } } while (0)
static long now(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000000000L + t.tv_nsec;
}
static int compare(const void *a, const void *b) {
    long x = *(const long *)a, y = *(const long *)b;
    return (x > y) - (x < y);
}

static int sample(int round, long *ns, long start) {
    DIR *dir = opendir("/proc/self/fd");
    CHECK(dir);
    int fds = 0;
    struct dirent *entry;
    while ((entry = readdir(dir)))
        if (entry->d_name[0] != '.' && atoi(entry->d_name) != dirfd(dir)) ++fds;
    closedir(dir);
    FILE *maps = fopen("/proc/self/maps", "r");
    CHECK(maps);
    int count = 0, ch;
    while ((ch = fgetc(maps)) != EOF) count += ch == '\n';
    fclose(maps);
    long pages;
    FILE *statm = fopen("/proc/self/statm", "r");
    CHECK(statm && fscanf(statm, "%*s %ld", &pages) == 1);
    fclose(statm);
    qsort(ns, BATCH, sizeof *ns, compare);
    printf("round=%d wall_ms=%ld fd=%d maps=%d rss_kib=%ld p50_us=%ld p95_us=%ld\n",
           round, (now() - start)/1000000, fds, count, pages * (sysconf(_SC_PAGESIZE)/1024),
           ns[BATCH/2]/1000, ns[BATCH*95/100 - 1]/1000);
    fflush(stdout);
    return 0;
}

static int cycle(char *program, int round) {
    int id = shmget(IPC_PRIVATE, 4096, 0600);
    CHECK(id >= 0);
    int *p = shmat(id, NULL, 0);
    CHECK(p != (void *)-1 && !*p);
    CHECK(!shmctl(id, IPC_RMID, NULL));
    *p = round;
    int fd = open("/fixture/soak-source", O_CREAT | O_EXCL | O_RDWR, 0600);
    CHECK(fd >= 0 && write(fd, p, sizeof *p) == sizeof *p);
    CHECK(!link("/fixture/soak-source", "/fixture/soak-copy"));
    CHECK(!unlink("/fixture/soak-source"));
    if (round % 5 == 0) {
        pid_t pid;
        char *args[] = {program, "read", NULL};
        char *env[] = {NULL};
        int status;
        CHECK(!posix_spawn(&pid, program, NULL, NULL, args, env));
        CHECK(waitpid(pid, &status, 0) == pid && !status);
    }
    CHECK(!unlink("/fixture/soak-copy"));
    int value;
    CHECK(pread(fd, &value, sizeof value, 0) == sizeof value && value == round);
    CHECK(!close(fd) && !shmdt(p));
    struct shmid_ds ds;
    CHECK(shmctl(id, IPC_STAT, &ds) == -1 && errno == EINVAL);
    return 0;
}

int main(int argc, char **argv) {
    if (argc == 2 && !strcmp(argv[1], "read")) {
        int fd = open("/fixture/soak-copy", O_RDONLY | O_NOFOLLOW);
        struct stat st;
        int value;
        CHECK(fd >= 0 && !fstat(fd, &st) && st.st_nlink == 1);
        CHECK(read(fd, &value, sizeof value) == sizeof value && value > 0 && value % 5 == 0);
        return close(fd) != 0;
    }
    alarm(420);
    long ns[BATCH], start = now();
    for (int i = 1; i <= ROUNDS; ++i) {
        long before = now();
        if (cycle(argv[0], i)) { fprintf(stderr, "failed round=%d\n", i); return 1; }
        ns[(i-1)%BATCH] = now() - before;
        long deadline = start + i * 60000000L;
        struct timespec ts = {deadline/1000000000L, deadline%1000000000L};
        while (clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, NULL) == EINTR) {}
        if (i % BATCH == 0 && sample(i, ns, start)) return 1;
    }
    int status;
    CHECK(waitpid(-1, &status, WNOHANG) == -1 && errno == ECHILD);
    return 0;
}
