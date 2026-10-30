/* Read-only, bounded comparison: compile the same raw-syscall loop for
 * Android and Linux AArch64. No application contents or paths are emitted. */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/stat.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

static double seconds(struct timespec t) { return t.tv_sec + t.tv_nsec * 1e-9; }
static double cpu(struct timeval t) { return t.tv_sec + t.tv_usec * 1e-6; }

static const char *group_class(const char *controller)
{
    FILE *f = fopen("/proc/self/cgroup", "r");
    if (!f) return "unreadable";
    char line[512];
    const char *result = "unknown";
    while (fgets(line, sizeof(line), f)) {
        char *first = strchr(line, ':');
        char *last = first ? strchr(first + 1, ':') : NULL;
        if (!last) continue;
        *last = 0;
        int matches = 0;
        char *save;
        for (char *token = strtok_r(first + 1, ",", &save); token; token = strtok_r(NULL, ",", &save))
            if (strcmp(token, controller) == 0) matches = 1;
        if (!matches) continue;
        const char *path = last + 1;
        if (strstr(path, "/top-app")) result = "top-app";
        else if (strstr(path, "/foreground")) result = "foreground";
        else if (strstr(path, "/background")) result = "background";
        else if (strcmp(path, "/\n") == 0 || strcmp(path, "/") == 0) result = "root";
        break;
    }
    fclose(f);
    return result;
}

static int benchmark(void)
{
    cpu_set_t affinity;
    char context[256] = {0};
    int cf = open("/proc/self/attr/current", O_RDONLY | O_CLOEXEC);
    ssize_t length = cf < 0 ? -1 : read(cf, context, sizeof(context) - 1);
    if (cf >= 0) close(cf);
    if (length > 0 && context[length-1] == '\n') context[length-1] = 0;
    CPU_ZERO(&affinity);
    int affinity_ok = sched_getaffinity(0, sizeof(affinity), &affinity) == 0;
    /* Limit only this disposable benchmark process, never the tracer or app.
     * Android can give a freshly spawned host child a wider mask than a
     * longstanding PRoot process. Compare their lowest four allowed CPUs;
     * the driver must reject a pair whose resulting masks still differ. */
    cpu_set_t common;
    CPU_ZERO(&common);
    int selected = 0;
    for (int c = 0; c < CPU_SETSIZE && selected < 4; c++) {
        if (CPU_ISSET(c, &affinity)) { CPU_SET(c, &common); selected++; }
    }
    if (!affinity_ok || CPU_COUNT(&common) == 0 || sched_setaffinity(0, sizeof(common), &common) != 0) return 3;
    affinity_ok = sched_getaffinity(0, sizeof(affinity), &affinity) == 0;
    unsigned long long bits = 0;
    for (int c = 0; c < 64; c++) if (CPU_ISSET(c, &affinity)) bits |= 1ULL << c;
    printf("{\"uid\":%u,\"selinux\":\"%s\",\"cpuGroup\":\"%s\",\"cpusetGroup\":\"%s\",\"affinityValid\":%s,\"affinity\":%llu,\"nice\":%d,\"cases\":[", (unsigned)getuid(), context, group_class("cpu"), group_class("cpuset"), affinity_ok ? "true" : "false", bits, getpriority(PRIO_PROCESS, 0));
    for (int mode = 0; mode < 4; mode++) {
        const int count = 20000;
        long errors[256] = {0}, successes = 0, directories = 0;
        struct timespec start, end;
        struct rusage before, after;
        int fd = -1;
        if (mode == 2) {
            fd = syscall(SYS_openat, AT_FDCWD, "/sys/class/tty", O_PATH | O_DIRECTORY | O_CLOEXEC, 0);
            if (fd < 0) return 4;
        }
        getrusage(RUSAGE_SELF, &before);
        clock_gettime(CLOCK_MONOTONIC, &start);
        for (int i = 0; i < count; i++) {
            struct statx st;
            long r;
            if (mode == 0) r = syscall(SYS_getpid);
            else if (mode == 3) {
                r = syscall(SYS_openat, AT_FDCWD, "/sys/class/tty/tty/uevent", O_RDONLY | O_CLOEXEC, 0);
                if (r >= 0) syscall(SYS_close, r);
            } else {
                int current = mode == 2 ? fd : syscall(SYS_openat, AT_FDCWD, "/sys/class/tty", O_PATH | O_DIRECTORY | O_CLOEXEC, 0);
                r = current < 0 ? -1 : syscall(SYS_statx, current, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &st);
                int saved = errno;
                if (r >= 0 && (st.stx_mode & 0170000) == 0040000) directories++;
                if (mode == 1 && current >= 0) syscall(SYS_close, current);
                errno = saved;
            }
            if (r >= 0) successes++;
            else if (errno > 0 && errno < 256) errors[errno]++;
            else return 2;
        }
        clock_gettime(CLOCK_MONOTONIC, &end);
        getrusage(RUSAGE_SELF, &after);
        if (fd >= 0) syscall(SYS_close, fd);
        printf("%s{\"mode\":%d,\"iterations\":%d,\"wallSeconds\":%.9f,\"userSeconds\":%.6f,\"systemSeconds\":%.6f,\"voluntarySwitches\":%ld,\"involuntarySwitches\":%ld,\"successes\":%ld,\"directories\":%ld,\"errors\":{", mode ? "," : "", mode, count, seconds(end)-seconds(start), cpu(after.ru_utime)-cpu(before.ru_utime), cpu(after.ru_stime)-cpu(before.ru_stime), after.ru_nvcsw-before.ru_nvcsw, after.ru_nivcsw-before.ru_nivcsw, successes, directories);
        int comma = 0;
        for (int e = 1; e < 256; e++) if (errors[e]) { printf("%s\"%d\":%ld", comma ? "," : "", e, errors[e]); comma = 1; }
        printf("}}");
        fflush(stdout);
    }
    puts("]}");
    return 0;
}

