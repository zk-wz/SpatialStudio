# Build and device scripts

Run scripts from the repository root in WSL2 or Linux Bash. They handle builds, installation and explicitly authorized diagnostics. Never reset the user's environment on your own or treat test entry points as product features.

- Follow the [default delivery rules](../docs/maintenance/DELIVERY.md#41-%E9%BB%98%E8%AE%A4%E9%9D%99%E6%80%81%E4%BF%AE%E6%94%B9%E6%9E%84%E5%BB%BA%E5%92%8C%E5%AE%89%E8%A3%85%E6%B5%8B%E8%AF%95%E7%94%B1%E7%94%A8%E6%88%B7%E8%BF%9B%E8%A1%8C): analyze statically, edit, build Debug and install with `./scripts/install-linux.sh --configuration Debug --no-launch`. Leave launch and testing to the user. Host and device tests, smoke runs, probes, benchmarks, app launches and evidence collection require explicit authorization in the current session. The procedures and limits below apply only within that authorization.
- For [routine builds](../README.md#building-and-verifying), run `./sbk debug checkModuleBoundaries` from the repository root. `build-linux.sh` runs host tests and is not the default. Read [GitHub Actions](../docs/guides/VIBELAB.md#github-actions) before changing generators, packaging paths or tool versions.
- Put local overrides only in the ignored `spatialstudio.local.toml`. Read it through `lib/project_config.py`; never `source` it. Do not hardcode machine paths, device serials or service ports. Put temporary verification artifacts in `tmp/`.
- Keep [device connections](../docs/guides/CONFIGURATION.md#adb-%E8%BF%9E%E6%8E%A5) on the host. `scripts/adb-linux.sh` uses `adb` or `ADB_PATH`. Use `wsl-adb` when Windows owns USB. Production entry points must not call PowerShell or `cmd.exe` or start a separate cross-host ADB service.
- Python device tools share `lib/device_common.py`. Do not duplicate device discovery, ADB server port selection, signature conflict handling, rootfs recovery, log rotation or download verification.
- Follow the [artifact validation rules](../docs/guides/ARTIFACT-VALIDATION.md). Do not sign or verify signatures for distributed apps. Compare complete app archives and each part against the service-provided SHA-256 after download or cache reuse and before extraction. Check patches against APK-pinned digests. Never turn provenance records into digest requirements for the rootfs, fonts, scenes or built-in components.

<a name="&#x771f;&#x673a;&#x9a8c;&#x8bc1;&#x6b21;&#x6570;&#x4e0e;&#x7a97;&#x53e3;&#x9884;&#x7b97;"></a>
## Device test and window budget

- These limits apply only to agent tests explicitly authorized for this session. Without authorization, do not reproduce issues, launch apps or run tests. Complete static checks, build and install without launching, then hand off for manual testing. Evidence requirements for degraded modes, the final build or a gate do not authorize testing.
- For app failures, first establish what the target device and runtime architecture support under the root rules. Collect only evidence that distinguishes a specific low-level failure from a host limitation. If existing evidence establishes a missing capability, mark that scope as limited and stop experimenting there. Do not keep editing or opening windows just to force a launch. If the user accepts a degraded mode and the configuration changes, its behavior still needs runtime verification.
- Within the authorized scope, exercise affected behavior on the final Debug build being delivered. Launch graphical apps through the normal product entry point, check for abnormal process exits, inspect the actual Surface image and perform the operation that failed. For low-level fixes, check real calls, outputs and relevant safeguards on the target. Installation, signatures, digests, host tests and isolated primitives prove only their respective results, not app usability, a fix for the original failure or a passing device gate.
- Before starting, state the issue, affected checks, necessary window count and stopping conditions. Routine regression opens no windows. Reuse evidence matching the build and configuration. Normally perform one minimal reproduction and one focused post-fix check, not a full matrix. If logs already pinpoint a deterministic failure, do not open another window to meet a reproduction count. The final fix still needs an actual retest.

### Opening windows and stopping

- Run independent window cases serially. Launch one target, wait for readiness or definite failure, perform the operation, inspect state, pixels and logs, and clean up as needed before the next case. Never launch a series of independent windows within two or three seconds or batch launches at fixed short intervals. Multi-window and parent-child cases may open the windows they require; state the count and purpose in advance. If no target window exists, create the necessary test windows within the stated budget rather than skipping dynamic verification.
- One pass per deterministic check on a given build and configuration is enough. Stop once you have evidence of success. On failure, diagnose from that run's logs, state and pixels instead of retrying for luck. Never rerun an unchanged deterministic failure. After correcting a confirmed transient environmental fault, retry at most once. If it still fails, stop that item and report it.
- After a change or prerequisite correction, retest only affected items. If a new failure or new evidence emerges, explain what the additional check will answer, revise the budget and continue with minimal diagnostics. Default counts are not hard caps that justify leaving the issue unverified. Changes to shared window, GPU, input or lifecycle code also warrant only the smallest affected checks, not an added graphics matrix. Stop each scenario once it passes.
- Routine regression includes no open/close loops or graphics matrices. If an issue requires repeated state transitions, cover only that issue, use the minimum count and state the stopping condition. Run soak, leak or stress tests only when the user explicitly requests that specific test.
- Prefer one test window you own for state changes, sampling and content variations. Run independent cases in sequence and promptly close windows you created this round. Open multiple test windows simultaneously only for multi-window, parent-child or coexistence checks, and only as many as the case requires. Never close or recreate user windows to make room for tests.

### Evidence and handoff

- If an entry point cannot select the failing case, isolate it first or use a minimal standalone Debug case. A coarse entry point is not a reason to launch the full window matrix. Report partial passes only for the scope exercised.
- Plan performance samples separately from functional open/close counts. Preserve benchmark sample minima and reuse the same window or session whenever possible. Create a window per sample only for cold-start or recreation measurements. Do not expand functional diagnostics into performance sampling or rerun unrelated categories or entire suites.
- If the user flags frequent window launches or asks for less testing, immediately reduce the cases and slow down. If they ask to test manually, stop, pause or prohibit testing, immediately end the specified scope. Finish only necessary cleanup of your own resources and authorized deployment or documentation. Never continue under another name. Later requests to edit or install do not restore test authorization.
- Manual testing means the agent does only static checks, build and installation, with no basic launch, visual check or affected-feature test. The default handoff is: built and installed; runtime unverified; awaiting manual testing. If the device is unavailable or installation fails, report the exact blocker. Never claim usability from static success or repeatedly seek permission just to fill an evidence gap.

## Task references

| Task | Guide |
|---|---|
| SBK, configuration, native and ARM toolchains, assets, Mesa, cloud builds | [Build scripts and compiler inputs](../docs/engineering/scripts/BUILD.md) |
| Debug aggregate checks, processes, native libalpm and file associations | [Host tests and device boundaries](../docs/engineering/scripts/HOST-TESTS.md) |
| Installation, permissions, read-only smoke, logs, window and media baselines on hardware | [Device deployment and read-only checks](../docs/engineering/scripts/DEVICE.md) |
| Initialization, credentials, package transactions, catalog checks, files, screenshots, sidebar and window naming | [Debug probes and evidence scope](../docs/engineering/scripts/PROBES.md) |

[Engineering conventions](../docs/engineering/README.md)
