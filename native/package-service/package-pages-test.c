/* Exercise the production emitter against a real libalpm local-db fixture. */
#define main package_service_entry
#include "package-service.c"
#undef main
#include <assert.h>

static void dump_response(int pair[2]) {
    close(pair[0]);
    char row[MAX_LINE];
    ssize_t n;
    while ((n = read(pair[1], row, sizeof(row))) > 0)
        assert(fwrite(row, 1, (size_t)n, stdout) == (size_t)n);
    close(pair[1]);
}

static void emit_snapshot(const char *id) {
    for (int offset = 0; offset < plan_item_count || offset == 0; offset += PAGE_SIZE) {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        char request[512];
        snprintf(request, sizeof(request),
            "{\"v\":5,\"id\":\"%s\",\"op\":\"get_plan_page\",\"offset\":%d,"
            "\"tx\":\"%s\",\"generation\":%d,\"planHash\":\"%s\"}",
            id, offset, plan_tx, plan_generation, plan_hash);
        handle_line(pair[0], request);
        dump_response(pair);
    }
}

/* Two earlier repair_install calls can leave separate records for the same
 * installation plan. A failure must put both payloads back for a retry. */
static void interrupted_add_fixture(void) {
    const char *db = alpm_option_get_dbpath(handle);
    const char *root = alpm_option_get_root(handle);
    char url[PATH_MAX], path[PATH_MAX], original[2][PATH_MAX], backup[2][PATH_MAX];
    assert(snprintf(url, sizeof(url), "file://%s", db) < PATH_MAX);
    assert(!alpm_db_add_server(alpm_get_syncdbs(handle)->data, url));
    assert(snprintf(path, sizeof(path), "%susr", root) < PATH_MAX);
    assert(!mkdir(path, 0700) || errno == EEXIST);
    alpm_list_t *add = alpm_trans_get_add(handle);
    for (int i = 0; i < 2; i++, add = add->next) {
        alpm_pkg_t *pkg = add->data;
        const char *name = alpm_pkg_get_name(pkg);
        assert(snprintf(backup[i], PATH_MAX, "%sinterrupted.%d", db, i) < PATH_MAX);
        assert(!mkdir(backup[i], 0700));
        assert(snprintf(path, PATH_MAX, "%s/%s-%s", backup[i], name, alpm_pkg_get_version(pkg)) < PATH_MAX);
        assert(!mkdir(path, 0700));
        assert(snprintf(original[i], PATH_MAX, "%susr/%s", root, name) < PATH_MAX);
        FILE *file = fopen(original[i], "wb");
        assert(file && fputs("cut", file) >= 0 && !fclose(file));

        assert(snprintf(path, PATH_MAX, "%s%s", db, alpm_pkg_get_filename(pkg)) < PATH_MAX);
        struct archive *out = archive_write_new();
        assert(out && !archive_write_set_format_ustar(out) && !archive_write_open_filename(out, path));
        struct archive_entry *entry = archive_entry_new();
        archive_entry_set_pathname(entry, original[i] + strlen(root));
        archive_entry_set_filetype(entry, AE_IFREG);
        archive_entry_set_size(entry, 6);
        assert(!archive_write_header(out, entry) && archive_write_data(out, "cutoff", 6) == 6);
        archive_entry_free(entry);
        assert(!archive_write_free(out));
    }
    for (int installed = 0; installed <= 1; installed++) {
        struct file_repair *files = stage_interrupted_files();
        for (int i = 0; i < 2; i++) assert(access(original[i], F_OK) && errno == ENOENT);
        assert(finish_interrupted_files(files, installed));
        for (int i = 0; i < 2; i++) {
            if (installed) assert(access(backup[i], F_OK) && errno == ENOENT);
            else {
                struct stat st;
                assert(!stat(original[i], &st) && st.st_size == 3);
            }
        }
    }
}

