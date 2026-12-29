#define _GNU_SOURCE
// One signal frame per syscall. Use raw kernel operations without guest libc or TLS.
#include <errno.h>
#include <string.h>
#include <linux/openat2.h>
#include <linux/fs.h>
#include <sys/file.h>
#include <sys/inotify.h>
#include <elf.h>
#include <sys/auxv.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <poll.h>
#include <linux/filter.h>
#include <linux/netlink.h>
#include <asm/termbits.h>
#include <asm/ioctls.h>
#include <asm/ioctl.h>
#include <limits.h>
#include <unistd.h>
#include <linux/seccomp.h>
#include <linux/sched.h>
#include <signal.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/prctl.h>
#include <sys/syscall.h>
#include <ucontext.h>

// AArch64 kernel ABI, independent of the two userland C libraries.
struct disposition { unsigned long handler, flags, restorer, mask; };
static struct disposition guest_sys;
__attribute__((visibility("hidden"))) struct disposition runtime_sys;

// Linux arm64 rt_sigframe starts with siginfo_t followed by ucontext_t.
// A signal handler may edit the mask directly before returning. Keep the
// dispatcher reachable while leaving all other edits for rt_sigreturn.
enum { RESTORER_FLAG = 0x04000000 };
#define SYS_BIT (1UL << (SIGSYS - 1))
__attribute__((naked)) static void signal_return(void) {
    asm volatile(
        "ldr x9, [sp, #%c0]\n"
        "bic x9, x9, #0x40000000\n"
        "str x9, [sp, #%c0]\n"
        "mov x8, %1\n"
        "svc #0" : : "i"(sizeof(siginfo_t) + offsetof(ucontext_t, uc_sigmask)), "i"(SYS_rt_sigreturn));
}

// Encode the original mask bit in the kernel-owned action, not in a
// separate table that would need synchronization across clone and exec.
__attribute__((naked)) static void signal_return_masked(void) {
    asm volatile("b signal_return");
}

// The bundled AArch64 glibc clone3 wrapper uses x11/x12 for the thread
// function and argument. IP0 carries the continuation and IP1 the immutable
// identity captured before clone. Return from the signal before
// cloning so the kernel chooses the child stack and TLS. No C stack frame
// or parent-local pointer is shared with the new task.
__attribute__((naked)) static void clone_entry(void) {
    asm volatile(
        "svc #0\n"
        "cbnz x0, 1f\n"
        "inherit_identity:\n"
        "stp x8, x9, [sp, #-16]!\n"
        "mov x8, %0\n"
        "svc #0\n"
        "adrp x9, task_ids\n"
        "add x9, x9, :lo12:task_ids\n"
        "add x9, x9, x0, lsl #3\n"
        "stlr x17, [x9]\n"
        "ldp x8, x9, [sp], #16\n"
        "mov x0, xzr\n"
        "1: ret x16" : : "i"(SYS_gettid));
}

__attribute__((naked)) static void clone_clear_entry(void) {
    asm volatile(
        "svc #0\n"
        "cbnz x0, 1f\n"
        "stp x1, x2, [sp, #-32]!\n"
        "stp x3, x8, [sp, #16]\n"
        "mov x0, #31\n" // SIGSYS
        "adrp x1, runtime_sys\n"
        "add x1, x1, :lo12:runtime_sys\n"
        "mov x2, xzr\n"
        "mov x3, #8\n"
        "mov x8, #134\n" // rt_sigaction
        "svc #0\n"
        "cbnz x0, 2f\n"
        "ldp x3, x8, [sp, #16]\n"
        "ldp x1, x2, [sp], #32\n"
        "b inherit_identity\n"
        "1: ret x16\n"
        "2: mov x0, #127\n"
        "mov x8, #93\n"
        "svc #0");
}
static const char *guest_exe;
static char appimage_source[32];

// musl posix_spawn places a small child stack inside the suspended
// parent's frame. Even a single SIGSYS plus path translation can run
// through it. Keep the kernel's child SP and move only dispatch off it.
enum { SPAWN_BYTES = 256 * 1024 };
struct spawn_area {
    unsigned long saved_x15;
    stack_t stack;
    struct disposition action;
};

__attribute__((naked)) static void spawn_entry(void) {
    asm volatile(
        "svc #0\n"
        "cbnz x0, 1f\n"
        "stp x1, x2, [sp, #-32]!\n"
        "stp x3, x8, [sp, #16]\n"
        "add x0, x15, #%c0\n"
        "mov x1, xzr\n"
        "mov x8, %1\n"
        "svc #0\n"
        "cbnz x0, 2f\n"
        "mov x0, %2\n"
        "add x1, x15, #%c3\n"
        "mov x2, xzr\n"
        "mov x3, #8\n"
        "mov x8, %4\n"
        "svc #0\n"
        "cbnz x0, 2f\n"
        "ldr x15, [x15]\n"
        "ldp x3, x8, [sp, #16]\n"
        "ldp x1, x2, [sp], #32\n"
        "b inherit_identity\n"
        // CLONE_VFORK resumes the parent after exec/exit or clone failure.
        "1: stp x0, x1, [sp, #-16]!\n"
        "stp x8, xzr, [sp, #-16]!\n"
        "mov x0, x15\n"
        "ldr x15, [x15]\n"
        "mov x1, %5\n"
        "mov x8, %6\n"
        "svc #0\n"
        "ldp x8, xzr, [sp], #16\n"
        "ldp x0, x1, [sp], #16\n"
        "ret x16\n"
        "2: mov x0, #127\n"
        "mov x8, %7\n"
        "svc #0" : : "i"(offsetof(struct spawn_area, stack)), "i"(SYS_sigaltstack),
        "i"(SIGSYS), "i"(offsetof(struct spawn_area, action)), "i"(SYS_rt_sigaction),
        "i"(SPAWN_BYTES), "i"(SYS_munmap), "i"(SYS_exit));
}

static const char *root_path;

__attribute__((noinline)) static long invoke(long nr, long a, long b, long c, long d, long e) {
    register long x8 asm("x8") = nr;
    register long x0 asm("x0") = a;
    register long x1 asm("x1") = b;
    register long x2 asm("x2") = c;
    register long x3 asm("x3") = d;
    register long x4 asm("x4") = e;
    register long x5 asm("x5") = 0;
    asm volatile("svc 0" : "+r"(x0) : "r"(x8), "r"(x1), "r"(x2), "r"(x3), "r"(x4), "r"(x5) : "memory", "cc");
    return x0;
}

static long set_action(long sig, const struct disposition *next, struct disposition *old, long size) {
    struct disposition adjusted;
    if (next && size == sizeof(unsigned long) && next->handler > 1 && !(next->flags & RESTORER_FLAG)) {
        adjusted = *next;
        adjusted.flags |= RESTORER_FLAG;
        adjusted.restorer = (unsigned long)((next->mask & SYS_BIT) ? signal_return_masked : signal_return);
        adjusted.mask &= ~SYS_BIT;
        next = &adjusted;
    }
    long result = invoke(SYS_rt_sigaction, sig, (long)next, (long)old, size, 0);
    if (!result && old && (old->flags & RESTORER_FLAG) &&
        (old->restorer == (unsigned long)signal_return || old->restorer == (unsigned long)signal_return_masked)) {
        if (old->restorer == (unsigned long)signal_return_masked) old->mask |= SYS_BIT;
        old->flags &= ~RESTORER_FLAG;
        old->restorer = 0;
    }
    return result;
}

