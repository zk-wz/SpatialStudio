#define _GNU_SOURCE
#include <elf.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <sys/auxv.h>
#include <sys/stat.h>
#include <unistd.h>

#define CHECK(x) do { if (!(x)) { fprintf(stderr, "image line %d errno %d\n", __LINE__, errno); return 1; } } while (0)

// This fixed-address image deliberately has no PT_PHDR. The launcher gives
// the copy in the fixture directory a Type 2 header and closes stdin.
int main(int argc, char **argv) {
    const char entry[] = "/fixture/image";
    CHECK(argc == 2 && !strcmp(argv[0], "alias") && !strcmp(argv[1], "--appimage-offset"));
    CHECK(!strcmp((const char *)getauxval(AT_EXECFN), entry));
    CHECK(fcntl(0, F_GETFD) == -1 && errno == EBADF);
    struct stat before, after;
    CHECK(!stat(entry, &before));
    int pin = 3;
    for (; pin < 32; ++pin) {
        if (!fstat(pin, &after) && after.st_dev == before.st_dev && after.st_ino == before.st_ino) break;
    }
    CHECK(pin < 32 && fcntl(pin, F_GETFD) == FD_CLOEXEC);
    Elf64_Ehdr header;
    CHECK(pread(pin, &header, sizeof header, 0) == sizeof header && header.e_type == ET_EXEC);
    const Elf64_Phdr *phdr = (void *)getauxval(AT_PHDR);
    CHECK(getauxval(AT_PHNUM) == header.e_phnum && getauxval(AT_PHENT) == sizeof *phdr);
    int found = 0;
    for (int i = 0; i < header.e_phnum; i++) {
        CHECK(phdr[i].p_type != PT_PHDR);
        if (phdr[i].p_type == PT_LOAD && phdr[i].p_offset == 0) {
            CHECK((unsigned long)phdr == phdr[i].p_vaddr + header.e_phoff);
            found = 1;
        }
    }
    CHECK(found && !unlink(entry));
    int replacement = open(entry, O_WRONLY | O_CREAT | O_EXCL, 0600);
    CHECK(replacement >= 0 && !close(replacement));
    CHECK(!stat(entry, &after) && after.st_ino != before.st_ino);
    int fd = open("/proc/self/exe", O_RDONLY);
    CHECK(fd >= 0 && !fstat(fd, &after) && after.st_dev == before.st_dev && after.st_ino == before.st_ino);
    CHECK(!close(fd));
    char number[16];
    snprintf(number, sizeof number, "%d", pin);
    execl("/native/libprocesscase.so", "process", "closed", number, NULL);
    return 2;
}
