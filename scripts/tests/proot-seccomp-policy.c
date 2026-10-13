/* Real-kernel policy gate: denied emulation must have no SysV side effects. */
#define _GNU_SOURCE
#include <errno.h>
#include <linux/audit.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <pthread.h>
#include <signal.h>
#include <stddef.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/shm.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <ucontext.h>
#include <unistd.h>
#if defined(__aarch64__)
#define TEST_ARCH AUDIT_ARCH_AARCH64
#elif defined(__x86_64__)
#define TEST_ARCH AUDIT_ARCH_X86_64
#else
#error ARM64 and x86_64 only
#endif
static volatile sig_atomic_t hits, valid;
static key_t owned_key;
static unsigned expected_tag;
static volatile sig_atomic_t observed_tag, observed_nr;
static const char *self;
static int expect_outer_trap;
static int install(uint32_t action, int api, unsigned flags, int args_only)
{
    struct sock_filter code[] = {
        BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, arch)),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, TEST_ARCH, 1, 0),
        BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_KILL_PROCESS),
        BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, nr)),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SYS_shmget, 0, 3),
        BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, args[1])),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, 4096, 0, args_only ? 1 : 0),
        BPF_STMT(BPF_RET | BPF_K, action),
        BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),
    };
    struct sock_fprog program = {sizeof(code) / sizeof(code[0]), code};
    if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0)) return -1;
    return api ? syscall(SYS_seccomp, SECCOMP_SET_MODE_FILTER, flags, &program)
               : prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &program);
}
static void handler(int signal, siginfo_t *info, void *context)
{
    ucontext_t *u = context;
#if defined(__aarch64__)
    long key = u->uc_mcontext.regs[0], size = u->uc_mcontext.regs[1];
    u->uc_mcontext.regs[0] = -EPERM;
#else
    long key = u->uc_mcontext.gregs[REG_RDI], size = u->uc_mcontext.gregs[REG_RSI];
    u->uc_mcontext.gregs[REG_RAX] = -EPERM;
#endif
    hits++;
    observed_tag = info->si_errno;
    observed_nr = info->si_syscall;
    valid = signal == SIGSYS && info->si_code == SYS_SECCOMP &&
        info->si_errno == (int)expected_tag && info->si_syscall == SYS_shmget &&
        info->si_arch == TEST_ARCH && (key_t)key == owned_key && size == 4096;
}
static int denied(int expected_hits)
{
    errno = 0;
    long result = syscall(SYS_shmget, owned_key, 4096, IPC_CREAT | IPC_EXCL | 0600);
    int saved = errno;
    int ok = result == -1 && saved == EPERM && hits == expected_hits && (!expected_hits || valid);
    if (!ok) printf("DENIED_CHECK result=%ld errno=%d hits=%d expected=%d valid=%d tag=%d nr=%d\n",
        result, saved, hits, expected_hits, valid, observed_tag, observed_nr);
    return ok ? 0 : 20;
}
static int allowed(void)
{
    int id = syscall(SYS_shmget, owned_key, 4096, IPC_CREAT | IPC_EXCL | 0600);
    if (id < 0) return 21;
    return syscall(SYS_shmctl, id, IPC_RMID, NULL) == 0 ? 0 : 22;
}
static atomic_int ready, release_worker;
static int worker_diverge;
static void *worker(void *unused)
{
    (void)unused;
    if (worker_diverge && install(SECCOMP_RET_ALLOW, 1, 0, 0) < 0) return (void *)30;
    atomic_store(&ready, 1);
    while (!atomic_load(&release_worker)) usleep(1000);
    return (void *)(long)(worker_diverge ? 0 : denied(0));
}
static int tsync(int fail)
{
    pthread_t thread;
    void *result;
    worker_diverge = fail;
    if (pthread_create(&thread, NULL, worker, NULL)) return 31;
    while (!atomic_load(&ready)) usleep(1000);
    int status = install(SECCOMP_RET_ERRNO | EPERM, 1, SECCOMP_FILTER_FLAG_TSYNC, 0);
    if ((!fail && status != 0) || (fail && status <= 0)) _exit(32);
    atomic_store(&release_worker, 1);
    if (pthread_join(thread, &result) || result) return 33;
    return fail ? allowed() : denied(0);
}
static int test(int which)
{
    struct sigaction action = {0};
    action.sa_sigaction = handler; action.sa_flags = SA_SIGINFO;
    sigemptyset(&action.sa_mask);
    if (sigaction(SIGSYS, &action, NULL)) return 10;
    int api = which & 1;
    switch (which) {
    case 0: case 1:
        if (install(SECCOMP_RET_ALLOW, api, 0, 0) < 0) return 11;
        return allowed();
    case 2: case 3:
        if (install(SECCOMP_RET_ERRNO | EPERM, api, 0, 0) < 0) return 12;
        return denied(expect_outer_trap ? 1 : 0);
    case 4: case 5: case 6: case 7:
        expected_tag = which >= 6 ? 85 : 0;
        if (install(SECCOMP_RET_TRAP | expected_tag, api, 0, 0) < 0) return 13;
        return denied(1);
    case 8: case 9:
        if (install(SECCOMP_RET_KILL_PROCESS, api, 0, 0) < 0) return 14;
        syscall(SYS_shmget, owned_key, 4096, IPC_CREAT | IPC_EXCL | 0600);
        return 15;
    case 10:
        if (install(SECCOMP_RET_TRAP, 0, 0, 0) < 0 ||
            install(SECCOMP_RET_ERRNO | EPERM, 1, 0, 0) < 0) return 16;
        return denied(1);
    case 11:
        if (install(SECCOMP_RET_TRAP, 0, 0, 0) < 0 ||
            install(SECCOMP_RET_TRAP | 85, 1, 0, 0) < 0) return 17;
        expected_tag = 85;
        return denied(1);
    case 12: {
        if (install(SECCOMP_RET_ERRNO | EPERM, 1, 0, 1) < 0) return 18;
        if (denied(0)) return 19;
        int id = syscall(SYS_shmget, owned_key, 2048, IPC_CREAT | IPC_EXCL | 0600);
        return id >= 0 && syscall(SYS_shmctl, id, IPC_RMID, NULL) == 0 ? 0 : 23;
    }
    case 13:
        if (install(SECCOMP_RET_ERRNO | EPERM, 1, 0, 0) < 0) return 24;
        execl(self, self, "--exec-check", NULL);
        return 25;
    case 14: return tsync(0);
    case 15: return tsync(1);
    case 16: {
        struct sock_fprog invalid = {0, NULL};
        if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0)) return 26;
        errno = 0;
        if (syscall(SYS_seccomp, SECCOMP_SET_MODE_FILTER, 0, &invalid) != -1 || errno != EINVAL) return 27;
        return allowed();
    }
    case 17: {
        int fd = install(SECCOMP_RET_ERRNO | EPERM, 1, SECCOMP_FILTER_FLAG_NEW_LISTENER, 0);
        if (fd < 0) return 28;
        close(fd);
        return denied(0);
    }
    }
    return 29;
}
int main(int argc, char **argv)
{
    if (argc >= 3 && !strcmp(argv[1], "--install-outer-trap")) {
        if (install(SECCOMP_RET_TRAP, 1, 0, 0) < 0) return 38;
        execvp(argv[2], &argv[2]);
        return 39;
    }
    if (argc == 2 && !strcmp(argv[1], "--exec-check")) {
        errno = 0;
        return syscall(SYS_shmget, 0, 4096, IPC_CREAT | 0600) == -1 && errno == EPERM ? 0 : 34;
    }
    self = argv[0];
    int selected = -1;
    if (argc == 2 && !strcmp(argv[1], "--expect-outer-trap")) {
        expect_outer_trap = 1;
        selected = 2;
    } else if (argc == 3 && !strcmp(argv[1], "--case")) {
        char *end;
        long value = strtol(argv[2], &end, 10);
        if (*end || value < 0 || value >= 18) return 2;
        selected = (int)value;
    } else if (argc != 1) return 2;
    const char *names[] = {"allow/prctl", "allow/seccomp", "errno/prctl", "errno/seccomp",
        "trap0/prctl", "trap0/seccomp", "trap85/prctl", "trap85/seccomp", "kill/prctl",
        "kill/seccomp", "stack priority", "stack latest data", "original arguments",
        "exec inheritance", "TSYNC existing thread", "TSYNC failure", "invalid filter", "listener FD"};
    int failed = 0;
    for (int i = 0; i < 18; i++) {
        if (selected >= 0 && i != selected) continue;
        owned_key = (key_t)(0x5ac00000U ^ ((unsigned)getpid() << 8) ^ (unsigned)i);
        errno = 0;
        if (syscall(SYS_shmget, owned_key, 0, 0600) != -1 || errno != ENOENT) return 35;
        fflush(NULL);
        pid_t child = fork();
        if (child == 0) { int result = test(i); fflush(NULL); _exit(result); }
        int status = 0;
        if (child < 0 || waitpid(child, &status, 0) != child) return 36;
        int ok = i == 8 || i == 9 ? WIFSIGNALED(status) && WTERMSIG(status) == SIGSYS
                                  : WIFEXITED(status) && WEXITSTATUS(status) == 0;
        errno = 0;
        int leaked = syscall(SYS_shmget, owned_key, 0, 0600);
        int clean = leaked == -1 && errno == ENOENT;
        if (leaked >= 0) syscall(SYS_shmctl, leaked, IPC_RMID, NULL);
        printf("%s: %s (waitStatus=%d noObject=%d)\n", names[i], ok && clean ? "PASS" : "FAIL", status, clean);
        failed += !(ok && clean);
    }
    if (expect_outer_trap) printf("PROOT_SECCOMP_OUTER_TRAP_COMPLETE failed=%d\n", failed);
    else if (selected >= 0) printf("PROOT_SECCOMP_POLICY_CASE_COMPLETE case=%d failed=%d\n", selected, failed);
    else printf("PROOT_SECCOMP_POLICY_COMPLETE failed=%d\n", failed);
    return failed ? EXIT_FAILURE : EXIT_SUCCESS;
}