int main(int argc, char **argv) {
    /* Check compatibility with metadata actually emitted by the host libalpm. */
    DIR *installed = opendir("/var/lib/pacman/local");
    assert(installed);
    struct dirent *entry;
    size_t checked = 0;
    while ((entry = readdir(installed))) {
        if (entry->d_name[0] == '.' || strcmp(entry->d_name, "ALPM_DB_VERSION") == 0) continue;
        char path[4096];
        snprintf(path, sizeof(path), "/var/lib/pacman/local/%s/files", entry->d_name);
        FILE *file = fopen(path, "rb");
        size_t count;
        assert(file && local_files_metadata_check(file, &count));
        assert(fclose(file) == 0);
        checked++;
    }
    assert(closedir(installed) == 0 && checked > 0);
    fprintf(stderr, "host libalpm writer metadata: %zu packages PASS\n", checked);
    /* Wire integers must not coerce null, fractions or overflow into page identities. */
    const char *valid_ints[] = {"0", "128", "-1", "2147483647", "-2147483648"};
    int expected_ints[] = {0, 128, -1, INT_MAX, INT_MIN};
    for (size_t i = 0; i < sizeof(valid_ints) / sizeof(valid_ints[0]); i++) {
        char request[80];
        snprintf(request, sizeof(request), "{\"offset\":%s}", valid_ints[i]);
        int value;
        struct package_request parsed;
        assert(package_request_parse(request, &parsed) == 0 && request_int_field(&parsed, "offset", &value) == 0 && value == expected_ints[i]);
    }
    const char *invalid_ints[] = {"null", "\"128\"", "true", "1.5", "1e2", "2147483648",
        "-2147483649", "+1", "01", "-01", "0x10"};
    for (size_t i = 0; i < sizeof(invalid_ints) / sizeof(invalid_ints[0]); i++) {
        char request[80];
        snprintf(request, sizeof(request), "{\"offset\":%s}", invalid_ints[i]);
        int value;
        struct package_request parsed;
        assert(package_request_parse(request, &parsed) != 0 || request_int_field(&parsed, "offset", &value) != 0);
    }
    assert(argc == 4);
    alpm_errno_t error;
    handle = alpm_initialize(argv[1], argv[2], &error);
    assert(handle);
    alpm_option_set_logcb(handle, log_cb, NULL);
    generation = 7;
    snprintf(service_epoch, sizeof(service_epoch), "fixture-epoch");
    alpm_list_t *pkgs = alpm_db_get_pkgcache(alpm_get_localdb(handle));
    int total = (int)alpm_list_count(pkgs);
    assert(total == 2000);
    // Unsigned synthetic database only; production signature policy is unchanged.
    assert(alpm_register_syncdb(handle, "fixture", 0));
    for (int offset = 0; offset < total; offset += PAGE_SIZE) {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        emit_pkg_list(pair[0], "page-test", pkgs, 1, offset);
        close(pair[0]);
        char row[MAX_LINE];
        ssize_t n;
        while ((n = read(pair[1], row, sizeof(row))) > 0) assert(fwrite(row, 1, (size_t)n, stdout) == (size_t)n);
        close(pair[1]);
    }
    for (int offset = 0; offset < total; offset += PAGE_SIZE) {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        op_search(pair[0], "search-test", "fixture-", offset);
        close(pair[0]);
        char row[MAX_LINE];
        ssize_t n;
        while ((n = read(pair[1], row, sizeof(row))) > 0) assert(fwrite(row, 1, (size_t)n, stdout) == (size_t)n);
        close(pair[1]);
    }
    {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        op_search(pair[0], "empty-test", "no-matching-package", 0);
        close(pair[0]);
        char row[512];
        ssize_t n = read(pair[1], row, sizeof(row));
        assert(n > 0 && fwrite(row, 1, (size_t)n, stdout) == (size_t)n);
        close(pair[1]);
    }
    /* Details use the real libalpm filelist and follow the emitted byte-bounded cursor. */
    int details_offset = 0;
    for (;;) {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        char request[512];
        snprintf(request, sizeof(request),
            "{\"v\":5,\"id\":\"details-test\",\"op\":\"get_details\",\"name\":\"fixture-0000\","
            "\"offset\":%d,\"generation\":7,\"epoch\":\"fixture-epoch\"}", details_offset);
        handle_line(pair[0], request);
        close(pair[0]);
        char response[MAX_LINE];
        size_t used = 0;
        ssize_t n;
        while ((n = read(pair[1], response + used, sizeof(response) - 1 - used)) > 0) used += (size_t)n;
        response[used] = 0;
        assert(fwrite(response, 1, used, stdout) == used);
        close(pair[1]);
        int next_offset;
        const char *next = strstr(response, "\"nextOffset\":");
        assert(next); next += strlen("\"nextOffset\":");
        if (request_integer(&next, &next_offset) != 0) break;
        assert(next_offset > details_offset);
        details_offset = next_offset;
    }
    const char *detail_requests[] = {
        "{\"v\":5,\"id\":\"details-empty\",\"op\":\"get_details\",\"name\":\"fixture-0001\",\"offset\":0}",
        "{\"v\":5,\"id\":\"details-invalid-epoch\",\"op\":\"get_details\",\"name\":\"fixture-0000\",\"offset\":128,\"generation\":7,\"epoch\":\"changed\"}",
        "{\"v\":5,\"id\":\"details-invalid-generation\",\"op\":\"get_details\",\"name\":\"fixture-0000\",\"offset\":128,\"generation\":8,\"epoch\":\"fixture-epoch\"}",
        "{\"v\":5,\"id\":\"details-invalid-offset\",\"op\":\"get_details\",\"name\":\"fixture-0000\",\"offset\":1001,\"generation\":7,\"epoch\":\"fixture-epoch\"}",
    };
    for (size_t i = 0; i < sizeof(detail_requests) / sizeof(detail_requests[0]); i++) {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        handle_line(pair[0], detail_requests[i]);
        dump_response(pair);
    }
    /* Missing database file metadata is an error, not a successful empty result. */
    char files_path[4096];
    snprintf(files_path, sizeof(files_path), "%slocal/fixture-0002-1.0-1/files", argv[2]);
    assert(unlink(files_path) == 0);
    {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        handle_line(pair[0], "{\"v\":5,\"id\":\"details-missing-files\",\"op\":\"get_details\",\"name\":\"fixture-0002\",\"offset\":0}");
        dump_response(pair);
    }
    FILE *restored = fopen(files_path, "w");
    assert(restored && fputs("%FILES%\n\n", restored) >= 0 && fclose(restored) == 0);
    for (int special = 0; special < 2; special++) {
        assert(unlink(files_path) == 0);
        if (special == 0) assert(mkdir(files_path, 0700) == 0);
        else assert(mkfifo(files_path, 0600) == 0);
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        handle_line(pair[0], special == 0 ?
            "{\"v\":5,\"id\":\"details-directory-files\",\"op\":\"get_details\",\"name\":\"fixture-0002\",\"offset\":0}" :
            "{\"v\":5,\"id\":\"details-fifo-files\",\"op\":\"get_details\",\"name\":\"fixture-0002\",\"offset\":0}");
        dump_response(pair);
        if (special == 0) assert(rmdir(files_path) == 0);
        else assert(unlink(files_path) == 0);
        restored = fopen(files_path, "w");
        assert(restored && fputs("%FILES%\n\n", restored) >= 0 && fclose(restored) == 0);
    }
    /* Readable damaged metadata must not become a successful empty/truncated list.
     * Empty files are writer output; an empty FILES section is also readable. */
    const char *metadata[] = {
        "%FILE%\nusr/share/applications/lost.desktop\n\n",
        "%FILES%\nusr/share/applications/lost.desktop\n",
        "%FILES%\nusr/share/applications/lost.desktop",
        "%FILES%\n\n%FILES%\nusr/share/applications/lost.desktop\n\n",
        "%FILES%\n\n%UNKNOWN%\nvalue\n\n",
        "%FILES%\nusr/share/applications/a\0b.desktop\n\n",
        "",
        "%FILES%\n\n",
        "%BACKUP%\netc/fixture.conf\t0123456789abcdef0123456789abcdef\n\n",
        "%FILES%\nusr/share/applications/good.desktop\n\n%BACKUP%\netc/fixture.conf\n\n",
    };
    for (size_t i = 0; i < sizeof(metadata) / sizeof(metadata[0]); i++) {
        snprintf(files_path, sizeof(files_path), "%slocal/fixture-%04zu-1.0-1/files", argv[2], i + 3);
        FILE *file = fopen(files_path, "wb");
        size_t length = i == 5 ? sizeof("%FILES%\nusr/share/applications/a\0b.desktop\n\n") - 1 : strlen(metadata[i]);
        assert(file && fwrite(metadata[i], 1, length, file) == length && fclose(file) == 0);
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        char request[256];
        snprintf(request, sizeof(request),
            "{\"v\":5,\"id\":\"metadata-%zu\",\"op\":\"get_details\",\"name\":\"fixture-%04zu\",\"offset\":0}", i, i + 3);
        handle_line(pair[0], request);
        dump_response(pair);
    }
    /* The getter may already have cached the prior list. Reject a changed count. */
    snprintf(files_path, sizeof(files_path), "%slocal/fixture-0012-1.0-1/files", argv[2]);
    restored = fopen(files_path, "w");
    assert(restored && fputs("", restored) >= 0 && fclose(restored) == 0);
    {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        handle_line(pair[0], "{\"v\":5,\"id\":\"metadata-cached-count\",\"op\":\"get_details\",\"name\":\"fixture-0012\",\"offset\":0}");
        dump_response(pair);
    }
    /* Section framing must permit ordinary percent/tab/CR filename bytes. */
    const char *valid_bytes = "%FILES%\n%BACKUP%\nusr/share/applications/a\tb\r.desktop\n\n";
    snprintf(files_path, sizeof(files_path), "%slocal/fixture-0013-1.0-1/files", argv[2]);
    restored = fopen(files_path, "w");
    assert(restored && fputs(valid_bytes, restored) >= 0 && fclose(restored) == 0);
    {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        handle_line(pair[0], "{\"v\":5,\"id\":\"metadata-filename-bytes\",\"op\":\"get_details\",\"name\":\"fixture-0013\",\"offset\":0}");
        dump_response(pair);
    }
    /* Bound lines at the upstream reader capacity; do not allocate from input. */
    for (int extra = 0; extra < 2; extra++) {
        char body[1200];
        snprintf(files_path, sizeof(files_path), "%slocal/fixture-%04d-1.0-1/files", argv[2], 14 + extra);
        memset(body, 'x', sizeof(body));
        memcpy(body, "%FILES%\n", 8);
        size_t length = 1022 + (size_t)extra;
        memcpy(body + 8 + length, "\n\n", 2);
        restored = fopen(files_path, "wb");
        assert(restored && fwrite(body, 1, 8 + length + 2, restored) == 8 + length + 2 && fclose(restored) == 0);
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        char request[256];
        snprintf(request, sizeof(request), "{\"v\":5,\"id\":\"metadata-line-%d\",\"op\":\"get_details\",\"name\":\"fixture-%04d\",\"offset\":0}", extra, 14 + extra);
        handle_line(pair[0], request);
        dump_response(pair);
    }
    /* The generic formatter must send exact-limit LF but no bytes on overflow. */
    char large[MAX_LINE + 32];
    const char *prefix = "{\"v\":5,\"id\":\"reply-limit\",\"ok\":true,\"padding\":\"";
    for (int length = MAX_LINE - 2; length <= MAX_LINE; length++) {
        memset(large, 'x', sizeof(large));
        memcpy(large, prefix, strlen(prefix));
        large[length - 2] = '"';
        large[length - 1] = '}';
        large[length] = 0;
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        if (length == MAX_LINE) event_fd = pair[0];
        reply(pair[0], "%s", large);
        if (length == MAX_LINE - 2) dump_response(pair);
        else {
            char byte;
            assert(read(pair[1], &byte, 1) == 0);
            if (length == MAX_LINE) assert(event_fd == -1);
            close(pair[0]);
            close(pair[1]);
        }
    }
    // Production dispatcher rejects stale generations, changed epochs and v2.
    const char *requests[] = {
        "{\"v\":5,\"id\":\"stale\",\"op\":\"list_installed\",\"offset\":128,\"generation\":6,\"epoch\":\"fixture-epoch\"}",
        "{\"v\":5,\"id\":\"epoch\",\"op\":\"list_installed\",\"offset\":128,\"generation\":7,\"epoch\":\"old-instance\"}",
        "{\"v\":2,\"id\":\"old\",\"op\":\"list_installed\",\"offset\":0}",
    };
    for (size_t i = 0; i < sizeof(requests) / sizeof(requests[0]); i++) {
        int pair[2];
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        handle_line(pair[0], requests[i]);
        close(pair[0]);
        char row[512];
        ssize_t n = read(pair[1], row, sizeof(row));
        assert(n > 0);
        assert(fwrite(row, 1, (size_t)n, stdout) == (size_t)n);
        close(pair[1]);
    }
    /* Real full-system upgrade preparation; no commit, download or product signature change. */
    clear_tx(PHASE_IDLE);
    int pair[2];
    assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
    assert(prepare_plan(pair[0], "upgrade-plan", 3) == 0);
    assert(plan_item_count == 2000 && phase == PHASE_AWAITING);
    dump_response(pair); // first page from real prepare_plan
    // Remaining requests use the production dispatcher after alpm_trans_release.
    for (int offset = PAGE_SIZE; offset < plan_item_count; offset += PAGE_SIZE) {
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        char request[512];
        snprintf(request, sizeof(request),
            "{\"v\":5,\"id\":\"upgrade-plan\",\"op\":\"get_plan_page\",\"offset\":%d,"
            "\"tx\":\"%s\",\"generation\":%d,\"planHash\":\"%s\"}",
            offset, plan_tx, plan_generation, plan_hash);
        handle_line(pair[0], request);
        dump_response(pair);
    }
    for (int i = 0; i < 5; i++) {
        assert(socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0);
        char request[512];
        snprintf(request, sizeof(request),
            "{\"v\":5,\"id\":\"invalid-plan-%d\",\"op\":\"get_plan_page\",\"offset\":%d,"
            "\"tx\":\"%s\",\"generation\":%d,\"planHash\":\"%s\"}",
            i, i == 3 ? plan_item_count + 1 : 128,
            i == 0 ? "wrong-tx" : plan_tx, i == 2 ? plan_generation + 1 : plan_generation,
            i == 1 ? "wrong-hash" : plan_hash);
        if (i == 4) {
            int cancel_pair[2];
            assert(socketpair(AF_UNIX, SOCK_STREAM, 0, cancel_pair) == 0);
            op_cancel(cancel_pair[0], "cancel-plan", plan_tx);
            dump_response(cancel_pair);
            assert(phase == PHASE_CANCELLED && !plan_items && !plan_item_count);
        }
        handle_line(pair[0], request);
        dump_response(pair);
    }
    clear_tx(PHASE_IDLE);
    assert(!plan_items && !plan_item_count);
    /* Large removal snapshot from an actual prepared libalpm transaction. */
    assert(alpm_trans_init(handle, 0) == 0);
    int count = 0;
    for (alpm_list_t *i = pkgs; i && count < 1000; i = alpm_list_next(i), count++)
        assert(alpm_remove_pkg(handle, i->data) == 0);
    alpm_list_t *data = NULL;
    assert(alpm_trans_prepare(handle, &data) == 0);
    assert(capture_plan() == 0);
    assert(alpm_trans_release(handle) == 0);
    snprintf(plan_tx, sizeof(plan_tx), "remove-fixture");
    snprintf(plan_hash, sizeof(plan_hash), "remove-hash");
    plan_generation = generation;
    phase = PHASE_AWAITING;
    emit_snapshot("remove-plan");
    clear_tx(PHASE_CANCELLED);
    assert(!plan_items && !plan_item_count);
    /* Add packages not in local db; independent test handle owns no local packages. */
    alpm_release(handle);
    handle = alpm_initialize(argv[1], argv[3], &error);
    assert(handle);
    alpm_option_set_logcb(handle, log_cb, NULL);
    assert(alpm_register_syncdb(handle, "fixture", 0));
    assert(alpm_trans_init(handle, 0) == 0);
    alpm_list_t *sync_pkgs = alpm_db_get_pkgcache(alpm_get_syncdbs(handle)->data);
    assert(alpm_list_count(sync_pkgs) == 2000);
    count = 0;
    for (alpm_list_t *i = sync_pkgs; i && count < 1000; i = alpm_list_next(i), count++)
        assert(alpm_add_pkg(handle, i->data) == 0);
    assert(alpm_trans_prepare(handle, &data) == 0);
    assert(capture_plan() == 0);
    interrupted_add_fixture();
    assert(alpm_trans_release(handle) == 0);
    snprintf(plan_tx, sizeof(plan_tx), "add-fixture");
    snprintf(plan_hash, sizeof(plan_hash), "add-hash");
    phase = PHASE_AWAITING;
    emit_snapshot("add-plan");
    clear_tx(PHASE_COMPLETED);
    assert(!plan_items && !plan_item_count);
    snprintf(plan_tx, sizeof(plan_tx), "empty-fixture");
    snprintf(plan_hash, sizeof(plan_hash), "empty-hash");
    phase = PHASE_AWAITING;
    emit_snapshot("empty-plan");
    clear_tx(PHASE_IDLE);
    alpm_release(handle);
    return 0;
}