enum { LOCAL_EVENT = 0x534c };

static int equals(const char *a, const char *b) {
    while (*a && *a == *b) { ++a; ++b; }
    return *a == *b;
}

#include "appimage.h"
#include "vfs.h"
#include "managed_files.h"
#include "identity.h"
#include "shm.h"
#include "messages.h"
#include "semaphores.h"
#include "peers.h"

// Resolve the selected image before load closes its fd. Keep execfn separate
// from the path used by the dynamic linker for $ORIGIN.
const char *executable_path(int fd, const char *entry) {
    char host[PATH_MAX], guest[PATH_MAX];
    if (directory_name(fd, host) < 0 || target_store(host) || guest_name(guest, host) <= 0)
        return entry;
    return strdup(guest);
}

int enter_directory(const char *dir) {
    char out[PATH_MAX];
    const char *name = map_at(AT_FDCWD, dir, out, 1);
    if ((long)name < 0) { errno = -(long)name; return -1; }
    return chdir(name);
}

static __attribute__((noinline)) long working_directory(char *dst, size_t size) {
    if (!size) return -EINVAL;
    char buf[PATH_MAX];
    long n = invoke(SYS_getcwd, (long)buf, sizeof buf, 0, 0, 0);
    if (n < 0) return n;
    char guest[PATH_MAX];
    long len = guest_name(guest, buf);
    if (len < 0 && len != -ENOENT) return len;
    const char *visible = len < 0 ? buf : len ? guest : "/";
    size_t count = path_length(visible) + 1;
    if (size < count) return -ERANGE;
    for (size_t i = 0; i < count; ++i) dst[i] = visible[i];
    return count;
}

// Preserve kernel exec semantics for process identity, pipes, signal
// dispositions and CLOEXEC. Keep the selected image open across exec.
static long open_program(const char *name, char *header) {
    char mapped[PATH_MAX];
    const struct binding *mount = NULL;
    const char *path = map_name(AT_FDCWD, name, mapped, 1, &mount);
    if ((long)path < 0) return (long)path;
    struct link_lock lock = { .store = mount_store(mount), .fd = -1 };
    if (path == mapped && lock.store) {
        int count = link_data(path, mapped, &lock);
        if (count < 0) return count;
    }
    long rc = invoke(SYS_faccessat, AT_FDCWD, (long)path, X_OK, 0, 0);
    long fd = rc < 0 ? rc : invoke(SYS_openat, AT_FDCWD, (long)path, O_RDONLY | O_NONBLOCK, 0, 0);
    unlock_store(&lock);
    if (fd < 0) return fd;
    long n = invoke(SYS_pread64, fd, (long)header, 256, 0, 0);
    if (n >= 0) header[n] = 0;
    if (n >= 2 && header[0] == '#' && header[1] == '!') return fd;
    const Elf64_Ehdr *elf = (const void *)header;
    if (n >= (long)sizeof *elf && header[0] == 0x7f && header[1] == 'E' && header[2] == 'L' &&
        header[3] == 'F' && header[EI_CLASS] == ELFCLASS64 && elf->e_machine == EM_AARCH64 &&
        (elf->e_type == ET_EXEC || elf->e_type == ET_DYN)) return fd;
    invoke(SYS_close, fd, 0, 0, 0, 0);
    return n == -EISDIR ? -EACCES : n < 0 ? n : -ENOEXEC;
}

static __attribute__((noinline)) long execute(const char *guest_name, char *const *argv, long env, int spawn) {
    const char *name = guest_name;
    if (equals(name, "/proc/self/exe")) name = guest_exe;
    _Alignas(Elf64_Ehdr) char line[257];
    long fd = open_program(name, line);
    if (fd < 0) return fd;
    static char *const empty[] = {"", NULL};
    if (!argv || !*argv) argv = empty;
    const char *input = NULL, *option = NULL;
    if (line[0] == '#' && line[1] == '!') {
        char *p = line + 2;
        while (*p == ' ' || *p == '\t') ++p;
        input = name;
        ++argv; // Linux replaces the script's argv[0].
        name = p;
        while (*p && *p != '\n') ++p;
        while (p > name && (p[-1] == ' ' || p[-1] == '\t')) --p;
        *p = 0;
        p = (char *)name;
        while (*p && *p != ' ' && *p != '\t') ++p;
        if (*p) {
            *p++ = 0;
            while (*p == ' ' || *p == '\t') ++p;
            option = p;
        }
    } else if (appimage_type2((const unsigned char *)line) && !appimage_command(argv)) {
        // guest-init needs the original argv[0] as well as the image pathname.
        input = name;
        name = "/sbin/guest-init";
        option = "appimage-run";
    }
    if (input) {
        invoke(SYS_close, fd, 0, 0, 0, 0);
        _Alignas(Elf64_Ehdr) char interpreter[257];
        fd = open_program(name, interpreter);
        if (fd < 0) return fd;
        if (interpreter[0] == '#') {
            invoke(SYS_close, fd, 0, 0, 0, 0);
            return -ENOEXEC;
        }
    }
    char number[24];
    char *cursor = number + sizeof number;
    *--cursor = 0;
    long value = fd;
    do { *--cursor = '0' + value % 10; value /= 10; } while (value);
    int n = 0;
    while (argv[n]) ++n;
    const struct identity *who = current_identity();
    // Neither argv nor the supplementary group list is bounded by the work stack.
    size_t vector_bytes = (n + 13UL + mount_count) * sizeof(char *);
    size_t bytes = vector_bytes + (9UL + who->count) * 11;
    // A successful vfork child exec leaves its old mappings with the parent.
    // Keep its original argument storage on the parent-reclaimed spawn stack.
    _Alignas(void *) char local[spawn ? bytes : 1];
    long mem = spawn ? (long)local :
        invoke(SYS_mmap, 0, bytes, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1);
    if (mem < 0) {
        invoke(SYS_close, fd, 0, 0, 0, 0);
        return mem;
    }
    const char **child = (void *)mem;
    char *state = (char *)mem + vector_bytes;
    // The descriptor now refers to the actual ELF, including for #! scripts.
    struct identity next = *who;
    struct stat image;
    if (managed_count && who->keep && !who->no_new_privs &&
        !invoke(SYS_fstat, fd, (long)&image, 0, 0, 0)) {
        const struct managed_file *file = managed_stat(&image);
        if (file && file->setuid) next.user.effective = 0;
    }
    export_identity(state, &next);
    child[0] = name;
    child[1] = "child";
    child[2] = cursor;
    child[3] = root_path;
    child[4] = name;
    child[5] = state;
    child[6] = peer_file;
    int pos = 7;
    if (managed_arg) child[pos++] = managed_arg;
    for (int i = 0; i <= mount_count; ++i) child[pos++] = mount_args[i];
    if (input) {
        child[pos++] = name;
        if (option) child[pos++] = option;
        child[pos++] = input;
    }
    for (int i = 0; i <= n; ++i) child[pos++] = argv[i];
    long rc = invoke(SYS_execve, (long)"/proc/self/exe", (long)child, env, 0, 0);
    if (!spawn) invoke(SYS_munmap, mem, bytes, 0, 0, 0);
    invoke(SYS_close, fd, 0, 0, 0, 0);
    return rc;
}

