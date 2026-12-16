/* PackageService: guest libalpm daemon. Line-delimited JSON on a filesystem
 * Unix socket. See protocol/package-schema/v5.md. */
#define _GNU_SOURCE
#include <alpm.h>
#include <ctype.h>
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <locale.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/time.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>
#include <sys/wait.h>
#include "transaction-id.h"
#include "local-files-metadata.h"
#include "database-state.h"
#include "request-frame.h"
#include "package-request.h"
#include "local-database-integrity.h"
#include "package-lock.h"

#define PROTO_V 5
#define PAGE_SIZE 128
#define MAX_LINE 65536
#define MAX_NAME 64
#define REPLY_SEND_TIMEOUT_MS 5000
#define REQUEST_READ_TIMEOUT_MS 5000
#define MAX_CONNECTION_REQUESTS 32
#define CONTROL_READ_BUDGET_MS 200
#define SYNC_DIR "/var/lib/pacman/sync"
#include "upgrade-exclusions.h"
#include "unsigned-database.h"

enum {
    PHASE_IDLE = 0,
    PHASE_RESOLVING,
    PHASE_AWAITING,
    PHASE_DOWNLOADING,
    PHASE_VERIFYING,
    PHASE_LOADING_PACKAGES,
    PHASE_PREPARING_INSTALL,
    PHASE_COMMITTING,
    PHASE_POSTPROCESSING,
    PHASE_COMPLETED,
    PHASE_FAILED,
    PHASE_RECOVERY,
    PHASE_CANCELLED
};

static alpm_handle_t *handle;
static int listen_fd = -1;
static int generation;
static int recovery;
static char recovery_detail[256];
static char plan_tx[64];
static char service_epoch[64];
static char plan_hash[96]; /* Legacy wire name; holds an opaque transaction token. */
static alpm_list_t *plan_ignored_packages, *plan_ignored_groups;
static int plan_generation;
static int plan_kind; /* 1 install 2 remove 3 sysupgrade */
static char plan_pkgs[16][MAX_NAME];
static int plan_npkgs;
#define MAX_PLAN_ITEMS 100000
struct plan_item { int action; char json[320]; }; /* 0 add, 1 upgrade, 2 remove */
static struct plan_item *plan_items;
static int plan_item_count;
static off_t plan_download_bytes, plan_install_bytes;
static int plan_unknown_sizes;
static int busy;
static int phase;
static int cancel_requested;
static int cancel_blocked;
static int event_fd = -1;
static char event_req_id[80];
static off_t dl_bytes;
static off_t dl_total;
static int pumping;
static struct database_state observed_database;
static int local_integrity_verified;
static char post_tx[64];
static char post_pkgs[16][MAX_NAME];
static int post_npkgs;

static struct {
    pthread_mutex_t mutex;
    pthread_cond_t signal;
    pthread_t thread;
    int running;
    int stopping;
    int fd;
    char request_id[80];
    char tx[64];
    char filename[NAME_MAX + 1];
    char package[MAX_NAME];
    off_t size;
    off_t reported;
} load_progress = {
    .mutex = PTHREAD_MUTEX_INITIALIZER,
    .signal = PTHREAD_COND_INITIALIZER,
};
static alpm_list_t *load_target;
static size_t load_index;

static const char *PROTECTED[] = {
    "pacman", "glibc", "filesystem", "bash",
    "archlinux-keyring", "archlinuxarm-keyring",
    "archlinux-appstream-data", "foot", "foot-terminfo",
    NULL
};

static int peer_ok(int fd);
static void pump_control(void);
static void handle_line(int fd, const char *line);
static int reconcile_database(int own_lock);
static int database_changed_under_lock(void);
static void stop_load_progress(void);

static int explicit_install_target(const char *name) {
    if (plan_kind != 1 || !name) return 0;
    for (int i = 0; i < plan_npkgs; i++) if (!strcmp(name, plan_pkgs[i])) return 1;
    return 0;
}

/* An install may update its named application, never a different ignored application. */
static int ignored_changes_allowed(int kind) {
    if (kind == 2) return 1;
    alpm_list_t *lists[] = {alpm_trans_get_add(handle), alpm_trans_get_remove(handle)};
    for (size_t n = 0; n < 2; n++) for (alpm_list_t *i = lists[n]; i; i = alpm_list_next(i)) {
        alpm_pkg_t *pkg = i->data;
        const char *name = alpm_pkg_get_name(pkg);
        alpm_pkg_t *installed = alpm_db_get_pkg(alpm_get_localdb(handle), name);
        if (installed && alpm_pkg_should_ignore(handle, installed) && !explicit_install_target(name)) return 0;
    }
    return 1;
}

static const char *phase_name(int p) {
    switch (p) {
        case PHASE_RESOLVING: return "Resolving";
        case PHASE_AWAITING: return "AwaitingConfirmation";
        case PHASE_DOWNLOADING: return "Downloading";
        case PHASE_VERIFYING: return "Verifying";
        case PHASE_LOADING_PACKAGES: return "LoadingPackages";
        case PHASE_PREPARING_INSTALL: return "PreparingInstall";
        case PHASE_COMMITTING: return "Committing";
        case PHASE_POSTPROCESSING: return "PostProcessing";
        case PHASE_COMPLETED: return "Completed";
        case PHASE_FAILED: return "Failed";
        case PHASE_RECOVERY: return "RecoveryRequired";
        case PHASE_CANCELLED: return "Cancelled";
        default: return "Idle";
    }
}

static int is_protected(const char *name) {
    for (int i = 0; PROTECTED[i]; i++) {
        if (strcmp(name, PROTECTED[i]) == 0) return 1;
    }
    return 0;
}

static void pkglog(const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vfprintf(stderr, fmt, ap);
    va_end(ap);
    fputc('\n', stderr);
}

static uid_t real_uid(void) {
    static uid_t cached;
    static int have;
    if (have) return cached;
    uid_t uid = getuid();
    FILE *f = fopen("/proc/self/status", "r");
    if (f) {
        char line[256];
        while (fgets(line, sizeof(line), f)) {
            if (strncmp(line, "Uid:", 4) != 0) continue;
            unsigned r = 0;
            if (sscanf(line + 4, "%u", &r) == 1) uid = (uid_t)r;
            break;
        }
        fclose(f);
    }
    cached = uid;
    have = 1;
    pkglog("real_uid=%u getuid=%u", (unsigned)uid, (unsigned)getuid());
    return cached;
}

static void json_str(char *out, size_t n, const char *s) {
    if (n < 3) {
        if (n) out[0] = 0;
        return;
    }
    size_t o = 0;
    out[o++] = '"';
    for (; s && *s; s++) {
        unsigned char c = (unsigned char)*s;
        if (c < 0x20) continue;
        if (c >= 0x80) {
            size_t width = c >= 0xc2 && c <= 0xdf ? 2 : c >= 0xe0 && c <= 0xef ? 3 : c >= 0xf0 && c <= 0xf4 ? 4 : 0;
            if (!width) break;
            int valid = 1;
            for (size_t j = 1; j < width; j++) {
                if (((unsigned char)s[j] & 0xc0) != 0x80) { valid = 0; break; }
            }
            if (!valid || o + width + 1 >= n) break;
            memcpy(out + o, s, width);
            o += width;
            s += width - 1;
            continue;
        }
        int need = (c == '"' || c == '\\') ? 2 : 1;
        if (o + (size_t)need + 1 >= n) break;
        if (need == 2) out[o++] = '\\';
        out[o++] = (char)c;
    }
    out[o++] = '"';
    out[o] = 0;
}

static int valid_pkgname(const char *s) {
    size_t n = strlen(s);
    if (n == 0 || n > MAX_NAME - 1) return 0;
    for (; *s; s++) {
        if (!((*s >= 'a' && *s <= 'z') || (*s >= 'A' && *s <= 'Z') ||
            (*s >= '0' && *s <= '9') || strchr("@._+-", *s))) return 0;
    }
    return 1;
}

static int request_valid(const struct package_request *r) {
    unsigned common = (1u << RF_V) | (1u << RF_ID) | (1u << RF_OP);
    if ((r->present & common) != common || r->number[RF_V] != PROTO_V ||
        !r->text[RF_ID][0] || strlen(r->text[RF_ID]) >= sizeof(event_req_id)) return 0;
    for (const unsigned char *p = (const unsigned char *)r->text[RF_ID]; *p; p++)
        if (*p < 0x20) return 0; /* reply identity must not lose controls */
    const char *op = r->text[RF_OP];
    unsigned required = common, allowed = common;
    if (!strcmp(op, "list_installed") || !strcmp(op, "search") || !strcmp(op, "get_details")) {
        required |= 1u << RF_OFFSET;
        if (!strcmp(op, "search")) required |= 1u << RF_QUERY;
        if (!strcmp(op, "get_details")) required |= 1u << RF_NAME;
        if (r->number[RF_OFFSET] > 0) required |= (1u << RF_GENERATION) | (1u << RF_EPOCH);
        allowed = required | (1u << RF_GENERATION) | (1u << RF_EPOCH);
    } else if (!strcmp(op, "plan_install") || !strcmp(op, "plan_remove")) {
        required |= 1u << RF_PACKAGES; allowed = required;
    } else if (!strcmp(op, "get_plan_page") || !strcmp(op, "commit") || !strcmp(op, "commit_repair")) {
        required |= (1u << RF_TX) | (1u << RF_HASH) | (1u << RF_GENERATION);
        if (!strcmp(op, "get_plan_page")) required |= 1u << RF_OFFSET;
        allowed = required;
    } else if (!strcmp(op, "cancel") || !strcmp(op, "retry_postprocessing")) {
        required |= 1u << RF_TX; allowed = required;
    } else if (strcmp(op, "get_tx") && strcmp(op, "get_recovery_state") && strcmp(op, "plan_sysupgrade") &&
            strcmp(op, "repair_lock") && strcmp(op, "repair_install")) return 0;
    if ((r->present & required) != required || (r->present & ~allowed)) return 0;
    if ((r->present & (1u << RF_OFFSET)) && (r->number[RF_OFFSET] < 0 || r->number[RF_OFFSET] > MAX_PLAN_ITEMS)) return 0;
    if ((r->present & (1u << RF_NAME)) && !valid_pkgname(r->text[RF_NAME])) return 0;
    if (strlen(r->text[RF_TX]) >= sizeof(plan_tx) || strlen(r->text[RF_EPOCH]) >= sizeof(service_epoch) ||
        strlen(r->text[RF_QUERY]) >= 80 || strlen(op) >= 40) return 0;
    for (const unsigned char *p = (const unsigned char *)r->text[RF_QUERY]; *p; p++)
        if (!((*p >= 'a' && *p <= 'z') || (*p >= 'A' && *p <= 'Z') ||
            (*p >= '0' && *p <= '9') || strchr("@._+-*", *p))) return 0;
    for (int i = 0; i < r->package_count; i++) if (!valid_pkgname(r->packages[i])) return 0;
    return 1;
}

