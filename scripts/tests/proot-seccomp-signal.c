/* Kernel/PRoot regression: all guest seccomp traps belong to the tracee's
 * SIGSYS dispatcher. No GUI, package transaction or user file access. */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <pthread.h>
#include <signal.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <ucontext.h>
#include <unistd.h>

static volatile sig_atomic_t hits, valid;
static unsigned expected_cookie = 77;
static const char guest_path[] = "/tmp/proot-seccomp-trap-must-not-create";

static void handler(int number, siginfo_t *info, void *context)
{
    ucontext_t *u = context;
#if defined(__aarch64__)
    long dirfd = u->uc_mcontext.regs[0];
    const char *path = (const char *)u->uc_mcontext.regs[1];
    long flags = u->uc_mcontext.regs[2];
#elif defined(__x86_64__)
    long dirfd = u->uc_mcontext.gregs[REG_RDI];
    const char *path = (const char *)u->uc_mcontext.gregs[REG_RSI];
    long flags = u->uc_mcontext.gregs[REG_RDX];
#else
#error This regression covers the ARM64 target and x86_64 host
#endif
    hits++;
    valid = number == SIGSYS && info->si_code == SYS_SECCOMP &&
            info->si_syscall == SYS_openat && info->si_errno == (int)expected_cookie &&
            (int)dirfd == AT_FDCWD && path == guest_path;
    long result = (flags & O_CREAT) ? -EACCES :
                  (flags & O_DIRECTORY) ? -ENOENT : 123;
#if defined(__aarch64__)
    u->uc_mcontext.regs[0] = result;
#else
    u->uc_mcontext.gregs[REG_RAX] = result;
#endif
}

static int install_for(unsigned cookie, unsigned syscall_number)
{
    expected_cookie = cookie;
    struct sigaction action = {0};
    action.sa_sigaction = handler;
    action.sa_flags = SA_SIGINFO;
    sigemptyset(&action.sa_mask);
    if (sigaction(SIGSYS, &action, NULL)) return 10;
    struct sock_filter instructions[] = {
        BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, nr)),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, syscall_number, 0, 1),
        BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRAP | cookie),
        BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),
    };
    struct sock_fprog program = {sizeof(instructions) / sizeof(instructions[0]), instructions};
    return prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) ||
           prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &program) ? 11 : 0;
}

static int install(unsigned cookie)
{
    return install_for(cookie, SYS_openat);
}

static int requests(void)
{
    for (int i = 0; i < 3; i++) {
        int before = hits;
        if (syscall(SYS_openat, AT_FDCWD, guest_path, O_RDONLY, 0) != 123 ||
            hits != before + 1 || !valid) return 20;
        errno = 0;
        if (syscall(SYS_openat, AT_FDCWD, guest_path, O_CREAT | O_WRONLY, 0600) != -1 ||
            errno != EACCES || hits != before + 2 || !valid) return 21;
        errno = 0;
        if (syscall(SYS_openat, AT_FDCWD, guest_path, O_DIRECTORY, 0) != -1 ||
            errno != ENOENT || hits != before + 3 || !valid) return 22;
        if (syscall(SYS_getpid) != getpid()) return 23;
    }
    return 0;
}

static void *thread_requests(void *ignored)
{
    (void)ignored;
    return (void *)(long)requests();
}

static int tagged(void)
{
    int result = install(77);
    if (result) return result;
    if ((result = requests())) return result;
    pid_t child = fork();
    if (child < 0) return 24;
    if (child == 0) _exit(requests());
    int status;
    pid_t waited = waitpid(child, &status, 0);
    if (waited != child || !WIFEXITED(status) || WEXITSTATUS(status)) {
        dprintf(STDERR_FILENO, "fork regression: waited=%ld child=%ld status=%d errno=%d\n", (long)waited, (long)child, status, errno);
        return 25;
    }
    pthread_t thread;
    void *value;
    if (pthread_create(&thread, NULL, thread_requests, NULL) ||
        pthread_join(thread, &value)) return 26;
    return (int)(long)value;
}

static int nohandler(void)
{
    int result = install(77);
    if (result) return result;
    struct sigaction action = {0};
    action.sa_handler = SIG_DFL;
    sigemptyset(&action.sa_mask);
    if (sigaction(SIGSYS, &action, NULL)) return 30;
    syscall(SYS_openat, AT_FDCWD, guest_path, O_RDONLY, 0);
    return 31;
}

static int blocked_tagged(void)
{
    int result = install(77);
    if (result) return result;
    sigset_t mask;
    sigemptyset(&mask); sigaddset(&mask, SIGSYS);
    if (sigprocmask(SIG_BLOCK, &mask, NULL)) return 32;
    syscall(SYS_openat, AT_FDCWD, guest_path, O_RDONLY, 0);
    return 33;
}

static int untagged(void)
{
    int result = install(0);
    if (result) return result;
    return requests();
}

