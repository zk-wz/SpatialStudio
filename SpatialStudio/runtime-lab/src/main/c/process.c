#define _GNU_SOURCE
#include <elf.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <sched.h>
#include <signal.h>
#include <spawn.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/auxv.h>
#include <sys/mman.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <sys/stat.h>
#include <unistd.h>

enum { MANY = 33000 };
static char alias[] = "/fixture/process-alias";
static const char image[] = "/native/libprocesscase.so";
static volatile sig_atomic_t delivered;

static void caught(int sig) { delivered = sig; }

static int executable_links(void) {
    char path[64], buf[64];
    snprintf(path, sizeof path, "/proc/%d/exe", getpid());
    const char *names[] = {"/proc/self/exe", path};
    for (int i = 0; i < 2; i++) {
        if (readlink(names[i], buf, sizeof buf) != sizeof image - 1 ||
            memcmp(buf, image, sizeof image - 1)) return 31;
        memset(buf, '!', sizeof buf);
        if (readlink(names[i], buf, 7) != 7 || memcmp(buf, image, 7) || buf[7] != '!') return 32;
    }
    return 0;
}

// An initialized writable page must fault back from the image, not from BSS.
static _Alignas(65536) volatile unsigned char resource[65536] = { [0] = 17, [65535] = 43 };
static volatile unsigned char zeroes[65536];

static int check_image(char **argv) {
    if (strcmp(argv[0], alias) || strcmp((const char *)getauxval(AT_EXECFN), alias)) return 33;
    for (int i = 1; i < MANY; ++i) if (strcmp(argv[i], "v")) return 34;
    struct sigaction action;
    if (sigaction(SIGSYS, NULL, &action) || action.sa_handler != SIG_DFL) return 35;
    if (resource[0] != 17 || resource[65535] != 43 || zeroes[0] || zeroes[65535]) return 36;
    resource[0] = resource[65535] = 0;
    if (madvise((void *)resource, sizeof resource, MADV_DONTNEED) ||
        resource[0] != 17 || resource[65535] != 43) return 37;
    int rc = executable_links();
    if (rc) return rc;
    pid_t child = fork();
    if (!child) _exit(executable_links());
    int status;
    return child < 0 || waitpid(child, &status, 0) != child || status ? 38 : 0;
}

// Check the suspended parent's mappings on both paths: successful exec
// never returns to the child cleanup, a rejected exec does.
static long virtual_pages(void) {
    char buf[64];
    int fd = open("/proc/self/statm", O_RDONLY);
    if (fd < 0) return -1;
    ssize_t n = read(fd, buf, sizeof buf - 1);
    if (close(fd) || n <= 0) return -1;
    buf[n] = 0;
    return strtol(buf, NULL, 10);
}

