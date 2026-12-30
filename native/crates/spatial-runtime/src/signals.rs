//! AArch64 rt_sigframe and kernel sigaction ABI. The loader's musl and the
//! guest's glibc need not have the same libc-private signal structures.
use crate::{arch, dispatch, filter, identity, SYS_BIT};
use core::mem::{self, offset_of, size_of};
use core::ptr;
use core::sync::atomic::{AtomicI64, AtomicPtr, AtomicU64, Ordering};

pub(crate) const SYS_SECCOMP: i32 = 1;
const RESTORER: u64 = 0x04000000;
const MASK_SIZE: usize = size_of::<u64>();
const ON_STACK: u64 = libc::SA_ONSTACK as u64;

#[repr(C)]
pub(crate) struct Info {
    signo: i32,
    pub errno: i32,
    pub code: i32,
    pad: i32,
    address: u64,
    pub syscall: i32,
    arch: u32,
}

#[repr(C, align(16))]
pub(crate) struct Machine {
    fault: u64,
    pub regs: [u64; 31],
    sp: u64,
    pc: u64,
    pstate: u64,
}

#[repr(C)]
pub(crate) struct Context {
    flags: u64,
    link: u64,
    stack: libc::stack_t,
    pub mask: u64,
    sigset_padding: [u8; 120],
    pub machine: Machine,
}

const _: () = {
    assert!(offset_of!(Info, syscall) == 24);
    assert!(offset_of!(Context, mask) == 40);
    assert!(offset_of!(Context, machine) == 176);
    assert!(offset_of!(Machine, pc) == 264);
};

#[repr(C)]
#[derive(Clone, Copy, Default)]
pub(crate) struct Action {
    handler: u64,
    flags: u64,
    restorer: u64,
    mask: u64,
}

// A handler can be interrupted by another signal. Do not take a mutex or
// borrow mutable global state across a syscall or a call into guest code.
struct GuestAction {
    handler: AtomicU64,
    flags: AtomicU64,
    restorer: AtomicU64,
    mask: AtomicU64,
}

impl GuestAction {
    fn load(&self) -> Action {
        Action {
            handler: self.handler.load(Ordering::Acquire),
            flags: self.flags.load(Ordering::Relaxed),
            restorer: self.restorer.load(Ordering::Relaxed),
            mask: self.mask.load(Ordering::Relaxed),
        }
    }

    fn store(&self, action: Action) {
        self.mask.store(action.mask, Ordering::Relaxed);
        self.restorer.store(action.restorer, Ordering::Relaxed);
        self.flags.store(action.flags, Ordering::Relaxed);
        self.handler.store(action.handler, Ordering::Release);
    }
}

static GUEST: GuestAction = GuestAction {
    handler: AtomicU64::new(0),
    flags: AtomicU64::new(0),
    restorer: AtomicU64::new(0),
    mask: AtomicU64::new(0),
};

// Written once during startup, also read by the post-clone assembly entry.
pub(crate) static mut RUNTIME_ACTION: Action = Action {
    handler: 0,
    flags: 0,
    restorer: 0,
    mask: 0,
};

fn guest(spawn: Option<&SpawnArea>) -> &GuestAction {
    spawn.map_or(&GUEST, |area| &area.guest)
}

pub(crate) fn has_handler(spawn: Option<&SpawnArea>) -> bool {
    guest(spawn).handler.load(Ordering::Acquire) != 0
}

pub(crate) unsafe fn install() {
    let mut action: libc::sigaction = mem::zeroed();
    action.sa_sigaction = signal_entry as *const () as usize;
    action.sa_flags = libc::SA_SIGINFO | libc::SA_NODEFER;
    let mut previous = Action::default();
    if sys!(
        libc::SYS_rt_sigaction,
        libc::SIGSYS,
        0,
        &raw mut previous,
        MASK_SIZE
    ) != 0
        || libc::sigaction(libc::SIGSYS, &action, ptr::null_mut()) != 0
        || sys!(
            libc::SYS_rt_sigaction,
            libc::SIGSYS,
            0,
            &raw mut RUNTIME_ACTION,
            MASK_SIZE
        ) != 0
    {
        crate::fail(b"signal\0".as_ptr());
    }
    GUEST.store(previous);
}

