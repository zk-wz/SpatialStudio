#ifndef SPATIAL_LOCAL_DESC_METADATA_H
#define SPATIAL_LOCAL_DESC_METADATA_H
#include <stdio.h>
#include <string.h>

#define MAX_DESC_BYTES (2u * 1024u * 1024u)
/* Check writer framing and identity only; libalpm remains the data parser.
 * Unknown sections and absent optional fields are supported. */
static int local_desc_metadata_check(FILE *file, char name[1024], char version[1024]) {
    char line[1024], keys[64][64];
    size_t used = 0, total = 0, key_count = 0, values = 0;
    int section = 0, byte; unsigned identity = 0;
    name[0] = version[0] = 0;
    while ((byte = fgetc(file)) != EOF) {
        if (++total > MAX_DESC_BYTES || !byte || used == sizeof(line) - 1) return 0;
        line[used++] = (char)byte;
        if (byte != '\n') continue;
        line[--used] = 0;
        if (!section) {
            if (!used) { used = 0; continue; }
            if (used < 3 || used >= sizeof(keys[0]) || line[0] != '%' || line[used - 1] != '%') return 0;
            for (size_t i = 1; i + 1 < used; i++)
                if (!((line[i] >= 'A' && line[i] <= 'Z') || (line[i] >= '0' && line[i] <= '9') || line[i] == '_')) return 0;
            if (key_count == 64) return 0;
            for (size_t i = 0; i < key_count; i++) if (!strcmp(keys[i], line)) return 0;
            strcpy(keys[key_count++], line); values = 0;
            section = !strcmp(line, "%NAME%") ? 1 : !strcmp(line, "%VERSION%") ? 2 : 3;
        } else if (!used) {
            if (section < 3 && values != 1) return 0;
            section = 0;
        } else {
            if (section < 3) {
                if (values) return 0;
                strcpy(section == 1 ? name : version, line);
                identity |= (unsigned)section;
            }
            values++;
        }
        used = 0;
    }
    return !ferror(file) && !used && !section && identity == 3;
}
#endif
