// devpts assigns each slave a minor and a fresh inode change time. Its
// Android owner must stay the app. Guest ownership lives with the session.
typedef unsigned __int128 pty_record;
struct pty_table { pty_record slots[1u << 20]; };
static struct pty_table *pty_owners;
static dev_t pts_device;

static pty_record *slave_slot(dev_t device, dev_t rdev, mode_t mode, uid_t uid) {
    if (!pty_owners || !pts_device || device != pts_device || !S_ISCHR(mode) ||
        uid != host_uid || major(rdev) != 136) return NULL;
    return &pty_owners->slots[minor(rdev)];
}

static unsigned long slave_time(long sec, long nsec) {
    return sec * 1000000000UL + nsec;
}

static int slave_ids(pty_record *slot, unsigned long changed, uid_t *uid, gid_t *gid) {
    if (!slot) return 0;
    pty_record value = __atomic_load_n(slot, __ATOMIC_ACQUIRE);
    if (!value || (value >> 64) != changed) return 0;
    *uid = value >> 32;
    *gid = value;
    return 1;
}

static int set_slave_owner(const struct stat *st, unsigned uid, unsigned gid) {
    pty_record *slot = slave_slot(st->st_dev, st->st_rdev, st->st_mode, st->st_uid);
    if (!slot) return 0;
    unsigned long changed = slave_time(st->st_ctim.tv_sec, st->st_ctim.tv_nsec);
    pty_record before = __atomic_load_n(slot, __ATOMIC_ACQUIRE);
    for (;;) {
        unsigned long old = (before >> 64) == changed ? (unsigned long)before : 0;
        unsigned user = uid == (unsigned)-1 ? old >> 32 : uid;
        unsigned group = gid == (unsigned)-1 ? (unsigned)old : gid;
        pty_record after = ((pty_record)changed << 64) | ((unsigned long)user << 32) | group;
        if (__atomic_compare_exchange_n(slot, &before, after, 0, __ATOMIC_RELEASE, __ATOMIC_RELAXED)) return 1;
    }
}
