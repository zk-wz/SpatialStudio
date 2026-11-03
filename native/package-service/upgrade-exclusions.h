#ifndef SPATIAL_UPGRADE_EXCLUSIONS_H
#define SPATIAL_UPGRADE_EXCLUSIONS_H

/* Standard pacman IgnorePkg configuration, shared with terminal pacman.
 * pacman-conf resolves user Includes/globs; this file does not parse pacman syntax. */
#define UPGRADE_CONFIG_LIMIT (128 * 1024)

static int upgrade_config_path(alpm_handle_t *h, const char *relative, char out[PATH_MAX]) {
    int n = snprintf(out, PATH_MAX, "%s%s", alpm_option_get_root(h), relative);
    return n < 0 || n >= PATH_MAX ? -1 : 0;
}

static int upgrade_config_read(const char *path, char **body, mode_t *mode) {
    *body = NULL;
    int fd = open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    if (fd < 0) return errno == ENOENT ? 1 : -1;
    struct stat st;
    if (fstat(fd, &st) || !S_ISREG(st.st_mode) || st.st_size < 0 || st.st_size > UPGRADE_CONFIG_LIMIT) {
        close(fd);
        return -1;
    }
    char *text = calloc((size_t)st.st_size + 1, 1);
    if (!text) { close(fd); return -1; }
    size_t used = 0;
    while (used < (size_t)st.st_size) {
        ssize_t n = read(fd, text + used, (size_t)st.st_size - used);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) { free(text); close(fd); return -1; }
        used += (size_t)n;
    }
    close(fd);
    if (memchr(text, 0, used)) { free(text); return -1; }
    *body = text;
    *mode = st.st_mode & 0777;
    return 0;
}

static int upgrade_config_write(const char *path, const char *body, mode_t mode) {
    char temporary[PATH_MAX];
    int n = snprintf(temporary, sizeof(temporary), "%s.spatialstudio-XXXXXX", path);
    if (n < 0 || (size_t)n >= sizeof(temporary) || strlen(body) > UPGRADE_CONFIG_LIMIT) return -1;
    int fd = mkstemp(temporary);
    if (fd < 0) return -1;
    int failed = fchmod(fd, mode);
    size_t length = strlen(body), written = 0;
    while (!failed && written < length) {
        ssize_t count = write(fd, body + written, length - written);
        if (count < 0 && errno == EINTR) continue;
        if (count <= 0) failed = 1;
        else written += (size_t)count;
    }
    if (!failed && fsync(fd)) failed = 1;
    if (close(fd)) failed = 1;
    if (!failed && rename(temporary, path)) failed = 1;
    if (failed) unlink(temporary);
    return failed ? -1 : 0;
}

/* Query the official config reader; no shell and no network access. */
static int upgrade_query(alpm_handle_t *h, const char *directive, alpm_list_t **values) {
    char config[PATH_MAX];
    if (upgrade_config_path(h, "etc/pacman.conf", config)) return -1;
    int pipes[2];
    if (pipe2(pipes, O_CLOEXEC | O_NONBLOCK)) return -1;
    pid_t child = fork();
    if (child < 0) { close(pipes[0]); close(pipes[1]); return -1; }
    if (!child) {
        close(pipes[0]);
        fcntl(pipes[1], F_SETFL, 0);
        if (dup2(pipes[1], STDOUT_FILENO) < 0) _exit(127);
        close(pipes[1]);
        int quiet = open("/dev/null", O_RDWR);
        if (quiet < 0 || dup2(quiet, STDERR_FILENO) < 0 || dup2(quiet, STDIN_FILENO) < 0) _exit(127);
        if (quiet > STDERR_FILENO) close(quiet);
        execl("/usr/bin/pacman-conf", "pacman-conf", "--config", config,
            "--rootdir", alpm_option_get_root(h), directive, (char *)NULL);
        _exit(127);
    }
    close(pipes[1]);
    char output[UPGRADE_CONFIG_LIMIT + 1];
    size_t used = 0;
    struct request_deadline budget;
    int failed = request_deadline_start(&budget, 5000), ended = 0;
    while (!failed && !ended) {
        int remaining = request_remaining_ms(&budget);
        if (!remaining || used == sizeof(output) - 1) { failed = 1; break; }
        struct pollfd p = { .fd = pipes[0], .events = POLLIN };
        int ready = poll(&p, 1, remaining);
        if (ready < 0 && errno == EINTR) continue;
        if (ready <= 0) { failed = 1; break; }
        ssize_t n = read(pipes[0], output + used, sizeof(output) - 1 - used);
        if (n < 0 && (errno == EINTR || errno == EAGAIN)) continue;
        if (n < 0) failed = 1;
        else if (!n) ended = 1;
        else used += (size_t)n;
    }
    close(pipes[0]);
    if (failed) kill(child, SIGKILL);
    int status = 0;
    while (waitpid(child, &status, 0) < 0) { if (errno != EINTR) return -1; }
    if (failed || !WIFEXITED(status) || WEXITSTATUS(status) || memchr(output, 0, used)) return -1;
    output[used] = 0;
    char *save = NULL;
    for (char *token = strtok_r(output, " \t\r\n", &save); token; token = strtok_r(NULL, " \t\r\n", &save)) {
        if (strlen(token) > 255 || !alpm_list_append_strdup(values, token)) return -1;
    }
    return 0;
}

