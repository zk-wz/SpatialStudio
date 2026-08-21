/* PackageService: guest libalpm daemon. Line-delimited JSON on a filesystem
 * Unix socket. See protocol/package-schema/v1.md. */
#define _GNU_SOURCE
#include <alpm.h>
#include <ctype.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <unistd.h>
#include <time.h>
#include <stdarg.h>

#define PROTO_V 1
#define MAX_LINE 65536
#define MAX_NAME 64

static alpm_handle_t *handle;
static int generation;
static int recovery;
static char recovery_detail[256];
static char plan_tx[64];
static char plan_hash[96];
static int plan_generation;
static int plan_kind; /* 1 install 2 remove 3 sysupgrade */
static char plan_pkgs[16][MAX_NAME];
static int plan_npkgs;
static int busy;

static int json_unescape_into(const char *src, char *dst, size_t dstsz);

static void json_str(char *out, size_t n, const char *s) {
    size_t o = 0;
    if (o + 1 < n) out[o++] = '"';
    for (; s && *s && o + 2 < n; s++) {
        unsigned char c = (unsigned char)*s;
        if (c == '"' || c == '\\') {
            if (o + 3 >= n) break;
            out[o++] = '\\';
            out[o++] = (char)c;
        } else if (c < 0x20) {
            continue;
        } else {
            out[o++] = (char)c;
        }
    }
    if (o + 1 < n) out[o++] = '"';
    out[o] = 0;
}

static int extract_string(const char *json, const char *key, char *dst, size_t dstsz) {
    char pat[80];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(json, pat);
    if (!p) return -1;
    p = strchr(p + strlen(pat), ':');
    if (!p) return -1;
    p++;
    while (*p == ' ') p++;
    if (*p != '"') return -1;
    p++;
    return json_unescape_into(p, dst, dstsz);
}

static int json_unescape_into(const char *src, char *dst, size_t dstsz) {
    size_t o = 0;
    for (; *src && *src != '"' && o + 1 < dstsz; src++) {
        if (*src == '\\' && src[1]) {
            src++;
            dst[o++] = *src;
        } else {
            dst[o++] = *src;
        }
    }
    dst[o] = 0;
    return 0;
}

static int extract_int(const char *json, const char *key, int *out) {
    char pat[80];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(json, pat);
    if (!p) return -1;
    p = strchr(p + strlen(pat), ':');
    if (!p) return -1;
    *out = atoi(p + 1);
    return 0;
}

static int valid_pkgname(const char *s) {
    size_t n = strlen(s);
    if (n == 0 || n > MAX_NAME - 1) return 0;
    for (; *s; s++) {
        if (!(isalnum((unsigned char)*s) || strchr("@._+-", *s))) return 0;
    }
    return 1;
}

static int extract_pkg_array(const char *json, const char *key) {
    char pat[80];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(json, pat);
    if (!p) return -1;
    p = strchr(p, '[');
    if (!p) return -1;
    p++;
    plan_npkgs = 0;
    while (*p && *p != ']' && plan_npkgs < 16) {
        while (*p && *p != '"' && *p != ']') p++;
        if (*p != '"') break;
        p++;
        char name[MAX_NAME];
        size_t o = 0;
        while (*p && *p != '"' && o + 1 < sizeof(name)) name[o++] = *p++;
        name[o] = 0;
        if (*p == '"') p++;
        if (!valid_pkgname(name)) return -1;
        snprintf(plan_pkgs[plan_npkgs++], MAX_NAME, "%s", name);
        while (*p && *p != '"' && *p != ']') p++;
    }
    return plan_npkgs > 0 ? 0 : -1;
}

static void reply(int fd, const char *fmt, ...) {
    char buf[MAX_LINE];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof(buf), fmt, ap);
    va_end(ap);
    size_t n = strlen(buf);
    if (n + 1 < sizeof(buf)) {
        buf[n++] = '\n';
        buf[n] = 0;
    }
    (void)write(fd, buf, n);
}

static void err_reply(int fd, const char *id, int code, const char *detail) {
    char d[256], ids[80];
    json_str(d, sizeof(d), detail ? detail : "");
    json_str(ids, sizeof(ids), id ? id : "");
    reply(fd, "{\"v\":1,\"id\":%s,\"ok\":false,\"errorCode\":%d,\"detail\":%s}", ids, code, d);
}

