// The program has already passed the loader's AArch64 ELF checks.
static inline int appimage_type2(const unsigned char *ident) {
    return ident[EI_DATA] == ELFDATA2LSB && ident[8] == 'A' && ident[9] == 'I' && ident[10] == 2;
}

// Only the loader pins the image. Restore closed standard streams and let
// the kernel release the pin on exec (including --appimage-extract-and-run).
static inline int appimage_pin(int fd) {
    if (fd >= 3) return fcntl(fd, F_SETFD, FD_CLOEXEC) < 0 ? -1 : fd;
    int pin = fcntl(fd, F_DUPFD_CLOEXEC, 3);
    if (pin >= 0) close(fd);
    return pin;
}

// The Type 2 runtime inspects the first long option, not every argument.
static inline int appimage_command(char *const *argv) {
    const char prefix[] = "--appimage-";
    for (int i = 1; argv[i]; ++i) {
        const char *arg = argv[i];
        if (arg[0] != '-' || arg[1] != '-') continue;
        for (int j = 2; prefix[j]; ++j) if (arg[j] != prefix[j]) return 0;
        return 1;
    }
    return 0;
}
