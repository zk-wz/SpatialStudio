#ifndef SPATIAL_LOCAL_FILES_METADATA_H
#define SPATIAL_LOCAL_FILES_METADATA_H

#include <stdio.h>
#include <stdint.h>
#include <string.h>

/* Validate the framing emitted by libalpm's local DB writer, without supplying
 * package paths or backup data. The actual file list still comes from libalpm.
 * Empty files are legitimate for packages with no files or backup entries. */
static int local_files_metadata_check(FILE *file, size_t *file_count) {
    char line[1024]; /* Matches libalpm's local_db_read line buffer. */
    size_t used = 0, count = 0;
    unsigned seen = 0, section = 0;
    int byte;
    while ((byte = fgetc(file)) != EOF) {
        if (byte == 0 || used == sizeof(line) - 1) return 0;
        line[used++] = (char)byte;
        if (byte != '\n') continue;
        line[--used] = 0;
        if (!section) {
            unsigned next = 0;
            if (!used) continue;
            if (strcmp(line, "%FILES%") == 0) next = 1;
            else if (strcmp(line, "%BACKUP%") == 0) next = 2;
            else return 0;
            if (seen & next) return 0;
            seen |= next;
            section = next;
        } else if (!used) {
            section = 0;
        } else if (section == 1) {
            if (count == SIZE_MAX) return 0;
            count++;
        }
        used = 0;
    }
    if (ferror(file) || used || section) return 0;
    *file_count = count;
    return 1;
}

#endif
