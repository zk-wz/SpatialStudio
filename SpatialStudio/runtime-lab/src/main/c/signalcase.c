#define _GNU_SOURCE
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <sys/wait.h>
#include <sys/syscall.h>
#include <ucontext.h>
#include <unistd.h>

static volatile sig_atomic_t mode;

static void handler(int sig, siginfo_t *info, void *frame) {
    (void)sig;
    (void)info;
    if (mode == 1) {
        int fd = open("/fixture/file", O_RDONLY);
        if (fd < 0 || close(fd)) _exit(5);
    } else {
        ucontext_t *context = frame;
        sigaddset(&context->uc_sigmask, SIGSYS);
        sigaddset(&context->uc_sigmask, SIGUSR2);
    }
}

static int exercise(int which) {
    mode = which;
    sigset_t empty;
    sigemptyset(&empty);
    if (sigprocmask(SIG_SETMASK, &empty, NULL)) return 6;
    struct sigaction action = { .sa_sigaction = handler, .sa_flags = SA_SIGINFO };
    sigfillset(&action.sa_mask);
    if (sigaction(SIGUSR1, &action, NULL)) return 1;
    if (syscall(SYS_tgkill, getpid(), gettid(), SIGUSR1)) return 2;
    int fd = open("/fixture/file", O_RDONLY);
    if (fd < 0 || close(fd)) return 3;
    sigset_t mask;
    if (sigprocmask(0, NULL, &mask) || sigismember(&mask, SIGUSR2) != (which == 2)) return 4;
    return 0;
}

int main(void) {
    int failed = 0;
    for (int which = 1; which <= 2; ++which) {
        pid_t child = fork();
        if (child == 0) _exit(exercise(which));
        int status;
        if (child < 0 || waitpid(child, &status, 0) != child) return 7;
        if (status) {
            fprintf(stderr, "signal-case=%d status=%d\n", which, status);
            failed = 1;
        } else puts(which == 1 ? "handler-ok" : "return-ok");
    }
    return failed;
}