static int load_handle(void) {
    alpm_errno_t err = 0;
    handle = alpm_initialize("/", "/var/lib/pacman", &err);
    if (!handle) return err == ALPM_ERR_HANDLE_LOCK ? 7002 : 7001;
    alpm_option_set_logfile(handle, "/run/spatialdesktop/package-service.log");
    const char *dbs[] = { "core", "extra", "alarm", NULL };
    char mirror[256] = "http://mirrors.nju.edu.cn/archlinuxarm/aarch64/$repo";
    FILE *ml = fopen("/etc/pacman.d/mirrorlist", "r");
    if (ml) {
        char line[320];
        while (fgets(line, sizeof(line), ml)) {
            if (strncmp(line, "Server = ", 9) == 0) {
                char *nl = strchr(line, '\n');
                if (nl) *nl = 0;
                snprintf(mirror, sizeof(mirror), "%s", line + 9);
                break;
            }
        }
        fclose(ml);
    }
    for (int i = 0; dbs[i]; i++) {
        alpm_db_t *db = alpm_register_syncdb(handle, dbs[i], ALPM_SIG_USE_DEFAULT);
        if (db) {
            alpm_list_t *servers = NULL;
            servers = alpm_list_add(servers, strdup(mirror));
            alpm_db_set_servers(db, servers);
        }
    }
    generation++;
    return 0;
}

static void hash_plan(char *out, size_t n) {
    unsigned long h = 5381;
    h = h * 33 + (unsigned)generation;
    h = h * 33 + (unsigned)plan_kind;
    for (int i = 0; i < plan_npkgs; i++) {
        for (const char *p = plan_pkgs[i]; *p; p++) h = h * 33 + (unsigned char)*p;
    }
    snprintf(out, n, "%08lx-%d-%d", h, generation, plan_npkgs);
}

static alpm_pkg_t *find_sync(const char *name) {
    for (alpm_list_t *i = alpm_get_syncdbs(handle); i; i = alpm_list_next(i)) {
        alpm_pkg_t *p = alpm_db_get_pkg(i->data, name);
        if (p) return p;
    }
    return NULL;
}

static void emit_pkg_list(int fd, const char *id, alpm_list_t *pkgs, int from_local) {
    char ids[80];
    json_str(ids, sizeof(ids), id);
    char body[MAX_LINE - 128];
    size_t o = 0;
    body[0] = 0;
    int first = 1;
    for (alpm_list_t *i = pkgs; i && o + 200 < sizeof(body); i = alpm_list_next(i)) {
        alpm_pkg_t *p = i->data;
        const char *name = alpm_pkg_get_name(p);
        const char *ver = alpm_pkg_get_version(p);
        const char *desc = alpm_pkg_get_desc(p);
        if (!desc) desc = "";
        char ns[80], vs[80], ds[200];
        json_str(ns, sizeof(ns), name);
        json_str(vs, sizeof(vs), ver);
        json_str(ds, sizeof(ds), desc);
        int n = snprintf(body + o, sizeof(body) - o, "%s{\"name\":%s,\"version\":%s,\"description\":%s,\"installed\":%s}",
            first ? "" : ",", ns, vs, ds, from_local ? "true" : (alpm_db_get_pkg(alpm_get_localdb(handle), name) ? "true" : "false"));
        if (n < 0) break;
        o += (size_t)n;
        first = 0;
    }
    reply(fd, "{\"v\":1,\"id\":%s,\"ok\":true,\"generation\":%d,\"packages\":[%s]}", ids, generation, body);
}

static void op_list(int fd, const char *id) {
    emit_pkg_list(fd, id, alpm_db_get_pkgcache(alpm_get_localdb(handle)), 1);
}

static void op_search(int fd, const char *id, const char *query) {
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
    emit_pkg_list(fd, id, hits, 0);
    alpm_list_free(hits);
}