unsafe fn set_action(sig: u64, mut next: *const Action, old: *mut Action, size: u64) -> i64 {
    let normal = arch::signal_return as *const () as u64;
    let masked = arch::signal_return_masked as *const () as u64;
    let mut adjusted;
    if !next.is_null()
        && size == MASK_SIZE as u64
        && (*next).handler > 1
        && (*next).flags & RESTORER == 0
    {
        adjusted = next.read();
        adjusted.flags |= RESTORER;
        adjusted.restorer = if adjusted.mask & SYS_BIT != 0 {
            masked
        } else {
            normal
        };
        adjusted.mask &= !SYS_BIT;
        next = &raw const adjusted;
    }
    let rc = sys!(libc::SYS_rt_sigaction, sig, next, old, size);
    if rc == 0
        && !old.is_null()
        && (*old).flags & RESTORER != 0
        && ((*old).restorer == normal || (*old).restorer == masked)
    {
        if (*old).restorer == masked {
            (*old).mask |= SYS_BIT;
        }
        (*old).flags &= !RESTORER;
        (*old).restorer = 0;
    }
    rc
}

pub(crate) unsafe fn change_action(regs: &[u64; 31], spawn: Option<&SpawnArea>) -> i64 {
    let next = regs[1] as *const Action;
    let old = regs[2] as *mut Action;
    if regs[0] != libc::SIGSYS as u64 {
        return set_action(regs[0], next, old, regs[3]);
    }
    // The kernel must still deliver SIGSYS to SRT. Mirror only the guest's
    // alternate-stack policy so small Go stacks never receive a full frame.
    let disposition = guest(spawn);
    let saved = disposition.load();
    let mut replacement = ptr::null();
    let mut adjusted = RUNTIME_ACTION;
    // A vfork child always needs its own dispatch entry and alternate stack,
    // even while libc resets dispositions before executing the new program.
    if spawn.is_none() && !next.is_null() && regs[3] == MASK_SIZE as u64 {
        let policy = |a: Action| if a.handler > 1 { a.flags & ON_STACK } else { 0 };
        let requested = policy(next.read());
        if policy(saved) != requested {
            adjusted.flags |= requested;
            replacement = &raw const adjusted;
        }
    }
    let rc = sys!(
        libc::SYS_rt_sigaction,
        libc::SIGSYS,
        replacement,
        0,
        regs[3]
    );
    if rc == 0 {
        if !next.is_null() {
            disposition.store(next.read());
        }
        if !old.is_null() {
            old.write(saved);
        }
    }
    rc
}

pub(crate) unsafe fn change_mask(ctx: *mut Context) -> i64 {
    let regs = &(*ctx).machine.regs;
    let mut set = regs[1] as *const u64;
    let adjusted;
    if !set.is_null() && regs[3] == MASK_SIZE as u64 {
        adjusted = set.read_unaligned() & !SYS_BIT;
        set = &raw const adjusted;
    }
    let rc = sys!(libc::SYS_rt_sigprocmask, regs[0], set, regs[2], regs[3]);
    if rc == 0 && !set.is_null() {
        // Otherwise rt_sigreturn would undo the effective kernel change.
        sys!(
            libc::SYS_rt_sigprocmask,
            libc::SIG_SETMASK,
            0,
            &raw mut (*ctx).mask,
            MASK_SIZE
        );
    }
    rc
}