static int send_line(int fd, const char *buf, size_t n, int optional) {
    size_t sent = 0;
    struct timespec started, now;
    if (clock_gettime(CLOCK_MONOTONIC, &started)) return -1;
    while (sent < n) {
        if (clock_gettime(CLOCK_MONOTONIC, &now)) break;
        int64_t elapsed = (int64_t)(now.tv_sec - started.tv_sec) * 1000000000 + now.tv_nsec - started.tv_nsec;
        int64_t remaining = (int64_t)REPLY_SEND_TIMEOUT_MS * 1000000 - elapsed;
        if (remaining <= 0) break;
        ssize_t w = send(fd, buf + sent, n - sent, MSG_DONTWAIT | MSG_NOSIGNAL);
        if (w < 0 && errno == EINTR) continue;
        if (w < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            if (optional && sent == 0) return 0;
            struct pollfd pfd = { .fd = fd, .events = POLLOUT };
            int pr = poll(&pfd, 1, (int)((remaining + 999999) / 1000000));
            if (pr < 0 && errno == EINTR) continue;
            if (pr <= 0 || (pfd.revents & (POLLERR | POLLHUP | POLLNVAL))) break;
            continue;
        }
        if (w <= 0) break;
        sent += (size_t)w;
    }
    return sent == n ? 1 : -1;
}

static void reply_delivery_failed(int fd) {
    if (fd == event_fd) event_fd = -1;
    pkglog("response delivery failed or exceeded send deadline");
    shutdown(fd, SHUT_RDWR); /* release read lock; commit itself is not cancelled */
}

static void reply(int fd, const char *fmt, ...) {
    char buf[MAX_LINE];
    va_list ap;
    va_start(ap, fmt);
    int formatted = vsnprintf(buf, sizeof(buf), fmt, ap);
    va_end(ap);
    if (formatted < 0 || formatted > MAX_LINE - 2) {
        pkglog("response formatting exceeds byte limit");
        if (fd == event_fd) event_fd = -1;
        shutdown(fd, SHUT_RDWR); /* Never send a truncated successful response. */
        return;
    }
    size_t n = (size_t)formatted;
    buf[n++] = '\n';
    if (send_line(fd, buf, n, 0) < 0) reply_delivery_failed(fd);
}

static void err_reply(int fd, const char *id, int code, const char *detail) {
    char d[256], ids[512];
    json_str(d, sizeof(d), detail ? detail : "");
    json_str(ids, sizeof(ids), id ? id : "");
    pkglog("error code=%d detail=%s errno=%d (%s)", code,
        detail ? detail : "", errno, strerror(errno));
    reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":false,\"errorCode\":%d,\"detail\":%s}",
        PROTO_V, ids, code, d);
}

static int map_alpm_err(alpm_errno_t err) {
    switch (err) {
        case ALPM_ERR_HANDLE_LOCK:
            return 7002;
        case ALPM_ERR_PKG_INVALID_SIG:
        case ALPM_ERR_PKG_MISSING_SIG:
        case ALPM_ERR_SIG_MISSING:
        case ALPM_ERR_SIG_INVALID:
        case ALPM_ERR_PKG_INVALID_CHECKSUM:
            return 7004;
        case ALPM_ERR_DISK_SPACE:
            return 7005;
        case ALPM_ERR_UNSATISFIED_DEPS:
        case ALPM_ERR_CONFLICTING_DEPS:
        case ALPM_ERR_FILE_CONFLICTS:
            return 7009;
        case ALPM_ERR_TRANS_ABORT:
            return cancel_requested ? 7008 : 7007;
        default:
            return 7007;
    }
}

static void clear_tx(int next_phase) {
    stop_load_progress();
    load_target = NULL;
    if (next_phase == PHASE_IDLE) { post_tx[0] = 0; post_npkgs = 0; }
    char terminal_tx[sizeof(plan_tx)] = {0};
    int keep_tx = next_phase == PHASE_COMPLETED || next_phase == PHASE_FAILED ||
        next_phase == PHASE_RECOVERY || next_phase == PHASE_CANCELLED;
    if (keep_tx) snprintf(terminal_tx, sizeof(terminal_tx), "%s", plan_tx);
    alpm_list_free_inner(plan_ignored_packages, free); alpm_list_free(plan_ignored_packages); plan_ignored_packages = NULL;
    alpm_list_free_inner(plan_ignored_groups, free); alpm_list_free(plan_ignored_groups); plan_ignored_groups = NULL;
    free(plan_items);
    plan_items = NULL;
    plan_item_count = 0;
    plan_download_bytes = plan_install_bytes = 0;
    plan_unknown_sizes = 0;
    plan_tx[0] = 0;
    plan_hash[0] = 0;
    plan_npkgs = 0;
    plan_kind = 0;
    busy = 0;
    cancel_requested = 0;
    cancel_blocked = 0;
    phase = next_phase;
    event_fd = -1;
    event_req_id[0] = 0;
    dl_bytes = 0;
    dl_total = 0;
    if (keep_tx) snprintf(plan_tx, sizeof(plan_tx), "%s", terminal_tx);
}

static int ends_with(const char *s, const char *suf) {
    size_t n = strlen(s), m = strlen(suf);
    return n >= m && strcmp(s + n - m, suf) == 0;
}

static void wipe_stale_sync_db(void) {
    DIR *d = opendir(SYNC_DIR);
    if (!d) return;
    struct dirent *de;
    while ((de = readdir(d))) {
        const char *n = de->d_name;
        if (n[0] == '.') continue;
        if (!(ends_with(n, ".db") || ends_with(n, ".db.sig") ||
              ends_with(n, ".db.part") || ends_with(n, ".db.sig.part"))) {
            continue;
        }
        char path[512];
        snprintf(path, sizeof(path), "%s/%s", SYNC_DIR, n);
        unlink(path);
    }
    closedir(d);
}

static int refresh_sync_dbs(int fd, const char *id) {
    phase = PHASE_RESOLVING;
    wipe_stale_sync_db();
    int ok = 0;
    for (alpm_list_t *i = alpm_get_syncdbs(handle); i; i = alpm_list_next(i)) {
        alpm_list_t *one = alpm_list_add(NULL, i->data);
        int r = alpm_db_update(handle, one, 1);
        alpm_list_free(one);
        if (r < 0) {
            alpm_errno_t err = alpm_errno(handle);
            pkglog("sync-db fail repo=%s alpm=%s mapped=%d",
                alpm_db_get_name(i->data), alpm_strerror(err), map_alpm_err(err));
        } else {
            ok++;
        }
        pump_control();
        if (cancel_requested) break;
    }
    if (cancel_requested) {
        err_reply(fd, id, 7008, "cancelled");
        return -1;
    }
    if (ok == 0) {
        err_reply(fd, id, 7007, "sync db update failed");
        return -1;
    }
    generation++;
    int state_result = reconcile_database(0);
    if (state_result) {
        err_reply(fd, id, state_result, "database snapshot unavailable after refresh");
        return -1;
    }
    return 0;
}

static int send_event(int fd, const char *request_id, const char *tx, const char *phase_s,
        const char *pkg, const char *msg, int have_pct, int pct, off_t bytes, off_t total, int optional) {
    char ids[512], txs[80], pkgs[80], msgs[200];
    json_str(ids, sizeof(ids), request_id);
    json_str(txs, sizeof(txs), tx);
    json_str(pkgs, sizeof(pkgs), pkg ? pkg : "");
    json_str(msgs, sizeof(msgs), msg ? msg : "");
    char percent[16] = "null";
    if (have_pct) snprintf(percent, sizeof(percent), "%d", pct);
    char line[2048];
    int n = snprintf(line, sizeof(line),
        "{\"v\":%d,\"type\":\"event\",\"id\":%s,\"tx\":%s,\"phase\":\"%s\","
        "\"percent\":%s,\"bytes\":%lld,\"totalBytes\":%lld,\"package\":%s,\"message\":%s}\n",
        PROTO_V, ids, txs, phase_s, percent, (long long)bytes, (long long)total, pkgs, msgs);
    return n > 0 && (size_t)n < sizeof(line) ? send_line(fd, line, (size_t)n, optional) : -1;
}

static void emit_event(const char *phase_s, const char *pkg, const char *msg,
        int have_pct, int pct, off_t bytes, off_t total) {
    if (event_fd >= 0) {
        pthread_mutex_lock(&load_progress.mutex);
        if (send_event(event_fd, event_req_id, plan_tx, phase_s, pkg, msg, have_pct, pct, bytes, total, 0) < 0)
            reply_delivery_failed(event_fd);
        pthread_mutex_unlock(&load_progress.mutex);
    }
    pump_control();
}

/* libalpm reports progress between packages. Observe the actual archive reader in
 * our own process while libalpm is inside a package, without opening the archive. */
static off_t active_archive_offset(const char *filename, off_t size) {
    DIR *fds = opendir("/proc/self/fd");
    if (!fds) return -1;
    off_t offset = -1;
    struct dirent *entry;
    while ((entry = readdir(fds)) != NULL) {
        char *end;
        long number = strtol(entry->d_name, &end, 10);
        if (!isdigit((unsigned char)entry->d_name[0]) || *end || number < 0 || number > INT_MAX) continue;
        char path[PATH_MAX];
        ssize_t length = readlinkat(dirfd(fds), entry->d_name, path, sizeof(path) - 1);
        if (length < 0) continue;
        path[length] = '\0';
        const char *basename = strrchr(path, '/');
        if (!basename || strcmp(basename + 1, filename) != 0) continue;
        struct stat status;
        int fd = (int)number;
        if (fstat(fd, &status) != 0 || !S_ISREG(status.st_mode) || status.st_size != size) continue;
        /* On Linux SEEK_CUR with offset zero queries the open file position. */
        offset = lseek(fd, 0, SEEK_CUR);
        break;
    }
    closedir(fds);
    return offset <= size ? offset : -1;
}