static int prepare_plan(int fd, const char *id, int kind) {
    if (recovery) {
        err_reply(fd, id, 7006, recovery_detail);
        return -1;
    }
    if (busy) {
        err_reply(fd, id, 7002, "transaction busy");
        return -1;
    }
    if (alpm_trans_init(handle, 0) != 0) {
        int code = alpm_errno(handle) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007;
        err_reply(fd, id, code, alpm_strerror(alpm_errno(handle)));
        return -1;
    }
    if (kind == 3) {
        if (alpm_sync_sysupgrade(handle, 0) != 0) {
            alpm_trans_release(handle);
            err_reply(fd, id, 7007, alpm_strerror(alpm_errno(handle)));
            return -1;
        }
    } else {
        for (int i = 0; i < plan_npkgs; i++) {
            if (kind == 1) {
                alpm_pkg_t *p = find_sync(plan_pkgs[i]);
                if (!p || alpm_add_pkg(handle, p) != 0) {
                    alpm_trans_release(handle);
                    err_reply(fd, id, 7007, plan_pkgs[i]);
                    return -1;
                }
            } else {
                alpm_pkg_t *p = alpm_db_get_pkg(alpm_get_localdb(handle), plan_pkgs[i]);
                if (!p || alpm_remove_pkg(handle, p) != 0) {
                    alpm_trans_release(handle);
                    err_reply(fd, id, 7007, plan_pkgs[i]);
                    return -1;
                }
            }
        }
    }
    alpm_list_t *data = NULL;
    if (alpm_trans_prepare(handle, &data) != 0) {
        alpm_trans_release(handle);
        err_reply(fd, id, 7007, alpm_strerror(alpm_errno(handle)));
        return -1;
    }
    char adds[2048] = {0}, removes[1024] = {0}, upgrades[1024] = {0};
    size_t ao = 0, ro = 0, uo = 0;
    off_t dl = 0, inst = 0;
    int af = 1, rf = 1, uf = 1;
    for (alpm_list_t *i = alpm_trans_get_add(handle); i; i = alpm_list_next(i)) {
        alpm_pkg_t *p = i->data;
        const char *name = alpm_pkg_get_name(p);
        alpm_pkg_t *local = alpm_db_get_pkg(alpm_get_localdb(handle), name);
        char ns[80], vs[80];
        json_str(ns, sizeof(ns), name);
        json_str(vs, sizeof(vs), alpm_pkg_get_version(p));
        dl += alpm_pkg_download_size(p);
        inst += alpm_pkg_get_isize(p);
        if (local) {
            uo += (size_t)snprintf(upgrades + uo, sizeof(upgrades) - uo, "%s{\"name\":%s,\"version\":%s}", uf ? "" : ",", ns, vs);
            uf = 0;
        } else {
            ao += (size_t)snprintf(adds + ao, sizeof(adds) - ao, "%s{\"name\":%s,\"version\":%s}", af ? "" : ",", ns, vs);
            af = 0;
        }
    }
    for (alpm_list_t *i = alpm_trans_get_remove(handle); i; i = alpm_list_next(i)) {
        alpm_pkg_t *p = i->data;
        char ns[80], vs[80];
        json_str(ns, sizeof(ns), alpm_pkg_get_name(p));
        json_str(vs, sizeof(vs), alpm_pkg_get_version(p));
        ro += (size_t)snprintf(removes + ro, sizeof(removes) - ro, "%s{\"name\":%s,\"version\":%s}", rf ? "" : ",", ns, vs);
        rf = 0;
    }
    snprintf(plan_tx, sizeof(plan_tx), "tx-%ld", (long)time(NULL));
    plan_generation = generation;
    plan_kind = kind;
    hash_plan(plan_hash, sizeof(plan_hash));
    alpm_trans_release(handle);
    char ids[80], txs[80], hs[96];
    json_str(ids, sizeof(ids), id);
    json_str(txs, sizeof(txs), plan_tx);
    json_str(hs, sizeof(hs), plan_hash);
    reply(fd,
        "{\"v\":1,\"id\":%s,\"ok\":true,\"tx\":%s,\"generation\":%d,\"planHash\":%s,"
        "\"adds\":[%s],\"upgrades\":[%s],\"removes\":[%s],\"downloadBytes\":%lld,\"installBytes\":%lld}",
        ids, txs, plan_generation, hs, adds, upgrades, removes, (long long)dl, (long long)inst);
    return 0;
}

