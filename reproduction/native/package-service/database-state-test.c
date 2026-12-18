/* Real libalpm and filesystem mutations. Empty plans complete as no-ops;
 * no package download/install/removal or fake service is involved. */
#define main package_service_entry
#include "package-service.c"
#undef main
#include <assert.h>

static char response[MAX_LINE];

static void receive_response(int pair[2]) {
    close(pair[0]);
    size_t used = 0;
    ssize_t n;
    while ((n = read(pair[1], response + used, sizeof(response) - used - 1)) > 0) used += (size_t)n;
    close(pair[1]);
    response[used] = 0;
    assert(used && fwrite(response, 1, used, stdout) == used);
}

static void request(const char *line) {
    int pair[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    handle_line(pair[0], line);
    receive_response(pair);
    assert(access(alpm_option_get_lockfile(handle), F_OK) != 0);
}

static void write_file(const char *path, const char *body) {
    FILE *file = fopen(path, "wb");
    assert(file && fputs(body, file) >= 0 && fclose(file) == 0);
}

static void package_path(char *path, size_t size, const char *db, const char *tail) {
    int n = snprintf(path, size, "%slocal/%s", db, tail);
    assert(n >= 0 && (size_t)n < size);
}

static void interrupted_restore_fixture(int with_mtree) {
    char original[PATH_MAX], base[PATH_MAX], saved[PATH_MAX], record[PATH_MAX];
    const char *root = alpm_option_get_root(handle);
    const char *db = alpm_option_get_dbpath(handle);
    assert(snprintf(original, sizeof(original), "%susr", root) < PATH_MAX);
    assert(!mkdir(original, 0700) || errno == EEXIST);
    assert(snprintf(original, sizeof(original), "%susr/restore-fixture", root) < PATH_MAX);
    assert(snprintf(base, sizeof(base), "%sinterrupted.fixture", db) < PATH_MAX);
    assert(!mkdir(base, 0700));
    assert(snprintf(record, sizeof(record), "%s/sample-1-1", base) < PATH_MAX);
    assert(!mkdir(record, 0700));
    assert(snprintf(record, sizeof(record), "%s/sample-1-1/mtree", base) < PATH_MAX);
    if (with_mtree) write_file(record, "fixture");
    assert(snprintf(saved, sizeof(saved), "%s/usr", base) < PATH_MAX);
    assert(!mkdir(saved, 0700));
    assert(snprintf(saved, sizeof(saved), "%s/usr/restore-fixture", base) < PATH_MAX);
    write_file(saved, "old");
    const char *lock = alpm_option_get_lockfile(handle);
    assert(access(lock, F_OK) && errno == ENOENT);
    write_file(lock, "");
    restore_pending = 1;
    assert(resume_interrupted_files() == 7002 && restore_pending && !access(saved, F_OK));
    assert(!unlink(lock));
    assert(!resume_interrupted_files() && !restore_pending);
    assert(!access(original, F_OK) && access(saved, F_OK));
    assert(snprintf(saved, sizeof(saved), "%s/usr", base) < PATH_MAX);
    assert(!mkdir(saved, 0700));
    assert(snprintf(saved, sizeof(saved), "%s/usr/restore-fixture", base) < PATH_MAX);
    write_file(saved, "retained");
    restore_pending = 1;
    assert(resume_interrupted_files() == 7006 && recovery);
    struct stat st;
    assert(!stat(original, &st) && st.st_size == 3);
    assert(!stat(saved, &st) && st.st_size == 8);
    assert(!unlink(original));
    recovery = 0;
    recovery_detail[0] = 0;
    restore_pending = 1;
    assert(!resume_interrupted_files() && !unlink(original));
    if (with_mtree) assert(!unlink(record));
    assert(snprintf(record, sizeof(record), "%s/sample-1-1", base) < PATH_MAX);
    assert(!rmdir(record) && !rmdir(base));
}

int main(int argc, char **argv) {
    assert(argc == 3);
    alpm_errno_t error;
    handle = alpm_initialize(argv[1], argv[2], &error);
    assert(handle);
    interrupted_restore_fixture(1);
    interrupted_restore_fixture(0);
    alpm_option_set_logcb(handle, log_cb, &generation);
    alpm_option_set_eventcb(handle, event_cb, NULL);
    alpm_option_set_progresscb(handle, progress_cb, NULL);
    alpm_option_set_dlcb(handle, dl_cb, NULL);
    alpm_option_set_questioncb(handle, question_cb, NULL);
    alpm_option_set_fetchcb(handle, fetch_cb, NULL);
    assert(alpm_option_set_default_siglevel(handle, ALPM_SIG_PACKAGE | ALPM_SIG_DATABASE | ALPM_SIG_DATABASE_OPTIONAL) == 0);
    assert(alpm_option_set_checkspace(handle, 1) == 0);
    assert(alpm_option_add_ignorepkg(handle, "preserved-ignore-*") == 0);
    assert(alpm_option_add_ignoregroup(handle, "preserved-group") == 0);
    assert(alpm_option_set_disable_sandbox_filesystem(handle, 1) == 0);
    assert(alpm_option_set_disable_sandbox_syscalls(handle, 1) == 0);
    assert(alpm_option_set_cachedirs(handle, NULL) == 0 && alpm_option_add_cachedir(handle, argv[1]) == 0);
    assert(alpm_option_set_gpgdir(handle, argv[1]) == 0);
    char logpath[4096];
    snprintf(logpath, sizeof(logpath), "%sdatabase-test.log", argv[1]);
    assert(alpm_option_set_logfile(handle, logpath) == 0);
    alpm_db_t *sync = alpm_register_syncdb(handle, "fixture", 0);
    assert(sync && alpm_db_add_server(sync, "file:///unused-test-repository") == 0);
    assert(alpm_db_set_usage(sync, ALPM_DB_USAGE_SEARCH | ALPM_DB_USAGE_INSTALL) == 0);
    generation = 42;
    snprintf(service_epoch, sizeof(service_epoch), "database-epoch");
    assert(database_state_take(argv[2], &observed_database) == 0);
    request("{\"v\":5,\"id\":\"db-initial\",\"op\":\"list_installed\",\"offset\":0}");
    request("{\"v\":5,\"id\":\"db-unchanged\",\"op\":\"list_installed\",\"offset\":128,\"generation\":42,\"epoch\":\"database-epoch\"}");
    assert(generation == 42);
    request("{\"v\":5,\"id\":\"db-empty-before\",\"op\":\"get_details\",\"name\":\"fixture-1001\",\"offset\":0}");

    char path[4096], destination[4096], line[512];
    package_path(path, sizeof(path), argv[2], "fixture-1001-1.0-1/files");
    write_file(path, "%FILES%\nusr/share/applications/first.desktop\n\n");
    request("{\"v\":5,\"id\":\"db-files-grown\",\"op\":\"get_details\",\"name\":\"fixture-1001\",\"offset\":0}");
    struct stat old;
    assert(stat(path, &old) == 0);
    write_file(path, "%FILES%\nusr/share/applications/other.desktop\n\n");
    struct timespec times[] = {old.st_atim, old.st_mtim};
    assert(utimensat(AT_FDCWD, path, times, 0) == 0);
    alpm_filelist_t *cached = alpm_pkg_get_files(alpm_db_get_pkg(alpm_get_localdb(handle), "fixture-1001"));
    assert(cached->count == 1 && !strcmp(cached->files[0].name, "usr/share/applications/first.desktop"));
    request("{\"v\":5,\"id\":\"db-same-count-size-mtime\",\"op\":\"get_details\",\"name\":\"fixture-1001\",\"offset\":0}");
    request("{\"v\":5,\"id\":\"db-stale-list\",\"op\":\"list_installed\",\"offset\":128,\"generation\":42,\"epoch\":\"database-epoch\"}");
    request("{\"v\":5,\"id\":\"db-stale-search\",\"op\":\"search\",\"query\":\"fixture\",\"offset\":128,\"generation\":42,\"epoch\":\"database-epoch\"}");
    request("{\"v\":5,\"id\":\"db-stale-details\",\"op\":\"get_details\",\"name\":\"fixture-0000\",\"offset\":128,\"generation\":42,\"epoch\":\"database-epoch\"}");

    package_path(path, sizeof(path), argv[2], "fixture-1001-1.0-1/desc.new");
    package_path(destination, sizeof(destination), argv[2], "fixture-1001-1.0-1/desc");
    write_file(path, "%NAME%\nfixture-1001\n\n%VERSION%\n1.0-1\n\n%DESC%\nExternal description\n\n%ARCH%\naarch64\n\n");
    assert(rename(path, destination) == 0);
    assert(strcmp(alpm_pkg_get_desc(alpm_db_get_pkg(alpm_get_localdb(handle), "fixture-1001")), "External description"));
    request("{\"v\":5,\"id\":\"db-atomic-desc\",\"op\":\"get_details\",\"name\":\"fixture-1001\",\"offset\":0}");

    /* Replacing the sync archive must discard its previously loaded cache too. */
    assert(strcmp(alpm_pkg_get_version(find_sync("fixture-1002")), "2.0-1") == 0);
    snprintf(path, sizeof(path), "%sfixture-next.db", argv[2]);
    snprintf(destination, sizeof(destination), "%ssync/fixture.db", argv[2]);
    assert(rename(path, destination) == 0);
    assert(!strcmp(alpm_pkg_get_version(find_sync("fixture-1002")), "2.0-1"));
    request("{\"v\":5,\"id\":\"db-sync-replaced\",\"op\":\"search\",\"query\":\"fixture-1002\",\"offset\":0}");
    assert(alpm_option_get_logcb(handle) == log_cb && alpm_option_get_logcb_ctx(handle) == &generation);
    assert(alpm_option_get_eventcb(handle) == event_cb && alpm_option_get_fetchcb(handle) == fetch_cb);
    assert(alpm_option_get_progresscb(handle) == progress_cb && alpm_option_get_dlcb(handle) == dl_cb);
    assert(alpm_option_get_questioncb(handle) == question_cb && alpm_option_get_checkspace(handle) == 1);
    assert(!strcmp(alpm_option_get_gpgdir(handle), argv[1]) && !strcmp(alpm_option_get_logfile(handle), logpath));
    assert(!strcmp(alpm_option_get_cachedirs(handle)->data, argv[1]));
    assert(alpm_option_get_disable_sandbox_filesystem(handle) == 1 && alpm_option_get_disable_sandbox_syscalls(handle) == 1);
    assert(alpm_option_get_default_siglevel(handle) == (ALPM_SIG_PACKAGE | ALPM_SIG_DATABASE | ALPM_SIG_DATABASE_OPTIONAL));
    assert(!strcmp(alpm_option_get_ignorepkgs(handle)->data, "preserved-ignore-*"));
    assert(!strcmp(alpm_option_get_ignoregroups(handle)->data, "preserved-group"));
    sync = alpm_get_syncdbs(handle)->data;
    assert(alpm_db_get_siglevel(sync) == 0 && strcmp(alpm_db_get_servers(sync)->data, "file:///unused-test-repository") == 0);
    int usage;
    assert(alpm_db_get_usage(sync, &usage) == 0 && usage == (ALPM_DB_USAGE_SEARCH | ALPM_DB_USAGE_INSTALL));

    /* A cooperating writer cannot acquire db.lck until the complete read reply
     * is sent. A small send buffer keeps the real parent blocked during check. */
    int concurrent[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, concurrent) == 0);
    int sendbuf = 1024;
    assert(setsockopt(concurrent[0], SOL_SOCKET, SO_SNDBUF, &sendbuf, sizeof(sendbuf)) == 0);
    assert(fflush(stdout) == 0);
    pid_t child = fork();
    assert(child >= 0);
    if (!child) {
        close(concurrent[0]);
        char bytes[MAX_LINE];
        assert(read(concurrent[1], bytes, 1) == 1);
        alpm_handle_t *writer = alpm_initialize(argv[1], argv[2], &error);
        assert(writer && alpm_trans_init(writer, 0) != 0 && alpm_errno(writer) == ALPM_ERR_HANDLE_LOCK);
        alpm_release(writer);
        assert(fwrite(bytes, 1, 1, stdout) == 1);
        ssize_t n;
        while ((n = read(concurrent[1], bytes, sizeof(bytes))) > 0)
            assert(fwrite(bytes, 1, (size_t)n, stdout) == (size_t)n);
        close(concurrent[1]);
        assert(fflush(stdout) == 0);
        _exit(0);
    }
    close(concurrent[1]);
    handle_line(concurrent[0], "{\"v\":5,\"id\":\"db-concurrent-read\",\"op\":\"list_installed\",\"offset\":0}");
    close(concurrent[0]);
    int status;
    assert(waitpid(child, &status, 0) == child && WIFEXITED(status) && WEXITSTATUS(status) == 0);
    assert(access(alpm_option_get_lockfile(handle), F_OK) != 0);

    /* Package-directory replacement/removal/addition must refresh the local cache. */
    package_path(path, sizeof(path), argv[2], "fixture-1001-1.0-1");
    package_path(destination, sizeof(destination), argv[2], "fixture-1001-1.1-1");
    assert(rename(path, destination) == 0);
    package_path(path, sizeof(path), argv[2], "fixture-1001-1.1-1/desc");
    write_file(path, "%NAME%\nfixture-1001\n\n%VERSION%\n1.1-1\n\n%DESC%\nReplaced package\n\n%ARCH%\naarch64\n\n");
    request("{\"v\":5,\"id\":\"db-package-replaced\",\"op\":\"get_details\",\"name\":\"fixture-1001\",\"offset\":0}");
    package_path(path, sizeof(path), argv[2], "fixture-1999-1.0-1/desc");
    assert(unlink(path) == 0);
    package_path(path, sizeof(path), argv[2], "fixture-1999-1.0-1/files");
    assert(unlink(path) == 0);
    package_path(path, sizeof(path), argv[2], "fixture-1999-1.0-1");
    assert(rmdir(path) == 0);
    request("{\"v\":5,\"id\":\"db-after-remove-first\",\"op\":\"list_installed\",\"offset\":0}");
    snprintf(line, sizeof(line), "{\"v\":5,\"id\":\"db-package-removed\",\"op\":\"list_installed\",\"offset\":1920,\"generation\":%d,\"epoch\":\"database-epoch\"}", generation);
    request(line);
    assert(alpm_list_count(alpm_db_get_pkgcache(alpm_get_localdb(handle))) == 1999);
    package_path(path, sizeof(path), argv[2], "fixture-added-1.0-1");
    assert(mkdir(path, 0700) == 0);
    package_path(path, sizeof(path), argv[2], "fixture-added-1.0-1/desc");
    write_file(path, "%NAME%\nfixture-added\n\n%VERSION%\n1.0-1\n\n%DESC%\nAdded externally\n\n%ARCH%\naarch64\n\n");
    package_path(path, sizeof(path), argv[2], "fixture-added-1.0-1/files");
    write_file(path, "");
    request("{\"v\":5,\"id\":\"db-package-added\",\"op\":\"get_details\",\"name\":\"fixture-added\",\"offset\":0}");
    assert(alpm_list_count(alpm_db_get_pkgcache(alpm_get_localdb(handle))) == 2000);

    /* Awaiting plan is invalidated; the original tx remains a failed terminal. */
    request("{\"v\":5,\"id\":\"db-plan\",\"op\":\"plan_remove\",\"packages\":[\"fixture-1002\"]}");
    assert(phase == PHASE_AWAITING);
    char tx[64], hash[96];
    snprintf(tx, sizeof(tx), "%s", plan_tx);
    snprintf(hash, sizeof(hash), "%s", plan_hash);
    int plan_gen = plan_generation;
    package_path(path, sizeof(path), argv[2], "fixture-1002-1.0-1/files");
    write_file(path, "%FILES%\nusr/bin/changed\n\n");
    snprintf(line, sizeof(line), "{\"v\":5,\"id\":\"db-stale-plan\",\"op\":\"get_plan_page\",\"offset\":0,\"tx\":\"%s\",\"generation\":%d,\"planHash\":\"%s\"}", tx, plan_gen, hash);
    request(line);
    assert(phase == PHASE_FAILED && !plan_items && !strcmp(tx, plan_tx));
    request("{\"v\":5,\"id\":\"db-failed-tx\",\"op\":\"get_tx\"}");
    snprintf(line, sizeof(line), "{\"v\":5,\"id\":\"db-stale-commit\",\"op\":\"commit\",\"tx\":\"%s\",\"generation\":%d,\"planHash\":\"%s\"}", tx, plan_gen, hash);
    request(line);

    /* Simulate the gap after the dispatcher check: real commit takes a lock and
     * detects the mutation before any target is prepared or removed. */
    request("{\"v\":5,\"id\":\"db-plan-late\",\"op\":\"plan_remove\",\"packages\":[\"fixture-1002\"]}");
    snprintf(tx, sizeof(tx), "%s", plan_tx);
    snprintf(hash, sizeof(hash), "%s", plan_hash);
    plan_gen = plan_generation;
    write_file(path, "%FILES%\nusr/bin/changed-again\n\n");
    int pair[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    op_commit(pair[0], "db-late-commit", tx, plan_gen, hash, 0);
    receive_response(pair);
    assert(phase == PHASE_FAILED && !strcmp(tx, plan_tx));
    assert(alpm_db_get_pkg(alpm_get_localdb(handle), "fixture-1002"));
    assert(access(alpm_option_get_lockfile(handle), F_OK) != 0);
    request("{\"v\":5,\"id\":\"db-reloaded-after-late\",\"op\":\"get_details\",\"name\":\"fixture-1002\",\"offset\":0}");
    request("{\"v\":5,\"id\":\"db-tx-after-reload\",\"op\":\"get_tx\"}");

    /* External lock is reported and retained; terminal status remains readable. */
    write_file(alpm_option_get_lockfile(handle), "external-owner\n");
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    handle_line(pair[0], "{\"v\":5,\"id\":\"db-locked-read\",\"op\":\"list_installed\",\"offset\":0}");
    receive_response(pair);
    assert(access(alpm_option_get_lockfile(handle), F_OK) == 0);
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    handle_line(pair[0], "{\"v\":5,\"id\":\"db-locked-status\",\"op\":\"get_tx\"}");
    receive_response(pair);
    assert(access(alpm_option_get_lockfile(handle), F_OK) == 0);
    assert(unlink(alpm_option_get_lockfile(handle)) == 0); /* only this test-owned lock */
    request("{\"v\":5,\"id\":\"db-lock-released\",\"op\":\"list_installed\",\"offset\":0}");

    snprintf(path, sizeof(path), "%ssync", argv[2]);
    snprintf(destination, sizeof(destination), "%ssync-away", argv[2]);
    assert(rename(path, destination) == 0);
    write_file(path, "not-a-directory\n");
    request("{\"v\":5,\"id\":\"db-scan-failed\",\"op\":\"search\",\"query\":\"fixture\",\"offset\":0}");
    assert(unlink(path) == 0 && rename(destination, path) == 0);
    request("{\"v\":5,\"id\":\"db-scan-restored\",\"op\":\"search\",\"query\":\"fixture-1002\",\"offset\":0}");
    /* A non-reading client cannot retain the read lock indefinitely. */
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    assert(setsockopt(pair[0], SOL_SOCKET, SO_SNDBUF, &sendbuf, sizeof(sendbuf)) == 0);
    char fill[4096] = {0};
    while (send(pair[0], fill, sizeof(fill), MSG_DONTWAIT | MSG_NOSIGNAL) > 0) {}
    assert(errno == EAGAIN || errno == EWOULDBLOCK);
    struct timespec started, ended;
    assert(clock_gettime(CLOCK_MONOTONIC, &started) == 0);
    handle_line(pair[0], "{\"v\":5,\"id\":\"not-delivered\",\"op\":\"list_installed\",\"offset\":0}");
    assert(clock_gettime(CLOCK_MONOTONIC, &ended) == 0);
    long elapsed = (ended.tv_sec - started.tv_sec) * 1000 + (ended.tv_nsec - started.tv_nsec) / 1000000;
    assert(elapsed >= REPLY_SEND_TIMEOUT_MS && elapsed < REPLY_SEND_TIMEOUT_MS + 3000);
    assert(access(alpm_option_get_lockfile(handle), F_OK) != 0);
    close(pair[0]); close(pair[1]);
    fprintf(stderr, "non-reading peer releases lock elapsedMs=%ld PASS\n", elapsed);
    request("{\"v\":5,\"id\":\"db-after-send-timeout\",\"op\":\"list_installed\",\"offset\":0}");
    /* A confirmed empty plan survives a lost reply and subsequent external reload. */
    clear_tx(PHASE_IDLE);
    plan_npkgs = 0;
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    assert(prepare_plan(pair[0], "db-empty-plan", 2) == 0 && plan_item_count == 0);
    receive_response(pair);
    snprintf(tx, sizeof(tx), "%s", plan_tx);
    snprintf(hash, sizeof(hash), "%s", plan_hash);
    plan_gen = plan_generation;
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    close(pair[1]);
    op_commit(pair[0], "lost-empty-commit-reply", tx, plan_gen, hash, 0);
    close(pair[0]);
    assert(phase == PHASE_COMPLETED && !strcmp(tx, plan_tx) && !busy);
    request("{\"v\":5,\"id\":\"db-empty-commit-known\",\"op\":\"get_tx\"}");
    package_path(path, sizeof(path), argv[2], "fixture-1002-1.0-1/files");
    write_file(path, "%FILES%\nusr/bin/post-commit-external\n\n");
    request("{\"v\":5,\"id\":\"db-post-commit-reload\",\"op\":\"get_details\",\"name\":\"fixture-1002\",\"offset\":0}");
    request("{\"v\":5,\"id\":\"db-completed-after-reload\",\"op\":\"get_tx\"}");
    /* A missing local DB must not be recreated as an apparently empty success. */
    snprintf(path, sizeof(path), "%slocal", argv[2]);
    snprintf(destination, sizeof(destination), "%slocal-away", argv[2]);
    assert(rename(path, destination) == 0);
    request("{\"v\":5,\"id\":\"db-local-missing\",\"op\":\"list_installed\",\"offset\":0}");
    assert(access(path, F_OK) != 0 && rename(destination, path) == 0);
    request("{\"v\":5,\"id\":\"db-local-restored\",\"op\":\"list_installed\",\"offset\":0}");
    /* Successful installation records real target identities using standard IgnorePkg.
     * A repeated completion does not duplicate entries, and explicit updates stay allowed. */
    char targets[16][MAX_NAME] = {"fixture-1002", "fixture-1002"};
    assert(upgrade_record_targets(handle, targets, 2) == 0);
    assert(alpm_list_find_str(alpm_option_get_ignorepkgs(handle), "user-managed-*") != NULL);
    assert(alpm_list_find_str(alpm_option_get_ignoregroups(handle), "user-group") != NULL);
    assert(alpm_pkg_should_ignore(handle, alpm_db_get_pkg(alpm_get_localdb(handle), "fixture-1002")));
    assert(upgrade_config_path(handle, "etc/pacman.d/spatialstudio-ignore.conf", path) == 0);
    char *before, *after;
    mode_t config_mode;
    assert(upgrade_config_read(path, &before, &config_mode) == 0);
    assert(upgrade_record_targets(handle, targets, 1) == 0);
    assert(upgrade_config_read(path, &after, &config_mode) == 0 && !strcmp(before, after));
    free(before); free(after);
    plan_kind = 1;
    plan_npkgs = 1;
    snprintf(plan_pkgs[0], MAX_NAME, "fixture-1002");
    alpm_question_t question = {0};
    question.install_ignorepkg.type = ALPM_QUESTION_INSTALL_IGNOREPKG;
    question.install_ignorepkg.pkg = alpm_db_get_pkg(alpm_get_localdb(handle), "fixture-1002");
    question_cb(NULL, &question);
    assert(question.install_ignorepkg.install == 1);
    snprintf(plan_pkgs[0], MAX_NAME, "another-application");
    question_cb(NULL, &question);
    assert(question.install_ignorepkg.install == 0);
    /* A system upgrade skips the managed app; another install cannot force it in. */
    sync = alpm_get_syncdbs(handle)->data;
    assert(alpm_db_set_usage(sync, ALPM_DB_USAGE_ALL) == 0);
    plan_kind = 3;
    plan_npkgs = 0;
    assert(alpm_trans_init(handle, 0) == 0 && apply_plan_targets(3) == 0);
    for (alpm_list_t *i = alpm_trans_get_add(handle); i; i = alpm_list_next(i))
        assert(strcmp(alpm_pkg_get_name(i->data), "fixture-1002"));
    assert(alpm_add_pkg(handle, find_sync("fixture-1002")) == 0);
    plan_kind = 1;
    assert(!ignored_changes_allowed(1));
    plan_npkgs = 1;
    snprintf(plan_pkgs[0], MAX_NAME, "fixture-1002");
    assert(ignored_changes_allowed(1));
    alpm_trans_release(handle);
    database_state_free(&observed_database);
    alpm_release(handle);
    return 0;
}