static void *report_load_progress(void *unused) {
    (void)unused;
    pthread_mutex_lock(&load_progress.mutex);
    while (!load_progress.stopping) {
        if (load_progress.fd >= 0 && load_progress.size > 0) {
            off_t offset = active_archive_offset(load_progress.filename, load_progress.size);
            if (offset > load_progress.reported) {
                int percent = (int)(100.0 * (double)offset / (double)load_progress.size);
                int sent = send_event(load_progress.fd, load_progress.request_id, load_progress.tx,
                    "LoadingPackages", load_progress.package, "", 1, percent, offset, load_progress.size, 1);
                if (sent > 0) load_progress.reported = offset;
                if (sent < 0) {
                    shutdown(load_progress.fd, SHUT_RDWR);
                    load_progress.fd = -1;
                }
            }
        }
        struct timespec until;
        if (clock_gettime(CLOCK_REALTIME, &until) != 0) break;
        until.tv_nsec += 500000000;
        if (until.tv_nsec >= 1000000000) {
            until.tv_sec++;
            until.tv_nsec -= 1000000000;
        }
        pthread_cond_timedwait(&load_progress.signal, &load_progress.mutex, &until);
    }
    pthread_mutex_unlock(&load_progress.mutex);
    return NULL;
}

static void stop_load_progress(void) {
    if (!load_progress.running) return;
    pthread_mutex_lock(&load_progress.mutex);
    load_progress.stopping = 1;
    pthread_cond_signal(&load_progress.signal);
    pthread_mutex_unlock(&load_progress.mutex);
    pthread_join(load_progress.thread, NULL);
    load_progress.running = 0;
}

static void select_load_target(size_t current, size_t count) {
    if (current >= count) { pump_control(); return; }
    while (load_target && load_index < current) {
        load_target = alpm_list_next(load_target);
        load_index++;
    }
    if (!load_target) { pump_control(); return; }
    alpm_pkg_t *pkg = load_target->data;
    const char *name = alpm_pkg_get_name(pkg);
    const char *filename = alpm_pkg_get_filename(pkg);
    pthread_mutex_lock(&load_progress.mutex);
    load_progress.size = 0;
    load_progress.reported = 0;
    if (filename && strlen(filename) < sizeof(load_progress.filename) && alpm_pkg_get_origin(pkg) == ALPM_PKG_FROM_SYNCDB) {
        snprintf(load_progress.filename, sizeof(load_progress.filename), "%s", filename);
        snprintf(load_progress.package, sizeof(load_progress.package), "%s", name);
        load_progress.size = alpm_pkg_get_size(pkg);
    }
    /* Announce the new package before the worker can publish its bytes. */
    if (event_fd >= 0 && send_event(event_fd, event_req_id, plan_tx, "LoadingPackages", name, "", 0, 0, 0, 0, 1) < 0)
        reply_delivery_failed(event_fd);
    if (!load_progress.running && event_fd >= 0 && load_progress.size > 0) {
        load_progress.fd = event_fd;
        load_progress.stopping = 0;
        snprintf(load_progress.request_id, sizeof(load_progress.request_id), "%s", event_req_id);
        snprintf(load_progress.tx, sizeof(load_progress.tx), "%s", plan_tx);
        load_progress.running = pthread_create(&load_progress.thread, NULL, report_load_progress, NULL) == 0;
    }
    pthread_cond_signal(&load_progress.signal);
    pthread_mutex_unlock(&load_progress.mutex);
    pump_control();
}

static void event_cb(void *ctx, alpm_event_t *event) {
    (void)ctx;
    if (!event) {
        pump_control();
        return;
    }
    /* Plan refresh uses the same retrieve events; keep phase=Resolving until commit. */
    if (event_fd < 0 &&
        (event->type == ALPM_EVENT_DB_RETRIEVE_START ||
         event->type == ALPM_EVENT_DB_RETRIEVE_DONE ||
         event->type == ALPM_EVENT_DB_RETRIEVE_FAILED ||
         event->type == ALPM_EVENT_PKG_RETRIEVE_START ||
         event->type == ALPM_EVENT_PKG_RETRIEVE_DONE ||
         event->type == ALPM_EVENT_PKG_RETRIEVE_FAILED)) {
        pump_control();
        return;
    }
    const char *pkg = "";
    switch (event->type) {
        case ALPM_EVENT_DB_RETRIEVE_START:
        case ALPM_EVENT_DB_RETRIEVE_DONE:
        case ALPM_EVENT_DB_RETRIEVE_FAILED:
        case ALPM_EVENT_PKG_RETRIEVE_START:
        case ALPM_EVENT_PKG_RETRIEVE_DONE:
        case ALPM_EVENT_PKG_RETRIEVE_FAILED:
            phase = PHASE_DOWNLOADING;
            if (event->type == ALPM_EVENT_PKG_RETRIEVE_START) {
                dl_total = event->pkg_retrieve.total_size;
            }
            emit_event("Downloading", pkg, "", 0, 0, (long long)dl_bytes, (long long)dl_total);
            break;
        case ALPM_EVENT_INTEGRITY_START:
        case ALPM_EVENT_INTEGRITY_DONE:
        case ALPM_EVENT_KEYRING_START:
        case ALPM_EVENT_KEYRING_DONE:
            phase = PHASE_VERIFYING;
            emit_event("Verifying", pkg, "", 0, 0, (long long)dl_bytes, (long long)dl_total);
            break;
        case ALPM_EVENT_LOAD_START:
            phase = PHASE_LOADING_PACKAGES;
            load_target = alpm_trans_get_add(handle);
            load_index = 0;
            emit_event("LoadingPackages", "", "", 0, 0, 0, 0);
            break;
        case ALPM_EVENT_LOAD_DONE:
            stop_load_progress();
            load_target = NULL;
            phase = PHASE_PREPARING_INSTALL;
            emit_event("PreparingInstall", "", "", 0, 0, 0, 0);
            break;
        case ALPM_EVENT_HOOK_START:
        case ALPM_EVENT_TRANSACTION_START:
            phase = PHASE_COMMITTING;
            cancel_blocked = 1;
            if (event->type == ALPM_EVENT_HOOK_START &&
                event->hook.when == ALPM_HOOK_POST_TRANSACTION) {
                phase = PHASE_POSTPROCESSING;
                emit_event("Reindexing", pkg, "", 0, 0, (long long)dl_bytes, (long long)dl_total);
            } else {
                emit_event("Committing", pkg, "", 0, 0, (long long)dl_bytes, (long long)dl_total);
            }
            break;
        case ALPM_EVENT_HOOK_DONE:
        case ALPM_EVENT_TRANSACTION_DONE:
            phase = PHASE_POSTPROCESSING;
            emit_event("Reindexing", pkg, "", 0, 0, (long long)dl_bytes, (long long)dl_total);
            break;
        case ALPM_EVENT_PACKAGE_OPERATION_START:
            if (event->package_operation.newpkg) {
                pkg = alpm_pkg_get_name(event->package_operation.newpkg);
            } else if (event->package_operation.oldpkg) {
                pkg = alpm_pkg_get_name(event->package_operation.oldpkg);
            }
            emit_event(phase_name(phase == PHASE_IDLE ? PHASE_COMMITTING : phase),
                pkg, "", 0, 0, (long long)dl_bytes, (long long)dl_total);
            break;
        default:
            pump_control();
            break;
    }
}

static void progress_cb(void *ctx, alpm_progress_t progress, const char *pkg,
        int percent, size_t howmany, size_t current) {
    (void)ctx;
    if (event_fd < 0) {
        pump_control();
        return;
    }
    const char *ph = "Committing";
    switch (progress) {
        case ALPM_PROGRESS_LOAD_START:
            select_load_target(current, howmany);
            return;
        case ALPM_PROGRESS_INTEGRITY_START:
        case ALPM_PROGRESS_KEYRING_START:
            phase = PHASE_VERIFYING;
            ph = "Verifying";
            break;
        default:
            if (phase == PHASE_DOWNLOADING) ph = "Downloading";
            else if (phase == PHASE_VERIFYING) ph = "Verifying";
            else if (phase == PHASE_PREPARING_INSTALL) {
                pump_control();
                return;
            }
            else {
                phase = PHASE_COMMITTING;
                cancel_blocked = 1;
                ph = "Committing";
            }
            break;
    }
    int have = percent >= 0 && percent <= 100;
    emit_event(ph, pkg ? pkg : "", "", have, percent, (long long)dl_bytes, (long long)dl_total);
}

static void dl_cb(void *ctx, const char *filename, alpm_download_event_type_t event, void *data) {
    (void)ctx;
    if (event_fd < 0) {
        pump_control();
        return;
    }
    phase = PHASE_DOWNLOADING;
    const char *pkg = filename ? filename : "";
    int have = 0, pct = 0;
    if (event == ALPM_DOWNLOAD_PROGRESS && data) {
        alpm_download_event_progress_t *p = data;
        dl_bytes = p->downloaded;
        dl_total = p->total;
        if (p->total > 0) {
            have = 1;
            pct = (int)((p->downloaded * 100) / p->total);
            if (pct > 100) pct = 100;
        }
    } else if (event == ALPM_DOWNLOAD_COMPLETED && data) {
        alpm_download_event_completed_t *c = data;
        if (c->total > 0) dl_total = c->total;
        dl_bytes = dl_total;
        have = 1;
        pct = 100;
    }
    emit_event("Downloading", pkg, "", have, pct, (long long)dl_bytes, (long long)dl_total);
}

static void question_cb(void *ctx, alpm_question_t *q) {
    (void)ctx;
    if (!q) return;
    switch (q->type) {
        case ALPM_QUESTION_INSTALL_IGNOREPKG:
            q->install_ignorepkg.install = explicit_install_target(alpm_pkg_get_name(q->install_ignorepkg.pkg));
            break;
        case ALPM_QUESTION_REPLACE_PKG:
            q->replace.replace = !alpm_pkg_should_ignore(handle, q->replace.oldpkg) ||
                explicit_install_target(alpm_pkg_get_name(q->replace.oldpkg));
            break;
        case ALPM_QUESTION_CONFLICT_PKG:
            q->any.answer = 1;
            break;
        case ALPM_QUESTION_SELECT_PROVIDER:
            q->any.answer = 0;
            break;
        case ALPM_QUESTION_IMPORT_KEY:
            q->any.answer = 0; /* No package key import in the unsigned distribution path. */
            break;
        case ALPM_QUESTION_REMOVE_PKGS:
            /* 0 = do not drop unresolvable targets (that would be a partial upgrade) */
            q->any.answer = 0;
            break;
        default:
            q->any.answer = 0;
            break;
    }
}


