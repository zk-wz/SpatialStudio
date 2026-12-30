//! AArch64 rt_sigframe and kernel sigaction ABI. The loader's musl and the
//! guest's glibc need not have the same libc-private signal structures.
#![deny(unsafe_op_in_unsafe_fn)]
use crate::{
    arch, dispatch,
    disposition::{Action, GuestAction},
    filter, identity, BlockedSignals, SYS_BIT,
};
use core::mem::{self, offset_of, size_of};
use core::ptr;
use core::sync::atomic::{AtomicI64, AtomicPtr, Ordering};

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

const RESET: u64 = libc::SA_RESETHAND as u32 as u64;
pub(crate) static GUEST: GuestAction = GuestAction::new();

fn guest(spawn: Option<&SpawnArea>) -> &GuestAction {
    spawn.map_or_else(|| identity::current_identity().signals, |area| &area.guest)
}

fn runtime(action: Action) -> Action {
    // Never forward SA_RESETHAND to the kernel: it would remove SRT's trap
    // entry itself. Use the kernel ABI directly, including on the clone path.
    let mut flags = (libc::SA_SIGINFO | libc::SA_NODEFER) as u64 | RESTORER;
    if action.handler > 1 {
        flags |= action.flags & (ON_STACK | libc::SA_RESTART as u64);
    }
    Action {
        handler: signal_entry as *const () as u64,
        flags,
        restorer: arch::signal_return as *const () as u64,
        mask: 0,
    }
}

fn install_runtime(action: &Action) -> i64 {
    // The fixed action is valid until the kernel has copied it.
    unsafe {
        sys!(
            libc::SYS_rt_sigaction,
            libc::SIGSYS,
            ptr::from_ref(action),
            0,
            MASK_SIZE
        )
    }
}

// Block asynchronous delivery before claiming the writer word. No guest
// memory, callbacks or cancellable operations while holding it. A competing
// registrar sleeps in the kernel; a nested reader always has a complete bank.
struct Writer<'a> {
    disposition: &'a GuestAction,
    _deferred: BlockedSignals,
}

impl<'a> Writer<'a> {
    fn acquire(disposition: &'a GuestAction) -> Result<Self, i64> {
        let deferred = BlockedSignals::block(u64::MAX)?;
        let word = &disposition.writer;
        if word
            .compare_exchange(0, 1, Ordering::Acquire, Ordering::Relaxed)
            .is_err()
        {
            while word.swap(2, Ordering::Acquire) != 0 {
                let rc = unsafe {
                    sys!(
                        libc::SYS_futex,
                        word.as_ptr(),
                        libc::FUTEX_WAIT | libc::FUTEX_PRIVATE_FLAG,
                        2
                    )
                };
                if rc != 0 && rc != -(libc::EAGAIN as i64) && rc != -(libc::EINTR as i64) {
                    return Err(rc);
                }
            }
        }
        Ok(Self {
            disposition,
            _deferred: deferred,
        })
    }

    fn replace(&self, saved: Action, next: Action, spawn: bool) -> Result<(), i64> {
        // The posix_spawn trampoline owns a separate, always-on alt stack.
        let actual = runtime(next);
        if !spawn && actual.flags != runtime(saved).flags {
            let rc = install_runtime(&actual);
            if rc != 0 {
                return Err(rc);
            }
        }
        self.disposition.publish(next);
        Ok(())
    }
}

impl Drop for Writer<'_> {
    fn drop(&mut self) {
        let word = &self.disposition.writer;
        if word.swap(0, Ordering::Release) == 2 {
            unsafe {
                sys!(
                    libc::SYS_futex,
                    word.as_ptr(),
                    libc::FUTEX_WAKE | libc::FUTEX_PRIVATE_FLAG,
                    1
                );
            }
        }
    }
}

pub(crate) fn has_handler(spawn: Option<&SpawnArea>) -> bool {
    guest(spawn).load().handler != 0
}

