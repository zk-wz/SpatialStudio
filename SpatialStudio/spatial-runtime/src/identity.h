// Linux task credentials. The guest owns TLS, so use the kernel TID to
// locate the snapshot. As in peers.h the arm64 PID namespace is 22 bits.
#include <sys/mman.h>
struct ids { unsigned real, effective, saved, fs; };
struct identity {
    struct ids user, group;
    unsigned keep, no_new_privs, count;
    const unsigned *groups;
};
struct snapshot {
    struct snapshot *previous;
    struct identity value;
    unsigned groups[];
};
static struct identity initial;
static unsigned initial_groups[NGROUPS_MAX];
static unsigned host_uid, host_gid, account_uid, account_gid, session_filters;
static unsigned session_leader;
static struct snapshot *snapshots;
__attribute__((visibility("hidden"))) const struct identity *task_ids[1u << 22];

static const struct identity *current_identity(void) {
    if (!__atomic_load_n(&snapshots, __ATOMIC_ACQUIRE)) return &initial;
    long tid = invoke(SYS_gettid, 0, 0, 0, 0, 0);
    const struct identity *id = __atomic_load_n(task_ids + tid, __ATOMIC_ACQUIRE);
    return id ? id : &initial;
}

static int equal_ids(struct ids a, struct ids b) {
    return a.real == b.real && a.effective == b.effective && a.saved == b.saved && a.fs == b.fs;
}

static int same_identity(const struct identity *a, const struct identity *b) {
    if (!equal_ids(a->user, b->user) || !equal_ids(a->group, b->group) ||
        a->keep != b->keep || a->no_new_privs != b->no_new_privs || a->count != b->count) return 0;
    if (a->groups != b->groups)
        for (unsigned i = 0; i < a->count; ++i) if (a->groups[i] != b->groups[i]) return 0;
    return 1;
}

// Intern immutable values for this address space. A clone may still hold
// a reference in a register after its parent has changed credentials.
static long set_identity(const struct identity *next) {
    struct snapshot *fresh = NULL;
    size_t bytes = sizeof *fresh + next->count * sizeof(unsigned);
    const struct identity *chosen = &initial;
    if (!same_identity(&initial, next)) {
        for (;;) {
            struct snapshot *head = __atomic_load_n(&snapshots, __ATOMIC_ACQUIRE);
            for (struct snapshot *it = head; it; it = it->previous) {
                if (!same_identity(&it->value, next)) continue;
                chosen = &it->value;
                if (fresh) invoke(SYS_munmap, (long)fresh, bytes, 0, 0, 0);
                goto publish;
            }
            if (!fresh) {
                long address = invoke(SYS_mmap, 0, bytes, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1);
                if (address < 0) return address;
                fresh = (struct snapshot *)address;
                fresh->value = *next;
                for (unsigned i = 0; i < next->count; ++i) fresh->groups[i] = next->groups[i];
                fresh->value.groups = fresh->groups;
            }
            fresh->previous = head;
            if (__atomic_compare_exchange_n(&snapshots, &head, fresh, 0, __ATOMIC_RELEASE, __ATOMIC_RELAXED)) {
                chosen = &fresh->value;
                break;
            }
        }
    }
publish:
    __atomic_store_n(task_ids + invoke(SYS_gettid, 0, 0, 0, 0, 0), chosen, __ATOMIC_RELEASE);
    return 0;
}

static unsigned parse_id(const char **src) {
    unsigned id = 0;
    while (**src >= '0' && **src <= '9') id = id * 10 + *(*src)++ - '0';
    if (**src == ',') ++*src;
    return id;
}

void setup_identity(const char *state, unsigned long *aux) {
    host_uid = getuid();
    host_gid = getgid();
    unsigned r = parse_id(&state), e = parse_id(&state);
    initial.user = (struct ids){r, e, e, e};
    r = parse_id(&state);
    e = parse_id(&state);
    initial.group = (struct ids){r, e, e, e};
    unsigned flags = parse_id(&state);
    initial.keep = flags & 1;
    initial.no_new_privs = (flags >> 1) & 1;
    account_uid = parse_id(&state);
    account_gid = parse_id(&state);
    session_filters = parse_id(&state);
    if (session_filters) session_leader = parse_id(&state);
    initial.groups = initial_groups;
    while (*state) initial_groups[initial.count++] = parse_id(&state);
    aux[0] = initial.user.real;
    aux[1] = initial.user.effective;
    aux[2] = initial.group.real;
    aux[3] = initial.group.effective;
}

static char *write_id(char *p, unsigned value) {
    unsigned div = 1;
    while (value / div >= 10) div *= 10;
    do { *p++ = '0' + (value / div) % 10; div /= 10; } while (div);
    *p++ = ',';
    return p;
}

static void export_identity(char *p, const struct identity *who) {
    p = write_id(p, who->user.real);
    p = write_id(p, who->user.effective);
    p = write_id(p, who->group.real);
    p = write_id(p, who->group.effective);
    p = write_id(p, who->keep | (who->no_new_privs << 1));
    p = write_id(p, account_uid);
    p = write_id(p, account_gid);
    p = write_id(p, session_filters);
    if (session_filters) p = write_id(p, session_leader);
    for (unsigned i = 0; i < who->count; ++i) p = write_id(p, who->groups[i]);
    p[-1] = 0;
}

static int selectable(const struct ids *ids, unsigned value) {
    return value == (unsigned)-1 || ids->real == value || ids->effective == value || ids->saved == value;
}