static void expand_alpm_url(char *out, size_t n, const char *url) {
    const char *slash = strrchr(url, '/');
    char repo[64] = "core";
    if (slash && slash[1]) {
        snprintf(repo, sizeof(repo), "%s", slash + 1);
        char *dot = strchr(repo, '.');
        if (dot) *dot = 0;
    }
    size_t o = 0;
    for (const char *p = url; *p && o + 1 < n; ) {
        if (strncmp(p, "$repo", 5) == 0) {
            size_t rl = strlen(repo);
            if (o + rl >= n) break;
            memcpy(out + o, repo, rl);
            o += rl;
            p += 5;
        } else if (strncmp(p, "$arch", 5) == 0) {
            const char *a = "aarch64";
            if (o + 7 >= n) break;
            memcpy(out + o, a, 7);
            o += 7;
            p += 5;
        } else {
            out[o++] = *p++;
        }
    }
    out[o] = 0;
}

static int fetch_cb(void *ctx, const char *url, const char *localpath, int force) {
    (void)ctx;
    char real_url[512];
    if (strchr(url, '$')) {
        expand_alpm_url(real_url, sizeof(real_url), url);
    } else {
        snprintf(real_url, sizeof(real_url), "%s", url);
    }
    const char *base = strrchr(real_url, '/');
    if (!base || !base[1] || !localpath) return -1;
    char dest[512];
    size_t lp = strlen(localpath);
    if (lp && localpath[lp - 1] == '/') {
        snprintf(dest, sizeof(dest), "%s%s", localpath, base + 1);
    } else {
        snprintf(dest, sizeof(dest), "%s/%s", localpath, base + 1);
    }
    /* Use a copy for independent package data outside the .l2s store. */
    struct stat st;
    if (lstat(dest, &st) == 0) {
        if (S_ISLNK(st.st_mode)) {
            unlink(dest);
        } else if (!force && S_ISREG(st.st_mode) && st.st_size > 0) {
            return unsigned_repository_database(dest) ? -1 : 1;
        }
    }
    pkglog("fetch %s -> %s", real_url, dest);
    pid_t pid = fork();
    if (pid < 0) return -1;
    if (pid == 0) {
        execl("/usr/bin/curl", "curl", "-fsSL", "--retry", "2",
            "--connect-timeout", "15", "-o", dest, real_url, (char *)NULL);
        _exit(127);
    }
    int wst = 0;
    if (waitpid(pid, &wst, 0) != pid) return -1;
    if (WIFEXITED(wst) && WEXITSTATUS(wst) == 0) return unsigned_repository_database(dest);
    if (strstr(real_url, ".sig")) {
        pkglog("fetch optional sig skipped url=%s", real_url);
        unlink(dest);
        return 0;
    }
    pkglog("fetch fail url=%s wait=%d", real_url, wst);
    return -1;
}

static void log_cb(void *ctx, alpm_loglevel_t level, const char *fmt, va_list args) {
    (void)ctx;
    if (!(level & (ALPM_LOG_ERROR | ALPM_LOG_WARNING))) return;
    char buf[512];
    vsnprintf(buf, sizeof(buf), fmt, args);
    size_t n = strlen(buf);
    while (n && (buf[n - 1] == '\n' || buf[n - 1] == '\r')) buf[--n] = 0;
    pkglog("alpm %s", buf);
}

static int load_handle(void) {
    alpm_errno_t err = 0;
    if (!local_database_version_present("/var/lib/pacman")) {
        pkglog("local database version file unavailable");
        return -1;
    }
    handle = alpm_initialize("/", "/var/lib/pacman", &err);
    if (!handle) return err == ALPM_ERR_HANDLE_LOCK ? 7002 : 7001;
    /* SRT cannot land libalpm's downloader sandbox / DownloadUser=alpm. */
    alpm_option_set_disable_sandbox_filesystem(handle, 1);
    alpm_option_set_disable_sandbox_syscalls(handle, 1);
    mkdir("/var/cache/pacman", 0755);
    mkdir("/var/cache/pacman/pkg", 0755);
    alpm_option_add_cachedir(handle, "/var/cache/pacman/pkg/");
    alpm_option_set_gpgdir(handle, "/etc/pacman.d/gnupg/");
    alpm_option_set_logfile(handle, "/run/spatialdesktop/package-service.log");
    alpm_option_set_logcb(handle, log_cb, NULL);
    /* App Center accepts unsigned packages and databases. */
    alpm_option_set_default_siglevel(handle, 0);
    alpm_option_set_eventcb(handle, event_cb, NULL);
    alpm_option_set_progresscb(handle, progress_cb, NULL);
    alpm_option_set_dlcb(handle, dl_cb, NULL);
    alpm_option_set_questioncb(handle, question_cb, NULL);
    alpm_option_set_fetchcb(handle, fetch_cb, NULL);
    alpm_option_set_checkspace(handle, 1);
    if (upgrade_load_policy(handle)) return 7007;
    /* Fixed project source, staged from a verified catalog by the Host. No mirror fallback. */
    FILE *source = fopen("/etc/spatialdesktop/appcenter-source", "r");
    if (source) {
        char url[256] = {0}, extra[2];
        const char *prefix = "file:///usr/local/share/spatialdesktop/appcenter/repos/";
        int valid = fgets(url, sizeof(url), source) != NULL;
        valid = valid && !fgets(extra, sizeof(extra), source);
        fclose(source);
        url[strcspn(url, "\r\n")] = 0;
        const char *id = url + (strlen(url) >= strlen(prefix) ? strlen(prefix) : strlen(url));
        const char *tail = strchr(id, '/');
        valid = valid && strncmp(url, prefix, strlen(prefix)) == 0 && tail &&
            tail > id && tail - id <= 80 && strcmp(tail, "/repo") == 0;
        if (valid) for (const char *p = id; p < tail; p++) {
            if (!((*p >= 'a' && *p <= 'z') || (*p >= 'A' && *p <= 'Z') ||
                (*p >= '0' && *p <= '9') || *p == '-' || *p == '_' || *p == '.')) valid = 0;
        }
        if (!valid || strstr(id, "..")) return 7001;
        alpm_db_t *db = alpm_register_syncdb(handle, "spatial", ALPM_SIG_USE_DEFAULT);
        if (!db || alpm_db_add_server(db, url)) return 7001;
    }
    generation++;
    return 0;
}

/* Rebuild through public APIs while preserving every option set by load_handle.
 * The prior handle stays alive until the replacement and snapshot are ready. */
static alpm_handle_t *reopen_configured_handle(void) {
    if (!local_database_version_present(alpm_option_get_dbpath(handle))) return NULL;
    alpm_errno_t error;
    alpm_handle_t *next = alpm_initialize(alpm_option_get_root(handle),
        alpm_option_get_dbpath(handle), &error);
    if (!next) return NULL;
#define COPY_OPTION(name) do { if (alpm_option_set_##name(next, alpm_option_get_##name(handle))) goto fail; } while (0)
    COPY_OPTION(disable_sandbox_filesystem);
    COPY_OPTION(disable_sandbox_syscalls);
    COPY_OPTION(cachedirs);
    COPY_OPTION(checkspace);
    COPY_OPTION(default_siglevel);
    COPY_OPTION(ignorepkgs);
    COPY_OPTION(ignoregroups);
    const char *gpgdir = alpm_option_get_gpgdir(handle), *logfile = alpm_option_get_logfile(handle);
    if (gpgdir && alpm_option_set_gpgdir(next, gpgdir)) goto fail;
    if (logfile && alpm_option_set_logfile(next, logfile)) goto fail;
#undef COPY_OPTION
#define COPY_CALLBACK(name) do { if (alpm_option_set_##name(next, alpm_option_get_##name(handle), alpm_option_get_##name##_ctx(handle))) goto fail; } while (0)
    COPY_CALLBACK(logcb);
    COPY_CALLBACK(eventcb);
    COPY_CALLBACK(progresscb);
    COPY_CALLBACK(dlcb);
    COPY_CALLBACK(questioncb);
    COPY_CALLBACK(fetchcb);
#undef COPY_CALLBACK
    for (alpm_list_t *i = alpm_get_syncdbs(handle); i; i = alpm_list_next(i)) {
        alpm_db_t *old = i->data;
        alpm_db_t *db = alpm_register_syncdb(next, alpm_db_get_name(old), alpm_db_get_siglevel(old));
        int usage;
        if (!db || alpm_db_set_servers(db, alpm_db_get_servers(old)) ||
                alpm_db_get_usage(old, &usage) || alpm_db_set_usage(db, usage)) goto fail;
    }
    /* Fill local cache before the second filesystem scan, not after accepting it. */
    if (!local_database_integrity(next)) goto fail;
    return next;
fail:
    alpm_release(next);
    return NULL;
}

static int database_external_lock(void) {
    if (!handle) return 7007;
    struct stat st;
    if (lstat(alpm_option_get_lockfile(handle), &st) == 0) return 7002;
    return errno == ENOENT ? 0 : 7007;
}

static void invalidate_database_plan(void) {
    generation++;
    if (phase == PHASE_AWAITING) clear_tx(PHASE_FAILED); /* retain original tx terminal */
}

static int reconcile_database(int own_lock) {
    /* Production main seeds this before accepting RPCs. Emitter-only unit fixtures
     * may use libalpm directly without initializing the service lifecycle. */
    if (!observed_database.records) return 0;
    int locked = own_lock ? 0 : database_external_lock();
    if (locked) return locked;
    struct database_state current, after;
    if (database_state_take(alpm_option_get_dbpath(handle), &current)) return 7007;
    if (database_state_equal(&observed_database, &current)) {
        database_state_free(&current);
        if (!local_integrity_verified) {
            /* First accepted DB access also owns the lock: startup may already be damaged. */
            int acquired = !own_lock;
            if (acquired && alpm_trans_init(handle, 0))
                return alpm_errno(handle) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007;
            int valid = local_database_integrity(handle);
            if (acquired) alpm_trans_release(handle);
            if (!valid) return 7007;
            local_integrity_verified = 1;
        }
        return own_lock ? 0 : database_external_lock();
    }
    invalidate_database_plan();
    int acquired = !own_lock;
    if (acquired && alpm_trans_init(handle, 0)) {
        database_state_free(&current);
        return alpm_errno(handle) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007;
    }
    alpm_handle_t *next = reopen_configured_handle();
    if (acquired) alpm_trans_release(handle);
    if (!next) { database_state_free(&current); return 7007; }
    if (database_state_take(alpm_option_get_dbpath(handle), &after)) {
        alpm_release(next);
        database_state_free(&current);
        return 7007;
    }
    int stable = database_state_equal(&current, &after);
    database_state_free(&after);
    locked = own_lock ? 0 : database_external_lock();
    if (!stable || locked) {
        alpm_release(next);
        database_state_free(&current);
        return locked ? locked : 7003;
    }
    alpm_handle_t *old = handle;
    handle = next;
    local_integrity_verified = 1;
    if (!own_lock) alpm_release(old); /* reader wrapper retains this lock owner */
    database_state_free(&observed_database);
    observed_database = current;
    pkglog("database cache reloaded generation=%d", generation);
    return 0;
}