// Android permits the legacy TTY ABI on the lab PTY. It can represent
// standard input/output rates but not BOTHER's arbitrary numerical rate.
static unsigned baud(unsigned bits) {
    static const unsigned rates[] = {
        0, 50, 75, 110, 134, 150, 200, 300, 600, 1200, 1800, 2400, 4800,
        9600, 19200, 38400, 0, 57600, 115200, 230400, 460800, 500000,
        576000, 921600, 1000000, 1152000, 1500000, 2000000, 2500000,
        3000000, 3500000, 4000000
    };
    return rates[(bits & 15) + ((bits & CBAUDEX) ? 16 : 0)];
}

static long terminal(long fd, unsigned request, struct termios2 *term) {
    long rc = invoke(SYS_ioctl, fd, request, (long)term, 0, 0);
    if (rc != -EACCES || !term) return rc;
    struct termios2 value;
    if (request == TCGETS2) {
        long legacy = invoke(SYS_ioctl, fd, TCGETS, (long)&value, 0, 0);
        if (legacy) return legacy;
    } else value = *term;
    unsigned out = value.c_cflag & CBAUD, in = (value.c_cflag & CIBAUD) >> 16;
    if (in == BOTHER || out == BOTHER) return rc;
    if (request != TCGETS2) {
        unsigned op = request == TCSETS2 ? TCSETS : request == TCSETSW2 ? TCSETSW : TCSETSF;
        return invoke(SYS_ioctl, fd, op, (long)&value, 0, 0);
    }
    value.c_ospeed = baud(out);
    value.c_ispeed = baud(in ? in : out);
    *term = value;
    return 0;
}

// A valid guest pathname can exceed sun_path after inserting the private
// root. Resolve its parent by descriptor without changing any thread's cwd.
static long socket_at_parent(long nr, long socket_fd, char *path) {
    char *last = path;
    for (char *p = path; *p; ++p) if (*p == '/') last = p;
    *last = 0;
    long dir = invoke(SYS_openat, AT_FDCWD, (long)path, O_DIRECTORY | O_PATH | O_CLOEXEC, 0, 0);
    if (dir < 0) return dir;
    struct sockaddr_un addr = { .sun_family = AF_UNIX, .sun_path = "/proc/self/fd/" };
    size_t used = sizeof "/proc/self/fd/" - 1;
    char digits[24];
    size_t n = 0;
    for (long v = dir;;) {
        digits[n++] = '0' + v % 10;
        if (!(v /= 10)) break;
    }
    while (n) addr.sun_path[used++] = digits[--n];
    addr.sun_path[used++] = '/';
    char *base = last + 1;
    while (*base && used < sizeof addr.sun_path) addr.sun_path[used++] = *base++;
    long result = -ENAMETOOLONG;
    if (!*base) {
        size_t len = offsetof(struct sockaddr_un, sun_path) + used + (used < sizeof addr.sun_path);
        result = invoke(nr, socket_fd, (long)&addr, len, 0, 0);
    }
    invoke(SYS_close, dir, 0, 0, 0, 0);
    return result;
}

// Landlock can deny /proc to a download worker. Ask the existing session
// leader for this task's count, never the process leader's or a cached value.
// The peer address carries the TID so accept() needs no blocking request read.
static __attribute__((noinline)) unsigned query_thread_filters(void) {
    const char path[] = "/run/spatialdesktop/control.sock";
    const struct binding *runtime = binding_at(path);
    char mapped[PATH_MAX];
    if (!runtime || host_name(mapped, path, runtime)) return 0;
    long fd = invoke(SYS_socket, AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0, 0, 0);
    if (fd < 0) return 0;
    unsigned result = 0;
    struct sockaddr_un client = { .sun_family = AF_UNIX, .sun_path = "\0srt-fc:" };
    unsigned tid = invoke(SYS_gettid, 0, 0, 0, 0, 0);
    size_t offset = sizeof "\0srt-fc:" - 1;
    __builtin_memcpy(client.sun_path + offset, &tid, sizeof tid);
    if (invoke(SYS_bind, fd, (long)&client, offsetof(struct sockaddr_un, sun_path) + offset + sizeof tid, 0, 0) ||
            socket_at_parent(SYS_connect, fd, mapped)) goto done;
    struct ucred peer;
    socklen_t length = sizeof peer;
    if (invoke(SYS_getsockopt, fd, SOL_SOCKET, SO_PEERCRED, (long)&peer, (long)&length) ||
            (unsigned)peer.pid != session_leader) goto done;
    struct pollfd reply = { .fd = fd, .events = POLLIN };
    struct timespec timeout = { .tv_nsec = 100000000 };
    if (invoke(SYS_ppoll, (long)&reply, 1, (long)&timeout, 0, 0) == 1 &&
            invoke(SYS_read, fd, (long)&result, sizeof result, 0, 0) != sizeof result) result = 0;
done:
    invoke(SYS_close, fd, 0, 0, 0, 0);
    return result;
}

#define RESOLVE(dst, dir, name, buf, follow) do { \
    dst = map_at(dir, name, buf, follow); \
    if ((long)dst < 0) { mc->regs[0] = (long)dst; return; } \
} while (0)

// glibc supplies a small stack for posix_spawn. Keep unrelated path
// buffers out of the signal frame used for exec and signal restoration.
static __attribute__((noinline)) void two_names(mcontext_t *mc, int nr, long dir,
                                                const char *path, char *mapped, int follow) {
    long dest = mc->regs[2];
    char target[PATH_MAX];
    // NULL is the guest root. Leave descriptor-only and unresolved
    // names to the kernel, including its EBADF and ENOTDIR handling.
    const struct binding *unknown = mounts + mount_count;
    const struct binding *src = unknown, *dst = unknown;
    path = map_name(dir, path, mapped, follow, &src);
    if ((long)path < 0) { mc->regs[0] = (long)path; return; }
    const char *to = map_name(dest, (const char *)mc->regs[3], target, 0, &dst);
    if ((long)to < 0) { mc->regs[0] = (long)to; return; }
    if (src != unknown && dst != unknown && src != dst) {
        mc->regs[0] = -EXDEV;
        return;
    }
    long permission = parent_access(to);
    if (!permission && nr != SYS_linkat) permission = parent_access(path);
    if (permission) { mc->regs[0] = permission; return; }
    const struct link_store *store = mount_store(src);
    if (store && src == dst) {
        mc->regs[0] = change_names(store, nr, path, to, nr == SYS_renameat ? 0 : mc->regs[4]);
        return;
    }
    mc->regs[0] = invoke(nr, dir, (long)path, dest, (long)to, mc->regs[4]);
    return;
}

