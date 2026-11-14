/* Minimal ELF64 regression for the i386 TLS/LDT ABI used by WoW64. */
#include <stdint.h>
#include <stdio.h>
struct descriptor { uint32_t entry, base, limit, flags; };
static uint32_t datum = 0x13579bdf;
static struct descriptor tls = { .entry=0xffffffff, .limit=0xfffff, .flags=0x51 };
static struct descriptor copy;
static struct descriptor ldt = { .entry=0, .limit=0xfffff, .flags=0x51 };
static long call64(long n,long x,long y) { long r; __asm__ volatile("syscall":"=a"(r):"a"(n),"D"(x),"S"(y):"rcx","r11","memory"); return r; }
static int32_t compat(uint32_t n,uintptr_t x,uintptr_t y,uintptr_t z) { long r=n; __asm__ volatile("int $0x80":"+a"(r):"b"(x),"c"(y),"d"(z):"memory");return (int32_t)r; }
static uint32_t load_fs(uint16_t sel) {
    uint64_t base=0; uint16_t previous; uint32_t got;
    call64(158,0x1003,(long)&base);
    __asm__ volatile("mov %%fs,%0":"=r"(previous));
    __asm__ volatile("mov %1,%%fs; mov %%fs:0,%0; mov %2,%%fs":"=&r"(got):"r"(sel),"r"(previous):"memory");
    call64(158,0x1002,(long)base);
    return got;
}
int main(void) {
    tls.base=ldt.base=(uint32_t)(uintptr_t)&datum;
    int32_t r=compat(243,(uintptr_t)&tls,0,0);
    if(r || tls.entry<12 || tls.entry>14) { printf("FAIL set_thread_area r=%d entry=%d\n",r,(int32_t)tls.entry);return 1; }
    if(load_fs((tls.entry<<3)|3)!=datum) { puts("FAIL GDT FS read");return 2; }
    copy.entry=tls.entry;
    if(compat(244,(uintptr_t)&copy,0,0) || copy.base!=tls.base || copy.limit!=tls.limit || copy.flags!=tls.flags) { puts("FAIL get_thread_area");return 3; }
    if(compat(243,0,0,0)!=-14 || compat(244,0,0,0)!=-14) { puts("FAIL EFAULT preservation");return 4; }
    copy.entry=2;
    if(compat(244,(uintptr_t)&copy,0,0)!=-22) { puts("FAIL invalid GDT index");return 5; }
    if(compat(123,0x11,(uintptr_t)&ldt,15)!=-22) { puts("FAIL invalid descriptor size");return 6; }
    if(compat(123,0x11,(uintptr_t)&ldt,16) || load_fs(7)!=datum) { puts("FAIL modify_ldt and LDT FS read");return 7; }
    if(compat(999,0,0,0)!=-38 || call64(39,0,0)<=0) { puts("FAIL ABI separation");return 8; }
    puts("PASS INT80 TLS set/get, GDT/LDT FS read, EFAULT/EINVAL/ENOSYS, native64 syscall");
    return 0;
}
