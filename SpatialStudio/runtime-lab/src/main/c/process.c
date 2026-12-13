#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <signal.h>
#include <spawn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <sys/stat.h>
#include <unistd.h>

static void *thread_main(void *arg) {
    sigset_t set, old, current;
    sigemptyset(&set);
    sigaddset(&set, SIGUSR1);
    if (pthread_sigmask(SIG_BLOCK, &set, &old)) return NULL;
    if (pthread_sigmask(SIG_SETMASK, NULL, &current) || !sigismember(&current, SIGUSR1)) return NULL;
    if (pthread_sigmask(SIG_SETMASK, &old, NULL)) return NULL;
    int fd = open("/fixture/file", O_RDONLY);
    if (fd < 0 || close(fd)) return NULL;
    return arg;
}

static int launch(char *program, int spawn, char marker) {
    char *args[] = {program, "child", NULL};
    char variable[] = "LAB_CHILD=?";
    variable[sizeof variable - 2] = marker;
    char *env[] = {variable, NULL};
    int fds[2], status;
    if (pipe2(fds, O_CLOEXEC)) return 11;
    pid_t pid;
    if (spawn) {
        posix_spawn_file_actions_t actions;
        posix_spawn_file_actions_init(&actions);
        posix_spawn_file_actions_adddup2(&actions, fds[1], STDOUT_FILENO);
        int rc = posix_spawn(&pid, program, &actions, NULL, args, env);
        posix_spawn_file_actions_destroy(&actions);
        if (rc) { fprintf(stderr, "spawn=%d\n", rc); return 12; }
    } else {
        pid = fork();
        if (pid < 0) return 13;
        if (!pid) {
            if (dup2(fds[1], STDOUT_FILENO) < 0) _exit(14);
            for (int fd = 3; fd < 32; ++fd) close(fd);
            execve(program, args, env);
            _exit(errno);
        }
    }
    close(fds[1]);
    char ch = 0;
    int n = read(fds[0], &ch, 1);
    char extra;
    int end = read(fds[0], &extra, 1);
    close(fds[0]);
    if (waitpid(pid, &status, 0) != pid || status || n != 1 || end != 0 || ch != marker) {
        fprintf(stderr, "child-status=%d bytes=%d\n", status, n);
        return 15 + spawn;
    }
    return 0;
}

enum { WORKERS = 4 };
static pthread_barrier_t start;
struct worker { char *program; char marker; };

static void *parallel_launch(void *arg) {
    struct worker *job = arg;
    pthread_barrier_wait(&start);
    return launch(job->program, 1, job->marker) ? NULL : arg;
}

int main(int argc, char **argv) {
    if (argc == 2) {
        char ch;
        int fd = open("/fixture/file", O_RDONLY);
        if (strcmp(argv[1], "child") || !getenv("LAB_CHILD") || read(fd, &ch, 1) != 1 || ch != 'x') return 20;
        ch = *getenv("LAB_CHILD");
        return write(STDOUT_FILENO, &ch, 1) != 1;
    }
    const char *path = "/fixture/exec-test";
    unlink(path);
    int fd = open(path, O_CREAT | O_WRONLY | O_EXCL, 0600);
    if (fd < 0 || write(fd, "text", 4) != 4 || close(fd)) return 21;
    execl(path, path, NULL);
    if (errno != EACCES || chmod(path, 0700)) return 22;
    execl(path, path, NULL);
    if (errno != ENOEXEC || unlink(path)) return 23;
    pthread_t thread;
    void *result;
    if (pthread_create(&thread, NULL, thread_main, &thread) ||
        pthread_join(thread, &result) || result != &thread) return 10;
    puts("thread-ok");
    fflush(stdout);
    for (int spawn = 0; spawn < 2; ++spawn) {
        int rc = launch(argv[0], spawn, 'x');
        if (rc) return rc;
        puts(spawn ? "spawn-ok" : "fork-ok");
        fflush(stdout);
    }
    pthread_t threads[WORKERS];
    struct worker jobs[WORKERS];
    if (pthread_barrier_init(&start, NULL, WORKERS)) return 24;
    for (int i = 0; i < WORKERS; ++i) {
        jobs[i] = (struct worker){argv[0], 'a' + i};
        if (pthread_create(&threads[i], NULL, parallel_launch, jobs + i)) return 25;
    }
    for (int i = 0; i < WORKERS; ++i)
        if (pthread_join(threads[i], &result) || result != jobs + i) return 26;
    pthread_barrier_destroy(&start);
    puts("parallel-ok");
    return 0;
}