static int own_executable_link(const char *path) {
    if (!prefix_at(path, "/proc", 5) || path[5] != '/') return 0;
    const char *entry = path + 6;
    if (equals(entry, "self/exe")) return 1;
    const char *end = entry;
    while (*end >= '0' && *end <= '9') ++end;
    if (end == entry || !equals(end, "/exe")) return 0;
    // A fork can inherit this image, so compare against the caller at read time.
    long pid = invoke(SYS_getpid, 0, 0, 0, 0, 0);
    while (pid && end > entry) {
        if (*--end != '0' + pid % 10) return 0;
        pid /= 10;
    }
    return !pid && end == entry;
}

static __attribute__((noinline)) void read_proc_link(mcontext_t *mc, long dir, const char *path) {
    char target[PATH_MAX], guest[PATH_MAX];
    long n = invoke(SYS_readlinkat, dir, (long)path, (long)target, PATH_MAX - 1, 0);
    if (n < 0) { mc->regs[0] = n; return; }
    target[n] = 0;
    long len = guest_name(guest, target);
    const char *visible = len < 0 ? target : len ? guest : "/";
    size_t bytes = path_length(visible);
    if (bytes > mc->regs[3]) bytes = mc->regs[3];
    for (size_t i = 0; i < bytes; ++i) ((char *)mc->regs[2])[i] = visible[i];
    mc->regs[0] = bytes;
}