pub(crate) unsafe fn install() {
    let mut previous = Action::default();
    // This is the last pre-handoff SIGSYS disposition, including an
    // ignored signal retained across exec. Query the kernel ABI directly.
    let query = unsafe {
        sys!(
            libc::SYS_rt_sigaction,
            libc::SIGSYS,
            0,
            &raw mut previous,
            MASK_SIZE
        )
    };
    if query != 0 || install_runtime(&runtime(previous)) != 0 {
        unsafe { crate::fail(b"signal\0".as_ptr()) };
    }
    GUEST.publish(previous);
}

unsafe fn set_action(sig: u64, next: *const Action, old: *mut Action, size: u64) -> i64 {
    let normal = arch::signal_return as *const () as u64;
    let masked = arch::signal_return_masked as *const () as u64;
    let mut adjusted;
    let mut input = next;
    if !next.is_null() && size == MASK_SIZE as u64 {
        adjusted = unsafe { next.read_unaligned() };
        if adjusted.handler > 1 && adjusted.flags & RESTORER == 0 {
            adjusted.flags |= RESTORER;
            adjusted.restorer = if adjusted.mask & SYS_BIT != 0 {
                masked
            } else {
                normal
            };
            adjusted.mask &= !SYS_BIT;
            input = &raw const adjusted;
        }
    }
    let rc = unsafe { sys!(libc::SYS_rt_sigaction, sig, input, old, size) };
    if rc == 0 && !old.is_null() {
        // Only a successful syscall initialized the guest output buffer.
        let mut saved = unsafe { old.read_unaligned() };
        if saved.flags & RESTORER != 0 && (saved.restorer == normal || saved.restorer == masked) {
            if saved.restorer == masked {
                saved.mask |= SYS_BIT;
            }
            saved.flags &= !RESTORER;
            saved.restorer = 0;
            unsafe { old.write_unaligned(saved) };
        }
    }
    rc
}

pub(crate) unsafe fn change_action(regs: &[u64; 31], spawn: Option<&SpawnArea>) -> i64 {
    let next = regs[1] as *const Action;
    let old = regs[2] as *mut Action;
    if regs[0] != libc::SIGSYS as u64 {
        return unsafe { set_action(regs[0], next, old, regs[3]) };
    }
    // Let the kernel reject an invalid sigset size before touching either
    // guest buffer. The input may alias the output and need not be aligned.
    if regs[3] != MASK_SIZE as u64 || next.is_null() {
        let rc = unsafe { sys!(libc::SYS_rt_sigaction, libc::SIGSYS, 0, 0, regs[3]) };
        if rc == 0 && !old.is_null() {
            unsafe { old.write_unaligned(guest(spawn).load()) };
        }
        return rc;
    }
    let action = unsafe { next.read_unaligned() };
    let disposition = guest(spawn);
    let writer = match Writer::acquire(disposition) {
        Ok(guard) => guard,
        Err(rc) => return rc,
    };
    let saved = disposition.load();
    if let Err(rc) = writer.replace(saved, action, spawn.is_some()) {
        return rc;
    }
    drop(writer);
    if !old.is_null() {
        unsafe { old.write_unaligned(saved) };
    }
    0
}

