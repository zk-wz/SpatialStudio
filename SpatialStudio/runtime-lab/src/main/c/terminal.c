#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

int main(void) {
    int master = posix_openpt(O_RDWR | O_NOCTTY);
    if (master < 0 || grantpt(master) || unlockpt(master)) return 1;
    int slave = open(ptsname(master), O_RDWR | O_NOCTTY);
    if (slave < 0) return 2;
    unsigned int raw[11];
    int basic = ioctl(slave, TCGETS, raw) ? errno : 0;
    int extended = ioctl(slave, 0x802c542aUL, raw) ? errno : 0;
    struct termios settings, actual;
    int rc = tcgetattr(slave, &settings) ? errno : 0;
    if (basic || extended || rc) {
        fprintf(stderr, "basic=%d extended=%d libc=%d\n", basic, extended, rc);
        return 3;
    }
    settings.c_iflag ^= IUTF8;
    if (tcsetattr(slave, TCSANOW, &settings)) return 4;
    if (tcgetattr(slave, &actual) || settings.c_iflag != actual.c_iflag ||
        cfgetospeed(&settings) != cfgetospeed(&actual)) return 5;
    char ch;
    if (write(slave, "x", 1) != 1 || read(master, &ch, 1) != 1 || ch != 'x') return 6;
    if (fchown(slave, 1000, 5) || fchown(slave, (uid_t)-1, 44)) return 7;
    pid_t child = fork();
    if (!child) {
        struct stat st;
        struct statx sx;
        if (stat(ptsname(master), &st) || st.st_uid != 1000 || st.st_gid != 44) _exit(1);
        if (statx(slave, "", AT_EMPTY_PATH, STATX_BASIC_STATS, &sx) ||
            sx.stx_uid != 1000 || sx.stx_gid != 44) _exit(2);
        _exit(fchown(slave, 0, (gid_t)-1) != 0);
    }
    int status;
    struct stat st;
    if (child < 0 || waitpid(child, &status, 0) != child || status) return 8;
    if (fstat(slave, &st) || st.st_uid != 0 || st.st_gid != 44) return 9;
    close(slave);
    close(master);
    puts("pty-ok");
    return 0;
}