static __attribute__((noinline)) void file_call(mcontext_t *mc, int nr) {
    char mapped[PATH_MAX];
    struct ownership_change change = {0};
    if (nr == SYS_fchmod || nr == SYS_fchown || nr == SYS_fsetxattr || nr == SYS_fremovexattr) {
        int attr = nr == SYS_fsetxattr || nr == SYS_fremovexattr;
        long rc = fd_access(mc->regs[0], attr ? WRITE_FILE : CHANGE_OWNER);
        if (attr && mc->regs[1] && equals((const char *)mc->regs[1], owner_attr) &&
            directory_name(mc->regs[0], mapped) >= 0) {
            char guest[PATH_MAX];
            if (private_name(mapped, guest)) rc = -EPERM;
        }
        if (rc) { mc->regs[0] = rc; return; }
        if (nr != SYS_fchown) {
            mc->regs[0] = invoke(nr, mc->regs[0], mc->regs[1], mc->regs[2], mc->regs[3], mc->regs[4]);
            return;
        }
    }
    unsigned requested_uid = mc->regs[2], requested_gid = mc->regs[3];
    if (nr == SYS_fchown || nr == SYS_fchownat) {
        int off = nr == SYS_fchown ? 1 : 2;
        const struct identity *who = current_identity();
        unsigned uid = mc->regs[off], gid = mc->regs[off + 1];
        if (nr == SYS_fchown && !who->user.effective) {
            struct stat st;
            if (!invoke(SYS_fstat, mc->regs[0], (long)&st, 0, 0, 0) && set_slave_owner(&st, uid, gid)) {
                mc->regs[0] = 0;
                return;
            }
        }
        if (uid == who->user.saved || (!who->user.effective && uid == account_uid))
            mc->regs[off] = host_uid;
        if (gid == who->group.saved || (!who->user.effective && gid == account_gid))
            mc->regs[off + 1] = host_gid;
        if (off == 1) {
            long fd = mc->regs[0];
            if (directory_name(fd, mapped) >= 0) {
                long rc = prepare_chown(fd, mapped, uid, gid, mc, off, &change);
                if (rc) { mc->regs[0] = rc; return; }
            }
            mc->regs[0] = invoke(SYS_fchown, fd, mc->regs[1], mc->regs[2], 0, 0);
            if (!mc->regs[0] && change.changed)
                mc->regs[0] = store_owner(fd, mapped, change.ids);
            return;
        }
    }
    if (nr == SYS_fstat) {
        long fd = mc->regs[0];
        mc->regs[0] = invoke(SYS_fstat, fd, mc->regs[1], 0, 0, 0);
        if (!mc->regs[0]) {
            struct stat *st = (void *)mc->regs[1];
            int named = (S_ISREG(st->st_mode) || S_ISDIR(st->st_mode)) && directory_name(fd, mapped) >= 0;
            owner(st, fd, named ? mapped : NULL);
            int count = named && S_ISREG(st->st_mode) ? stored_count(mapped) : 0;
            if (count) st->st_nlink = count;
        }
        return;
    }
    if (nr == SYS_connect || nr == SYS_bind) {
        publish_identity();
        const struct sockaddr_un *peer = (const void *)mc->regs[1];
        unsigned long len = mc->regs[2];
        size_t header = offsetof(struct sockaddr_un, sun_path);
        struct sockaddr_un addr = { .sun_family = AF_UNIX };
        if (peer && len > header && len <= sizeof addr && peer->sun_family == AF_UNIX && peer->sun_path[0] == '/') {
            char original[sizeof addr.sun_path + 1];
            for (size_t i = 0; i < len - header; ++i) original[i] = peer->sun_path[i];
            original[len - header] = 0;
            const char *name;
            RESOLVE(name, AT_FDCWD, original, mapped, nr == SYS_connect);
            size_t i = 0;
            while (name[i] && i < sizeof addr.sun_path) { addr.sun_path[i] = name[i]; ++i; }
            if (i == sizeof addr.sun_path) {
                mc->regs[0] = name == mapped ? socket_at_parent(nr, mc->regs[0], mapped)
                                             : invoke(nr, mc->regs[0], (long)peer, len, 0, 0);
                return;
            }
            peer = &addr;
            len = header + i + 1;
        }
        mc->regs[0] = invoke(nr, mc->regs[0], (long)peer, len, 0, 0);
        return;
    }
    if (nr == SYS_symlinkat) {
        const char *name;
        RESOLVE(name, mc->regs[1], (const char *)mc->regs[2], mapped, 0);
        mc->regs[0] = invoke(SYS_symlinkat, mc->regs[0], mc->regs[1], (long)name, 0, 0);
        return;
    }
    if (nr == SYS_inotify_add_watch) {
        const char *name;
        RESOLVE(name, AT_FDCWD, (const char *)mc->regs[1], mapped, !(mc->regs[2] & IN_DONT_FOLLOW));
        mc->regs[0] = invoke(SYS_inotify_add_watch, mc->regs[0], (long)name, mc->regs[2], 0, 0);
        return;
    }
    switch (nr) {
    case SYS_statfs: case SYS_truncate:
    case SYS_getxattr: case SYS_setxattr: case SYS_listxattr: case SYS_removexattr:
    case SYS_lgetxattr: case SYS_lsetxattr: case SYS_llistxattr: case SYS_lremovexattr: {
        int follow = nr != SYS_lgetxattr && nr != SYS_lsetxattr &&
                     nr != SYS_llistxattr && nr != SYS_lremovexattr;
        const struct binding *mount = NULL;
        const char *name = map_name(AT_FDCWD, (const char *)mc->regs[0], mapped, follow, &mount);
        if ((long)name < 0) { mc->regs[0] = (long)name; return; }
        struct link_lock lock = { .store = mount_store(mount), .fd = -1 };
        if (name == mapped && lock.store) {
            int rc = link_data(name, mapped, &lock);
            if (rc < 0) { mc->regs[0] = rc; return; }
        }
        long rc = 0;
        if (nr == SYS_truncate || nr == SYS_setxattr || nr == SYS_lsetxattr ||
            nr == SYS_removexattr || nr == SYS_lremovexattr)
            rc = write_access(-1, name, WRITE_FILE, 0);
        if (nr != SYS_truncate && (nr == SYS_setxattr || nr == SYS_lsetxattr ||
            nr == SYS_removexattr || nr == SYS_lremovexattr) &&
            mc->regs[1] && equals((const char *)mc->regs[1], owner_attr)) {
            char guest[PATH_MAX];
            if (private_name(name, guest)) rc = -EPERM;
        }
        mc->regs[0] = rc ? rc : invoke(nr, (long)name, mc->regs[1], mc->regs[2], mc->regs[3], mc->regs[4]);
        unlock_store(&lock);
        return;
    }
    }
    if (nr == SYS_chdir) {
        const char *name;
        RESOLVE(name, AT_FDCWD, (const char *)mc->regs[0], mapped, 1);
        mc->regs[0] = invoke(SYS_chdir, (long)name, 0, 0, 0, 0);
        return;
    }
    long dir = mc->regs[0];
    if (!mc->regs[1]) {
        mc->regs[0] = invoke(nr, dir, 0, mc->regs[2], mc->regs[3], mc->regs[4]);
        return;
    }
    const char *path = (const char *)mc->regs[1];
    if (nr == SYS_readlinkat && own_executable_link(path)) {
        char *dst = (char *)mc->regs[2];
        size_t n = 0;
        while (n < mc->regs[3] && guest_exe[n]) { dst[n] = guest_exe[n]; n++; }
        mc->regs[0] = n;
        return;
    }
    int follow = 1;
    switch (nr) {
    case SYS_readlinkat: case SYS_renameat: case SYS_renameat2:
    case SYS_unlinkat: case SYS_mknodat:
        follow = 0;
        break;
    case SYS_mkdirat: follow = -1; break;
    case SYS_linkat: follow = mc->regs[4] & AT_SYMLINK_FOLLOW; break;
    case SYS_statx: follow = !(mc->regs[2] & AT_SYMLINK_NOFOLLOW); break;
    case SYS_newfstatat: case SYS_utimensat: case SYS_faccessat2:
        follow = !(mc->regs[3] & AT_SYMLINK_NOFOLLOW);
        break;
    case SYS_fchownat: follow = !(mc->regs[4] & AT_SYMLINK_NOFOLLOW); break;
    case SYS_openat: case SYS_openat2: {
        long flags = mc->regs[2];
        int plain = nr == SYS_openat;
        if (nr == SYS_openat2 && flags && mc->regs[3] >= sizeof(struct open_how)) {
            const struct open_how *how = (const void *)flags;
            // These modes give the kernel its own root. Expanding the path
            // first would change the meaning of both "/" and "..".
            if (how->resolve & (RESOLVE_IN_ROOT | RESOLVE_BENEATH)) {
                mc->regs[0] = invoke(nr, dir, (long)path, flags, mc->regs[3], 0);
                return;
            }
            if (how->resolve & RESOLVE_NO_SYMLINKS) {
                follow = KEEP_SYMLINKS;
                break;
            }
            flags = how->flags;
            plain = !how->resolve;
        }
        follow = !(flags & O_NOFOLLOW) && (flags & (O_CREAT | O_EXCL)) != (O_CREAT | O_EXCL);
        // Only the embedded runtime reads its image here. Keep proc magic links
        // kernel-owned, including no-follow, restricted and non-read opens.
        if (appimage_source[0] && plain && follow && !(flags & (O_ACCMODE | O_PATH | O_CREAT | O_TRUNC)) &&
            equals(path, "/proc/self/exe")) path = appimage_source;
        break;
    }
    }
    if (nr == SYS_linkat || nr == SYS_renameat || nr == SYS_renameat2) {
        two_names(mc, nr, dir, path, mapped, follow);
        return;
    }
    const struct binding *mount = NULL;
    path = map_name(dir, path, mapped, follow, &mount);
    if ((long)path < 0) { mc->regs[0] = (long)path; return; }
    if (nr == SYS_fchownat && !current_identity()->user.effective) {
        struct stat st;
        if (!invoke(SYS_newfstatat, dir, (long)path, (long)&st, mc->regs[4], 0) &&
            set_slave_owner(&st, requested_uid, requested_gid)) {
            mc->regs[0] = 0;
            return;
        }
    }
    if (nr == SYS_readlinkat && mc->regs[3] &&
        (prefix_at(path, "/proc", 5) || (*path != '/' && directory_name(dir, mapped) >= 0 &&
                                        prefix_at(mapped, "/proc", 5)))) {
        read_proc_link(mc, dir, path);
        return;
    }
    if (nr == SYS_unlinkat || nr == SYS_mkdirat || nr == SYS_mknodat) {
        long rc = parent_access(path);
        if (rc) { mc->regs[0] = rc; return; }
    }
    int count = 0;
    int by_fd = !*path && (nr == SYS_statx || nr == SYS_newfstatat || nr == SYS_fchownat || nr == SYS_faccessat2)
            && directory_name(dir, mapped) >= 0;
    if (by_fd) count = stored_count(mapped);
    struct link_lock lock = { .store = mount_store(mount), .fd = -1 };
    if (path == mapped && lock.store) {
        if (nr == SYS_unlinkat && !mc->regs[2]) {
            mc->regs[0] = change_names(lock.store, SYS_unlinkat, path, NULL, 0);
            return;
        }
        if (nr != SYS_unlinkat && nr != SYS_mkdirat && nr != SYS_mknodat)
            count = link_data(path, mapped, &lock);
        if (count < 0) { mc->regs[0] = count; return; }
    }
    long permission = 0;
    if ((nr == SYS_faccessat || nr == SYS_faccessat2) && (mc->regs[2] & W_OK))
        permission = write_access(by_fd ? dir : -1, by_fd ? mapped : path, WRITE_FILE,
                                  nr == SYS_faccessat || !(mc->regs[3] & AT_EACCESS));
    if (nr == SYS_fchmodat || nr == SYS_fchownat)
        permission = write_access(by_fd ? dir : -1, by_fd ? mapped : path, CHANGE_OWNER, 0);
    if (!permission && nr == SYS_fchownat)
        permission = prepare_chown(by_fd ? dir : -1, by_fd ? mapped : path, requested_uid,
                                   requested_gid, mc, 2, &change);
    if (permission) { unlock_store(&lock); mc->regs[0] = permission; return; }
    long result = (nr == SYS_openat || nr == SYS_openat2)
        ? open_owned(&lock, nr, dir, path, mc->regs[2], mc->regs[3], mc->regs[4])
        : invoke_link(&lock, nr, dir, path, mc->regs[2], mc->regs[3], mc->regs[4]);
    // The first link can atomically replace a regular file between
    // readlinkat and the actual open/lstat. Only retry a confirmed alias.
    if (lock.was_file &&
        (((nr == SYS_openat || nr == SYS_openat2) && (result == -ELOOP || result == -ENOENT)) ||
         (nr == SYS_newfstatat && !result && S_ISLNK(((struct stat *)mc->regs[2])->st_mode)) ||
         (nr == SYS_statx && !result && S_ISLNK(((struct statx *)mc->regs[4])->stx_mode)))) {
        count = link_data(path, mapped, &lock);
        if (count < 0) { mc->regs[0] = count; return; }
        if (count) result = invoke_link(&lock, nr, dir, path, mc->regs[2], mc->regs[3], mc->regs[4]);
    }
    unlock_store(&lock);
    mc->regs[0] = result;
    if (!result) {
        const char *name = by_fd ? mapped : path;
        long fd = by_fd ? dir : -1;
        if (nr == SYS_newfstatat) owner((struct stat *)mc->regs[2], fd, name);
        if (nr == SYS_statx) owner_x((struct statx *)mc->regs[4], fd, name);
        if (change.changed) mc->regs[0] = store_owner(fd, name, change.ids);
        if (nr == SYS_mkdirat) {
            char guest[PATH_MAX];
            if (private_name(name, guest)) mc->regs[0] = record_creation(-1, name);
        }
    }
    if (count && !mc->regs[0]) {
        if (nr == SYS_newfstatat) ((struct stat *)mc->regs[2])->st_nlink = count;
        if (nr == SYS_statx) ((struct statx *)mc->regs[4])->stx_nlink = count;
    }
}

