//! Preserve kernel exec semantics (PID, signals, open files and CLOEXEC).
//! Pass the already opened ELF across exec, not a name that can be replaced.
use crate::{
    appimage, arch, equals, identity, links::LinkLock, managed_files, peers, vfs, write_id,
    PATH_MAX,
};
use core::{mem, ptr};

type Name = *const u8;
type Header = [u8; 257];

struct Program(i64);

impl Drop for Program {
    fn drop(&mut self) {
        unsafe {
            sys!(libc::SYS_close, self.0);
        }
    }
}

#[inline(never)]
unsafe fn open_program(name: Name, line: &mut Header) -> Result<Program, i64> {
    let mut mapped = [0; PATH_MAX];
    let target = vfs::map_name(libc::AT_FDCWD as i64, name, mapped.as_mut_ptr(), 1)?;
    let mut lock = LinkLock::new(vfs::mount_store(target.mount));
    if target.path == mapped.as_ptr() && !lock.store.is_null() {
        let count = lock.link_data(target.path, mapped.as_mut_ptr());
        if count < 0 {
            return Err(count);
        }
    }
    let rc = sys!(libc::SYS_faccessat, libc::AT_FDCWD, target.path, libc::X_OK);
    if rc < 0 {
        return Err(rc);
    }
    let fd = sys!(
        libc::SYS_openat,
        libc::AT_FDCWD,
        target.path,
        libc::O_RDONLY | libc::O_NONBLOCK
    );
    drop(lock);
    if fd < 0 {
        return Err(fd);
    }
    let file = Program(fd);
    let n = sys!(libc::SYS_pread64, fd, line.as_mut_ptr(), 256, 0);
    if n < 0 {
        return Err(if n == -i64::from(libc::EISDIR) {
            -i64::from(libc::EACCES)
        } else {
            n
        });
    }
    line[n as usize] = 0;
    if line.starts_with(b"#!") {
        return Ok(file);
    }
    if n as usize >= mem::size_of::<libc::Elf64_Ehdr>() && line.starts_with(b"\x7fELF\x02") {
        let elf = ptr::read_unaligned(line.as_ptr().cast::<libc::Elf64_Ehdr>());
        if elf.e_machine == libc::EM_AARCH64 && matches!(elf.e_type, libc::ET_EXEC | libc::ET_DYN) {
            return Ok(file);
        }
    }
    Err(-i64::from(libc::ENOEXEC))
}

// Linux passes the remainder of the shebang as one optional argument.
fn interpreter(line: &mut Header) -> (Name, Name) {
    let space = |b| matches!(b, b' ' | b'\t');
    let mut start = 2;
    while space(line[start]) {
        start += 1;
    }
    let mut end = start;
    while !matches!(line[end], 0 | b'\n') {
        end += 1;
    }
    while end > start && space(line[end - 1]) {
        end -= 1;
    }
    line[end] = 0;
    let mut split = start;
    while split < end && !space(line[split]) {
        split += 1;
    }
    let option = if split < end {
        line[split] = 0;
        split += 1;
        while space(line[split]) {
            split += 1;
        }
        line[split..].as_ptr()
    } else {
        ptr::null()
    };
    (line[start..].as_ptr(), option)
}

// Borrowed only across the synchronous call to exec_with_buffer. The assembly
// trampoline passes the pointer through without interpreting any field.
#[repr(C)]
pub(crate) struct Arguments {
    name: Name,
    input: Name,
    option: Name,
    fd: i64,
    argv: *const Name,
    argc: usize,
    env: i64,
    vector_bytes: usize,
    who: *const identity::Identity,
}

