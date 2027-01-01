#![forbid(unsafe_code)]

use std::process::ExitCode;

#[cfg(any(test, target_os = "linux"))]
mod editing;
#[cfg(target_os = "linux")]
mod engine;
#[cfg(target_os = "linux")]
mod peer;
#[cfg(any(test, target_os = "linux"))]
mod protocol;
#[cfg(target_os = "linux")]
mod qt;

#[cfg(target_os = "linux")]
const DBUS: &str = "org.freedesktop.DBus";
#[cfg(target_os = "linux")]
const DBUS_PATH: &str = "/org/freedesktop/DBus";
#[cfg(target_os = "linux")]
const IC: &str = "org.fcitx.Fcitx.InputContext1";
#[cfg(target_os = "linux")]
const INPUT_METHOD: &str = "/org/freedesktop/portal/inputmethod";

#[cfg(target_os = "linux")]
#[tokio::main(flavor = "current_thread")]
async fn main() -> ExitCode {
    // Never forward a JSON or D-Bus error's description to the session log.
    let result = match editing::Mode::parse(std::env::args().skip(1)) {
        Some(editing::Mode::Engine(uid)) => engine::run(uid).await,
        Some(editing::Mode::Qt(uid)) => qt::run(uid).await,
        Some(editing::Mode::Bus(parent)) => engine::exec_bus(parent),
        None => return ExitCode::FAILURE,
    };
    if result.is_ok() {
        ExitCode::SUCCESS
    } else {
        ExitCode::FAILURE
    }
}

#[cfg(not(target_os = "linux"))]
fn main() -> ExitCode {
    ExitCode::FAILURE
}