#include "install-repair.h"

static int database_changed_under_lock(void) {
    if (!observed_database.records) return 0;
    struct database_state current;
    if (database_state_take(alpm_option_get_dbpath(handle), &current)) return 7007;
    int changed = !database_state_equal(&observed_database, &current);
    database_state_free(&current);
    return changed ? 7003 : 0;
}

static int equal_policy(const alpm_list_t *left, const alpm_list_t *right) {
    while (left && right) {
        if (strcmp(left->data, right->data)) return 0;
        left = left->next; right = right->next;
    }
    return !left && !right;
}

static alpm_pkg_t *find_sync(const char *name) {
    for (alpm_list_t *i = alpm_get_syncdbs(handle); i; i = alpm_list_next(i)) {
        alpm_pkg_t *p = alpm_db_get_pkg(i->data, name);
        if (p) return p;
    }
    return NULL;
}

static void emit_pkg_list(int fd, const char *id, alpm_list_t *pkgs, int from_local, int offset) {
    char ids[512];
    json_str(ids, sizeof(ids), id);
    char body[MAX_LINE - 128];
    size_t o = 0;
    body[0] = 0;
    int first = 1;
    alpm_list_t *i = pkgs;
    for (int skipped = 0; i && skipped < offset; skipped++) i = alpm_list_next(i);
    int count = 0;
    for (; i && count < PAGE_SIZE; i = alpm_list_next(i), count++) {
        alpm_pkg_t *p = i->data;
        const char *name = alpm_pkg_get_name(p);
        const char *ver = alpm_pkg_get_version(p);
        const char *desc = alpm_pkg_get_desc(p);
        if (!desc) desc = "";
        char ns[80], vs[80], ds[200];
        json_str(ns, sizeof(ns), name);
        json_str(vs, sizeof(vs), ver);
        json_str(ds, sizeof(ds), desc);
        int n = snprintf(body + o, sizeof(body) - o,
            "%s{\"name\":%s,\"version\":%s,\"description\":%s,\"installed\":%s}",
            first ? "" : ",", ns, vs, ds,
            from_local ? "true" : (alpm_db_get_pkg(alpm_get_localdb(handle), name) ? "true" : "false"));
        if (n < 0 || (size_t)n >= sizeof(body) - o) {
            err_reply(fd, id, 7001, "package page overflow");
            return;
        }
        o += (size_t)n;
        first = 0;
    }
    char next[32];
    if (i) snprintf(next, sizeof(next), "%d", offset + count);
    else snprintf(next, sizeof(next), "null");
    reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":true,\"generation\":%d,\"epoch\":\"%s\",\"offset\":%d,\"nextOffset\":%s,\"packages\":[%s]}",
        PROTO_V, ids, generation, service_epoch, offset, next, body);
}

static void op_list(int fd, const char *id, int offset) {
    emit_pkg_list(fd, id, alpm_db_get_pkgcache(alpm_get_localdb(handle)), 1, offset);
}

static void op_search(int fd, const char *id, const char *query, int offset) {
    alpm_list_t *needles = NULL;
    needles = alpm_list_add(needles, (void *)query);
    alpm_list_t *hits = NULL;
    for (alpm_list_t *i = alpm_get_syncdbs(handle); i; i = alpm_list_next(i)) {
        alpm_list_t *one = NULL;
        if (alpm_db_search(i->data, needles, &one) != 0) {
            continue;
        }
        for (alpm_list_t *j = one; j; j = alpm_list_next(j)) {
            hits = alpm_list_add(hits, j->data);
        }
        alpm_list_free(one);
    }
    alpm_list_free(needles);
    emit_pkg_list(fd, id, hits, 0, offset);
    alpm_list_free(hits);
}

#define DESKTOP_PREFIX "usr/share/applications/"
#define MAX_DESKTOP_NAME_BYTES 255
#define DESKTOP_PATH_BYTES (sizeof(DESKTOP_PREFIX) - 1 + MAX_DESKTOP_NAME_BYTES)

static int is_desktop_file(const char *name) {
    size_t pl = sizeof(DESKTOP_PREFIX) - 1;
    return name && strncmp(name, DESKTOP_PREFIX, pl) == 0 &&
        ends_with(name, ".desktop") && !strchr(name + pl, '/');
}

/* Preserve complete filenames, including JSON escapes, within the filesystem byte budget. */
static int desktop_path_json(char *out, const char *name) {
    if (strlen(name) > DESKTOP_PATH_BYTES) return -1;
    size_t o = 0;
    out[o++] = '"';
    for (const unsigned char *p = (const unsigned char *)name; *p; p++) {
        if (*p < 0x20) {
            snprintf(out + o, 7, "\\u%04x", *p);
            o += 6;
        } else {
            if (*p == '"' || *p == '\\') out[o++] = '\\';
            out[o++] = (char)*p;
        }
    }
    out[o++] = '"';
    out[o] = 0;
    return 0;
}

/* The public file-list getter can silently return an empty cached structure on local
 * metadata I/O failure. Preflight its required database file before loading that cache. */
static int local_files_readable(alpm_pkg_t *p, size_t *file_count) {
    *file_count = SIZE_MAX; /* sync DB has no local file-list metadata */
    if (alpm_pkg_get_origin(p) != ALPM_PKG_FROM_LOCALDB) return 1;
    const char *name = alpm_pkg_get_name(p), *version = alpm_pkg_get_version(p);
    if (!name || !version || !valid_pkgname(name) || strchr(version, '/')) return 0;
    char path[4096];
    int n = snprintf(path, sizeof(path), "%s/local/%s-%s/files", alpm_option_get_dbpath(handle), name, version);
    if (n < 0 || (size_t)n >= sizeof(path)) return 0;
    int fd = open(path, O_RDONLY | O_CLOEXEC | O_NONBLOCK);
    if (fd < 0) return 0;
    struct stat st;
    if (fstat(fd, &st) != 0 || !S_ISREG(st.st_mode)) { close(fd); return 0; }
    FILE *file = fdopen(fd, "rb");
    if (!file) { close(fd); return 0; }
    int ok = local_files_metadata_check(file, file_count);
    if (fclose(file) != 0) ok = 0;
    return ok;
}

static int emit_desktop_files(alpm_pkg_t *p, char *out, size_t cap, int offset,
        int *next_offset, int *total_files) {
    size_t expected_count;
    if (!local_files_readable(p, &expected_count)) return -2;
    alpm_filelist_t *fl = alpm_pkg_get_files(p);
    if (!fl || (fl->count && !fl->files)) return -2;
    if (expected_count != SIZE_MAX && fl->count != expected_count) return -2;
    size_t total = 0;
    if (fl && fl->files) {
        for (size_t i = 0; i < fl->count; i++) if (is_desktop_file(fl->files[i].name)) total++;
    }
    if (total > 100000 || (size_t)offset > total) return -1;
    *total_files = (int)total;
    *next_offset = -1;
    out[0] = 0;
    size_t o = 0;
    int index = 0, count = 0;
    if (!fl || !fl->files) return 0;
    for (size_t i = 0; i < fl->count; i++) {
        const char *name = fl->files[i].name;
        if (!is_desktop_file(name)) continue;
        if (index++ < offset) continue;
        char js[DESKTOP_PATH_BYTES * 6 + 3];
        if (desktop_path_json(js, name) != 0) return -1;
        size_t len = strlen(js);
        if (count == PAGE_SIZE || o + len + (count ? 1 : 0) + 1 > cap) {
            if (!count) return -1;
            *next_offset = offset + count;
            break;
        }
        if (count) out[o++] = ',';
        memcpy(out + o, js, len + 1);
        o += len;
        count++;
    }
    return 0;
}

static void op_details(int fd, const char *id, const char *name, int offset) {
    alpm_pkg_t *p = alpm_db_get_pkg(alpm_get_localdb(handle), name);
    int installed = p != NULL;
    if (!p) p = find_sync(name);
    if (!p) {
        err_reply(fd, id, 7001, "unknown package");
        return;
    }
    const char *arch = alpm_pkg_get_arch(p);
    if (!arch) arch = "";
    const char *repo = "";
    alpm_db_t *db = alpm_pkg_get_db(p);
    if (db) {
        repo = alpm_db_get_name(db);
        if (!repo) repo = "";
    }
    off_t dl = alpm_pkg_download_size(p);
    off_t inst = alpm_pkg_get_isize(p);
    char ids[512], ns[80], vs[80], ds[200], as[40], rs[40];
    char desks[MAX_LINE - 1024];
    int next_offset, total_files;
    char next[32];
    json_str(ids, sizeof(ids), id);
    json_str(ns, sizeof(ns), alpm_pkg_get_name(p));
    json_str(vs, sizeof(vs), alpm_pkg_get_version(p));
    json_str(ds, sizeof(ds), alpm_pkg_get_desc(p) ? alpm_pkg_get_desc(p) : "");
    json_str(as, sizeof(as), arch);
    json_str(rs, sizeof(rs), repo);
    int page_status = emit_desktop_files(p, desks, sizeof(desks), offset, &next_offset, &total_files);
    if (page_status != 0) {
        err_reply(fd, id, page_status == -2 ? 7007 : 7001,
            page_status == -2 ? "package file metadata unreadable" : "invalid desktop file page");
        return;
    }
    if (next_offset >= 0) snprintf(next, sizeof(next), "%d", next_offset);
    else snprintf(next, sizeof(next), "null");
    reply(fd,
        "{\"v\":%d,\"id\":%s,\"ok\":true,\"name\":%s,\"version\":%s,\"description\":%s,"
        "\"installed\":%s,\"architecture\":%s,\"repo\":%s,\"downloadSize\":%lld,"
        "\"installSize\":%lld,\"generation\":%d,\"epoch\":\"%s\",\"offset\":%d,"
        "\"nextOffset\":%s,\"totalFiles\":%d,\"desktopFiles\":[%s]}",
        PROTO_V, ids, ns, vs, ds, installed ? "true" : "false", as, rs,
        (long long)dl, (long long)inst, generation, service_epoch, offset, next, total_files, desks);
}