static void op_commit(int fd, const char *id, const char *tx, int gen, const char *hash) {
    if (recovery) {
        err_reply(fd, id, 7006, recovery_detail);
        return;
    }
    if (!plan_tx[0] || strcmp(tx, plan_tx) != 0 || gen != plan_generation || strcmp(hash, plan_hash) != 0) {
        err_reply(fd, id, 7003, "generation or plan hash changed");
        return;
    }
    if (alpm_trans_init(handle, 0) != 0) {
        err_reply(fd, id, alpm_errno(handle) == ALPM_ERR_HANDLE_LOCK ? 7002 : 7007, alpm_strerror(alpm_errno(handle)));
        return;
    }
    busy = 1;
    int kind = plan_kind;
    if (kind == 3) {
        alpm_sync_sysupgrade(handle, 0);
    } else {
        for (int i = 0; i < plan_npkgs; i++) {
            if (kind == 1) {
                alpm_pkg_t *p = find_sync(plan_pkgs[i]);
                if (p) alpm_add_pkg(handle, p);
            } else {
                alpm_pkg_t *p = alpm_db_get_pkg(alpm_get_localdb(handle), plan_pkgs[i]);
                if (p) alpm_remove_pkg(handle, p);
            }
        }
    }
    alpm_list_t *data = NULL;
    if (alpm_trans_prepare(handle, &data) != 0 || alpm_trans_commit(handle, &data) != 0) {
        int err = alpm_errno(handle);
        alpm_trans_release(handle);
        busy = 0;
        if (err == ALPM_ERR_PKG_INVALID_SIG || err == ALPM_ERR_SIG_MISSING) {
            err_reply(fd, id, 7004, alpm_strerror(err));
            return;
        }
        recovery = 1;
        snprintf(recovery_detail, sizeof(recovery_detail), "%s", alpm_strerror(err));
        err_reply(fd, id, 7006, recovery_detail);
        return;
    }
    alpm_trans_release(handle);
    busy = 0;
    generation++;
    plan_tx[0] = 0;
    char ids[80];
    json_str(ids, sizeof(ids), id);
    reply(fd, "{\"v\":1,\"id\":%s,\"ok\":true,\"generation\":%d}", ids, generation);
}