static void spawn_dispatch(int sig, siginfo_t *info, void *frame);

static void dispatch(int sig, siginfo_t *info, void *frame, int spawn_stack) {
    mcontext_t *mc = &((ucontext_t *)frame)->uc_mcontext;
    int nr = info->si_syscall;
    if (info->si_code == SYS_SECCOMP && !info->si_errno && semaphores &&
        (nr == SYS_semget || nr == SYS_semctl || nr == SYS_semop || nr == SYS_semtimedop) &&
        session_filters && filter_count(0) == session_filters) {
        mc->regs[0] = semaphore_call(nr, (const unsigned long *)mc->regs);
        return;
    }
    if (info->si_code == SYS_SECCOMP && !info->si_errno && queues &&
        (nr == SYS_msgget || nr == SYS_msgctl || nr == SYS_msgsnd || nr == SYS_msgrcv) &&
        session_filters && filter_count(0) == session_filters) {
        mc->regs[0] = message_call(nr, (const unsigned long *)mc->regs);
        return;
    }
    if (info->si_code == SYS_SECCOMP && !info->si_errno && segments &&
        (nr == SYS_shmget || nr == SYS_shmat || nr == SYS_shmctl || nr == SYS_shmdt) &&
        session_filters && filter_count(0) == session_filters) {
        mc->regs[0] = shared_memory(nr, mc->regs[0], mc->regs[1], mc->regs[2]);
        return;
    }
    // Unsupported host calls can use libc fallbacks, including nested filesystem traps.
    if (info->si_code == SYS_SECCOMP && !info->si_errno &&
        (info->si_syscall == SYS_set_robust_list || info->si_syscall == SYS_rseq ||
         info->si_syscall == SYS_faccessat2 || info->si_syscall == SYS_fchmodat2 ||
         info->si_syscall == SYS_io_uring_setup ||
         // Linux reserves 295..402 in the generic syscall table. An empty
         // slot must fail like sys_ni_syscall, not invoke another ABI.
         (!guest_sys.handler && (nr == SYS_keyctl || nr == SYS_openat2 ||
                                 nr == SYS_get_mempolicy || nr == SYS_futex_waitv ||
                                 (nr >= 295 && nr <= 402)))) &&
        session_filters && filter_count(!guest_sys.handler &&
            (nr == SYS_set_robust_list || nr == SYS_rseq)) == session_filters) {
        mc->regs[0] = -ENOSYS;
        return;
    }
    if (info->si_code != SYS_SECCOMP || info->si_errno != LOCAL_EVENT) {
        struct disposition action = guest_sys;
        if (action.handler == (unsigned long)SIG_IGN && info->si_code != SYS_SECCOMP) return;
        if (action.handler > 1) {
            if (action.flags & SA_RESETHAND) guest_sys.handler = 0;
            unsigned long old, mask = action.mask & ~(1UL << (SIGSYS - 1));
            invoke(SYS_rt_sigprocmask, SIG_BLOCK, (long)&mask, (long)&old, sizeof mask, 0);
            if (action.flags & SA_SIGINFO)
                ((void (*)(int, siginfo_t *, void *))action.handler)(sig, info, frame);
            else
                ((void (*)(int))action.handler)(sig);
            invoke(SYS_rt_sigprocmask, SIG_SETMASK, (long)&old, 0, sizeof old, 0);
            return;
        }
        char message[] = "external SIGSYS nr=0000 data=00000\n";
        unsigned nr = info->si_syscall, tag = info->si_errno;
        for (int i = 22; i >= 19; --i, nr /= 10) message[i] = '0' + nr % 10;
        for (int i = 33; i >= 29; --i, tag /= 10) message[i] = '0' + tag % 10;
        invoke(SYS_write, 2, (long)message, sizeof message - 1, 0, 0);
        // The parent must observe WIFSIGNALED, including after an exec.
        struct disposition fatal = {0};
        long pid = invoke(SYS_getpid, 0, 0, 0, 0, 0);
        long tid = invoke(SYS_gettid, 0, 0, 0, 0, 0);
        if (!invoke(SYS_rt_sigaction, sig, (long)&fatal, 0, sizeof fatal.mask, 0))
            invoke(SYS_tgkill, pid, tid, sig, 0, 0);
        invoke(SYS_exit_group, 128 + sig, 0, 0, 0, 0);
        return;
    }
    if (info->si_syscall == SYS_prctl) {
        long rc = invoke(SYS_prctl, mc->regs[0], mc->regs[1], mc->regs[2], mc->regs[3], mc->regs[4]);
        if (!rc && mc->regs[0] == PR_SET_NO_NEW_PRIVS) {
            struct identity next = *current_identity();
            next.no_new_privs = 1;
            rc = set_identity(&next);
        }
        mc->regs[0] = rc;
        return;
    }
    long id_result = credential(info->si_syscall, mc->regs[0], mc->regs[1], mc->regs[2]);
    if (id_result != -ENOSYS) {
        if (id_result == 0 && (info->si_syscall == SYS_setresuid || info->si_syscall == SYS_setresgid ||
                info->si_syscall == SYS_setuid || info->si_syscall == SYS_setgid ||
                info->si_syscall == SYS_setreuid || info->si_syscall == SYS_setregid)) publish_identity();
        mc->regs[0] = id_result;
        return;
    }
    if (info->si_syscall == SYS_socket) {
        int domain = mc->regs[0], protocol = mc->regs[2];
        long result = invoke(SYS_socket, domain, mc->regs[1], protocol, 0, 0);
        // Match the existing Guest root ABI for unavailable kernel audit.
        if (domain == AF_NETLINK && protocol == NETLINK_AUDIT && !current_identity()->user.effective &&
                (result == -EPERM || result == -EACCES))
            result = -EPROTONOSUPPORT;
        mc->regs[0] = result;
        return;
    }
    if (info->si_syscall == SYS_sendmsg) {
        mc->regs[0] = send_message(mc->regs[0], (const void *)mc->regs[1], mc->regs[2]);
        return;
    }
    if (info->si_syscall == SYS_getsockopt) {
        mc->regs[0] = peer_option(mc->regs[0], mc->regs[1], mc->regs[2], mc->regs[3], mc->regs[4]);
        return;
    }
    if (info->si_syscall == SYS_accept) {
        mc->regs[0] = invoke(SYS_accept4, mc->regs[0], mc->regs[1], mc->regs[2], 0, 0);
        return;
    }
    if (info->si_syscall == SYS_ioctl) {
        mc->regs[0] = terminal(mc->regs[0], mc->regs[1], (struct termios2 *)mc->regs[2]);
        return;
    }
    if (info->si_syscall == SYS_rt_sigaction) {
        // posix_spawn resets caught signals before exec. The runtime's
        // handler is not a Guest-installed disposition.
        const struct disposition *next = (const void *)mc->regs[1];
        struct disposition *previous = (void *)mc->regs[2];
        if (mc->regs[0] != SIGSYS) {
            mc->regs[0] = set_action(mc->regs[0], next, previous, mc->regs[3]);
            return;
        }
        struct disposition saved = guest_sys;
        // Go registers SIGSYS on a per-thread alternate stack. Even the
        // kernel's arm64 signal frame can overwrite a 2 KiB goroutine stack
        // before dispatch starts. Mirror only the requested stack policy;
        // the runtime still owns the actual entry point, mask and restorer.
        struct disposition adjusted = runtime_sys;
        long replacement = 0;
        if (next && mc->regs[3] == sizeof adjusted.mask) {
            unsigned long before = saved.handler > 1 ? saved.flags & SA_ONSTACK : 0;
            unsigned long after = next->handler > 1 ? next->flags & SA_ONSTACK : 0;
            if (before != after) {
                adjusted.flags |= after;
                replacement = (long)&adjusted;
            }
        }
        long rc = invoke(SYS_rt_sigaction, SIGSYS, replacement, 0, mc->regs[3], 0);
        if (!rc && next) guest_sys = *next;
        if (!rc && previous) *previous = saved;
        mc->regs[0] = rc;
        return;
    }
    if (info->si_syscall == SYS_rt_sigprocmask) {
        // The loader owns synchronous SIGSYS. glibc temporarily blocks all
        // signals around thread creation. Preserve the other mask bits in
        // the return frame so rt_sigreturn does not undo the kernel change.
        ucontext_t *context = frame;
        unsigned long set, ptr = mc->regs[1];
        if (ptr && mc->regs[3] == sizeof set) {
            set = *(const unsigned long *)ptr & ~SYS_BIT;
            ptr = (unsigned long)&set;
        }
        mc->regs[0] = invoke(SYS_rt_sigprocmask, mc->regs[0], ptr, mc->regs[2], mc->regs[3], 0);
        if (!mc->regs[0] && ptr)
            invoke(SYS_rt_sigprocmask, SIG_SETMASK, 0, (long)&context->uc_sigmask, sizeof set, 0);
        return;
    }
    if (nr == SYS_clone3 || nr == SYS_clone) {
        const struct clone_args *args = (const void *)mc->regs[0];
        unsigned long flags = nr == SYS_clone ? mc->regs[0] : args ? args->flags : 0;
        unsigned long shared = CLONE_VM | CLONE_VFORK;
        int spawn = (flags & (shared | CLONE_SIGHAND)) == shared &&
                    (nr == SYS_clone ? mc->regs[1] : args->stack);
        if (spawn) {
            long addr = invoke(SYS_mmap, 0, SPAWN_BYTES, PROT_READ | PROT_WRITE,
                               MAP_PRIVATE | MAP_ANONYMOUS, -1);
            if (addr < 0) {
                mc->regs[0] = addr;
                return;
            }
            struct spawn_area *area = (void *)addr;
            area->saved_x15 = mc->regs[15];
            area->stack = (stack_t){ .ss_sp = area + 1, .ss_size = SPAWN_BYTES - sizeof *area };
            area->action = runtime_sys;
            // The suspended parent already owns and reclaims this dedicated stack.
            area->action.handler = (unsigned long)spawn_dispatch;
            area->action.flags |= SA_ONSTACK;
            mc->regs[15] = addr;
        }
        mc->regs[17] = (unsigned long)current_identity();
        mc->regs[16] = mc->pc;
        mc->pc = (unsigned long)(spawn ? spawn_entry : nr == SYS_clone3 && (flags & CLONE_CLEAR_SIGHAND)
                                 ? clone_clear_entry : clone_entry);
        return;
    }
    if (info->si_syscall == SYS_execve) {
        mc->regs[0] = execute((const char *)mc->regs[0], (char *const *)mc->regs[1], mc->regs[2], spawn_stack);
        return;
    }
    if (info->si_syscall == SYS_getcwd) {
        mc->regs[0] = working_directory((char *)mc->regs[0], mc->regs[1]);
        return;
    }
    file_call(mc, nr);
}

