// Each participant holds a kernel record lock on its PID slot.
// This survives dump restrictions and disappears on process exit.
#include <sys/mman.h>
#include <stdint.h>
static uint64_t *peer_ids;
static char peer_file[PATH_MAX];
static int peer_fd = -1;
static struct stat peer_backing;

// The guest may have closed any of its standard streams before exec.
// Move the table before acquiring a record lock: closing any descriptor
// referring to the file would release the process's locks on it.
static long open_table(const char *path, int flags) {
    long fd = invoke(SYS_openat, AT_FDCWD, (long)path, O_RDWR | O_CLOEXEC | flags, 0600, 0);
    if (fd < 0 || fd > STDERR_FILENO) return fd;
    long moved = invoke(SYS_fcntl, fd, F_DUPFD_CLOEXEC, STDERR_FILENO + 1, 0, 0);
    invoke(SYS_close, fd, 0, 0, 0, 0);
    return moved;
}

static int same_table(int fd) {
    struct stat st;
    return !invoke(SYS_fstat, fd, (long)&st, 0, 0, 0) &&
            st.st_ino == peer_backing.st_ino && st.st_dev == peer_backing.st_dev;
}

static int session_fd(void) {
    if (same_table(peer_fd)) return peer_fd;
    long fd = open_table(peer_file, 0);
    if (fd < 0) return -1;
    if (!same_table(fd)) {
        invoke(SYS_close, fd, 0, 0, 0, 0);
        return -1;
    }
    return peer_fd = fd;
}

static void publish_identity(void) {
    if (!peer_ids) return;
    long pid = invoke(SYS_getpid, 0, 0, 0, 0, 0);
    struct flock lock = { .l_type = F_WRLCK, .l_whence = SEEK_SET, .l_start = pid, .l_len = 1 };
    if (!invoke(SYS_fcntl, session_fd(), F_SETLK, (long)&lock, 0, 0)) {
        const struct identity *who = current_identity();
        uint64_t pair = ((uint64_t)who->user.effective << 32) | who->group.effective;
        __atomic_store_n(peer_ids + pid, pair, __ATOMIC_RELEASE);
    }
}

int attach_peers(const char *source, int leader) {
    if (!source || !*source) return 0;
    const size_t table_size = (1u << 22) * sizeof *peer_ids;
    const size_t pts_offset = (table_size + sizeof *segments + sizeof *queues + sizeof *semaphores + 15) & ~15UL;
    const size_t bytes = pts_offset + sizeof *pty_owners;
    int fd = open_table(source, leader ? O_CREAT | O_TRUNC : 0);
    if (fd < 0) { errno = -fd; return -1; }
    if (leader && ftruncate(fd, bytes)) return -1;
    snprintf(peer_file, sizeof peer_file, "%s", source);
    peer_ids = mmap(NULL, bytes, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if (peer_ids == MAP_FAILED || fstat(fd, &peer_backing)) return -1;
    segments = (struct segment_table *)((char *)peer_ids + table_size);
    queues = (struct queue_table *)(segments + 1);
    semaphores = (struct semaphore_table *)(queues + 1);
    struct stat pts;
    if (!stat("/dev/pts", &pts)) {
        pts_device = pts.st_dev;
        pty_owners = (struct pty_table *)((char *)peer_ids + pts_offset);
    }
    snprintf(shm_dir, sizeof shm_dir, "%s.shm", source);
    page_bytes = getauxval(AT_PAGESZ);
    if (leader && mkdir(shm_dir, 0700) && errno != EEXIST) return -1;
    peer_fd = fd;
    publish_identity();
    return 0;
}

static long peer_option(long fd, long level, long option, long value, long length) {
    socklen_t size = length ? *(socklen_t *)length : 0;
    long rc = invoke(SYS_getsockopt, fd, level, option, value, length);
    if (rc || !peer_ids || level != SOL_SOCKET || option != SO_PEERCRED || size < sizeof(struct ucred)) return rc;
    struct ucred *peer = (void *)value;
    if (peer->pid <= 0 || peer->uid != host_uid) return rc;
    struct flock lock = { .l_type = F_WRLCK, .l_whence = SEEK_SET, .l_start = peer->pid, .l_len = 1 };
    if (peer->pid != invoke(SYS_getpid, 0, 0, 0, 0, 0) &&
            (invoke(SYS_fcntl, session_fd(), F_GETLK, (long)&lock, 0, 0) ||
             lock.l_type != F_WRLCK || lock.l_pid != peer->pid)) return rc;
    uint64_t pair = __atomic_load_n(peer_ids + peer->pid, __ATOMIC_ACQUIRE);
    peer->uid = pair >> 32;
    peer->gid = (unsigned)pair;
    return rc;
}

// Only translate a sender's own credentials. The kernel still authenticates
// the PID and host IDs. Ancillary data, including passed fds, stays intact.
static long send_message(long fd, const struct msghdr *msg, long flags) {
    if (!msg || !msg->msg_control || msg->msg_controllen < CMSG_LEN(sizeof(struct ucred)))
        return invoke(SYS_sendmsg, fd, (long)msg, flags, 0, 0);
    struct msghdr local = *msg;
    size_t next = 0;
    while (next + sizeof(struct cmsghdr) <= msg->msg_controllen) {
        size_t pos = next;
        const struct cmsghdr *c = (const void *)((const char *)msg->msg_control + pos);
        if (c->cmsg_len < sizeof *c || c->cmsg_len > msg->msg_controllen - pos) break;
        next += CMSG_ALIGN(c->cmsg_len);
        if (c->cmsg_level != SOL_SOCKET || c->cmsg_type != SCM_CREDENTIALS ||
                c->cmsg_len != CMSG_LEN(sizeof(struct ucred))) continue;
        const struct identity *who = current_identity();
        const struct ucred *from = (const void *)CMSG_DATA(c);
        if (from->pid != invoke(SYS_getpid, 0, 0, 0, 0, 0) ||
                (from->uid != who->user.real && from->uid != who->user.effective) ||
                (from->gid != who->group.real && from->gid != who->group.effective)) continue;
        union { struct cmsghdr hdr; unsigned char bytes[CMSG_SPACE(sizeof(struct ucred))]; } small;
        size_t len = msg->msg_controllen;
        unsigned char *buf = small.bytes;
        if (len > sizeof small.bytes) {
            // Anonymous private scratch for mixed control messages.
            long addr = invoke(SYS_mmap, 0, len, PROT_READ | PROT_WRITE, MAP_ANONYMOUS | MAP_PRIVATE, -1);
            if (addr < 0) return addr;
            buf = (void *)addr;
        }
        for (size_t i = 0; i < len; ++i) buf[i] = ((const unsigned char *)msg->msg_control)[i];
        struct ucred *translated = (void *)CMSG_DATA((struct cmsghdr *)(buf + pos));
        translated->uid = host_uid;
        translated->gid = host_gid;
        local.msg_control = buf;
        long rc = invoke(SYS_sendmsg, fd, (long)&local, flags, 0, 0);
        if (buf != small.bytes) invoke(SYS_munmap, (long)buf, len, 0, 0, 0);
        return rc;
    }
    return invoke(SYS_sendmsg, fd, (long)msg, flags, 0, 0);
}
