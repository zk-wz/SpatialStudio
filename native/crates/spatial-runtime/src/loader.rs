//! musl owns startup up to the final handoff. The guest's interpreter, not
//! this loader, resolves shared libraries, relocations and thread-local data.
use crate::{appimage, equals, fail, filter, identity, links, managed_files, peers, vfs, PATH_MAX};
use core::{mem, ptr, slice};
use libc::{Elf64_Ehdr, Elf64_Phdr, MAP_ANONYMOUS, MAP_FIXED, MAP_PRIVATE, PROT_READ, PROT_WRITE};

#[derive(Default)]
struct Image {
    bias: u64,
    phdr: u64,
    entry: u64,
    count: u64,
    interpreter: *mut u8,
    pin: Option<i32>,
}

unsafe fn reserve(size: u64, prot: i32, flags: i32) -> u64 {
    let base = libc::mmap(
        ptr::null_mut(),
        size as usize,
        prot,
        MAP_PRIVATE | MAP_ANONYMOUS | flags,
        -1,
        0,
    );
    if base == libc::MAP_FAILED {
        fail(b"reserve\0".as_ptr());
    }
    base as u64
}

unsafe fn read_at(fd: i32, dst: *mut u8, bytes: u64, offset: u64, stage: &[u8]) {
    if unsafe { crate::segments::read_at(fd, dst, bytes, offset) }.is_err() {
        fail(stage.as_ptr());
    }
}

unsafe fn map_segment(fd: i32, p: &Elf64_Phdr, address: u64, mask: u64, mode: i32) {
    let base = address & !mask;
    let len = (address + p.p_memsz - base) as usize;
    if p.p_flags & libc::PF_W == 0 {
        let prot = if p.p_flags & libc::PF_X != 0 {
            PROT_READ | libc::PROT_EXEC
        } else {
            PROT_READ
        };
        if libc::mmap(
            base as _,
            len,
            prot,
            MAP_PRIVATE | mode,
            fd,
            (p.p_offset & !mask) as i64,
        ) == libc::MAP_FAILED
        {
            fail(b"text\0".as_ptr());
        }
        return;
    }

    // Keep partial pages and BSS anonymous. Whole initialized pages must
    // fault back from the file after MADV_DONTNEED (embedded resources).
    let rw = PROT_READ | PROT_WRITE;
    if libc::mmap(
        base as _,
        len,
        rw,
        MAP_PRIVATE | MAP_ANONYMOUS | mode,
        -1,
        0,
    ) == libc::MAP_FAILED
    {
        fail(b"data\0".as_ptr());
    }
    // The anonymous reservation above owns the entire segment, including
    // any pages populate replaces with private, file-backed mappings.
    if let Err(stage) =
        unsafe { crate::segments::populate(fd, address, p.p_offset, p.p_filesz, p.p_memsz, mask) }
    {
        fail(stage.as_ptr());
    }
}

unsafe fn load(fd: i32, main_image: bool) -> Image {
    if fd < 0 {
        fail(b"image\0".as_ptr());
    }
    let mut header = mem::MaybeUninit::<Elf64_Ehdr>::uninit();
    let size = mem::size_of::<Elf64_Ehdr>();
    if libc::read(fd, header.as_mut_ptr().cast(), size) != size as isize {
        fail(b"ELF\0".as_ptr());
    }
    let header = header.assume_init();
    let count = header.e_phnum as usize;
    let bytes = count * mem::size_of::<Elf64_Phdr>();
    let table = libc::malloc(bytes).cast::<Elf64_Phdr>();
    if table.is_null() {
        fail(b"phdr\0".as_ptr());
    }
    read_at(fd, table.cast(), bytes as u64, header.e_phoff, b"phdr\0");
    let segments = slice::from_raw_parts(table, count);
    let mask = libc::getauxval(libc::AT_PAGESZ) - 1;
    let (bias, mode) = if header.e_type == libc::ET_DYN {
        // Reserve the whole PIE before placing a segment. Never overwrite an
        // unrelated mapping when a fixed-address executable overlaps SRT.
        let span = segments
            .iter()
            .filter(|p| p.p_type == libc::PT_LOAD)
            .fold(0, |end, p| end.max(p.p_vaddr + p.p_memsz));
        let start = reserve(span + 65536, libc::PROT_NONE, 0);
        ((start + 65535) & !65535, MAP_FIXED)
    } else {
        (0, libc::MAP_FIXED_NOREPLACE)
    };
    let mut image = Image {
        bias,
        phdr: bias + header.e_phoff,
        entry: bias + header.e_entry,
        count: count as u64,
        ..Image::default()
    };
    for p in segments {
        let address = bias + p.p_vaddr;
        match p.p_type {
            libc::PT_INTERP => {
                image.interpreter = libc::calloc(p.p_filesz as usize + 1, 1).cast();
                read_at(fd, image.interpreter, p.p_filesz, p.p_offset, b"interp\0");
            }
            libc::PT_PHDR => image.phdr = address,
            libc::PT_LOAD => {
                // PT_PHDR is optional: e_phoff is a file offset, not a VA.
                if header.e_phoff >= p.p_offset && header.e_phoff - p.p_offset < p.p_filesz {
                    image.phdr = address + (header.e_phoff - p.p_offset);
                }
                map_segment(fd, p, address, mask, mode);
            }
            _ => (),
        }
    }
    libc::free(table.cast());
    if main_image && appimage::type2(&header.e_ident) {
        let pin = appimage::pin(fd);
        if pin < 0 {
            fail(b"AppImage\0".as_ptr());
        }
        image.pin = Some(pin);
    } else {
        libc::close(fd);
    }
    image
}

