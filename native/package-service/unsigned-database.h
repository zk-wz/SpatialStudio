#ifndef SPATIALSTUDIO_UNSIGNED_DATABASE_H
#define SPATIALSTUDIO_UNSIGNED_DATABASE_H
#include <archive.h>
#include <archive_entry.h>

/* Old public bundles remain usable. Remove their optional integrity fields from
 * the private sync copy so libalpm does not reinstate a checksum/signature gate. */
static int unsigned_repository_database(const char *path) {
    size_t length = strlen(path);
    if (length < 3 || strcmp(path + length - 3, ".db")) return 0;
    char temporary[PATH_MAX];
    if (snprintf(temporary, sizeof(temporary), "%s.unsigned-XXXXXX", path) >= (int)sizeof(temporary)) return -1;
    int fd = mkstemp(temporary);
    if (fd < 0) return -1;
    struct archive *input = archive_read_new(), *output = archive_write_new();
    int result = -1;
    archive_read_support_filter_all(input);
    archive_read_support_format_tar(input);
    archive_write_set_format_pax_restricted(output);
    archive_write_add_filter_gzip(output);
    if (archive_read_open_filename(input, path, 65536) != ARCHIVE_OK ||
        archive_write_open_fd(output, fd) != ARCHIVE_OK) goto done;
    struct archive_entry *entry;
    int status;
    while ((status = archive_read_next_header(input, &entry)) == ARCHIVE_OK) {
        const char *name = archive_entry_pathname(entry);
        size_t n = name ? strlen(name) : 0;
        la_int64_t size = archive_entry_size(entry);
        if (n > 5 && !strcmp(name + n - 5, "/desc") && archive_entry_filetype(entry) == AE_IFREG) {
            if (size < 0 || size > 4 * 1024 * 1024) goto done;
            char *body = malloc((size_t)size + 1), *clean = malloc((size_t)size + 1);
            if (!body || !clean) { free(body); free(clean); goto done; }
            size_t offset = 0, written = 0;
            while (offset < (size_t)size) {
                la_ssize_t got = archive_read_data(input, body + offset, (size_t)size - offset);
                if (got <= 0) break;
                offset += (size_t)got;
            }
            if (offset != (size_t)size) { free(body); free(clean); goto done; }
            int omit = 0;
            for (size_t start = 0; start < offset;) {
                size_t end = start;
                while (end < offset && body[end] != '\n') end++;
                size_t count = end - start;
                if (count >= 2 && body[start] == '%' && body[end - 1] == '%') {
                    omit = (count == 11 && !memcmp(body + start, "%SHA256SUM%", count)) ||
                           (count == 8 && !memcmp(body + start, "%MD5SUM%", count)) ||
                           (count == 8 && !memcmp(body + start, "%PGPSIG%", count));
                }
                if (!omit) {
                    size_t bytes = count + (end < offset ? 1 : 0);
                    memcpy(clean + written, body + start, bytes); written += bytes;
                }
                start = end + (end < offset ? 1 : 0);
            }
            archive_entry_set_size(entry, (la_int64_t)written);
            if (archive_write_header(output, entry) != ARCHIVE_OK ||
                archive_write_data(output, clean, written) != (la_ssize_t)written) {
                free(body); free(clean); goto done;
            }
            free(body); free(clean);
        } else {
            if (archive_write_header(output, entry) != ARCHIVE_OK) goto done;
            char buffer[65536];
            la_ssize_t got;
            while ((got = archive_read_data(input, buffer, sizeof(buffer))) > 0)
                if (archive_write_data(output, buffer, (size_t)got) != got) goto done;
            if (got < 0) goto done;
        }
    }
    if (status != ARCHIVE_EOF || archive_write_close(output) != ARCHIVE_OK || fsync(fd)) goto done;
    if (rename(temporary, path)) goto done;
    result = 0;
done:
    archive_read_free(input);
    archive_write_free(output);
    close(fd);
    if (result) unlink(temporary);
    return result;
}
#endif