pub(crate) unsafe extern "C" fn exec_with_buffer(args: *const Arguments, buffer: *mut u8) -> i64 {
    let args = &*args;
    let mut number = [0; 11];
    *write_id(number.as_mut_ptr(), args.fd as u32).sub(1) = 0;
    let state = buffer.add(args.vector_bytes);
    let mut next = *args.who;
    if managed_files::has_managed_files() && next.keep != 0 && next.no_new_privs == 0 {
        let mut st = mem::MaybeUninit::<libc::stat>::uninit();
        if sys!(libc::SYS_fstat, args.fd, st.as_mut_ptr()) == 0
            && managed_files::managed_stat(st.assume_init_ref())
                .is_some_and(|file| file.setuid as u32 != 0)
        {
            next.user.effective = 0;
        }
    }
    identity::export_identity(state, &next);
    let child = buffer.cast::<Name>();
    let mut pos = child;
    let mut push = |value: Name| {
        pos.write(value);
        pos = pos.add(1);
    };
    push(args.name);
    push(b"child\0".as_ptr());
    push(number.as_ptr());
    push(vfs::root_path());
    push(args.name);
    push(state);
    push(peers::peer_file());
    let managed = managed_files::managed_arg();
    if !managed.is_null() {
        push(managed);
    }
    for &arg in vfs::mount_args() {
        push(arg);
    }
    if !args.input.is_null() {
        push(args.name);
        if !args.option.is_null() {
            push(args.option);
        }
        push(args.input);
    }
    ptr::copy_nonoverlapping(args.argv, pos, args.argc + 1);
    sys!(
        libc::SYS_execve,
        b"/proc/self/exe\0".as_ptr(),
        child,
        args.env
    )
}

#[inline(never)]
pub(crate) unsafe fn execute(
    mut name: Name,
    mut argv: *const Name,
    env: i64,
    spawn: bool,
) -> Result<i64, i64> {
    if equals(name, b"/proc/self/exe\0".as_ptr()) {
        name = super::files::executable();
    }
    let mut line = [0; 257];
    let mut program = open_program(name, &mut line)?;
    let empty = [b"\0".as_ptr(), ptr::null()];
    if argv.is_null() || (*argv).is_null() {
        argv = empty.as_ptr();
    }
    let mut input = ptr::null();
    let mut option = ptr::null();
    if line.starts_with(b"#!") {
        input = name;
        argv = argv.add(1); // The interpreter replaces argv[0].
        (name, option) = interpreter(&mut line);
    } else if appimage::type2(line.first_chunk().unwrap()) && !appimage::command(argv) {
        // Unlike a script, guest-init also receives the caller's argv[0].
        input = name;
        name = b"/sbin/guest-init\0".as_ptr();
        option = b"appimage-run\0".as_ptr();
    }
    if !input.is_null() {
        drop(program);
        let mut next = [0; 257];
        program = open_program(name, &mut next)?;
        if next[0] == b'#' {
            return Err(-i64::from(libc::ENOEXEC));
        }
    }
    let mut argc = 0;
    while !(*argv.add(argc)).is_null() {
        argc += 1;
    }
    let who = identity::current_identity();
    // Eight leading fields, mount arguments, up to three interpreter fields
    // and a trailing null. Group IDs and argv need not fit the work stack.
    let vector_bytes = (argc + 12 + vfs::mount_args().len()) * mem::size_of::<Name>();
    let bytes = vector_bytes + (9 + who.count as usize) * 11;
    let args = Arguments {
        name,
        input,
        option,
        fd: program.0,
        argv,
        argc,
        env,
        vector_bytes,
        who,
    };
    if spawn {
        return Ok(arch::spawn_exec(&args, bytes));
    }
    let addr = sys!(
        libc::SYS_mmap,
        0,
        bytes,
        libc::PROT_READ | libc::PROT_WRITE,
        libc::MAP_PRIVATE | libc::MAP_ANONYMOUS,
        -1
    );
    if addr < 0 {
        return Err(addr);
    }
    let rc = exec_with_buffer(&args, addr as _);
    sys!(libc::SYS_munmap, addr, bytes);
    Ok(rc)
}
