# Performance baseline suite

## Scope

Provide fixed workloads portable to Arch Linux and Arch Linux ARM, installation and grouped run commands, raw results, and CSV and Markdown summaries. The APK only deploys `assets/benchmark-kit` unchanged to the guest home directory.

- Never compare emulator scores with headset scores or use them as device evidence.
- Never silently switch GPU backends or I/O modes. Record every fallback and skip in the results.
- Install dependencies only with a full `pacman -Syu`, never `pacman -Sy <package>`.

## Testing

Default to static analysis and edits. For APK code changes, complete the necessary build and install without launching. The user tests manually. Only run benchmarks, smoke tests, isolated container targets or device sampling with explicit authorization in the current session. See [Testing and installation](../AGENTS.md#testing-and-installation).

Acceptance covers static shell checks, `run.sh list` and the smoke profile on an emulated rootfs matching the selected APK's rootfs and guest-base environment. Collect GPU measurements only on a real Wayland/Turnip/Zink stack. For a new target, pass both the isolated container run and smoke profile before handing off the identical `run.sh target <category>/<target>` command for the headset. Leave unrun items pending, including when no matching host harness is available. Static results cannot substitute for runtime evidence.