static int spawn_boundary(char *program) {
    static char *args[MANY + 1];
    char *env[] = {NULL};
    args[0] = alias;
    for (int i = 1; i < MANY; i++) args[i] = "v";
    unlink(alias);
    if (symlink(program, alias)) return 39;
    struct sigaction action = { .sa_handler = caught, .sa_flags = SA_ONSTACK }, saved, after;
    if (sigaction(SIGSYS, &action, &saved)) return 40;
    sigset_t defaults;
    sigemptyset(&defaults);
    sigaddset(&defaults, SIGSYS);
    posix_spawnattr_t attr;
    if (posix_spawnattr_init(&attr) || posix_spawnattr_setsigdefault(&attr, &defaults) ||
        posix_spawnattr_setflags(&attr, POSIX_SPAWN_SETSIGDEF | POSIX_SPAWN_RESETIDS)) return 41;
    long before = virtual_pages();
    if (before <= 0) return 58;
    for (int spawn = 0; spawn < 2; ++spawn) {
        pid_t child;
        if (spawn) {
            if (posix_spawn(&child, alias, NULL, &attr, args, env)) return 42;
        } else {
            child = fork();
            if (!child) { execve(alias, args, env); _exit(errno); }
        }
        int status;
        if (child < 0 || waitpid(child, &status, 0) != child) return 43;
        if (status) { fprintf(stderr, "large exec mode=%d status=%d\n", spawn, status); return 44; }
    }
    if (virtual_pages() != before) return 59;
    size_t limit = 32 * (size_t)getpagesize();
    char *long_arg = mmap(NULL, limit + 1, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (long_arg == MAP_FAILED) return 60;
    args[MANY - 1] = memset(long_arg, 'x', limit);
    pid_t rejected;
    int error = posix_spawn(&rejected, alias, NULL, &attr, args, env);
    if (!error) waitpid(rejected, NULL, 0);
    if (error != E2BIG || munmap(long_arg, limit + 1) || virtual_pages() != before) return 61;
    if (posix_spawnattr_destroy(&attr) || unlink(alias)) return 45;
    if (sigaction(SIGSYS, NULL, &after) || after.sa_handler != caught ||
        !(after.sa_flags & SA_ONSTACK) || raise(SIGSYS) || delivered != SIGSYS) return 46;
    return sigaction(SIGSYS, &saved, NULL) ? 47 : 0;
}

static int image_boundary(void) {
    // Change only a private copy of the bundled static sample. PT_NULL is
    // ignored by Linux; AT_PHDR must be inferred from the first PT_LOAD.
    int fd = open("/native/libimagecase.so", O_RDONLY);
    struct stat st;
    if (fd < 0 || fstat(fd, &st)) return 53;
    Elf64_Ehdr *elf = mmap(NULL, st.st_size, PROT_READ | PROT_WRITE, MAP_PRIVATE, fd, 0);
    if (elf == MAP_FAILED || close(fd)) return 54;
    Elf64_Phdr *phdr = (void *)((char *)elf + elf->e_phoff);
    for (int i = 0; i < elf->e_phnum; ++i)
        if (phdr[i].p_type == PT_PHDR) phdr[i].p_type = PT_NULL;
    memcpy(elf->e_ident + 8, "AI\002", 3);
    const char entry[] = "/fixture/image";
    unlink(entry);
    fd = open(entry, O_WRONLY | O_CREAT | O_EXCL, 0700);
    if (fd < 0 || write(fd, elf, st.st_size) != st.st_size || close(fd) || munmap(elf, st.st_size)) return 55;
    pid_t pid = fork();
    if (!pid) {
        close(STDIN_FILENO);
        execl(entry, "alias", "--appimage-offset", NULL);
        _exit(errno);
    }
    int status;
    if (pid < 0 || waitpid(pid, &status, 0) != pid || unlink(entry)) return 56;
    if (status) { fprintf(stderr, "image status=%d\n", status); return 57; }
    return 0;
}

static int short_clone(void) {
    size_t page = getpagesize();
    char *base = mmap(NULL, page * 2, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (base == MAP_FAILED || mprotect(base + page, page, PROT_NONE)) return 48;
    unsigned long *flags = (void *)(base + page - sizeof *flags);
    for (int spawn = 0; spawn < 2; ++spawn) {
        *flags = spawn ? CLONE_VM | CLONE_VFORK : 0;
        if (syscall(SYS_clone3, flags, sizeof *flags) != -1 || errno != EINVAL) {
            fprintf(stderr, "short clone mode=%d errno=%d\n", spawn, errno);
            return 49;
        }
    }
    return munmap(base, page * 2) ? 51 : 0;
}

// clone3 may return on a different stack. Branch to a fresh ABI call rather
// than accessing the parent's C locals or returning through its frame.
__attribute__((used, noinline)) static int inspect_clear(long ignored) {
    struct sigaction old, next = { .sa_handler = caught };
    if (sigaction(SIGSYS, NULL, &old) ||
        old.sa_handler != (ignored ? SIG_IGN : SIG_DFL) ||
        (old.sa_flags & SA_ONSTACK) || sigismember(&old.sa_mask, SIGUSR1)) return 62;
    // Raw clones do not update the parent's cached glibc thread identity.
    if (ignored && syscall(SYS_kill, syscall(SYS_getpid), SIGSYS)) return 63;
    return sigaction(SIGSYS, &next, NULL) ? 64 : 0;
}

static long clear_child(unsigned long flags, long ignored) {
    static _Alignas(16) unsigned char stack[65536];
    uint64_t args[11] = {
        [0] = flags | (1ULL << 32), // CLONE_CLEAR_SIGHAND
        [4] = SIGCHLD, [5] = (uintptr_t)stack, [6] = sizeof stack
    };
    _Alignas(8) unsigned char unaligned[sizeof args + 1];
    memcpy(unaligned + 1, args, sizeof args);
    register long result asm("x0") = (long)(unaligned + 1);
    register long size asm("x1") = sizeof args;
    register long mode asm("x2") = ignored;
    register long nr asm("x8") = SYS_clone3;
    asm volatile("svc #0\n\tcbnz x0, 1f\n\tmov x0, x2\n\tbl inspect_clear\n\t"
                 "mov x8, %4\n\tsvc #0\n\t1:"
                 : "+r"(result) : "r"(size), "r"(mode), "r"(nr), "i"(SYS_exit)
                 : "x16", "x17", "cc", "memory");
    return result;
}

static int clear_handlers(void) {
    const unsigned long modes[] = {0, CLONE_VM, CLONE_VM | CLONE_VFORK};
    struct sigaction saved, after, action = { .sa_flags = SA_ONSTACK };
    sigaddset(&action.sa_mask, SIGUSR1);
    if (sigaction(SIGSYS, NULL, &saved)) return 65;
    for (int ignored = 0; ignored < 2; ++ignored) {
        action.sa_handler = ignored ? SIG_IGN : caught;
        if (sigaction(SIGSYS, &action, NULL)) return 66;
        for (int i = 0; i < 3; ++i) {
            long child = clear_child(modes[i], ignored);
            int status = -1;
            if (child <= 0 || waitpid(child, &status, 0) != child || status) {
                fprintf(stderr, "clear mode=%d ignored=%d result=%ld status=%d\n",
                        i, ignored, child, status);
                return 67;
            }
            if (sigaction(SIGSYS, NULL, &after) || after.sa_handler != action.sa_handler ||
                !(after.sa_flags & SA_ONSTACK) || !sigismember(&after.sa_mask, SIGUSR1)) return 68;
        }
    }
    return sigaction(SIGSYS, &saved, NULL) ? 69 : 0;
}

// A mixed handler/flags/mask observation is an ABI bug, not merely a stale
// read. Neither writer nor reader assumes an order between complete actions.
static pthread_barrier_t registrations;
static volatile sig_atomic_t callback_ok;

static int mask_matches(int expected) {
    sigset_t mask;
    return !sigprocmask(SIG_SETMASK, NULL, &mask) && sigismember(&mask, expected) &&
           !sigismember(&mask, expected == SIGUSR1 ? SIGUSR2 : SIGUSR1);
}

static void simple(int sig) {
    callback_ok = sig == SIGSYS && mask_matches(SIGUSR1);
}

static void detailed(int sig, siginfo_t *info, void *context) {
    callback_ok = sig == SIGSYS && context && info && info->si_signo == sig &&
                  mask_matches(SIGUSR2);
}

static int coherent(const struct sigaction *a) {
    int info = (a->sa_flags & SA_SIGINFO) != 0;
    return (info ? a->sa_sigaction == detailed : a->sa_handler == simple) &&
           sigismember(&a->sa_mask, SIGUSR1) == !info &&
           sigismember(&a->sa_mask, SIGUSR2) == info;
}

static void *register_actions(void *arg) {
    struct sigaction old;
    pthread_barrier_wait(&registrations);
    for (int i = 0; i < 128; ++i)
        if (sigaction(SIGSYS, arg, &old) || !coherent(&old)) return NULL;
    return arg;
}

static int concurrent_handlers(void) {
    struct sigaction choices[] = {
        { .sa_handler = simple },
        { .sa_sigaction = detailed, .sa_flags = SA_SIGINFO }
    };
    sigaddset(&choices[0].sa_mask, SIGUSR1);
    sigaddset(&choices[1].sa_mask, SIGUSR2);
    sigset_t callbacks, previous;
    sigemptyset(&callbacks);
    sigaddset(&callbacks, SIGUSR1);
    sigaddset(&callbacks, SIGUSR2);
    if (pthread_sigmask(SIG_UNBLOCK, &callbacks, &previous)) return 75;
    struct sigaction saved, current;
    pthread_t thread[2];
    if (sigaction(SIGSYS, choices, &saved) || pthread_barrier_init(&registrations, NULL, 3)) return 70;
    long before = virtual_pages();
    for (int i = 0; i < 128; ++i)
        if (sigaction(SIGSYS, choices + (i & 1), NULL)) return 76;
    if (before <= 0 || virtual_pages() != before) return 77;
    for (int i = 0; i < 2; ++i)
        if (pthread_create(thread + i, NULL, register_actions, choices + i)) return 71;
    pthread_barrier_wait(&registrations);
    for (int i = 0; i < 128; ++i) {
        callback_ok = 0;
        if (raise(SIGSYS) || !callback_ok || sigaction(SIGSYS, NULL, &current) ||
            !coherent(&current)) return 72;
    }
    for (int i = 0; i < 2; ++i) {
        void *result;
        if (pthread_join(thread[i], &result) || result != choices + i) return 73;
    }
    pthread_barrier_destroy(&registrations);
    return sigaction(SIGSYS, &saved, NULL) || pthread_sigmask(SIG_SETMASK, &previous, NULL) ? 74 : 0;
}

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
    if (argc == MANY) return check_image(argv);
    if (argc == 3 && !strcmp(argv[1], "closed"))
        return !(fcntl(atoi(argv[2]), F_GETFD) == -1 && errno == EBADF);
    if (argc == 2) {
        char ch;
        int fd = open("/fixture/file", O_RDONLY);
        if (strcmp(argv[1], "child") || !getenv("LAB_CHILD") || read(fd, &ch, 1) != 1 || ch != 'x') return 20;
        ch = *getenv("LAB_CHILD");
        return write(STDOUT_FILENO, &ch, 1) != 1;
    }
    pid_t probe = fork();
    if (!probe) _exit(short_clone());
    int status = -1;
    if (probe < 0 || waitpid(probe, &status, 0) != probe || status) {
        fprintf(stderr, "short clone status=%d\n", probe > 0 ? status : -1);
        return 52;
    }
    int boundary = spawn_boundary(argv[0]);
    if (boundary) return boundary;
    boundary = image_boundary();
    if (boundary) return boundary;
    boundary = clear_handlers();
    if (boundary) return boundary;
    boundary = concurrent_handlers();
    if (boundary) return boundary;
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