static long change_id(int user, int nr, unsigned a, unsigned b, unsigned c) {
    struct identity next = *current_identity();
    struct ids *ids = user ? &next.user : &next.group;
    int privileged = !next.user.effective || next.keep;
    if (nr == SYS_setfsuid || nr == SYS_setfsgid) {
        unsigned old = ids->fs;
        if (a != (unsigned)-1 && (privileged || selectable(ids, a))) {
            ids->fs = a;
            set_identity(&next);
        }
        return old;
    }
    if (nr == SYS_setuid || nr == SYS_setgid) {
        if (a == (unsigned)-1) return -EINVAL;
        b = a;
        if (privileged) c = a;
        else a = c = -1;
    } else if (nr == SYS_setreuid || nr == SYS_setregid) {
        if (!privileged && a != (unsigned)-1 && a != ids->real && a != ids->effective) return -EPERM;
        c = a != (unsigned)-1 || (b != (unsigned)-1 && b != ids->real)
            ? (b == (unsigned)-1 ? ids->effective : b) : (unsigned)-1;
    }
    if (!privileged && (!selectable(ids, a) || !selectable(ids, b) || !selectable(ids, c))) return -EPERM;
    if (a != (unsigned)-1) ids->real = a;
    if (b != (unsigned)-1) ids->effective = b;
    if (c != (unsigned)-1) ids->saved = c;
    ids->fs = ids->effective;
    if (user && ids->real && ids->effective && ids->saved && !invoke(SYS_prctl, PR_GET_KEEPCAPS, 0, 0, 0, 0))
        next.keep = 0;
    return set_identity(&next);
}

static long credential(int nr, unsigned long a, unsigned long b, unsigned long c) {
    const struct identity *who;
    switch (nr) {
    case SYS_getuid: return current_identity()->user.real;
    case SYS_geteuid: return current_identity()->user.effective;
    case SYS_getgid: return current_identity()->group.real;
    case SYS_getegid: return current_identity()->group.effective;
    case SYS_getresuid: case SYS_getresgid: {
        who = current_identity();
        const struct ids *id = nr == SYS_getresuid ? &who->user : &who->group;
        if (!a || !b || !c) return -EFAULT;
        *(unsigned *)a = id->real;
        *(unsigned *)b = id->effective;
        *(unsigned *)c = id->saved;
        return 0;
    }
    case SYS_getgroups: {
        who = current_identity();
        if (!a) return who->count;
        if ((int)a < (int)who->count) return -EINVAL;
        if (who->count && !b) return -EFAULT;
        for (unsigned i = 0; i < who->count; ++i) ((unsigned *)b)[i] = who->groups[i];
        return who->count;
    }
    case SYS_setgroups: {
        who = current_identity();
        if (who->user.effective && !who->keep) return -EPERM;
        if (a > NGROUPS_MAX) return -EINVAL;
        if (a && !b) return -EFAULT;
        struct identity next = *who;
        next.groups = (const unsigned *)b;
        next.count = a;
        return set_identity(&next);
    }
    case SYS_setuid: case SYS_setresuid: case SYS_setreuid: case SYS_setfsuid:
        return change_id(1, nr, a, b, c);
    case SYS_setgid: case SYS_setresgid: case SYS_setregid: case SYS_setfsgid:
        return change_id(0, nr, a, b, c);
    default: return -ENOSYS;
    }
}

#include "pty_owner.h"
#include "file_owner.h"

static void owner(struct stat *st, long fd, const char *path) {
    if (slave_ids(slave_slot(st->st_dev, st->st_rdev, st->st_mode, st->st_uid),
                  slave_time(st->st_ctim.tv_sec, st->st_ctim.tv_nsec), &st->st_uid, &st->st_gid)) return;
    const struct managed_file *file = managed_stat(st);
    if (file) {
        st->st_uid = st->st_gid = 0;
        if (file->setuid) st->st_mode |= S_ISUID;
        return;
    }
    struct file_ids ids = mapped_owner(fd, path, st->st_mode, st->st_uid, st->st_gid);
    st->st_uid = ids.uid;
    st->st_gid = ids.gid;
}

static void owner_x(struct statx *st, long fd, const char *path) {
    dev_t dev = makedev(st->stx_dev_major, st->stx_dev_minor);
    uid_t uid = st->stx_uid;
    gid_t gid = st->stx_gid;
    if (slave_ids(slave_slot(dev, makedev(st->stx_rdev_major, st->stx_rdev_minor), st->stx_mode, uid),
                  slave_time(st->stx_ctime.tv_sec, st->stx_ctime.tv_nsec), &uid, &gid)) {
        if (st->stx_mask & STATX_UID) st->stx_uid = uid;
        if (st->stx_mask & STATX_GID) st->stx_gid = gid;
        return;
    }
    const struct managed_file *file = managed_inode(dev,
            st->stx_ino, st->stx_ctime.tv_sec, st->stx_ctime.tv_nsec);
    if (file) {
        if (st->stx_mask & STATX_UID) st->stx_uid = 0;
        if (st->stx_mask & STATX_GID) st->stx_gid = 0;
        if (file->setuid && (st->stx_mask & STATX_MODE)) st->stx_mode |= S_ISUID;
        return;
    }
    struct file_ids ids = mapped_owner(fd, path, st->stx_mode, uid, gid);
    if (st->stx_mask & STATX_UID) st->stx_uid = ids.uid;
    if (st->stx_mask & STATX_GID) st->stx_gid = ids.gid;
}