static int copy_plan_item(struct plan_item *item, int action, alpm_pkg_t *p) {
    char ns[80], vs[80], ds[96];
    const char *desc = alpm_pkg_get_desc(p);
    json_str(ns, sizeof(ns), alpm_pkg_get_name(p));
    json_str(vs, sizeof(vs), alpm_pkg_get_version(p));
    json_str(ds, sizeof(ds), desc ? desc : "");
    item->action = action;
    int n = snprintf(item->json, sizeof(item->json),
        "{\"name\":%s,\"version\":%s,\"description\":%s}", ns, vs, ds);
    return n < 0 || (size_t)n >= sizeof(item->json) ? -1 : 0;
}

/* Copy the prepared transaction before libalpm releases its package objects. */
static int capture_plan(void) {
    size_t count = alpm_list_count(alpm_trans_get_add(handle)) +
        alpm_list_count(alpm_trans_get_remove(handle));
    if (count > MAX_PLAN_ITEMS) return -1;
    struct plan_item *items = count ? calloc(count, sizeof(*items)) : NULL;
    if (count && !items) return -1;
    off_t download = 0, install = 0;
    int unknown = 0, index = 0;
    for (alpm_list_t *i = alpm_trans_get_add(handle); i; i = alpm_list_next(i)) {
        alpm_pkg_t *p = i->data;
        int action = alpm_db_get_pkg(alpm_get_localdb(handle), alpm_pkg_get_name(p)) ? 1 : 0;
        if (copy_plan_item(&items[index++], action, p) != 0) { free(items); return -1; }
        off_t dsz = alpm_pkg_download_size(p), isz = alpm_pkg_get_isize(p);
        if (dsz < 0 || isz < 0 || dsz > INT64_MAX - download || isz > INT64_MAX - install) {
            free(items);
            return -1;
        }
        download += dsz;
        install += isz;
        if (!dsz && !isz) unknown = 1;
    }
    for (alpm_list_t *i = alpm_trans_get_remove(handle); i; i = alpm_list_next(i)) {
        if (copy_plan_item(&items[index++], 2, i->data) != 0) { free(items); return -1; }
    }
    free(plan_items);
    plan_items = items;
    plan_item_count = (int)count;
    plan_download_bytes = download;
    plan_install_bytes = install;
    plan_unknown_sizes = unknown;
    return 0;
}

static void emit_plan_page(int fd, const char *id, int offset) {
    char bodies[3][PAGE_SIZE * 320 + 1] = {{0}};
    size_t lengths[3] = {0};
    int end = offset + PAGE_SIZE;
    if (end > plan_item_count) end = plan_item_count;
    for (int i = offset; i < end; i++) {
        struct plan_item *item = &plan_items[i];
        int action = item->action;
        size_t n = strlen(item->json);
        if (lengths[action]) bodies[action][lengths[action]++] = ',';
        memcpy(bodies[action] + lengths[action], item->json, n + 1);
        lengths[action] += n;
    }
    char ids[512], txs[80], hs[96], next[32];
    json_str(ids, sizeof(ids), id);
    json_str(txs, sizeof(txs), plan_tx);
    json_str(hs, sizeof(hs), plan_hash);
    if (end < plan_item_count) snprintf(next, sizeof(next), "%d", end);
    else snprintf(next, sizeof(next), "null");
    reply(fd,
        "{\"v\":%d,\"id\":%s,\"ok\":true,\"tx\":%s,\"generation\":%d,\"planHash\":%s,"
        "\"offset\":%d,\"nextOffset\":%s,\"totalItems\":%d,"
        "\"adds\":[%s],\"upgrades\":[%s],\"removes\":[%s],\"downloadBytes\":%lld,"
        "\"installBytes\":%lld,\"unknownSizes\":%s}",
        PROTO_V, ids, txs, plan_generation, hs, offset, next, plan_item_count,
        bodies[0], bodies[1], bodies[2], (long long)plan_download_bytes,
        (long long)plan_install_bytes, plan_unknown_sizes ? "true" : "false");
}

static int apply_plan_targets(int kind) {
    if (kind != 2) {
        if (alpm_sync_sysupgrade(handle, 0) != 0) return -1;
    }
    if (kind == 1) {
        for (int i = 0; i < plan_npkgs; i++) {
            alpm_pkg_t *p = find_sync(plan_pkgs[i]);
            if (!p) return -1;
            if (alpm_add_pkg(handle, p) != 0) {
                if (alpm_errno(handle) != ALPM_ERR_TRANS_DUP_TARGET) return -1;
            }
        }
    } else if (kind == 2) {
        for (int i = 0; i < plan_npkgs; i++) {
            if (is_protected(plan_pkgs[i])) return -2;
            alpm_pkg_t *p = alpm_db_get_pkg(alpm_get_localdb(handle), plan_pkgs[i]);
            if (!p || alpm_remove_pkg(handle, p) != 0) return -1;
        }
    }
    return 0;
}

static int prepare_plan(int fd, const char *id, int kind) {
    if (recovery) {
        busy = 0;
        phase = PHASE_IDLE;
        err_reply(fd, id, 7006, recovery_detail);
        return -1;
    }
    if (!handle) {
        busy = 0;
        phase = PHASE_IDLE;
        err_reply(fd, id, 7002, "lock");
        return -1;
    }
    if (upgrade_load_policy(handle)) {
        clear_tx(PHASE_FAILED);
        err_reply(fd, id, 7007, "upgrade exclusions unavailable");
        return -1;
    }
    plan_kind = kind;
    phase = PHASE_RESOLVING;
    busy = 1;
    if (cancel_requested) {
        busy = 0;
        cancel_requested = 0;
        phase = PHASE_IDLE;
        err_reply(fd, id, 7008, "cancelled");
        return -1;
    }
    if (alpm_trans_init(handle, 0) != 0) {
        int code = alpm_errno(handle) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007;
        busy = 0;
        phase = PHASE_IDLE;
        err_reply(fd, id, code, alpm_strerror(alpm_errno(handle)));
        return -1;
    }
    int database_status = database_changed_under_lock();
    if (database_status) {
        alpm_trans_release(handle);
        clear_tx(PHASE_IDLE);
        err_reply(fd, id, database_status, "database changed before plan preparation");
        return -1;
    }
    int applied = apply_plan_targets(kind);
    if (applied == -2) {
        alpm_trans_release(handle);
        busy = 0;
        phase = PHASE_IDLE;
        err_reply(fd, id, 7007, "protected");
        return -1;
    }
    if (applied != 0) {
        alpm_trans_release(handle);
        busy = 0;
        phase = PHASE_IDLE;
        err_reply(fd, id, 7007, alpm_strerror(alpm_errno(handle)));
        return -1;
    }
    alpm_list_t *data = NULL;
    if (alpm_trans_prepare(handle, &data) != 0) {
        alpm_errno_t err = alpm_errno(handle);
        alpm_trans_release(handle);
        busy = 0;
        phase = PHASE_IDLE;
        err_reply(fd, id, map_alpm_err(err), alpm_strerror(err));
        return -1;
    }
    if (kind == 2) {
        for (alpm_list_t *i = alpm_trans_get_remove(handle); i; i = alpm_list_next(i)) {
            alpm_pkg_t *p = i->data;
            if (is_protected(alpm_pkg_get_name(p))) {
                alpm_trans_release(handle);
                busy = 0;
                phase = PHASE_IDLE;
                err_reply(fd, id, 7007, "protected");
                return -1;
            }
        }
    }
    if (!ignored_changes_allowed(kind)) {
        alpm_trans_release(handle);
        clear_tx(PHASE_FAILED);
        err_reply(fd, id, 7009, "transaction would change another ignored application");
        return -1;
    }
    if (capture_plan() != 0) {
        alpm_trans_release(handle);
        clear_tx(PHASE_IDLE);
        err_reply(fd, id, 7007, "plan snapshot unavailable or too large");
        return -1;
    }
    if (package_transaction_id(plan_tx, getrandom) != 0) {
        alpm_trans_release(handle);
        clear_tx(PHASE_IDLE);
        err_reply(fd, id, 7007, "transaction identity unavailable");
        return -1;
    }
    plan_generation = generation;
    plan_kind = kind;
    snprintf(plan_hash, sizeof(plan_hash), "%s", plan_tx);
    plan_ignored_packages = alpm_list_strdup(alpm_option_get_ignorepkgs(handle));
    plan_ignored_groups = alpm_list_strdup(alpm_option_get_ignoregroups(handle));
    if ((alpm_option_get_ignorepkgs(handle) && !plan_ignored_packages) ||
        (alpm_option_get_ignoregroups(handle) && !plan_ignored_groups)) {
        alpm_trans_release(handle);
        clear_tx(PHASE_FAILED);
        err_reply(fd, id, 7007, "plan policy snapshot unavailable");
        return -1;
    }
    alpm_trans_release(handle);
    busy = 0;
    phase = PHASE_AWAITING;
    emit_plan_page(fd, id, 0);
    return 0;
}

#include "interrupted-files.h"