pub(crate) unsafe fn change_mask(ctx: *mut Context) -> i64 {
    // The live kernel ucontext is naturally aligned. A guest's mask buffer
    // need not be, and may be shared by the syscall's input and output.
    let regs = unsafe { &(*ctx).machine.regs };
    let mut set = regs[1] as *const u64;
    let adjusted;
    if !set.is_null() && regs[3] == MASK_SIZE as u64 {
        adjusted = unsafe { set.read_unaligned() } & !SYS_BIT;
        set = &raw const adjusted;
    }
    let rc = unsafe { sys!(libc::SYS_rt_sigprocmask, regs[0], set, regs[2], regs[3]) };
    if rc == 0 && !set.is_null() {
        // Otherwise rt_sigreturn would undo the effective kernel change.
        unsafe {
            sys!(
                libc::SYS_rt_sigprocmask,
                libc::SIG_SETMASK,
                0,
                &raw mut (*ctx).mask,
                MASK_SIZE
            );
        }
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
    let mut action = disposition.load();
    if action.handler > 1 && action.flags & RESET != 0 {
        // Reload under the same serialization as registration. Another
        // delivery may have consumed this action or installed a new one.
        let Ok(writer) = Writer::acquire(disposition) else {
            unsafe { fatal(sig, info) };
        };
        action = disposition.load();
        if action.handler > 1 && action.flags & RESET != 0 {
            let reset = Action {
                handler: 0,
                ..action
            };
            if writer.replace(action, reset, spawn.is_some()).is_err() {
                drop(writer);
                unsafe { fatal(sig, info) };
            }
        }
    }
    if action.handler == 1 && unsafe { (*info).code } != SYS_SECCOMP {
        return;
    }
    if action.handler > 1 {
        // SIGSYS must stay unblocked for nested SRT traps. No snapshot
        // writer or runtime lock is held when calling guest code.
        let _mask = BlockedSignals::block(action.mask & !SYS_BIT);
        // Linux/AArch64 supplies siginfo and ucontext in the live exception
        // frame. Select exactly the prototype from the same committed bank
        // as the handler address; the guest can modify the return context.
        unsafe {
            if action.flags & libc::SA_SIGINFO as u64 != 0 {
                let handler: unsafe extern "C" fn(i32, *mut Info, *mut core::ffi::c_void) =
                    mem::transmute(action.handler);
                handler(sig, info, ctx.cast());
            } else {
                let handler: unsafe extern "C" fn(i32) = mem::transmute(action.handler);
                handler(sig);
            }
        }
        return;
    }
    unsafe { fatal(sig, info) };
}

unsafe fn fatal(sig: i32, info: *mut Info) -> ! {
    let mut message = *b"external SIGSYS nr=0000 data=00000\n";
    fn decimal(out: &mut [u8], mut value: u32) {
        for digit in out.iter_mut().rev() {
            *digit = b'0' + (value % 10) as u8;
            value /= 10;
        }
    }
    let info = unsafe { &*info };
    decimal(&mut message[19..23], info.syscall as u32);
    decimal(&mut message[29..34], info.errno as u32);
    unsafe { sys!(libc::SYS_write, 2, message.as_ptr(), message.len()) };
    // Preserve WIFSIGNALED for the parent, also after exec.
    let fatal = Action::default();
    // The default action is installed before redelivery to this task. If
    // delivery fails, never resume the instruction that raised the trap.
    unsafe {
        let pid = sys!(libc::SYS_getpid);
        let tid = sys!(libc::SYS_gettid);
        if sys!(libc::SYS_rt_sigaction, sig, &raw const fatal, 0, MASK_SIZE) == 0 {
            sys!(libc::SYS_tgkill, pid, tid, sig);
        }
        sys!(libc::SYS_exit_group, 128 + sig);
        core::arch::asm!("brk #0", options(noreturn));
    }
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
        unsafe { args.read_unaligned() }
    };
    let shared = (libc::CLONE_VM | libc::CLONE_VFORK) as u64;
    let spawn = flags & (shared | libc::CLONE_SIGHAND as u64) == shared
        && if nr == libc::SYS_clone {
            mc.regs[1] != 0
        } else {
            unsafe { args.add(5).read_unaligned() != 0 }
        };
    const CLEAR_SIGHAND: u64 = 1 << 32;
    let clear = nr == libc::SYS_clone3 && flags & CLEAR_SIGHAND != 0;
    mc.regs[17] = if spawn {
        let addr = map_anonymous(SPAWN_BYTES);
        if addr < 0 {
            mc.regs[0] = addr as u64;
            return;
        }
        // The fresh, zeroed region is page-aligned; the stack is its
        // non-overlapping tail. Only the suspended parent reclaims it.
        let area = unsafe { &mut *(addr as *mut SpawnArea) };
        area.saved_x15 = mc.regs[15];
        area.stack.ss_sp = (addr as *mut SpawnArea).wrapping_add(1).cast();
        area.stack.ss_size = SPAWN_BYTES - size_of::<SpawnArea>();
        area.action = runtime(Action::default());
        area.action.handler = spawn_dispatch as *const () as u64;
        area.action.flags |= ON_STACK;
        area.guest.publish(guest(parent).load().inherited(clear));
        mc.regs[15] = addr as u64;
        identity::inherit(Some(area))
    } else {
        identity::inherit(None)
    };
    // Clone only after returning from this signal. No parent-local pointer
    // or Rust stack frame may outlive the suspended invocation.
    mc.regs[16] = mc.pc;
    mc.pc = if spawn {
        arch::spawn_entry as *const () as u64
    } else if flags & libc::CLONE_SIGHAND as u64 == 0 {
        // Snapshot pointers have three unused low bits, consumed in the
        // child before the task slot is published. Capture SIG_IGN now:
        // a non-vfork parent may immediately install another disposition.
        const _: () = assert!(mem::align_of::<identity::Identity>() >= 8);
        let vm = flags & libc::CLONE_VM as u64 != 0;
        let ignored = clear && guest(parent).load().handler == 1;
        mc.regs[17] |= clear as u64 | (vm as u64) << 1 | (ignored as u64) << 2;
        arch::private_entry as *const () as u64
    } else {
        arch::clone_entry as *const () as u64
    };
}

