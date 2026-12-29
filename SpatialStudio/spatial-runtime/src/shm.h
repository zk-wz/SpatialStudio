// Session-private System V shared memory. Kernel mappings retain the data
// after IPC_RMID, including mappings inherited by fork.
#include <sys/shm.h>
#include <sys/mman.h>
#include <time.h>

enum { SEGMENTS = 4096 };
struct segment { struct shmid_ds info; int id; unsigned slots; };
struct segment_table { unsigned next; struct segment slots[SEGMENTS]; };
static struct segment_table *segments;
static char shm_dir[PATH_MAX];
static struct attachment { long address; unsigned long size; int id; } attached[SEGMENTS];

static unsigned long page_bytes;

static unsigned query_thread_filters(void);

static unsigned filter_count(int registration) {
    char status[4096];
    long fd = invoke(SYS_openat, AT_FDCWD, (long)"/proc/thread-self/status", O_RDONLY | O_CLOEXEC, 0, 0);
    if (fd == -EACCES && registration) return query_thread_filters();
    if (fd < 0) return 0;
    long n = invoke(SYS_read, fd, (long)status, sizeof status - 1, 0, 0);
    invoke(SYS_close, fd, 0, 0, 0, 0);
    if (n < 0) return 0;
    status[n] = 0;
    const char field[] = "\nSeccomp_filters:\t";
    for (long i = 0; i + (long)sizeof field <= n; ++i) {
        if (status[i] != '\n') continue;
        size_t j = 1;
        while (j < sizeof field - 1 && status[i+j] == field[j]) ++j;
        if (j == sizeof field - 1) {
            const char *value = status + i + j;
            return parse_id(&value);
        }
    }
    return 0;
}

static long seconds_now(void) {
    struct timespec ts;
    return invoke(SYS_clock_gettime, CLOCK_REALTIME, (long)&ts, 0, 0, 0) ? 0 : ts.tv_sec;
}

static struct ipc_perm ipc_owner(int key, int flags) {
    const struct identity *who = current_identity();
    return (struct ipc_perm){
        .__key = key, .uid = who->user.effective, .cuid = who->user.effective,
        .gid = who->group.effective, .cgid = who->group.effective, .mode = flags & 0777
    };
}

static int can_control(const struct ipc_perm *p) {
    unsigned uid = current_identity()->user.effective;
    return !uid || p->uid == uid || p->cuid == uid;
}

static int permits(const struct ipc_perm *p, int bits) {
    const struct identity *who = current_identity();
    if (!who->user.effective) return 1;
    int group = p->gid == who->group.effective || p->cgid == who->group.effective;
    for (unsigned i = 0; i < who->count && !group; ++i)
        group = p->gid == who->groups[i] || p->cgid == who->groups[i];
    int owner = p->uid == who->user.effective || p->cuid == who->user.effective;
    return ((p->mode >> (owner ? 6 : group ? 3 : 0)) & bits) == (unsigned)bits;
}

static void segment_name(char *name, int id) {
    write_id(name, id)[-1] = 0;
}

// Each mmap retains the open file description even after close(fd). A
// separate byte per shmat lets us observe final unmap, including process
// death, without retaining a descriptor in the Linux application's table.
static long mapping_slots(struct segment *s, int fd, int claim) {
    unsigned count = 0, high = 0, free_slot = s->slots;
    for (unsigned i = 0; i < s->slots; ++i) {
        struct flock lock = { .l_type = F_WRLCK, .l_whence = SEEK_SET, .l_start = i, .l_len = 1 };
        long rc = invoke(SYS_fcntl, fd, F_OFD_GETLK, (long)&lock, 0, 0);
        if (rc < 0) return rc;
        if (lock.l_type == F_UNLCK) {
            if (free_slot == s->slots) free_slot = i;
        } else {
            ++count;
            high = i + 1;
        }
    }
    s->slots = high;
    s->info.shm_nattch = count;
    if (!claim) return 0;
    struct flock lock = { .l_type = F_RDLCK, .l_whence = SEEK_SET, .l_start = free_slot, .l_len = 1 };
    long rc = invoke(SYS_fcntl, fd, F_OFD_SETLK, (long)&lock, 0, 0);
    if (!rc && free_slot >= high) s->slots = free_slot + 1;
    return rc;
}

static long refresh_segment(int dir, struct segment *s) {
    char name[16];
    segment_name(name, s->id);
    long fd = invoke(SYS_openat, dir, (long)name, O_RDONLY | O_CLOEXEC, 0, 0);
    if (fd < 0) return fd;
    long rc = mapping_slots(s, fd, 0);
    invoke(SYS_close, fd, 0, 0, 0, 0);
    if (rc || s->info.shm_nattch || !(s->info.shm_perm.mode & SHM_DEST)) return rc;
    rc = invoke(SYS_unlinkat, dir, (long)name, 0, 0, 0);
    if (!rc) s->id = 0;
    return rc;
}

