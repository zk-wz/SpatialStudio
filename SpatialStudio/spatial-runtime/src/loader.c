// Spatial Runtime AArch64 Linux ELF entry point.
#include <elf.h>
#include <limits.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/auxv.h>
#include <sys/mman.h>
#include <unistd.h>
#include "appimage.h"

int attach_peers(const char *source, int leader);
void setup_managed_files(const char *arg);
void setup_identity(const char *state, unsigned long *aux);
const char *executable_path(int fd, const char *entry);
int enter_directory(const char *dir);
int unlink_home(const char *path, const char *middle);
void setup_paths(const char *root, char **args, int count);
void install_dispatch(int root, const char *exe, int inherited, int image_fd);

typedef struct {
    unsigned long bias, phdr, entry, count;
    char interp[PATH_MAX];
} Image;

static void fail(const char *stage) {
    perror(stage);
    exit(1);
}

static Image load(int fd, int *image_fd) {
    if (fd < 0) fail("image");
    Elf64_Ehdr header;
    if (read(fd, &header, sizeof header) != sizeof header) fail("ELF");
    Elf64_Phdr segments[header.e_phnum];
    if (pread(fd, segments, sizeof segments, header.e_phoff) != (ssize_t)sizeof segments) fail("phdr");
    size_t page = getauxval(AT_PAGESZ), mask = page - 1;
    unsigned long bias = 0;
    int map_mode = MAP_FIXED_NOREPLACE;
    if (header.e_type == ET_DYN) {
        // Reserve the entire PIE span before placing any individual segment.
        unsigned long span = 0;
        for (int i = 0; i < header.e_phnum; i++) {
            Elf64_Phdr p = segments[i];
            if (p.p_type == PT_LOAD && p.p_vaddr + p.p_memsz > span)
                span = p.p_vaddr + p.p_memsz;
        }
        void *reservation = mmap(NULL, span + 65536, PROT_NONE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        if (reservation == MAP_FAILED) fail("reserve");
        bias = ((unsigned long)reservation + 65535) & ~65535UL;
        map_mode = MAP_FIXED;
    }
    Image image = { .bias = bias, .entry = bias + header.e_entry,
                    .phdr = bias + header.e_phoff, .count = header.e_phnum };
    for (int i = 0; i < header.e_phnum; i++) {
        Elf64_Phdr p = segments[i];
        p.p_vaddr += bias;
        if (p.p_type == PT_INTERP &&
            pread(fd, image.interp, p.p_filesz, p.p_offset) != (ssize_t)p.p_filesz) fail("interp");
        if (p.p_type == PT_PHDR) image.phdr = p.p_vaddr;
        if (p.p_type != PT_LOAD) continue;
        // PT_PHDR is optional. Translate the file offset through its mapped segment.
        if (header.e_phoff >= p.p_offset && header.e_phoff - p.p_offset < p.p_filesz)
            image.phdr = p.p_vaddr + (header.e_phoff - p.p_offset);
        unsigned long base = p.p_vaddr & ~mask;
        size_t length = p.p_vaddr + p.p_memsz - base;
        // File-backed RX. Private writable segments start zeroed, including BSS.
        if (p.p_flags & PF_W) {
            if (mmap((void *)base, length, PROT_READ | PROT_WRITE,
                     MAP_PRIVATE | MAP_ANONYMOUS | map_mode, -1, 0) == MAP_FAILED) fail("data");
            if (pread(fd, (void *)p.p_vaddr, p.p_filesz, p.p_offset) != (ssize_t)p.p_filesz) fail("init");
            // Keep the checked read and zeroed partial pages. Only whole file
            // pages may be discarded and faulted back without exposing BSS data.
            unsigned long first = (p.p_vaddr + mask) & ~mask;
            size_t initialized = p.p_filesz < p.p_memsz ? p.p_filesz : p.p_memsz;
            unsigned long end = (p.p_vaddr + initialized) & ~mask;
            if (first < end && ((p.p_vaddr ^ p.p_offset) & mask) == 0) {
                off_t offset = p.p_offset + (first - p.p_vaddr);
                if (mmap((void *)first, end - first, PROT_READ | PROT_WRITE,
                         MAP_PRIVATE | MAP_FIXED, fd, offset) == MAP_FAILED) fail("data");
            }
        } else {
            int prot = PROT_READ;
            if (p.p_flags & PF_X) {
                prot |= PROT_EXEC;
            }
            if (mmap((void *)base, length, prot, MAP_PRIVATE | map_mode,
                     fd, p.p_offset & ~mask) == MAP_FAILED) fail("text");
        }
    }
    // Preserve the actual image inode for the runtime's own management calls,
    // not a pathname that may be relative, replaced or already unlinked.
    if (image_fd && appimage_type2(header.e_ident)) {
        *image_fd = appimage_pin(fd);
        if (*image_fd < 0) fail("AppImage");
    } else close(fd);
    return image;
}

// musl's static AArch64 startup uses ADRP for a weak _DYNAMIC reference.
// A local empty vector keeps that relocation in range above the low 4 GiB.
const Elf64_Dyn _DYNAMIC[] = {{ .d_tag = DT_NULL }};

int main(int argc, char **argv, char **envp) {
    if (argc == 4 && !strcmp(argv[1], "unlink-home")) return unlink_home(argv[2], argv[3]);
    int direct = !strcmp(argv[1], "kernel");
    int inherited = !strcmp(argv[1], "child");
    char initial_root[PATH_MAX];
    const char *path = inherited ? argv[3] : getcwd(initial_root, sizeof initial_root);
    int root = open(path, O_DIRECTORY | O_PATH | O_CLOEXEC);
    if (root < 0) fail("root");
    int first = inherited ? 5 : 3;
    unsigned long ids[4];
    setup_identity(argv[first++], ids);
    const char *peers = (inherited || !strcmp(argv[1], "session")) ? argv[first++] : NULL;
    if (attach_peers(peers, !inherited)) fail("peers");
    if (!strncmp(argv[first], "--root-inodes=", 14)) setup_managed_files(argv[first++]);
    int options = first++;
    while (first < argc && (!strncmp(argv[first], "--bind=", 7) || !strncmp(argv[first], "--mount=", 8))) ++first;
    setup_paths(path, argv + options, first - options);
    const char *cwd = !strcmp(argv[1], "session") ? argv[first++] : NULL;
    // Electron rewrites argv in place when changing its process title.
    const char *exe = strdup(inherited ? argv[4] : argv[first]);
    int image_fd = -1;
    int program_fd = inherited ? atoi(argv[2]) : open(argv[2], O_RDONLY);
    const char *image_path = direct ? exe : executable_path(program_fd, exe);
    Image program = load(program_fd, direct ? NULL : &image_fd);
    Image interpreter = {0};
    if (program.interp[0]) interpreter = load(openat(root, program.interp + 1, O_RDONLY), NULL);
    unsigned long entry = interpreter.entry ? interpreter.entry : program.entry;
    size_t stack_size = 8 << 20;
    char *stack = mmap(NULL, stack_size, PROT_READ | PROT_WRITE,
                       MAP_PRIVATE | MAP_ANONYMOUS | MAP_STACK, -1, 0);
    if (stack == MAP_FAILED) fail("stack");
    int n = argc - first;
    int ne = 0;
    while (envp[ne]) ne++;
    unsigned long aux[] = {
        AT_EXECFN, (unsigned long)exe,
        AT_PHDR, program.phdr, AT_PHENT, sizeof(Elf64_Phdr), AT_PHNUM, program.count,
        AT_BASE, interpreter.bias, AT_SECURE, ids[0] != ids[1] || ids[2] != ids[3], AT_PLATFORM, (unsigned long)"aarch64",
        AT_PAGESZ, getauxval(AT_PAGESZ), AT_ENTRY, program.entry, AT_RANDOM, getauxval(AT_RANDOM),
        AT_HWCAP, getauxval(AT_HWCAP), AT_HWCAP2, getauxval(AT_HWCAP2),
        AT_UID, ids[0], AT_EUID, ids[1], AT_GID, ids[2], AT_EGID, ids[3],
        AT_NULL, 0
    };
    unsigned long *initial = (unsigned long *)(stack + stack_size) - ((n + ne + 3 + sizeof aux / sizeof(long) + 1) & ~1);
    initial[0] = n;
    for (int i = 0; i < n; ++i) initial[i+1] = (unsigned long)argv[i+first];
    for (int i = 0; i < ne; ++i) initial[n+2+i] = (unsigned long)envp[i];
    memcpy(initial + n + ne + 3, aux, sizeof aux);
    if (cwd && enter_directory(cwd)) fail("cwd");
    if (!direct) install_dispatch(root, image_path, inherited, image_fd);
    __asm__ volatile("mov sp, %0\n mov x0, xzr\n br %1" :: "r"(initial), "r"(entry) : "x0", "memory");
    __builtin_unreachable();
}