#ifdef __aarch64__
#include <linux/audit.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <signal.h>
#include <stddef.h>
#include <stdint.h>
#include <sys/prctl.h>
#include <sys/ptrace.h>
#include <sys/uio.h>
#include <sys/wait.h>

/* A measurement control, not a guest runtime: real calls are never changed.
 * Match PRoot's entry stops for openat/close and entry+exit for statx, including
 * register fetches and a successful statx buffer read. */
static int ptrace_control(void)
{
    cpu_set_t allowed, common;
    CPU_ZERO(&allowed); CPU_ZERO(&common);
    if (sched_getaffinity(0, sizeof(allowed), &allowed) != 0) return 10;
    int selected = 0;
    for (int c = 0; c < CPU_SETSIZE && selected < 4; c++)
        if (CPU_ISSET(c, &allowed)) { CPU_SET(c, &common); selected++; }
    if (!selected || sched_setaffinity(0, sizeof(common), &common) != 0) return 11;
    struct rusage start, end;
    getrusage(RUSAGE_SELF, &start);
    printf("{\"traceControl\":"); fflush(stdout);
    pid_t child = fork();
    if (child < 0) return 12;
    if (child == 0) {
        if (ptrace(PTRACE_TRACEME, 0, NULL, NULL) < 0) _exit(13);
        raise(SIGSTOP);
        struct sock_filter instructions[] = {
            BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, arch)),
            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, AUDIT_ARCH_AARCH64, 1, 0),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_KILL_PROCESS),
            BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, nr)),
            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SYS_statx, 0, 1),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRACE | 1),
            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SYS_openat, 1, 0),
            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SYS_close, 0, 1),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRACE),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),
        };
        struct sock_fprog program = { .len = sizeof(instructions)/sizeof(instructions[0]), .filter = instructions };
        if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) < 0 || prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &program) < 0) _exit(14);
        return benchmark();
    }
    int status;
    if (waitpid(child, &status, 0) != child || !WIFSTOPPED(status)) return 15;
    if (ptrace(PTRACE_SETOPTIONS, child, NULL, PTRACE_O_TRACESYSGOOD | PTRACE_O_TRACESECCOMP | PTRACE_O_EXITKILL) < 0) return 16;
    if (ptrace(PTRACE_CONT, child, NULL, NULL) < 0) return 17;
    unsigned long long stops = 0, output_address = 0;
    int result = 18;
    while (waitpid(child, &status, 0) == child) {
        if (WIFEXITED(status)) { result = WEXITSTATUS(status); break; }
        if (WIFSIGNALED(status)) { result = 128 + WTERMSIG(status); break; }
        if (!WIFSTOPPED(status)) continue;
        int signal = WSTOPSIG(status), deliver = 0;
        int request = PTRACE_CONT;
        if ((unsigned)status >> 16 == PTRACE_EVENT_SECCOMP || signal == (SIGTRAP | 0x80)) {
            unsigned long long registers[34];
            struct iovec regs = { registers, sizeof(registers) };
            if (ptrace(PTRACE_GETREGSET, child, (void *)1, &regs) < 0) { kill(child, SIGKILL); break; }
            stops++;
            if ((unsigned)status >> 16 == PTRACE_EVENT_SECCOMP) {
                unsigned long flags;
                if (ptrace(PTRACE_GETEVENTMSG, child, NULL, &flags) < 0) { kill(child, SIGKILL); break; }
                if (flags & 1) { output_address = registers[4]; request = PTRACE_SYSCALL; }
            } else if (registers[0] == 0) {
                struct statx st;
                struct iovec local = { &st, sizeof(st) }, remote = { (void *)(uintptr_t)output_address, sizeof(st) };
                if (process_vm_readv(child, &local, 1, &remote, 1, 0) != (ssize_t)sizeof(st)) { kill(child, SIGKILL); break; }
            }
        } else deliver = signal;
        if (ptrace(request, child, NULL, (void *)(uintptr_t)deliver) < 0) { kill(child, SIGKILL); break; }
    }
    getrusage(RUSAGE_SELF, &end);
    printf(",\"stops\":%llu,\"tracerUserSeconds\":%.6f,\"tracerSystemSeconds\":%.6f,\"exitCode\":%d}\n", stops, cpu(end.ru_utime)-cpu(start.ru_utime), cpu(end.ru_stime)-cpu(start.ru_stime), result);
    return result;
}
#endif

int main(int argc, char **argv)
{
    if (argc == 1) return benchmark();
#ifdef __aarch64__
    if (argc == 2 && strcmp(argv[1], "--ptrace") == 0) return ptrace_control();
#else
    (void)argv;
#endif
    return 20;
}
