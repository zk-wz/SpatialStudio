// System V messages. Metadata and wait words live in the session mapping.
// Each live queue has its own data file, removed by IPC_RMID or session exit.
#include <sys/msg.h>
#include <linux/futex.h>

enum { QUEUES = 32000, MESSAGE_BYTES = 8192, QUEUE_BYTES = 16384, COPY_MESSAGE = 040000 };
struct queue_slot { struct msqid_ds info; int id; unsigned change; };
struct queue_table { unsigned next, used; struct queue_slot slot[QUEUES]; };
static struct queue_table *queues;
struct __attribute__((packed)) record { long type; unsigned length; unsigned char body[]; };
struct message { long type; unsigned char body[]; };

static void queue_name(char *name, int id) {
    name[0] = 'q';
    write_id(name + 1, id)[-1] = 0;
}

static long create_queue(int dir, int key, int flags) {
    if (key != IPC_PRIVATE) {
        for (unsigned i = 0; i < queues->used; ++i) {
            struct queue_slot *slot = queues->slot + i;
            if (!slot->id || slot->info.msg_perm.__key != key) continue;
            if ((flags & IPC_CREAT) && (flags & IPC_EXCL)) return -EEXIST;
            if (!permits(&slot->info.msg_perm, (flags | flags >> 3 | flags >> 6) & 7)) return -EACCES;
            return slot->id;
        }
        if (!(flags & IPC_CREAT)) return -ENOENT;
    }
    for (unsigned i = 0; i < QUEUES; ++i) {
        int id = (queues->next++ % INT_MAX) + 1;
        unsigned index = (id - 1) % QUEUES;
        struct queue_slot *slot = queues->slot + index;
        if (slot->id) continue;
        char name[16];
        queue_name(name, id);
        long fd = invoke(SYS_openat, dir, (long)name, O_CREAT | O_EXCL | O_RDWR | O_CLOEXEC, 0600, 0);
        if (fd < 0) return fd;
        invoke(SYS_close, fd, 0, 0, 0, 0);
        if (index >= queues->used) queues->used = index + 1;
        slot->info = (struct msqid_ds){
            .msg_perm = ipc_owner(key, flags),
            .msg_qbytes = QUEUE_BYTES, .msg_ctime = seconds_now()
        };
        slot->id = id;
        return id;
    }
    return -ENOSPC;
}

static long control_queue(int dir, struct queue_slot *slot, int op, struct msqid_ds *arg) {
    struct msqid_ds *info = &slot->info;
    struct ipc_perm *perm = &info->msg_perm;
    if (op == IPC_STAT) {
        if (!permits(perm, 4)) return -EACCES;
        if (!arg) return -EFAULT;
        *arg = *info;
        return 0;
    }
    if (op != IPC_RMID && op != IPC_SET) return -EINVAL;
    if (!can_control(perm)) return -EPERM;
    if (op == IPC_SET) {
        if (!arg) return -EFAULT;
        if (current_identity()->user.effective && arg->msg_qbytes > QUEUE_BYTES) return -EPERM;
        perm->uid = arg->msg_perm.uid;
        perm->gid = arg->msg_perm.gid;
        perm->mode = arg->msg_perm.mode & 0777;
        info->msg_qbytes = arg->msg_qbytes;
        info->msg_ctime = seconds_now();
        return 0;
    }
    char name[16];
    queue_name(name, slot->id);
    long rc = invoke(SYS_unlinkat, dir, (long)name, 0, 0, 0);
    if (!rc) slot->id = 0;
    return rc;
}

// Negative selectors choose the oldest record of the lowest eligible type.
static struct record *select_record(unsigned char *data, size_t used, long type, int flags) {
    struct record *best = NULL;
    long index = 0;
    for (size_t pos = 0; pos < used;) {
        struct record *r = (void *)(data + pos);
        if (flags & COPY_MESSAGE) {
            if (index++ == type) return r;
        } else if (!type || (type > 0 && ((type == r->type) != !!(flags & MSG_EXCEPT)))) return r;
        else if (type < 0 && (unsigned long)r->type <= 0UL - (unsigned long)type &&
                 (!best || r->type < best->type)) best = r;
        pos += sizeof *r + r->length;
    }
    return best;
}