pub(crate) unsafe fn forward(
    sig: i32,
    info: *mut Info,
    ctx: *mut Context,
    spawn: Option<&SpawnArea>,
) {
    let disposition = guest(spawn);
    let action = disposition.load();
    if action.handler == 1 && (*info).code != SYS_SECCOMP {
        return;
    }
    if action.handler > 1 {
        if action.flags & libc::SA_RESETHAND as u32 as u64 != 0 {
            disposition.handler.store(0, Ordering::Release);
        }
        let mask = action.mask & !SYS_BIT;
        let mut old = 0u64;
        sys!(
            libc::SYS_rt_sigprocmask,
            libc::SIG_BLOCK,
            &raw const mask,
            &raw mut old,
            MASK_SIZE
        );
        if action.flags & libc::SA_SIGINFO as u64 != 0 {
            let handler: unsafe extern "C" fn(i32, *mut Info, *mut Context) =
                mem::transmute(action.handler);
            handler(sig, info, ctx);
        } else {
            let handler: unsafe extern "C" fn(i32) = mem::transmute(action.handler);
            handler(sig);
        }
        sys!(
            libc::SYS_rt_sigprocmask,
            libc::SIG_SETMASK,
            &raw const old,
            0,
            MASK_SIZE
        );
        return;
    }
    let mut message = *b"external SIGSYS nr=0000 data=00000\n";
    fn decimal(out: &mut [u8], mut value: u32) {
        for digit in out.iter_mut().rev() {
            *digit = b'0' + (value % 10) as u8;
            value /= 10;
        }
    }
    decimal(&mut message[19..23], (*info).syscall as u32);
    decimal(&mut message[29..34], (*info).errno as u32);
    sys!(libc::SYS_write, 2, message.as_ptr(), message.len());
    // Preserve WIFSIGNALED for the parent, also after exec.
    let fatal = Action::default();
    let pid = sys!(libc::SYS_getpid);
    let tid = sys!(libc::SYS_gettid);
    if sys!(libc::SYS_rt_sigaction, sig, &raw const fatal, 0, MASK_SIZE) == 0 {
        sys!(libc::SYS_tgkill, pid, tid, sig);
    }
    sys!(libc::SYS_exit_group, 128 + sig);
}

pub(crate) const SPAWN_BYTES: usize = 256 * 1024;
#[repr(C)]
pub(crate) struct SpawnArea {
    saved_x15: u64,
    pub stack: libc::stack_t,
    pub action: Action,
    guest: GuestAction,
    pub(crate) buffers: AtomicPtr<crate::exec::Buffer>,
    pub(crate) identity: AtomicPtr<identity::Identity>,
    pub(crate) slot: *mut AtomicPtr<identity::Identity>,
}

pub(crate) unsafe fn prepare_clone(mc: &mut Machine, nr: i64, parent: Option<&SpawnArea>) {
    // clone3 uapi fields: flags, pidfd, child_tid, parent_tid, exit_signal, stack.
    let args = mc.regs[0] as *const u64;
    // Short clone3 records go straight to the kernel. Do not read a stack
    // field outside the caller's record (possibly the last word of a page).
    let flags = if nr == libc::SYS_clone {
        mc.regs[0]
    } else if args.is_null() || mc.regs[1] < 64 {
        0
    } else {
        args.read_unaligned()
    };
    let shared = (libc::CLONE_VM | libc::CLONE_VFORK) as u64;
    let spawn = flags & (shared | libc::CLONE_SIGHAND as u64) == shared
        && if nr == libc::SYS_clone {
            mc.regs[1] != 0
        } else {
            args.add(5).read_unaligned() != 0
        };
    const CLEAR_SIGHAND: u64 = 1 << 32;
    let clear = nr == libc::SYS_clone3 && flags & CLEAR_SIGHAND != 0;
    mc.regs[17] = if spawn {
        let addr = map_stack(SPAWN_BYTES);
        if addr < 0 {
            mc.regs[0] = addr as u64;
            return;
        }
        let area = addr as *mut SpawnArea;
        (*area).saved_x15 = mc.regs[15];
        (*area).stack.ss_sp = area.add(1).cast();
        (*area).stack.ss_size = SPAWN_BYTES - size_of::<SpawnArea>();
        (*area).action = RUNTIME_ACTION;
        (*area).action.handler = spawn_dispatch as *const () as u64;
        (*area).action.flags |= ON_STACK;
        let mut inherited = guest(parent).load();
        if clear && inherited.handler > 1 {
            inherited = Action::default();
        }
        (*area).guest.store(inherited);
        mc.regs[15] = addr as u64;
        identity::inherit(Some(&*area))
    } else {
        identity::inherit(None)
    };
    // Clone only after returning from this signal. No parent-local pointer
    // or Rust stack frame may outlive the suspended invocation.
    mc.regs[16] = mc.pc;
    mc.pc = if spawn {
        arch::spawn_entry as *const () as u64
    } else if clear {
        arch::clone_clear_entry as *const () as u64
    } else {
        arch::clone_entry as *const () as u64
    };
}