static void op_commit(int fd, const char *id, const char *tx, int gen, const char *hash, int repair) {
    if (recovery) {
        err_reply(fd, id, 7006, recovery_detail);
        return;
    }
    if (phase != PHASE_AWAITING || !plan_tx[0] || strcmp(tx, plan_tx) != 0 || gen != plan_generation ||
            gen != generation || strcmp(hash, plan_hash) != 0) {
        err_reply(fd, id, 7003, "generation or plan hash changed");
        return;
    }
    if (!handle) {
        err_reply(fd, id, 7002, "lock");
        return;
    }
    if (upgrade_load_policy(handle)) {
        err_reply(fd, id, 7007, "upgrade exclusions unavailable");
        return;
    }
    if (!equal_policy(plan_ignored_packages, alpm_option_get_ignorepkgs(handle)) ||
        !equal_policy(plan_ignored_groups, alpm_option_get_ignoregroups(handle))) {
        clear_tx(PHASE_FAILED);
        err_reply(fd, id, 7003, "upgrade exclusions changed after planning");
        return;
    }
    if (alpm_trans_init(handle, 0) != 0) {
        err_reply(fd, id, alpm_errno(handle) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007,
            alpm_strerror(alpm_errno(handle)));
        return;
    }
    int database_status = database_changed_under_lock();
    if (database_status) {
        alpm_trans_release(handle);
        if (database_status == 7003) invalidate_database_plan();
        err_reply(fd, id, database_status, "database changed before commit preparation");
        return;
    }
    busy = 1;
    cancel_requested = 0;
    cancel_blocked = 0;
    phase = PHASE_DOWNLOADING;
    event_fd = fd;
    snprintf(event_req_id, sizeof(event_req_id), "%s", id);
    dl_bytes = 0;
    dl_total = 0;
    int kind = plan_kind;
    int applied = apply_plan_targets(kind);
    if (applied == -2) {
        alpm_trans_release(handle);
        clear_tx(PHASE_FAILED);
        err_reply(fd, id, 7007, "protected");
        return;
    }
    if (applied != 0) {
        alpm_errno_t err = alpm_errno(handle);
        alpm_trans_release(handle);
        clear_tx(PHASE_FAILED);
        err_reply(fd, id, map_alpm_err(err), alpm_strerror(err));
        return;
    }
    alpm_list_t *data = NULL;
    if (alpm_trans_prepare(handle, &data) != 0) {
        alpm_errno_t err = alpm_errno(handle);
        int code = map_alpm_err(err);
        alpm_trans_release(handle);
        /* Preparation has not committed packages; report its real failure. */
        clear_tx(code == 7008 ? PHASE_CANCELLED : PHASE_FAILED);
        err_reply(fd, id, code, alpm_strerror(err));
        return;
    }
    if (!ignored_changes_allowed(kind)) {
        alpm_trans_release(handle);
        clear_tx(PHASE_FAILED);
        err_reply(fd, id, 7009, "transaction would change another ignored application");
        return;
    }
    if (cancel_requested && !cancel_blocked) {
        alpm_trans_interrupt(handle);
    }
    struct file_repair files = { .directory = -1 };
    if (repair && kind == 1 && !cancel_requested) stage_interrupted_files(&files);
    /* Empty prepare returns success without advancing libalpm to PREPARED.
     * A confirmed no-op completes without invoking commit on that state. */
    if ((alpm_trans_get_add(handle) || alpm_trans_get_remove(handle)) &&
            alpm_trans_commit(handle, &data) != 0) {
        alpm_errno_t err = alpm_errno(handle);
        int saved = errno;
        int restored = finish_interrupted_files(&files, 0);
        pkglog("commit fail alpm=%s errno=%d (%s)", alpm_strerror(err), saved, strerror(saved));
        if (err == ALPM_ERR_FILE_CONFLICTS) {
            for (alpm_list_t *entry = data; entry; entry = alpm_list_next(entry)) {
                alpm_fileconflict_t *conflict = entry->data;
                /* Public package-tree paths only; never print home or arbitrary file contents. */
                const char *path = conflict->file;
                if (path && (!strncmp(path,"/usr/",5) || !strncmp(path,"/etc/",5) || !strncmp(path,"/var/",5)))
                    pkglog("package file conflict target=%.80s path=%.240s owner=%.80s",conflict->target,path,conflict->ctarget ? conflict->ctarget : "unowned");
                alpm_fileconflict_free(conflict);
            }
            alpm_list_free(data);
        }
        alpm_trans_release(handle);
        int code = map_alpm_err(err);
        if (!restored) {
            file_recovery_required();
            clear_tx(PHASE_RECOVERY);
            err_reply(fd, id, 7006, recovery_detail);
            return;
        }
        if (code == 7008 && !cancel_blocked) {
            clear_tx(PHASE_CANCELLED);
            err_reply(fd, id, 7008, "cancelled");
            return;
        }
        if (!cancel_blocked && (code == 7004 || code == 7005 || err == ALPM_ERR_FILE_CONFLICTS)) {
            clear_tx(PHASE_FAILED);
            err_reply(fd, id, code, err == ALPM_ERR_FILE_CONFLICTS ? "file_conflicts" : alpm_strerror(err));
            return;
        }
        recovery = 1;
        snprintf(recovery_detail, sizeof(recovery_detail), "%s", alpm_strerror(err));
        clear_tx(PHASE_RECOVERY);
        err_reply(fd, id, 7006, recovery_detail);
        return;
    }
    finish_interrupted_files(&files, 1);
    /* A successful no-op install must also repair a missing exclusion entry. */
    int exclusions_failed = kind == 1 && upgrade_record_targets(handle, plan_pkgs, plan_npkgs);
    alpm_trans_release(handle);
    generation++;
    if (exclusions_failed) {
        snprintf(post_tx, sizeof(post_tx), "%s", plan_tx);
        post_npkgs = plan_npkgs;
        memcpy(post_pkgs, plan_pkgs, sizeof(post_pkgs));
        clear_tx(PHASE_FAILED);
        err_reply(fd, id, 7007, "packages installed but upgrade exclusions could not be saved");
        return;
    }
    char ids[512];
    json_str(ids, sizeof(ids), id);
    int out_fd = fd;
    clear_tx(PHASE_COMPLETED);
    reply(out_fd, "{\"v\":%d,\"id\":%s,\"ok\":true,\"generation\":%d}", PROTO_V, ids, generation);
}

static void op_cancel(int fd, const char *id, const char *tx) {
    if (phase == PHASE_IDLE || phase == PHASE_COMPLETED || phase == PHASE_FAILED ||
        phase == PHASE_RECOVERY || phase == PHASE_CANCELLED) {
        err_reply(fd, id, 7003, "tx mismatch");
        return;
    }
    if (plan_tx[0]) {
        if (strcmp(tx, plan_tx) != 0) {
            err_reply(fd, id, 7003, "tx mismatch");
            return;
        }
    } else if (tx[0] && phase != PHASE_RESOLVING) {
        err_reply(fd, id, 7003, "tx mismatch");
        return;
    }
    int immediate = (phase == PHASE_RESOLVING || phase == PHASE_AWAITING || phase == PHASE_DOWNLOADING);
    char ids[512];
    json_str(ids, sizeof(ids), id);
    if (immediate && !cancel_blocked) {
        cancel_requested = 1;
        if (busy && handle) {
            alpm_trans_interrupt(handle);
            reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":true,\"deferred\":false}", PROTO_V, ids);
            return;
        }
        clear_tx(PHASE_CANCELLED);
        reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":true,\"deferred\":false}", PROTO_V, ids);
        return;
    }
    cancel_requested = 1;
    reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":true,\"deferred\":true}", PROTO_V, ids);
}

static void op_get_tx(int fd, const char *id) {
    char ids[512], txs[80];
    json_str(ids, sizeof(ids), id);
    json_str(txs, sizeof(txs), plan_tx);
    reply(fd,
        "{\"v\":%d,\"id\":%s,\"ok\":true,\"tx\":%s,\"phase\":\"%s\","
        "\"cancelRequested\":%s,\"busy\":%s,\"generation\":%d}",
        PROTO_V, ids, txs, post_npkgs && !strcmp(plan_tx, post_tx) ? "PostProcessingFailed" : phase_name(phase),
        cancel_requested ? "true" : "false",
        busy ? "true" : "false", generation);
}

static void pump_control(void) {
    if (pumping || listen_fd < 0) return;
    struct request_deadline budget;
    if (request_deadline_start(&budget, CONTROL_READ_BUDGET_MS)) return;
    pumping = 1;
    for (int n = 0; n < 8; n++) {
        if (!request_remaining_ms(&budget)) break;
        int cfd = accept(listen_fd, NULL, NULL);
        if (cfd < 0) break;
        if (cfd == event_fd) {
            continue;
        }
        struct ucred cred;
        socklen_t len = sizeof(cred);
        if (getsockopt(cfd, SOL_SOCKET, SO_PEERCRED, &cred, &len) != 0 || cred.uid != real_uid()) {
            close(cfd);
            continue;
        }
        char buf[MAX_LINE];
        struct request_reader reader = {0};
        if (request_frame_read(cfd, &reader, &budget, buf) >= 0) {
            handle_line(cfd, buf);
        }
        if (cfd != event_fd) close(cfd);
    }
    pumping = 0;
}

static int peer_ok(int fd) {
    struct ucred cred;
    socklen_t len = sizeof(cred);
    if (getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &cred, &len) != 0) return 0;
    uid_t owner = real_uid();
    if (cred.uid != owner) pkglog("peer rejected uid=%u owner=%u", (unsigned)cred.uid,(unsigned)owner);
    return cred.uid == owner;
}

static int op_allowed_when_busy(const char *op) {
    return strcmp(op, "get_tx") == 0 || strcmp(op, "cancel") == 0 ||
        strcmp(op, "get_recovery_state") == 0;
}