static long transfer_message(int dir, struct queue_slot *slot, int send, struct message *msg,
                             unsigned long size, long type, int flags) {
    struct msqid_ds *q = &slot->info;
    if (!permits(&q->msg_perm, send ? 2 : 4)) return -EACCES;
    if (!msg) return -EFAULT;
    if (send) {
        if (size > MESSAGE_BYTES || msg->type <= 0) return -EINVAL;
        if (q->msg_qnum >= q->msg_qbytes || q->msg_cbytes + size > q->msg_qbytes) return -EAGAIN;
    } else {
        if ((long)size < 0 || ((flags & COPY_MESSAGE) && (!(flags & IPC_NOWAIT) || flags & MSG_EXCEPT))) return -EINVAL;
        if (!q->msg_qnum) return -ENOMSG;
    }
    char name[16];
    queue_name(name, slot->id);
    long fd = invoke(SYS_openat, dir, (long)name, O_RDWR | O_CLOEXEC, 0, 0);
    if (fd < 0) return fd;
    size_t used = q->msg_cbytes + q->msg_qnum * sizeof(struct record);
    size_t length = used + (send ? size + sizeof(struct record) : 0);
    long address = send ? invoke(SYS_ftruncate, fd, length, 0, 0, 0) : 0;
    if (!address) address = invoke(SYS_mmap, 0, length, PROT_READ | PROT_WRITE, MAP_SHARED, fd);
    invoke(SYS_close, fd, 0, 0, 0, 0);
    if (address < 0) return address;
    unsigned char *data = (void *)address;
    long result = 0;
    if (send) {
        struct record *r = (void *)(data + used);
        r->type = msg->type;
        r->length = size;
        for (size_t i = 0; i < size; ++i) r->body[i] = msg->body[i];
        q->msg_cbytes += size;
        ++q->msg_qnum;
        q->msg_lspid = invoke(SYS_getpid, 0, 0, 0, 0, 0);
        q->msg_stime = seconds_now();
    } else {
        struct record *r = select_record(data, used, type, flags);
        if (!r) result = -ENOMSG;
        else if (r->length > size && !(flags & MSG_NOERROR)) result = -E2BIG;
        else {
            size_t copied = r->length < size ? r->length : size;
            msg->type = r->type;
            for (size_t i = 0; i < copied; ++i) msg->body[i] = r->body[i];
            result = copied;
            if (!(flags & COPY_MESSAGE)) {
                size_t bytes = sizeof *r + r->length;
                q->msg_cbytes -= r->length;
                --q->msg_qnum;
                q->msg_lrpid = invoke(SYS_getpid, 0, 0, 0, 0, 0);
                q->msg_rtime = seconds_now();
                for (size_t i = (unsigned char *)r - data; i + bytes < used; ++i) data[i] = data[i + bytes];
            }
        }
    }
    invoke(SYS_munmap, address, length, 0, 0, 0);
    return result;
}

static __attribute__((noinline)) long message_call(int nr, const unsigned long *args) {
    int id = args[0], send = nr == SYS_msgsnd, flags = args[send ? 3 : 4];
    int waited = 0;
    for (;;) {
        long dir = invoke(SYS_openat, AT_FDCWD, (long)shm_dir, O_DIRECTORY | O_CLOEXEC, 0, 0);
        if (dir < 0) return dir;
        long rc = invoke(SYS_flock, dir, LOCK_EX, 0, 0, 0);
        unsigned *word = NULL, previous = 0;
        if (!rc && nr == SYS_msgget) rc = create_queue(dir, id, args[1]);
        else if (!rc) {
            struct queue_slot *slot = queues->slot + ((unsigned)id - 1) % QUEUES;
            if (id <= 0 || slot->id != id) rc = waited ? -EIDRM : -EINVAL;
            else {
                if (nr == SYS_msgctl) rc = control_queue(dir, slot, args[1], (void *)args[2]);
                else rc = transfer_message(dir, slot, send, (void *)args[1], args[2], args[3], flags);
                if (nr != SYS_msgctl && !(flags & IPC_NOWAIT) && rc == (send ? -EAGAIN : -ENOMSG)) {
                    word = &slot->change;
                    previous = *word;
                } else if (rc >= 0 && (nr != SYS_msgctl || args[1] != IPC_STAT)) {
                    ++slot->change;
                    invoke(SYS_futex, (long)&slot->change, FUTEX_WAKE, INT_MAX, 0, 0);
                }
            }
        }
        invoke(SYS_close, dir, 0, 0, 0, 0);
        if (!word) return rc;
        waited = 1;
        rc = invoke(SYS_futex, (long)word, FUTEX_WAIT, previous, 0, 0);
        if (rc && rc != -EAGAIN) return rc;
    }
}
