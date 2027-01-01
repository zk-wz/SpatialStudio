#[path = "../src/library_scope.rs"]
mod library_scope;
use std::ffi::{CStr, CString};

unsafe fn fail(_: *const u8) -> ! {
    panic!("unable to allocate the scope")
}

const MARK: &str = "SPATIAL_APP_LIBRARY_SCOPE=1";
const OWNED: &str = "SPATIAL_APP_LIBRARY_SCOPE=/opt/vendor/app";
const PATHS: &str = "LD_LIBRARY_PATH=/opt/vendor/app:/opt/vendor/app/lib:/run/audio";

fn handoff(path: &str, env: &[&str]) -> Vec<String> {
    let program = CString::new(path).unwrap();
    let mut strings: Vec<_> = env
        .iter()
        .map(|s| CString::new(*s).unwrap().into_bytes_with_nul())
        .collect();
    let original: Vec<_> = strings
        .iter_mut()
        .map(|s| s.as_mut_ptr().cast_const())
        .collect();
    let mut entries = original.clone();
    let count = unsafe { library_scope::prepare(program.as_ptr().cast(), &mut entries) };
    entries[..count]
        .iter()
        .map(|&p| unsafe {
            let s = CStr::from_ptr(p.cast()).to_str().unwrap().to_owned();
            if !original.contains(&p) {
                libc::free(p.cast_mut().cast());
            }
            s
        })
        .collect()
}

#[test]
fn only_opted_in_desktop_programs_with_their_own_libraries_start_a_scope() {
    assert_eq!(handoff("/opt/vendor/app/client", &[PATHS]), [PATHS]);
    for path in [
        "/usr/bin/tool",
        "/opt/vendor/other/client",
        "/opt/vendor/app2/client",
    ] {
        assert_eq!(handoff(path, &[MARK, PATHS]), [MARK, PATHS]);
    }
    for path in ["/opt/vendor/app/client", "/opt/vendor/app/bin/client"] {
        assert_eq!(handoff(path, &[MARK, PATHS]), [OWNED, PATHS]);
    }
}

#[test]
fn private_helpers_keep_their_environment_but_external_processes_do_not() {
    let env = [
        OWNED,
        PATHS,
        "QT_PLUGIN_PATH=/opt/vendor/app/plugins",
        "XDG_DATA_HOME=/home/test/data",
    ];
    assert_eq!(handoff("/opt/vendor/app/libexec/helper", &env), env);
    for path in [
        "/usr/bin/tool",
        "/opt/vendor/app2/client",
        "/usr/lib/browser/browser",
    ] {
        assert_eq!(
            handoff(path, &env),
            [
                MARK,
                "LD_LIBRARY_PATH=/run/audio",
                "XDG_DATA_HOME=/home/test/data"
            ]
        );
    }
}

#[test]
fn a_direct_handoff_retains_the_new_owner_and_exact_path_components() {
    let env = [
        "GTK_PATH=/opt/vendor/app/themes",
        OWNED,
        "LD_LIBRARY_PATH=/opt/vendor/app/lib;/opt/vendor/app-extra:/usr/lib/editor/lib:/run/audio",
        "LD_PRELOAD=/opt/vendor/app/preload.so /usr/lib/editor/editor.so",
        "QT_QPA_PLATFORM_PLUGIN_PATH=/usr/lib/qt:/opt/vendor/app/qt",
    ];
    assert_eq!(
        handoff("/usr/lib/editor/bin/editor", &env),
        [
            "SPATIAL_APP_LIBRARY_SCOPE=/usr/lib/editor:/usr/lib/editor/editor.so",
            "LD_LIBRARY_PATH=/opt/vendor/app-extra:/usr/lib/editor/lib:/run/audio",
            "LD_PRELOAD=/usr/lib/editor/editor.so",
            "QT_QPA_PLATFORM_PLUGIN_PATH=/usr/lib/qt"
        ]
    );
}

#[test]
fn the_final_private_path_is_unset_without_inserting_the_current_directory() {
    assert_eq!(
        handoff("/usr/bin/tool", &["LD_LIBRARY_PATH=/opt/vendor/app", OWNED]),
        [MARK]
    );
    assert_eq!(
        handoff(
            "/usr/bin/tool",
            &[OWNED, "LD_LIBRARY_PATH=:/opt/vendor/app:/system:"]
        ),
        [MARK, "LD_LIBRARY_PATH=:/system:"]
    );
}

#[test]
fn local_packages_are_scoped_only_under_the_launch_home() {
    let env = [
        MARK,
        "HOME=/home/user",
        "LD_LIBRARY_PATH=/home/user/.local/opt/pkg/lib",
    ];
    let child = handoff("/home/user/.local/opt/pkg/bin/tool", &env);
    assert_eq!(
        child[0],
        "SPATIAL_APP_LIBRARY_SCOPE=/home/user/.local/opt/pkg"
    );
    assert_eq!(handoff("/home/other/.local/opt/pkg/bin/tool", &env), env);
}

#[test]
fn inherited_preloads_outside_the_origin_are_retired_but_new_ones_survive() {
    let first = handoff(
        "/opt/vendor/app/client",
        &[
            MARK,
            PATHS,
            "LD_PRELOAD=/usr/lib/adapter/first.so:/run/second.so",
        ],
    );
    let next = [
        first[0].as_str(),
        PATHS,
        "LD_PRELOAD=/new/extra.so:/usr/lib/adapter/first.so /run/second.so",
    ];
    assert_eq!(handoff("/opt/vendor/app/helper", &next), next);
    assert_eq!(
        handoff("/usr/bin/viewer", &next),
        [
            MARK,
            "LD_LIBRARY_PATH=/run/audio",
            "LD_PRELOAD=/new/extra.so"
        ]
    );
}
