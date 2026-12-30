//! The kernel restores the full guest register file before entering these
//! continuations. There must be no compiler prologue, stack spill or TLS use.
use crate::{
    identity::TASK_IDS,
    signals::{self, Context, Info, SpawnArea, RUNTIME_ACTION},
};
use core::{arch::naked_asm, mem::offset_of};

// rt_sigframe begins with a 128-byte siginfo. A handler may rewrite its
// own mask; preserve all edits except blocking SRT's synchronous SIGSYS.
#[unsafe(naked)]
pub(crate) unsafe extern "C" fn signal_return() -> ! {
    naked_asm!(
        "ldr x9, [sp, #{mask}]",
        "bic x9, x9, #{bit}",
        "str x9, [sp, #{mask}]",
        "mov x8, #{nr}",
        "svc #0",
        mask = const 128 + offset_of!(Context, mask),
        bit = const crate::SYS_BIT,
        nr = const libc::SYS_rt_sigreturn,
    );
}

// The address records whether the caller originally requested the mask bit.
#[unsafe(naked)]
pub(crate) unsafe extern "C" fn signal_return_masked() -> ! {
    naked_asm!("b {}", sym signal_return);
}

// x16 carries the continuation and x17 the immutable identity. In particular
// glibc's clone3 wrapper still needs its original x11 and x12 on return.
#[unsafe(naked)]
unsafe extern "C" fn inherit_identity() -> ! {
    naked_asm!(
        "stp x8, x9, [sp, #-16]!",
        "mov x8, #{gettid}",
        "svc #0",
        "adrp x9, {tasks}",
        "add x9, x9, :lo12:{tasks}",
        "add x9, x9, x0, lsl #3",
        "stlr x17, [x9]",
        "ldp x8, x9, [sp], #16",
        "mov x0, xzr",
        "ret x16",
        gettid = const libc::SYS_gettid,
        tasks = sym TASK_IDS,
    );
}

#[unsafe(naked)]
pub(crate) unsafe extern "C" fn clone_entry() -> ! {
    naked_asm!("svc #0", "cbz x0, {}", "ret x16", sym inherit_identity);
}

#[unsafe(naked)]
pub(crate) unsafe extern "C" fn clone_clear_entry() -> ! {
    naked_asm!(
        "svc #0",
        "cbnz x0, 2f",
        "stp x1, x2, [sp, #-32]!",
        "stp x3, x8, [sp, #16]",
        "mov x0, #{sig}",
        "adrp x1, {action}",
        "add x1, x1, :lo12:{action}",
        "mov x2, xzr",
        "mov x3, #8",
        "mov x8, #{set}",
        "svc #0",
        "cbnz x0, 3f",
        "ldp x3, x8, [sp, #16]",
        "ldp x1, x2, [sp], #32",
        "b {inherit}",
        "2: ret x16",
        "3: mov x0, #127",
        "mov x8, #{exit}",
        "svc #0",
        sig = const libc::SIGSYS,
        action = sym RUNTIME_ACTION,
        set = const libc::SYS_rt_sigaction,
        inherit = sym inherit_identity,
        exit = const libc::SYS_exit,
    );
}

// A posix_spawn child can be running on the suspended parent's tiny stack.
// Install an alternate stack before returning to the child; the parent alone
// reclaims it after exec/exit or a failed clone, never the child.
#[unsafe(naked)]
pub(crate) unsafe extern "C" fn spawn_entry() -> ! {
    naked_asm!(
        "svc #0",
        "cbnz x0, 2f",
        "stp x1, x2, [sp, #-32]!",
        "stp x3, x8, [sp, #16]",
        "add x0, x15, #{stack}",
        "mov x1, xzr",
        "mov x8, #{altstack}",
        "svc #0",
        "cbnz x0, 3f",
        "mov x0, #{sig}",
        "add x1, x15, #{action}",
        "mov x2, xzr",
        "mov x3, #8",
        "mov x8, #{set}",
        "svc #0",
        "cbnz x0, 3f",
        "ldr x15, [x15]",
        "ldp x3, x8, [sp, #16]",
        "ldp x1, x2, [sp], #32",
        "b {inherit}",
        "2: stp x0, x1, [sp, #-16]!",
        "stp x8, xzr, [sp, #-16]!",
        "mov x0, x15",
        "ldr x15, [x15]",
        "mov x1, #{bytes}",
        "mov x8, #{unmap}",
        "svc #0",
        "ldp x8, xzr, [sp], #16",
        "ldp x0, x1, [sp], #16",
        "ret x16",
        "3: mov x0, #127",
        "mov x8, #{exit}",
        "svc #0",
        stack = const offset_of!(SpawnArea, stack),
        action = const offset_of!(SpawnArea, action),
        altstack = const libc::SYS_sigaltstack,
        sig = const libc::SIGSYS,
        set = const libc::SYS_rt_sigaction,
        inherit = sym inherit_identity,
        bytes = const signals::SPAWN_BYTES,
        unmap = const libc::SYS_munmap,
        exit = const libc::SYS_exit,
    );
}

// AAPCS64 preserves x19. Restore the incoming stack before a nested caller
// can acquire this work stack from the cache.
#[unsafe(naked)]
pub(crate) unsafe extern "C" fn call_on_stack(
    sig: i32,
    info: *mut Info,
    ctx: *mut Context,
    mask: *const u64,
    top: i64,
) {
    naked_asm!(
        "stp x19, x30, [sp, #-16]!",
        "mov x19, sp",
        "mov sp, x4",
        "bl {}",
        "mov sp, x19",
        "ldp x19, x30, [sp], #16",
        "ret",
        sym signals::work_dispatch,
    );
}

// Only for exec inside the parent-owned posix_spawn area. A new anonymous
// mapping would leak in the parent after a successful child exec.
#[unsafe(naked)]
pub(crate) unsafe extern "C" fn spawn_exec(
    args: *const crate::exec::Arguments,
    bytes: usize,
) -> i64 {
    naked_asm!(
        "stp x29, x30, [sp, #-16]!",
        "mov x29, sp",
        "add x1, x1, #15",
        "and x1, x1, #-16",
        "sub sp, sp, x1",
        "mov x1, sp",
        "bl {}",
        "mov sp, x29",
        "ldp x29, x30, [sp], #16",
        "ret",
        sym crate::exec::exec_with_buffer,
    );
}