static void spawn_dispatch(int sig, siginfo_t *info, void *frame) {
    dispatch(sig, info, frame, 1);
}

// Idle slots are a cache, not a limit on simultaneous calls. No thread-local
// state: a nested trap must never borrow the interrupted call's stack.
enum { WORK_BYTES = 128 * 1024, IDLE_STACKS = 8 };
static long idle_stacks[IDLE_STACKS];

static long take_stack(void) {
    for (int i = 0; i < IDLE_STACKS; ++i) {
        long addr = __atomic_exchange_n(&idle_stacks[i], 0, __ATOMIC_ACQUIRE);
        if (addr) return addr;
    }
    return invoke(SYS_mmap, 0, WORK_BYTES, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1);
}

static void put_stack(long addr) {
    for (int i = 0; i < IDLE_STACKS; ++i) {
        long empty = 0;
        if (__atomic_compare_exchange_n(&idle_stacks[i], &empty, addr, 0, __ATOMIC_RELEASE, __ATOMIC_RELAXED))
            return;
    }
    invoke(SYS_munmap, addr, WORK_BYTES, 0, 0, 0);
}

__attribute__((used, noinline)) static void work_dispatch(int sig, siginfo_t *info, ucontext_t *ctx,
                                                         const unsigned long *mask) {
    if (mask) {
        // SP has left the alternate stack. A subsequent SA_ONSTACK delivery
        // would otherwise restart at its top and overwrite the live frame.
        // rt_sigreturn restores uc_stack from the untouched original frame.
        stack_t off = { .ss_flags = SS_DISABLE };
        long rc = invoke(SYS_sigaltstack, (long)&off, 0, 0, 0, 0);
        if (rc < 0) {
            ctx->uc_mcontext.regs[0] = rc;
            return;
        }
        rc = invoke(SYS_rt_sigprocmask, SIG_SETMASK, (long)mask, 0, sizeof *mask, 0);
        if (rc < 0) {
            ctx->uc_mcontext.regs[0] = rc;
            return;
        }
    }
    dispatch(sig, info, ctx, 0);
}