static void handle_line(int fd, const char *line) {
    int v = 0;
    if (extract_int(line, "v", &v) != 0 || v != PROTO_V) {
        err_reply(fd, "", 7001, "missing or bad v");
        return;
    }
    char id[80] = {0}, op[40] = {0};
    extract_string(line, "id", id, sizeof(id));
    if (extract_string(line, "op", op, sizeof(op)) != 0) {
        err_reply(fd, id, 7001, "missing op");
        return;
    }
    if (strcmp(op, "list_installed") == 0) {
        op_list(fd, id);
    } else if (strcmp(op, "search") == 0) {
        char q[80];
        if (extract_string(line, "query", q, sizeof(q)) != 0 || !valid_pkgname(q)) {
            /* search query is looser: alnum plus glob-ish; still reject shell */
            if (extract_string(line, "query", q, sizeof(q)) != 0) {
                err_reply(fd, id, 7001, "query");
                return;
            }
            for (char *p = q; *p; p++) {
                if (!(isalnum((unsigned char)*p) || strchr("@._+-*", *p))) {
                    err_reply(fd, id, 7001, "query chars");
                    return;
                }
            }
        }
        op_search(fd, id, q);
    } else if (strcmp(op, "get_details") == 0) {
        char name[MAX_NAME];
        if (extract_string(line, "name", name, sizeof(name)) != 0 || !valid_pkgname(name)) {
            err_reply(fd, id, 7001, "name");
            return;
        }
        alpm_pkg_t *p = alpm_db_get_pkg(alpm_get_localdb(handle), name);
        if (!p) p = find_sync(name);
        if (!p) {
            err_reply(fd, id, 7001, "unknown package");
            return;
        }
        char ids[80], ns[80], vs[80], ds[200];
        json_str(ids, sizeof(ids), id);
        json_str(ns, sizeof(ns), alpm_pkg_get_name(p));
        json_str(vs, sizeof(vs), alpm_pkg_get_version(p));
        json_str(ds, sizeof(ds), alpm_pkg_get_desc(p) ? alpm_pkg_get_desc(p) : "");
        reply(fd, "{\"v\":1,\"id\":%s,\"ok\":true,\"package\":{\"name\":%s,\"version\":%s,\"description\":%s,\"installed\":%s}}",
            ids, ns, vs, ds, alpm_db_get_pkg(alpm_get_localdb(handle), name) ? "true" : "false");
    } else if (strcmp(op, "plan_install") == 0) {
        if (extract_pkg_array(line, "packages") != 0) {
            err_reply(fd, id, 7001, "packages");
            return;
        }
        prepare_plan(fd, id, 1);
    } else if (strcmp(op, "plan_remove") == 0) {
        if (extract_pkg_array(line, "packages") != 0) {
            err_reply(fd, id, 7001, "packages");
            return;
        }
        prepare_plan(fd, id, 2);
    } else if (strcmp(op, "plan_sysupgrade") == 0) {
        /* refresh sync dbs then full upgrade chain */
        for (alpm_list_t *i = alpm_get_syncdbs(handle); i; i = alpm_list_next(i)) {
            int found = 0;
            alpm_db_update(handle, alpm_list_add(NULL, i->data), 0);
            (void)found;
        }
        generation++;
        prepare_plan(fd, id, 3);
    } else if (strcmp(op, "commit") == 0) {
        char tx[64], hash[96];
        int gen = 0;
        if (extract_string(line, "tx", tx, sizeof(tx)) != 0 ||
            extract_string(line, "planHash", hash, sizeof(hash)) != 0 ||
            extract_int(line, "generation", &gen) != 0) {
            err_reply(fd, id, 7001, "commit fields");
            return;
        }
        op_commit(fd, id, tx, gen, hash);
    } else if (strcmp(op, "cancel") == 0) {
        plan_tx[0] = 0;
        if (busy) alpm_trans_interrupt(handle);
        char ids[80];
        json_str(ids, sizeof(ids), id);
        reply(fd, "{\"v\":1,\"id\":%s,\"ok\":true}", ids);
    } else if (strcmp(op, "get_recovery_state") == 0) {
        char ids[80], d[256];
        json_str(ids, sizeof(ids), id);
        json_str(d, sizeof(d), recovery_detail);
        reply(fd, "{\"v\":1,\"id\":%s,\"ok\":true,\"recoveryRequired\":%s,\"detail\":%s,\"generation\":%d}",
            ids, recovery ? "true" : "false", d, generation);
    } else {
        err_reply(fd, id, 7001, "unknown op");
    }
}

static int peer_ok(int fd) {
    struct ucred cred;
    socklen_t len = sizeof(cred);
    if (getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &cred, &len) != 0) return 0;
    return cred.uid == getuid();
}

int main(int argc, char **argv) {
    const char *path = argc > 1 ? argv[1] : "/run/spatialdesktop/package.sock";
    umask(0077);
    unlink(path);
    int lfd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (lfd < 0) return 1;
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    snprintf(addr.sun_path, sizeof(addr.sun_path), "%s", path);
    if (bind(lfd, (struct sockaddr *)&addr, sizeof(addr)) != 0) return 2;
    if (listen(lfd, 4) != 0) return 3;
    int rc = load_handle();
    if (rc == 7002) {
        /* lock busy: still serve so the client can see 7002 on ops */
    } else if (rc != 0 && !handle) {
        return 4;
    }
    for (;;) {
        int cfd = accept(lfd, NULL, NULL);
        if (cfd < 0) continue;
        if (!peer_ok(cfd)) {
            close(cfd);
            continue;
        }
        char buf[MAX_LINE];
        size_t used = 0;
        for (;;) {
            ssize_t n = read(cfd, buf + used, sizeof(buf) - used - 1);
            if (n <= 0) break;
            used += (size_t)n;
            buf[used] = 0;
            char *nl;
            while ((nl = memchr(buf, '\n', used))) {
                *nl = 0;
                handle_line(cfd, buf);
                size_t rest = used - (size_t)(nl + 1 - buf);
                memmove(buf, nl + 1, rest);
                used = rest;
                buf[used] = 0;
            }
            if (used >= sizeof(buf) - 1) used = 0;
        }
        close(cfd);
    }
}