static int upgrade_load_policy(alpm_handle_t *h) {
    alpm_list_t *packages = NULL, *groups = NULL;
    int failed = upgrade_query(h, "IgnorePkg", &packages) || upgrade_query(h, "IgnoreGroup", &groups);
    if (!failed) failed = alpm_option_set_ignorepkgs(h, packages) || alpm_option_set_ignoregroups(h, groups);
    FREELIST(packages);
    FREELIST(groups);
    return failed ? -1 : 0;
}

/* Only insert a standard Include in [options]; retain every existing directive/comment. */
static int upgrade_ensure_include(const char *path, const char *include_path, int optional) {
    char *body;
    mode_t mode;
    int read_status = upgrade_config_read(path, &body, &mode);
    if (read_status) return read_status == 1 && optional ? 0 : -1;
    size_t insert = 0;
    int options = 0, found = 0;
    for (char *line = body; *line;) {
        char *end = strchr(line, '\n');
        if (!end) end = line + strlen(line);
        char *begin = line;
        while (begin < end && isspace((unsigned char)*begin)) begin++;
        char *tail = memchr(begin, '#', (size_t)(end - begin));
        if (!tail) tail = end;
        while (tail > begin && isspace((unsigned char)tail[-1])) tail--;
        if (begin < tail && *begin == '[') {
            options = (tail - begin == 9 && !memcmp(begin, "[options]", 9));
            if (options && !insert) insert = (size_t)(end - body) + (*end == '\n');
        } else if (options && tail - begin >= 7 && !memcmp(begin, "Include", 7)) {
            char *value = begin + 7;
            while (value < tail && isspace((unsigned char)*value)) value++;
            if (value < tail && *value++ == '=') {
                while (value < tail && isspace((unsigned char)*value)) value++;
                if ((size_t)(tail - value) == strlen(include_path) &&
                    !memcmp(value, include_path, strlen(include_path))) found = 1;
            }
        }
        line = *end ? end + 1 : end;
    }
    if (found) { free(body); return 0; }
    if (!insert) { free(body); return -1; }
    char directive[PATH_MAX + 16];
    int size = snprintf(directive, sizeof(directive), "Include = %s\n", include_path);
    if (size < 0 || (size_t)size >= sizeof(directive)) { free(body); return -1; }
    char *updated = malloc(strlen(body) + strlen(directive) + 2);
    if (!updated) { free(body); return -1; }
    memcpy(updated, body, insert);
    size_t used = insert;
    if (used && updated[used - 1] != '\n') updated[used++] = '\n';
    strcpy(updated + used, directive);
    strcat(updated, body + insert);
    int result = upgrade_config_write(path, updated, mode);
    free(updated);
    free(body);
    return result;
}

/* Called only after an install transaction succeeded, while its ALPM lock is held. */
static int upgrade_record_targets(alpm_handle_t *h, char targets[16][MAX_NAME], int count) {
    char path[PATH_MAX], include_path[PATH_MAX];
    if (upgrade_config_path(h, "etc/pacman.d/spatialstudio-ignore.conf", path)) return -1;
    strcpy(include_path, path);
    char *body;
    mode_t mode = 0644;
    int read_status = upgrade_config_read(path, &body, &mode);
    if (read_status < 0) return -1;
    if (read_status == 1) body = strdup("# SpatialStudio application-centre upgrade exclusions\n");
    if (!body) return -1;
    size_t used = strlen(body);
    char *updated = realloc(body, used + 32 + (size_t)count * MAX_NAME);
    if (!updated) { free(body); return -1; }
    int changed = read_status == 1, added = 0;
    for (int i = 0; i < count; i++) {
        alpm_pkg_t *installed = alpm_db_get_pkg(alpm_get_localdb(h), targets[i]);
        if (!installed) { free(updated); return -1; }
        if (alpm_pkg_should_ignore(h, installed)) continue;
        int duplicate = 0;
        for (int j = 0; j < i; j++) if (!strcmp(targets[i], targets[j])) duplicate = 1;
        if (duplicate) continue;
        if (!added) {
            if (used && updated[used - 1] != '\n') updated[used++] = '\n';
            memcpy(updated + used, "IgnorePkg =", 11); used += 11;
        }
        updated[used++] = ' ';
        strcpy(updated + used, targets[i]); used += strlen(targets[i]);
        added++;
    }
    if (added) { updated[used++] = '\n'; changed = 1; }
    updated[used] = 0;
    int result = changed ? upgrade_config_write(path, updated, mode) : 0;
    free(updated);
    if (result) return -1;
    if (upgrade_config_path(h, "etc/pacman.conf", path) || upgrade_ensure_include(path, include_path, 0)) return -1;
    if (upgrade_config_path(h, "etc/spatialdesktop/appcenter-pacman.conf", path) || upgrade_ensure_include(path, include_path, 1)) return -1;
    return upgrade_load_policy(h);
}

#endif
