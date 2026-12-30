#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdint.h>
#include <string.h>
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

static _Alignas(16) unsigned char alternate[65536], backing[65536];
static volatile sig_atomic_t on_alternate;

static void stack_handler(int sig) {
    unsigned char local;
    on_alternate = sig == SIGSYS && (uintptr_t)&local - (uintptr_t)alternate < sizeof alternate;
}

struct kernel_action {
    uintptr_t handler, flags, restorer, mask;
};

static int action_buffers(void) {
    _Alignas(8) unsigned char storage[sizeof(struct kernel_action) + 2];
    const int signals[] = {SIGUSR1, SIGSYS};
    for (int i = 0; i < 2; ++i) {
        struct kernel_action saved, readback;
        struct kernel_action next = {
            (uintptr_t)stack_handler, SA_ONSTACK, 0,
            (1UL << (SIGSYS - 1)) | (1UL << (SIGUSR1 - 1))
        };
        memset(storage, 0xa5, sizeof storage);
        memcpy(storage + 1, &next, sizeof next);
        if (syscall(SYS_rt_sigaction, signals[i], storage + 1, storage + 1, 8)) return 16;
        memcpy(&saved, storage + 1, sizeof saved);
        if (syscall(SYS_rt_sigaction, signals[i], &saved, storage + 1, 8)) return 17;
        memcpy(&readback, storage + 1, sizeof readback);
        if (memcmp(&readback, &next, sizeof next) || storage[0] != 0xa5 ||
            storage[sizeof storage - 1] != 0xa5) return 18;
    }
    return 0;
}

static void once(int sig, siginfo_t *info, void *context) {
    struct sigaction current, next = { .sa_handler = stack_handler };
    unsigned char local;
    if (sig != SIGSYS || !context || !info || info->si_signo != sig ||
        (uintptr_t)&local - (uintptr_t)alternate >= sizeof alternate ||
        sigaction(SIGSYS, NULL, &current) || current.sa_handler != SIG_DFL ||
        sigaction(SIGSYS, &next, NULL)) _exit(19);
    on_alternate = 1;
}

static int small_stack(size_t bytes) {
    stack_t stack = { .ss_sp = alternate, .ss_size = bytes };
    struct sigaction action = { .sa_handler = stack_handler, .sa_flags = SA_ONSTACK };
    if (sigaltstack(&stack, NULL) || sigaction(SIGSYS, &action, NULL)) return 8;

    // A real trapped syscall on a 2 KiB stack, with writable canaries below
    // it so a misplaced signal frame is observable instead of corrupting libc.
    memset(backing, 0x55, sizeof backing);
    register long number asm("x8") = SYS_getuid;
    register long uid asm("x0");
    asm volatile("mov x9, sp; mov sp, %2; svc #0; mov sp, x9"
                 : "=r"(uid) : "r"(number), "r"(backing + sizeof backing) : "x9", "memory", "cc");
    if (uid != getuid()) return 9;
    for (size_t i = 0; i < sizeof backing - 2048; ++i)
        if (backing[i] != 0x55) return 10;
    // Exercise path translation on a Chromium-sized alternate stack.
    int fd = open("/fixture/file", O_RDONLY);
    if (fd < 0 || close(fd)) return 13;
    stack_t current;
    if (sigaltstack(NULL, &current) || current.ss_sp != alternate ||
        current.ss_size != bytes || current.ss_flags != 0) return 14;
    if (raise(SIGSYS) || !on_alternate) return 11;
    action.sa_flags = 0;
    if (sigaction(SIGSYS, &action, NULL) || raise(SIGSYS) || on_alternate) return 12;
    action.sa_sigaction = once;
    action.sa_flags = SA_ONSTACK | SA_SIGINFO | SA_RESETHAND;
    if (sigaction(SIGSYS, &action, NULL) || raise(SIGSYS) || !on_alternate ||
        raise(SIGSYS) || on_alternate) return 20;
    return 0;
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

static int host_policy(void) {
    // ARM64: the extension verifier queries NUMA, Wine probes futex_waitv
    // and one of its builds uses unassigned syscall 374. On this host each
    // probe must report absence with the original session policy.
    const long calls[] = {SYS_get_mempolicy, SYS_futex_waitv, 374};
    for (size_t i = 0; i < sizeof calls / sizeof *calls; ++i) {
        if (syscall(calls[i], 0, 0, 0, 0, 0, 0) != -1 || errno != ENOSYS) {
            fprintf(stderr, "policy call=%ld errno=%d\n", calls[i], errno);
            return 15;
        }
    }
    return 0;
}

int main(void) {
    if (host_policy()) return 15;
    int failed = 0;
    const char *labels[] = { "handler-ok", "return-ok", "small-stack-ok" };
    for (int which = 1; which <= 3; ++which) {
        pid_t child = fork();
        if (child == 0) {
            if (which != 3) _exit(exercise(which));
            int buffers = action_buffers();
            if (buffers) _exit(buffers);
            int rc = small_stack(sizeof alternate);
            _exit(rc ? rc : small_stack(16 * 1024));
        }
        int status;
        if (child < 0 || waitpid(child, &status, 0) != child) return 7;
        if (status) {
            fprintf(stderr, "signal-case=%d status=%d\n", which, status);
            failed = 1;
        } else puts(labels[which - 1]);
    }
    return failed;
}