static long obtain_segment(int dir, int key, unsigned long size, int flags) {
    if (key != IPC_PRIVATE) {
        for (unsigned i = 0; i < SEGMENTS; ++i) {
            struct segment *s = &segments->slots[i];
            if (!s->id || s->info.shm_perm.__key != key) continue;
            if ((flags & (IPC_CREAT | IPC_EXCL)) == (IPC_CREAT | IPC_EXCL)) return -EEXIST;
            if (size > s->info.shm_segsz) return -EINVAL;
            if (!permits(&s->info.shm_perm, (flags | flags >> 3 | flags >> 6) & 7)) return -EACCES;
            return s->id;
        }
        if (!(flags & IPC_CREAT)) return -ENOENT;
    }
    if (!size || size > LONG_MAX - page_bytes) return -EINVAL;
    for (unsigned i = 0; i < SEGMENTS; ++i) {
        int id = (segments->next++ % INT_MAX) + 1;
        struct segment *s = &segments->slots[id % SEGMENTS];
        if (s->id && (s->info.shm_perm.mode & SHM_DEST)) {
            long rc = refresh_segment(dir, s);
            if (rc) return rc;
        }
        if (s->id) continue;
        char name[16];
        segment_name(name, id);
        long fd = invoke(SYS_openat, dir, (long)name, O_CREAT | O_EXCL | O_RDWR | O_CLOEXEC, 0600, 0);
        if (fd < 0) return fd;
        long result = invoke(SYS_ftruncate, fd, size, 0, 0, 0);
        invoke(SYS_close, fd, 0, 0, 0, 0);
        if (result < 0) {
            invoke(SYS_unlinkat, dir, (long)name, 0, 0, 0);
            return result;
        }
        s->info = (struct shmid_ds){
            .shm_perm = ipc_owner(key, flags),
            .shm_segsz = size, .shm_ctime = seconds_now(), .shm_cpid = invoke(SYS_getpid, 0, 0, 0, 0, 0)
        };
        s->id = id;
        return id;
    }
    return -ENOSPC;
}

static long segment_operation(int dir, int nr, long a, long b, long c) {
    if (nr == SYS_shmget) return obtain_segment(dir, a, b, c);
    if (nr == SYS_shmdt) {
        for (unsigned i = 0; i < SEGMENTS; ++i) {
            struct attachment *m = attached + i;
            if (!m->id || m->address != a) continue;
            long rc = invoke(SYS_munmap, a, m->size, 0, 0, 0);
            if (rc) return rc;
            struct segment *s = &segments->slots[m->id % SEGMENTS];
            int attached_id = m->id;
            m->id = 0;
            if (s->id == attached_id) {
                s->info.shm_dtime = seconds_now();
                s->info.shm_lpid = invoke(SYS_getpid, 0, 0, 0, 0, 0);
                // munmap is committed. A failed reap can be retried by
                // IPC_STAT or slot reuse without reporting a false failure.
                if (s->info.shm_perm.mode & SHM_DEST) refresh_segment(dir, s);
            }
            return 0;
        }
        return -EINVAL;
    }
    int id = a;
    if (id <= 0) return -EINVAL;
    struct segment *s = &segments->slots[id % SEGMENTS];
    if (s->id != id) return -EINVAL;
    if ((nr == SYS_shmctl && b == IPC_STAT) || (s->info.shm_perm.mode & SHM_DEST)) {
        long rc = refresh_segment(dir, s);
        if (rc) return rc;
        if (!s->id) return -EINVAL;
    }
    char name[16];
    segment_name(name, id);
    struct ipc_perm *p = &s->info.shm_perm;
    if (nr == SYS_shmat) {
        int ro = c & SHM_RDONLY;
        if (!permits(p, ro ? 4 : 6)) return -EACCES;
        if (c & ~(SHM_RDONLY | SHM_RND)) return -EOPNOTSUPP;
        if (c & SHM_RND) b &= ~(page_bytes - 1);
        unsigned i = 0;
        while (i < SEGMENTS && attached[i].id) ++i;
        if (i == SEGMENTS) return -ENOMEM;
        long fd = invoke(SYS_openat, dir, (long)name, O_CLOEXEC | (ro ? O_RDONLY : O_RDWR), 0, 0);
        if (fd < 0) return fd;
        long rc = mapping_slots(s, fd, 1);
        if (rc) {
            invoke(SYS_close, fd, 0, 0, 0, 0);
            return rc;
        }
        long addr = invoke(SYS_mmap, b, s->info.shm_segsz, ro ? PROT_READ : PROT_READ | PROT_WRITE,
                           MAP_SHARED | (b ? MAP_FIXED_NOREPLACE : 0), fd);
        invoke(SYS_close, fd, 0, 0, 0, 0);
        if (addr < 0) return addr;
        attached[i] = (struct attachment){ addr, s->info.shm_segsz, id };
        ++s->info.shm_nattch;
        s->info.shm_atime = seconds_now();
        s->info.shm_lpid = invoke(SYS_getpid, 0, 0, 0, 0, 0);
        return addr;
    }
    if (b == IPC_STAT) {
        if (!permits(p, 4)) return -EACCES;
        if (!c) return -EFAULT;
        *(struct shmid_ds *)c = s->info;
        return 0;
    }
    if (b != IPC_RMID && b != IPC_SET) return -EINVAL;
    if (!can_control(p)) return -EPERM;
    if (b == IPC_SET) {
        if (!c) return -EFAULT;
        const struct ipc_perm *src = &((const struct shmid_ds *)c)->shm_perm;
        p->uid = src->uid;
        p->gid = src->gid;
        p->mode = (p->mode & SHM_DEST) | (src->mode & 0777);
        s->info.shm_ctime = seconds_now();
        return 0;
    }
    struct ipc_perm old = *p;
    p->__key = IPC_PRIVATE;
    p->mode |= SHM_DEST;
    long rc = refresh_segment(dir, s);
    if (rc) *p = old;
    return rc;
}

static __attribute__((noinline)) long shared_memory(int nr, long a, long b, long c) {
    long dir = invoke(SYS_openat, AT_FDCWD, (long)shm_dir, O_DIRECTORY | O_CLOEXEC, 0, 0);
    if (dir < 0) return dir;
    long result = invoke(SYS_flock, dir, LOCK_EX, 0, 0, 0);
    if (!result) result = segment_operation(dir, nr, a, b, c);
    invoke(SYS_close, dir, 0, 0, 0, 0);
    return result;
}