unsafe fn executable_path(fd: i32, entry: *const u8) -> *const u8 {
    let mut host = mem::MaybeUninit::<[u8; PATH_MAX]>::uninit();
    let mut guest = mem::MaybeUninit::<[u8; PATH_MAX]>::uninit();
    let host = host.as_mut_ptr().cast();
    let guest = guest.as_mut_ptr().cast();
    if vfs::directory_name(fd as i64, host) < 0
        || !vfs::target_store(host).is_null()
        || vfs::guest_name(guest, host) <= 0
    {
        return entry;
    }
    libc::strdup(guest.cast()).cast()
}

unsafe fn initial_stack(
    argv: &[*const u8],
    envp: *const *const u8,
    aux: &[(u64, u64)],
    program: Option<*const u8>,
) -> *mut u64 {
    const STACK: u64 = 8 << 20;
    let top = reserve(STACK, PROT_READ | PROT_WRITE, libc::MAP_STACK) + STACK;
    let mut ne = 0;
    while !(*envp.add(ne)).is_null() {
        ne += 1;
    }
    // One argc word, two null terminators, and pairs of auxiliary words.
    let words = (argv.len() + ne + 3 + 2 * aux.len() + 1) & !1;
    let initial = (top as *mut u64).sub(words);
    initial.write(argv.len() as u64);
    ptr::copy_nonoverlapping(argv.as_ptr(), initial.add(1).cast(), argv.len());
    let environment = initial.add(argv.len() + 2);
    ptr::copy_nonoverlapping(envp, environment.cast(), ne);
    if let Some(path) = program {
        let entries = slice::from_raw_parts_mut(environment.cast(), ne);
        ne = crate::library_scope::prepare(path, entries);
        environment.add(ne).write(0);
    }
    let mut out = environment.add(ne + 1);
    for &(key, value) in aux {
        out.write(key);
        out.add(1).write(value);
        out = out.add(2);
    }
    initial
}