// Ordinary fork uses COW and posix_spawn uses the parent's short-lived
// SpawnArea. Only independent, non-suspending CLONE_VM processes need a
// second long-lived disposition in this VM. Allocate those slots sparsely,
// never on sigaction. Their thread descendants inherit the same pointer.
fn private_table() -> Result<&'static GuestAction, i64> {
    const PER_BLOCK: usize = 1024;
    const BLOCKS: usize = (1 << 22) / PER_BLOCK;
    static TABLES: [AtomicPtr<GuestAction>; BLOCKS] =
        [const { AtomicPtr::new(ptr::null_mut()) }; BLOCKS];
    let tid = unsafe { sys!(libc::SYS_gettid) } as usize;
    let slot = &TABLES[tid / PER_BLOCK];
    let mut block = slot.load(Ordering::Acquire);
    if block.is_null() {
        let bytes = PER_BLOCK * size_of::<GuestAction>();
        let addr = map_anonymous(bytes);
        if addr < 0 {
            return Err(addr);
        }
        // Anonymous pages are zeroed (the empty disposition). Publish
        // only one block per TID range; discard a losing allocation.
        block = addr as *mut GuestAction;
        if let Err(actual) =
            slot.compare_exchange(ptr::null_mut(), block, Ordering::AcqRel, Ordering::Acquire)
        {
            unsafe { sys!(libc::SYS_munmap, addr, bytes) };
            block = actual;
        }
    }
    // The block remains mapped for the whole VM. Linux assigns a fresh
    // process leader's TID before the child can run this continuation.
    Ok(unsafe { &*block.add(tid % PER_BLOCK) })
}

pub(crate) unsafe extern "C" fn private_child(tagged: usize) -> *const identity::Identity {
    // x17 carries an image-lifetime immutable identity, never a parent stack
    // address. No other thread exists in a private VM after fork. A copied
    // writer may belong to a vanished thread; use only the committed bank.
    let parent = unsafe { &*((tagged & !7) as *const identity::Identity) };
    let clear = tagged & 1 != 0;
    let shared = tagged & 2 != 0;
    let action = if clear {
        Action {
            handler: ((tagged & 4) != 0) as u64,
            ..Action::default()
        }
    } else {
        parent.signals.load()
    };
    let table = if shared {
        private_table()
    } else {
        Ok(parent.signals)
    };
    if let Ok(table) = table {
        table.writer.store(0, Ordering::Relaxed);
        table.publish(action);
        if let Ok(who) = identity::with_signals(parent, table) {
            if install_runtime(&runtime(action)) == 0 {
                return ptr::from_ref(who);
            }
        }
    }
    unsafe {
        sys!(libc::SYS_exit, 127);
        core::arch::asm!("brk #0", options(noreturn));
    }
}