// AAPCS64: x19 survives the C call. Keep the old frame and LR on the
// incoming stack, and restore SP before publishing the work stack for reuse.
__attribute__((naked)) static void call_on_stack(int sig, siginfo_t *info, ucontext_t *ctx, const unsigned long *mask, long top) {
    asm volatile(
        "stp x19, x30, [sp, #-16]!\n"
        "mov x19, sp\n"
        "mov sp, x4\n"
        "bl work_dispatch\n"
        "mov sp, x19\n"
        "ldp x19, x30, [sp], #16\n"
        "ret");
}

static void signal_entry(int sig, siginfo_t *info, void *frame) {
    ucontext_t *ctx = frame;
    // Guest handlers and signal/clone bookkeeping stay on the kernel-selected stack.
    if (info->si_code != SYS_SECCOMP || info->si_errno != LOCAL_EVENT ||
        info->si_syscall == SYS_rt_sigaction || info->si_syscall == SYS_rt_sigprocmask ||
        info->si_syscall == SYS_clone || info->si_syscall == SYS_clone3) {
        dispatch(sig, info, frame, 0);
        return;
    }
    long addr = take_stack();
    if (addr < 0) {
        ctx->uc_mcontext.regs[0] = addr;
        return;
    }
    unsigned long previous, blocked = ~0UL;
    int on_alt = (unsigned long)frame - (unsigned long)ctx->uc_stack.ss_sp < ctx->uc_stack.ss_size;
    if (on_alt) {
        long rc = invoke(SYS_rt_sigprocmask, SIG_BLOCK, (long)&blocked, (long)&previous, sizeof previous, 0);
        if (rc < 0) {
            put_stack(addr);
            ctx->uc_mcontext.regs[0] = rc;
            return;
        }
    }
    call_on_stack(sig, info, ctx, on_alt ? &previous : NULL, addr + WORK_BYTES);
    put_stack(addr);
}

#define FIELD(name) BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, name))
#define PASS BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW)
#define WATCH(nr) BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SYS_##nr, 0, 1), \
    BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRAP | LOCAL_EVENT)

void install_dispatch(int root, const char *exe, int inherited, int image_fd) {
    guest_exe = exe;
    if (image_fd >= 0) snprintf(appimage_source, sizeof appimage_source, "/proc/self/fd/%d", image_fd);
    close(root);
    struct sigaction action = { .sa_sigaction = signal_entry, .sa_flags = SA_SIGINFO | SA_NODEFER };
    if (invoke(SYS_rt_sigaction, SIGSYS, 0, (long)&guest_sys, sizeof(unsigned long), 0)
            || sigaction(SIGSYS, &action, NULL)
            || invoke(SYS_rt_sigaction, SIGSYS, 0, (long)&runtime_sys, sizeof(unsigned long), 0)) {
        perror("signal");
        exit(1);
    }
    if (inherited) return;
    // Start the Linux session without Android's thread-local blocked
    // signals. A guest exec above keeps the Linux caller's own mask.
    unsigned long empty = 0;
    long mask_result = invoke(SYS_rt_sigprocmask, SIG_SETMASK, (long)&empty, 0, sizeof empty, 0);
    if (mask_result < 0) {
        errno = -mask_result;
        perror("signal mask");
        exit(1);
    }
    session_leader = invoke(SYS_getpid, 0, 0, 0, 0, 0);
    unsigned filters = filter_count(0);
    session_filters = filters ? filters + 1 : 0;
    // exec retains the filter. The static loader owns the same RX span
    // during child startup, before it can reinstall the signal handler.
    Elf64_Phdr *ph = (Elf64_Phdr *)getauxval(AT_PHDR);
    unsigned long start = 0, end = 0;
    for (size_t i = 0; i < getauxval(AT_PHNUM); ++i) {
        if (ph[i].p_type == PT_LOAD && (ph[i].p_flags & PF_X)) {
            start = ph[i].p_vaddr;
            end = start + ph[i].p_memsz;
        }
    }
    struct sock_filter code[] = {
        BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, instruction_pointer) + 4),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, start >> 32, 0, 4),
        FIELD(instruction_pointer),
        BPF_JUMP(BPF_JMP | BPF_JGT | BPF_K, (unsigned)start, 0, 2),
        BPF_JUMP(BPF_JMP | BPF_JGT | BPF_K, (unsigned)end, 1, 0), PASS,
        FIELD(nr),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SYS_prctl, 0, 4),
        FIELD(args[0]),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, PR_SET_NO_NEW_PRIVS, 0, 1),
        BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRAP | LOCAL_EVENT), PASS,
        WATCH(execve), WATCH(clone), WATCH(clone3),
        WATCH(linkat), WATCH(mknodat), WATCH(symlinkat), WATCH(inotify_add_watch), WATCH(statfs), WATCH(truncate),
        WATCH(fsetxattr), WATCH(fremovexattr), WATCH(getxattr), WATCH(setxattr), WATCH(listxattr), WATCH(removexattr),
        WATCH(lgetxattr), WATCH(lsetxattr), WATCH(llistxattr), WATCH(lremovexattr),
        WATCH(socket), WATCH(sendmsg), WATCH(getsockopt), WATCH(accept), WATCH(connect), WATCH(bind), WATCH(getcwd), WATCH(chdir), WATCH(mkdirat), WATCH(unlinkat),
        WATCH(renameat), WATCH(renameat2), WATCH(fchmodat), WATCH(fchmod), WATCH(fchown), WATCH(fchownat), WATCH(utimensat),
        WATCH(rt_sigprocmask), WATCH(openat), WATCH(fstat), WATCH(newfstatat), WATCH(statx), WATCH(readlinkat),
        WATCH(faccessat), WATCH(faccessat2), WATCH(openat2),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SYS_ioctl, 0, 7),
        FIELD(args[1]),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, TCGETS2, 4, 0),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, TCSETS2, 3, 0),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, TCSETSW2, 2, 0),
        BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, TCSETSF2, 1, 0),
        PASS,
        BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRAP | LOCAL_EVENT),
        WATCH(rt_sigaction),
        WATCH(getuid), WATCH(geteuid), WATCH(getgid), WATCH(getegid), WATCH(getresuid), WATCH(getresgid),
        WATCH(setuid), WATCH(setgid), WATCH(setresuid), WATCH(setresgid), WATCH(setreuid), WATCH(setregid),
        WATCH(setfsuid), WATCH(setfsgid), WATCH(getgroups), WATCH(setgroups),
        PASS
    };
    struct sock_fprog filter = { .len = sizeof code / sizeof code[0], .filter = code };
    if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) ||
        prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &filter)) {
        perror("dispatch");
        exit(1);
    }
}