static int blocked_untagged(void)
{
    int result = install(0);
    if (result) return result;
    sigset_t mask;
    sigemptyset(&mask); sigaddset(&mask, SIGSYS);
    if (sigprocmask(SIG_BLOCK, &mask, NULL)) return 41;
    syscall(SYS_openat, AT_FDCWD, guest_path, O_RDONLY, 0);
    return 42;
}

static void ordinary_handler(int number)
{
    hits += number == SIGSYS;
}

static int blocked_host_trap(void)
{
    struct sigaction action = {0};
    action.sa_sigaction = handler;
    action.sa_flags = SA_SIGINFO;
    sigemptyset(&action.sa_mask);
    if (sigaction(SIGSYS, &action, NULL)) return 70;
    sigset_t mask, previous;
    sigemptyset(&mask); sigaddset(&mask, SIGSYS);
    if (sigprocmask(SIG_BLOCK, &mask, &previous)) return 72;
    errno = 0;
    if (syscall(SYS_getppid) != -1 || errno != ENOSYS) return 73;
    struct sigaction saved = {0};
    if (sigaction(SIGSYS, NULL, &saved) || saved.sa_sigaction != handler) return 74;
    if (sigprocmask(SIG_SETMASK, NULL, &mask) || sigismember(&mask, SIGSYS) != 1) return 75;
    if (sigprocmask(SIG_SETMASK, &previous, NULL)) return 76;
    return hits == 0 ? 0 : 77;
}

static int ordinary(void)
{
    struct sigaction action = {0};
    action.sa_handler = ordinary_handler;
    sigemptyset(&action.sa_mask);
    if (sigaction(SIGSYS, &action, NULL) || raise(SIGSYS)) return 50;
    return hits == 1 ? 0 : 51;
}

static int avoider(void)
{
#if defined(__aarch64__)
    unsigned number = (unsigned)-1;
#else
    unsigned number = (unsigned)-2;
#endif
    int result = install_for(77, number);
    if (result) return result;
    /* Only run inside fake-root PRoot. These calls must be emulated;
     * a tagged trap on PRoot's replacement must not reach our handler. */
    if (syscall(SYS_setresuid, 0, 0, 0) || syscall(SYS_setresgid, 0, 0, 0)) return 60;
    return hits == 0 && geteuid() == 0 ? 0 : 61;
}

static int run(const char *name, int (*test)(void), int expected_signal)
{
    pid_t child = fork();
    if (child < 0) return 1;
    if (child == 0) _exit(test());
    int status;
    if (waitpid(child, &status, 0) != child) return 1;
    int passed = expected_signal ? WIFSIGNALED(status) && WTERMSIG(status) == expected_signal :
                                  WIFEXITED(status) && WEXITSTATUS(status) == 0;
    printf("%s: %s (waitStatus=%d)\n", name, passed ? "PASS" : "FAIL", status);
    return !passed;
}

static int filter_refusal(void)
{
    struct sock_filter instruction = BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW);
    struct sock_fprog program = {1, &instruction};
    if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0)) return 80;
    errno = 0;
    if (prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &program) != -1 || errno != EOPNOTSUPP) return 81;
    errno = 0;
    if (syscall(SYS_seccomp, SECCOMP_SET_MODE_FILTER, 0, &program) != -1 || errno != EOPNOTSUPP) return 82;
    return ordinary();
}

int main(int argc, char **argv)
{
    if (argc > 2 && strcmp(argv[1], "--install-host-policy") == 0) {
        /* Installed outside PRoot, then inherited by the tracer and child.
         * This is the host fixture; a guest installation is never labelled host. */
        if (install_for(0, SYS_getppid)) return EXIT_FAILURE;
        execvp(argv[2], argv + 2);
        return EXIT_FAILURE;
    }
    int failed;
    if (argc == 2 && strcmp(argv[1], "--inherited-host-policy") == 0) {
        failed = run("inherited host trap: preserve handler and mask", blocked_host_trap, 0);
    } else if (argc == 2 && strcmp(argv[1], "--expect-filter-refusal") == 0) {
        failed = run("unmediated filters: explicit refusal, ordinary signal intact", filter_refusal, 0);
    } else {
        failed = run("tagged: arguments, results, errno, repeat, fork, thread", tagged, 0);
        failed += run("tagged without handler: kernel SIGSYS termination", nohandler, SIGSYS);
        failed += run("ordinary SIGSYS delivery", ordinary, 0);
        failed += run("masked guest trap: retain kernel SIGSYS termination", blocked_tagged, SIGSYS);
        failed += run("zero-data guest trap: handler and original arguments", untagged, 0);
        failed += run("masked zero-data guest trap: kernel termination", blocked_untagged, SIGSYS);
        for (int i = 1; i < argc; i++) {
            if (strcmp(argv[i], "--root-avoider") == 0)
                failed += run("PRoot avoider: preserve emulated credential result", avoider, 0);
            else return EXIT_FAILURE;
        }
    }
    printf("PROOT_SECCOMP_SIGNAL_COMPLETE failed=%d\n", failed);
    return failed ? EXIT_FAILURE : EXIT_SUCCESS;
}
