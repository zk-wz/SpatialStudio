// Linux host fixture: option precedence and image lifetime across guest exec.
#define _GNU_SOURCE
#include <assert.h>
#include <elf.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include "../src/appimage.h"

int main(void) {
    unsigned char ident[EI_NIDENT] = { [EI_DATA] = ELFDATA2LSB, [8] = 'A', 'I', 1 };
    assert(!appimage_type2(ident));
    ident[10] = 2;
    assert(appimage_type2(ident));
    ident[9] = 0;
    assert(!appimage_type2(ident));

    assert(appimage_command((char *[]){"alias", "--appimage-extract", "*.desktop", NULL}));
    assert(appimage_command((char *[]){"alias", "-v", "--appimage-offset", NULL}));
    assert(!appimage_command((char *[]){"--appimage-help", "--version", NULL}));
    assert(!appimage_command((char *[]){"alias", "--cli", "--appimage-version", NULL}));
    assert(!appimage_command((char *[]){"alias", "--", "--appimage-help", NULL}));
    assert(!appimage_command((char *[]){"alias", "./--appimage-offset", NULL}));

    close(STDIN_FILENO);
    int fd = open("/proc/self/exe", O_RDONLY);
    assert(fd == STDIN_FILENO);
    int image = appimage_pin(fd);
    assert(image >= 3 && fcntl(image, F_GETFD) == FD_CLOEXEC);
    assert(fcntl(STDIN_FILENO, F_GETFD) == -1 && errno == EBADF);
    int other = fcntl(image, F_DUPFD, 3);
    assert(other >= 3);
    close(image);
    image = appimage_pin(other);
    assert(image >= 3 && fcntl(image, F_GETFD) == FD_CLOEXEC);
    assert(read(image, ident, SELFMAG) == SELFMAG && ident[EI_MAG0] == ELFMAG0);
    close(image);
    return 0;
}