unsafe extern "C" fn spawn_dispatch(sig: i32, info: *mut Info, ctx: *mut Context) {
    // The guest can replace its alternate stack, so uc_stack is not an
    // ownership token. Only the child reads its live task slot.
    dispatch::handle(sig, info, ctx, identity::current_spawn().as_ref());
}

// Idle stacks are a cache, never a limit on concurrent/nested traps.
const WORK_BYTES: usize = 128 * 1024;
static IDLE: [AtomicI64; 8] = [const { AtomicI64::new(0) }; 8];

unsafe fn map_stack(bytes: usize) -> i64 {
    sys!(
        libc::SYS_mmap,
        0,
        bytes,
        libc::PROT_READ | libc::PROT_WRITE,
        libc::MAP_PRIVATE | libc::MAP_ANONYMOUS,
        -1
    )
}

struct WorkStack(i64);
impl WorkStack {
    unsafe fn acquire() -> Result<Self, i64> {
        for slot in &IDLE {
            let addr = slot.swap(0, Ordering::Acquire);
            if addr != 0 {
                return Ok(Self(addr));
            }
        }
        let addr = map_stack(WORK_BYTES);
        if addr < 0 {
            Err(addr)
        } else {
            Ok(Self(addr))
        }
    }
}
impl Drop for WorkStack {
    fn drop(&mut self) {
        for slot in &IDLE {
            if slot
                .compare_exchange(0, self.0, Ordering::Release, Ordering::Relaxed)
                .is_ok()
            {
                return;
            }
        }
        unsafe {
            sys!(libc::SYS_munmap, self.0, WORK_BYTES);
        }
    }
}

pub(crate) unsafe extern "C" fn work_dispatch(
    sig: i32,
    info: *mut Info,
    ctx: *mut Context,
    mask: *const u64,
) {
    if !mask.is_null() {
        // We left the alternate stack. A second SA_ONSTACK signal must not
        // start from its top and overwrite the still live original frame.
        let mut off: libc::stack_t = mem::zeroed();
        off.ss_flags = libc::SS_DISABLE;
        let mut rc = sys!(libc::SYS_sigaltstack, &raw const off, 0);
        if rc >= 0 {
            rc = sys!(
                libc::SYS_rt_sigprocmask,
                libc::SIG_SETMASK,
                mask,
                0,
                MASK_SIZE
            );
        }
        if rc < 0 {
            (*ctx).machine.regs[0] = rc as u64;
            return;
        }
    }
    dispatch::handle(sig, info, ctx, None);
}

unsafe extern "C" fn signal_entry(sig: i32, info: *mut Info, ctx: *mut Context) {
    let nr = (*info).syscall as i64;
    if (*info).code != SYS_SECCOMP
        || (*info).errno != filter::LOCAL_EVENT
        || matches!(
            nr,
            libc::SYS_rt_sigaction | libc::SYS_rt_sigprocmask | libc::SYS_clone | libc::SYS_clone3
        )
    {
        dispatch::handle(sig, info, ctx, None);
        return;
    }
    let stack = match WorkStack::acquire() {
        Ok(stack) => stack,
        Err(rc) => {
            (*ctx).machine.regs[0] = rc as u64;
            return;
        }
    };
    let alt = &(*ctx).stack;
    let mut previous = 0u64;
    let mut mask = ptr::null();
    if (ctx as usize).wrapping_sub(alt.ss_sp as usize) < alt.ss_size {
        let blocked = u64::MAX;
        let rc = sys!(
            libc::SYS_rt_sigprocmask,
            libc::SIG_BLOCK,
            &raw const blocked,
            &raw mut previous,
            MASK_SIZE
        );
        if rc < 0 {
            (*ctx).machine.regs[0] = rc as u64;
            return;
        }
        mask = &raw const previous;
    }
    arch::call_on_stack(sig, info, ctx, mask, stack.0 + WORK_BYTES as i64);
}