pub(crate) unsafe fn start(args: &[*const u8], envp: *const *const u8) -> i32 {
    if args.len() == 4 && equals(args[1], b"unlink-home\0".as_ptr()) {
        return links::unlink_home(args[2], args[3]);
    }
    let direct = equals(args[1], b"kernel\0".as_ptr());
    let inherited = equals(args[1], b"child\0".as_ptr());
    let session = equals(args[1], b"session\0".as_ptr());
    let mut initial_root = mem::MaybeUninit::<[libc::c_char; PATH_MAX]>::uninit();
    let path = if inherited {
        args[3]
    } else {
        libc::getcwd(initial_root.as_mut_ptr().cast(), PATH_MAX).cast()
    };
    let root = libc::open(
        path.cast(),
        libc::O_DIRECTORY | libc::O_PATH | libc::O_CLOEXEC,
    );
    if root < 0 {
        fail(b"root\0".as_ptr());
    }
    let mut first = if inherited { 5 } else { 3 };
    let ids = identity::setup_identity(args[first]);
    first += 1;
    let source = if inherited || session {
        first += 1;
        args[first - 1]
    } else {
        ptr::null()
    };
    if peers::attach_peers(source, !inherited) != 0 {
        fail(b"peers\0".as_ptr());
    }
    let option = |arg: *const u8, prefix: &[u8]| {
        libc::strncmp(arg.cast(), prefix.as_ptr().cast(), prefix.len()) == 0
    };
    if option(args[first], b"--root-inodes=") {
        managed_files::setup_managed_files(args[first]);
        first += 1;
    }
    let script = if inherited && equals(args[first], b"--script-arg=1\0".as_ptr()) {
        Some(1)
    } else if inherited && equals(args[first], b"--script-arg=2\0".as_ptr()) {
        Some(2)
    } else {
        None
    };
    first += usize::from(script.is_some());
    let options = first;
    first += 1; // --links
    while first < args.len()
        && (option(args[first], b"--bind=") || option(args[first], b"--mount="))
    {
        first += 1;
    }
    vfs::setup_paths(path, args.as_ptr().add(options), first - options);
    let cwd = if session {
        first += 1;
        Some(args[first - 1])
    } else {
        None
    };
    // Guest programs can rewrite argv in place. Keep AT_EXECFN distinct from
    // the opened image's path, which controls the dynamic linker's $ORIGIN.
    let exe = libc::strdup(args[if inherited { 4 } else { first }].cast()).cast::<u8>();
    let fd = if inherited {
        libc::atoi(args[2].cast())
    } else {
        libc::open(args[2].cast(), libc::O_RDONLY)
    };
    let image_path = if direct {
        exe.cast_const()
    } else {
        executable_path(fd, exe)
    };
    let program = load(fd, !direct);
    let interpreter = if !program.interpreter.is_null() && *program.interpreter != 0 {
        let fd = libc::openat(root, program.interpreter.add(1).cast(), libc::O_RDONLY);
        libc::free(program.interpreter.cast());
        load(fd, false)
    } else {
        Image::default()
    };
    let entry = if interpreter.entry != 0 {
        interpreter.entry
    } else {
        program.entry
    };
    let aux = [
        (libc::AT_EXECFN, exe as u64),
        (libc::AT_PHDR, program.phdr),
        (libc::AT_PHENT, mem::size_of::<Elf64_Phdr>() as u64),
        (libc::AT_PHNUM, program.count),
        (libc::AT_BASE, interpreter.bias),
        (
            libc::AT_SECURE,
            (ids[0] != ids[1] || ids[2] != ids[3]) as u64,
        ),
        (libc::AT_PLATFORM, b"aarch64\0".as_ptr() as u64),
        (libc::AT_PAGESZ, libc::getauxval(libc::AT_PAGESZ)),
        (libc::AT_ENTRY, program.entry),
        (libc::AT_RANDOM, libc::getauxval(libc::AT_RANDOM)),
        (libc::AT_HWCAP, libc::getauxval(libc::AT_HWCAP)),
        (libc::AT_HWCAP2, libc::getauxval(libc::AT_HWCAP2)),
        (libc::AT_UID, ids[0]),
        (libc::AT_EUID, ids[1]),
        (libc::AT_GID, ids[2]),
        (libc::AT_EGID, ids[3]),
        (libc::AT_NULL, 0),
    ];
    let path = inherited.then(|| script.map_or(image_path, |idx| args[first + idx]));
    let sp = initial_stack(&args[first..], envp, &aux, path);
    if let Some(dir) = cwd {
        let mut out = [0; PATH_MAX];
        match vfs::map_name(libc::AT_FDCWD as i64, dir, out.as_mut_ptr(), 1) {
            Ok(mapped) if libc::chdir(mapped.path.cast()) == 0 => (),
            Ok(_) => fail(b"cwd\0".as_ptr()),
            Err(rc) => {
                *libc::__errno_location() = -rc as i32;
                fail(b"cwd\0".as_ptr());
            }
        }
    }
    if !direct {
        filter::install(root, image_path, inherited, program.pin);
    }
    core::arch::asm!("mov sp, x1", "mov x0, xzr", "br x2", in("x1") sp, in("x2") entry, options(noreturn));
}