unsafe extern "C" fn spawn_dispatch(sig: i32, info: *mut Info, ctx: *mut Context) {
    // The guest can replace its alternate stack, so uc_stack is not an
    // ownership token. Only the child reads its live task slot.
    unsafe { dispatch::handle(sig, info, ctx, identity::current_spawn().as_ref()) };
}

// Idle stacks are a cache, never a limit on concurrent/nested traps.
const WORK_BYTES: usize = 128 * 1024;
static IDLE: [AtomicI64; 8] = [const { AtomicI64::new(0) }; 8];

fn map_anonymous(bytes: usize) -> i64 {
    // No fixed addresses; the kernel returns a fresh zeroed mapping.
    unsafe {
        sys!(
            libc::SYS_mmap,
            0,
            bytes,
            libc::PROT_READ | libc::PROT_WRITE,
            libc::MAP_PRIVATE | libc::MAP_ANONYMOUS,
            -1
        )
    }
}

struct WorkStack(i64);
impl WorkStack {
    fn acquire() -> Result<Self, i64> {
        for slot in &IDLE {
            let addr = slot.swap(0, Ordering::Acquire);
            if addr != 0 {
                return Ok(Self(addr));
            }
        }
        let addr = map_anonymous(WORK_BYTES);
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
        let off = libc::stack_t {
            ss_sp: ptr::null_mut(),
            ss_flags: libc::SS_DISABLE,
            ss_size: 0,
        };
        let mut rc = unsafe { sys!(libc::SYS_sigaltstack, &raw const off, 0) };
        if rc >= 0 {
            // mask points into signal_entry's still-live stack frame.
            rc = unsafe {
                sys!(
                    libc::SYS_rt_sigprocmask,
                    libc::SIG_SETMASK,
                    mask,
                    0,
                    MASK_SIZE
                )
            };
        }
        if rc < 0 {
            unsafe { (*ctx).machine.regs[0] = rc as u64 };
            return;
        }
    }
    unsafe { dispatch::handle(sig, info, ctx, None) };
}

unsafe extern "C" fn signal_entry(sig: i32, info: *mut Info, ctx: *mut Context) {
    // Entry is installed with SA_SIGINFO. Only seccomp events carry a
    // syscall number; other siginfo variants use this union differently.
    let event = unsafe { &*info };
    if event.code != SYS_SECCOMP
        || event.errno != filter::LOCAL_EVENT
        || matches!(
            event.syscall as i64,
            libc::SYS_rt_sigaction | libc::SYS_rt_sigprocmask | libc::SYS_clone | libc::SYS_clone3
        )
    {
        unsafe { dispatch::handle(sig, info, ctx, None) };
        return;
    }
    let stack = match WorkStack::acquire() {
        Ok(stack) => stack,
        Err(rc) => {
            unsafe { (*ctx).machine.regs[0] = rc as u64 };
            return;
        }
    };
    let alt = unsafe { &(*ctx).stack };
    let mut previous = 0u64;
    let mut mask = ptr::null();
    if (ctx as usize).wrapping_sub(alt.ss_sp as usize) < alt.ss_size {
        let blocked = u64::MAX;
        let rc = unsafe {
            sys!(
                libc::SYS_rt_sigprocmask,
                libc::SIG_BLOCK,
                &raw const blocked,
                &raw mut previous,
                MASK_SIZE
            )
        };
        if rc < 0 {
            unsafe { (*ctx).machine.regs[0] = rc as u64 };
            return;
        }
        mask = &raw const previous;
    }
    // stack stays exclusively owned until call_on_stack restores sp.
    unsafe { arch::call_on_stack(sig, info, ctx, mask, stack.0 + WORK_BYTES as i64) };
}