static void dispatch_line(int fd, const struct package_request *request) {
    int v = 0;
    if (request_int_field(request, "v", &v) != 0 || v != PROTO_V) {
        err_reply(fd, "", 7001, "missing or bad v");
        return;
    }
    char id[80] = {0}, op[40] = {0};
    request_string_field(request, "id", id, sizeof(id));
    if (request_string_field(request, "op", op, sizeof(op)) != 0) {
        err_reply(fd, id, 7001, "missing op");
        return;
    }
    if (busy && !op_allowed_when_busy(op)) {
        err_reply(fd, id, 7002, "transaction busy");
        return;
    }
    int database_op = strcmp(op, "plan_install") == 0 ||
        strcmp(op, "plan_remove") == 0 || strcmp(op, "plan_sysupgrade") == 0 ||
        strcmp(op, "commit") == 0 || strcmp(op, "commit_repair") == 0;
    if (!busy && (database_op || !strcmp(op, "repair_install"))) {
        int code = recovery ? 7006 : resume_interrupted_files();
        if (code) {
            err_reply(fd, id, code, code == 7006 ? recovery_detail : "database snapshot unavailable or locked");
            return;
        }
    }
    if (!busy && database_op) {
        int code = reconcile_database(0);
        if (code) { err_reply(fd, id, code, "database snapshot unavailable or locked"); return; }
    }
    int offset = 0;
    if (strcmp(op, "list_installed") == 0 || strcmp(op, "search") == 0 || strcmp(op, "get_details") == 0) {
        if (request_int_field(request, "offset", &offset) != 0 || offset < 0 || offset > 100000) {
            err_reply(fd, id, 7001, "invalid page offset");
            return;
        }
        if (offset > 0) {
            int expected_generation = -1;
            char expected_epoch[64];
            if (request_int_field(request, "generation", &expected_generation) != 0 ||
                request_string_field(request, "epoch", expected_epoch, sizeof(expected_epoch)) != 0) {
                err_reply(fd, id, 7001, "missing page identity");
                return;
            }
            if (expected_generation != generation || strcmp(expected_epoch, service_epoch) != 0) {
                err_reply(fd, id, 7003, "page snapshot changed");
                return;
            }
        }
    }
    if (strcmp(op, "list_installed") == 0) {
        op_list(fd, id, offset);
    } else if (strcmp(op, "search") == 0) {
        char q[80];
        if (request_string_field(request, "query", q, sizeof(q)) != 0) {
            err_reply(fd, id, 7001, "query");
            return;
        }
        for (char *p = q; *p; p++) {
            if (!(isalnum((unsigned char)*p) || strchr("@._+-*", *p))) {
                err_reply(fd, id, 7001, "query chars");
                return;
            }
        }
        op_search(fd, id, q, offset);
    } else if (strcmp(op, "get_details") == 0) {
        char name[MAX_NAME];
        if (request_string_field(request, "name", name, sizeof(name)) != 0 || !valid_pkgname(name)) {
            err_reply(fd, id, 7001, "name");
            return;
        }
        op_details(fd, id, name, offset);
    } else if (strcmp(op, "plan_install") == 0) {
        clear_tx(PHASE_IDLE);
        plan_npkgs = request->package_count;
        memcpy(plan_pkgs, request->packages, sizeof(plan_pkgs));
        busy = 1;
        if (refresh_sync_dbs(fd, id) != 0) {
            busy = 0;
            cancel_requested = 0;
            phase = PHASE_IDLE;
            return;
        }
        prepare_plan(fd, id, 1);
    } else if (strcmp(op, "plan_remove") == 0) {
        clear_tx(PHASE_IDLE);
        plan_npkgs = request->package_count;
        memcpy(plan_pkgs, request->packages, sizeof(plan_pkgs));
        prepare_plan(fd, id, 2);
    } else if (strcmp(op, "plan_sysupgrade") == 0) {
        clear_tx(PHASE_IDLE);
        plan_npkgs = 0;
        busy = 1;
        if (refresh_sync_dbs(fd, id) != 0) {
            busy = 0;
            cancel_requested = 0;
            phase = PHASE_IDLE;
            return;
        }
        prepare_plan(fd, id, 3);
    } else if (strcmp(op, "get_plan_page") == 0) {
        char tx[64], hash[96];
        int gen, page_offset;
        if (request_string_field(request, "tx", tx, sizeof(tx)) != 0 ||
            request_string_field(request, "planHash", hash, sizeof(hash)) != 0 ||
            request_int_field(request, "generation", &gen) != 0 ||
            request_int_field(request, "offset", &page_offset) != 0 ||
            page_offset < 0 || page_offset > MAX_PLAN_ITEMS) {
            err_reply(fd, id, 7001, "invalid plan page");
            return;
        }
        if (phase != PHASE_AWAITING || strcmp(tx, plan_tx) != 0 ||
            strcmp(hash, plan_hash) != 0 || gen != plan_generation || gen != generation) {
            err_reply(fd, id, 7003, "plan snapshot changed");
            return;
        }
        if (page_offset > plan_item_count) {
            err_reply(fd, id, 7001, "invalid plan page");
            return;
        }
        emit_plan_page(fd, id, page_offset);
    } else if (strcmp(op, "commit") == 0 || strcmp(op, "commit_repair") == 0) {
        char tx[64], hash[96];
        int gen = 0;
        if (request_string_field(request, "tx", tx, sizeof(tx)) != 0 ||
            request_string_field(request, "planHash", hash, sizeof(hash)) != 0 ||
            request_int_field(request, "generation", &gen) != 0) {
            err_reply(fd, id, 7001, "commit fields");
            return;
        }
        op_commit(fd, id, tx, gen, hash, !strcmp(op, "commit_repair"));
    } else if (strcmp(op, "cancel") == 0) {
        char tx[64];
        if (request_string_field(request, "tx", tx, sizeof(tx)) != 0) {
            err_reply(fd, id, 7001, "tx");
            return;
        }
        op_cancel(fd, id, tx);
    } else if (strcmp(op, "get_tx") == 0) {
        op_get_tx(fd, id);
    } else if (strcmp(op, "retry_postprocessing") == 0) {
        char tx[64];
        request_string_field(request, "tx", tx, sizeof(tx));
        if (!post_npkgs && phase == PHASE_COMPLETED && !strcmp(tx, plan_tx)) {
            char ids[512]; json_str(ids, sizeof(ids), id);
            reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":true}", PROTO_V, ids);
            return;
        }
        if (!post_npkgs || strcmp(tx, post_tx) || strcmp(tx, plan_tx)) {
            err_reply(fd, id, 7003, "postprocessing record unavailable; packages may already be installed");
            return;
        }
        int code = reconcile_database(0);
        if (code) { err_reply(fd, id, code, "database unavailable for postprocessing"); return; }
        if (alpm_trans_init(handle, 0)) {
            err_reply(fd, id, alpm_errno(handle) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007, "postprocessing lock unavailable");
            return;
        }
        busy = 1;
        int failed = upgrade_load_policy(handle) || upgrade_record_targets(handle, post_pkgs, post_npkgs);
        alpm_trans_release(handle);
        busy = 0;
        if (failed) {
            err_reply(fd, id, 7007, "packages installed but upgrade exclusions could not be saved");
            return;
        }
        post_tx[0] = 0; post_npkgs = 0;
        generation++;
        clear_tx(PHASE_COMPLETED);
        char ids[512]; json_str(ids, sizeof(ids), id);
        reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":true}", PROTO_V, ids);
    } else if (strcmp(op, "repair_install") == 0) {
        int code = repair_install_database();
        if (code) { err_reply(fd, id, code, "installation database repair unavailable"); return; }
        char ids[512];
        json_str(ids, sizeof(ids), id);
        reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":true}", PROTO_V, ids);
    } else if (strcmp(op, "repair_lock") == 0) {
        if (recovery) { err_reply(fd, id, 7006, recovery_detail); return; }
        const char *detail;
        int code = package_release_unused_lock(alpm_option_get_lockfile(handle), real_uid(), &detail);
        if (code) {
            err_reply(fd, id, code, detail);
            return;
        }
        invalidate_database_plan();
        code = resume_interrupted_files();
        if (code) {
            err_reply(fd, id, code, code == 7006 ? recovery_detail : "database snapshot unavailable or locked");
            return;
        }
        char ids[512];
        json_str(ids, sizeof(ids), id);
        pkglog("database lock repair completed");
        reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":true}", PROTO_V, ids);
    } else if (strcmp(op, "get_recovery_state") == 0) {
        char ids[512], d[256];
        json_str(ids, sizeof(ids), id);
        json_str(d, sizeof(d), recovery_detail);
        reply(fd, "{\"v\":%d,\"id\":%s,\"ok\":true,\"recoveryRequired\":%s,\"detail\":%s,\"generation\":%d}",
            PROTO_V, ids, recovery ? "true" : "false", d, generation);
    } else {
        err_reply(fd, id, 7001, "unknown op");
    }
}

static void handle_line(int fd, const char *line) {
    struct package_request parsed;
    const struct package_request *request = &parsed;
    if (package_request_parse(line, &parsed) || !request_valid(&parsed)) {
        err_reply(fd, "", 7001, "invalid request schema");
        return;
    }
    char op[40], id[80] = {0};
    int v;
    if (request_int_field(request, "v", &v) != 0 || v != PROTO_V ||
            request_string_field(request, "op", op, sizeof(op)) != 0) {
        dispatch_line(fd, request);
        return;
    }
    int reader = !strcmp(op, "list_installed") || !strcmp(op, "search") ||
        !strcmp(op, "get_details") || !strcmp(op, "get_plan_page") ||
        (!strcmp(op, "get_tx") && phase == PHASE_AWAITING);
    if (!reader || busy || !observed_database.records) {
        dispatch_line(fd, request);
        return;
    }
    request_string_field(request, "id", id, sizeof(id));
    alpm_handle_t *lock_owner = handle;
    if (alpm_trans_init(lock_owner, 0) != 0) {
        err_reply(fd, id, alpm_errno(lock_owner) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007,
            "database read lock unavailable");
        return;
    }
    int code = reconcile_database(1);
    if (code) err_reply(fd, id, code, "database snapshot unavailable");
    else dispatch_line(fd, request);
    alpm_trans_release(lock_owner);
    if (lock_owner != handle) alpm_release(lock_owner);
}

static void serve_client(int cfd) {
    struct request_deadline budget;
    if (request_deadline_start(&budget, REQUEST_READ_TIMEOUT_MS)) return;
    struct request_reader reader = {0};
    char frame[MAX_LINE];
    for (int count = 0; count < MAX_CONNECTION_REQUESTS; count++) {
        int result = request_frame_read(cfd, &reader, &budget, frame);
        if (result < 0) {
            if (result == REQUEST_TIMEOUT) pkglog("request input deadline exceeded");
            else if (result != REQUEST_EOF) pkglog("request framing or receive failed");
            break;
        }
        handle_line(cfd, frame);
    }
    if (event_fd == cfd) event_fd = -1; /* never cancel a transaction on disconnect */
}

int main(int argc, char **argv) {
    /* libarchive converts UTF-8 archive paths using the process character locale. */
    setlocale(LC_CTYPE, "C.UTF-8");
    if (argc == 3 && !strcmp(argv[1], "--prepare-repository"))
        return unsigned_repository_database(argv[2]) ? 1 : 0;
    const char *path = argc > 1 ? argv[1] : "/run/spatialdesktop/package.sock";
    if (package_transaction_id(service_epoch, getrandom) != 0) return 5;
    signal(SIGPIPE, SIG_IGN);
    umask(0077);
    unlink(path);
    listen_fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (listen_fd < 0) return 1;
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    snprintf(addr.sun_path, sizeof(addr.sun_path), "%s", path);
    if (bind(listen_fd, (struct sockaddr *)&addr, sizeof(addr)) != 0) return 2;
    if (listen(listen_fd, 8) != 0) return 3;
    int flags = fcntl(listen_fd, F_GETFL, 0);
    if (flags >= 0) fcntl(listen_fd, F_SETFL, flags | O_NONBLOCK);
    int rc = load_handle();
    if (rc != 0) { if (handle) alpm_release(handle); return 4; }
    if (!handle || database_state_take(alpm_option_get_dbpath(handle), &observed_database)) return 5;
    restore_pending = 1;
    resume_interrupted_files();
    for (;;) {
        struct pollfd pfd = { .fd = listen_fd, .events = POLLIN };
        int pr = poll(&pfd, 1, -1);
        if (pr <= 0) continue;
        int cfd = accept(listen_fd, NULL, NULL);
        if (cfd < 0) continue;
        if (!peer_ok(cfd)) {
            close(cfd);
            continue;
        }
        serve_client(cfd);
        shutdown(cfd, SHUT_RDWR);
        close(cfd);
    }
}
