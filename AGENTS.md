# Working on SpatialStudio

[Product](README.md) · [Design philosophy](PHILOSOPHY.md) · [Documentation map](docs/README.md)

Apply the linked rules relevant to the task. Module instructions never grant permission to test or release.

## Before editing

1. Read and apply the [validation policy](.agents/skills/development-validation-policy/SKILL.md) before any modification. Do not add defensive validation to a new feature on your own. If necessary, explain the check, what it rejects, and the consequences, then obtain explicit approval. Preserve existing validation unless the user specifically authorizes its removal, relaxation, or replacement.
2. Work in English. Use Simplified Chinese for reports and commits. Check the worktree and index before editing. Preserve others' changes. Follow the [workspace rules](docs/maintenance/WORKSPACE.md) for collaboration, tools, WSL2, browser sessions, and temporary files. If the user suspends subagents, do not start or reuse them until explicitly allowed again.
3. Check [compatibility](README.md#version-and-compatibility), [progress](docs/progress/progress.md), [designs](docs/design/README.md), [plans](docs/plans/README.md), and [issues](docs/work/README.md). Verify [device evidence](docs/evidence/README.md) against firmware, build, signing variant, and steps. SDK and firmware versions differ.
4. Analysis alone does not authorize edits. When asked to implement, research, update the design and a plan citing it, implement, and deliver in the same session. Work by topic, not numbered phases. Discuss changes to agreed behavior, data retention, or permissions first. See [decision practices](docs/maintenance/DECISIONS.md).

<a name="&#x6838;&#x5FC3;&#x89C4;&#x8303;"></a>

## Engineering rules

- Use the [four-layer architecture](docs/design/ARCHITECTURE.md) for names and responsibilities. Keep one Spatial Runtime (SRT) session, one Smithay compositor, and the GPU rendering path. Both spaces share stable window identities. Do not infer state from application names, titles, or logs. Migrate every caller, including recreation and teardown. No silent compensation, fabricated success, or parallel legacy paths. See [platform constraints](docs/maintenance/PLATFORM.md) and [module contracts](docs/engineering/README.md).
- Protect [released clients](docs/guides/GITCODE.md), their environments, home directories, saves, original files, settings, and published assets. Do not build compatibility layers for development-only formats. Keep the base image pinned by `versions/manifest.json`. Write only to the private cache; the old public cache is read-only. Ship one main APK without the runtime archives or scene payloads. Environment patches and catalog OTA updates are independent.
- Follow the [artifact policy](docs/guides/ARTIFACT-VALIDATION.md). For App Center archives and parts, compare the SHA-256 supplied with the download URL after download or complete cache reuse, before unpacking. Stop on a missing or mismatched digest. Use APK-pinned digests for general and Wine patches. Do not add digest gates for rootfs, fonts, scenes, or built-in components. Do not reinstate catalog signatures, environment binding, or checksums on internal packages or installed files. Retain Android signing and other existing checks. Add only metadata to old GitCode app assets; do not rebuild or re-upload them.
- Never log credentials, typed content, IME text, clipboard or file contents, or unnecessary private paths. Keep device IDs, machine paths, secrets, user data, and caches out of Git. Keep project sources, patches, downloads, and build products inside the project. Use `tmp/` for scratch work. Never treat `user-backups/` as cache. Follow the [privacy rules](docs/maintenance/PLATFORM.md).

## Build and delivery

Default Debug uses `com.zkwz.spatialstudio.debug` and launcher label `空间工作台调试版`. Deliver `dist/apk/debug/SpatialStudio-debug-<versionName>.apk`. Keep Gradle's `app-debug.apk`. Scope explicit overrides to the requested variant.

Build from the [repository root](README.md#first-time-setup). Do not switch Windows to WSL. Reuse `sbk-builder`. `debug` starts it if stopped. Initialize only a missing builder on a running engine. Report pin mismatches. Do not recreate containers, clear volumes or change locks.

- Windows + Docker uses `python sbk debug checkModuleBoundaries` (PowerShell with uv uses `& (uv python find 3.12) sbk debug checkModuleBoundaries`).
- Linux + Docker uses `./sbk debug checkModuleBoundaries`.
- Native Linux uses `./sbk --local debug checkModuleBoundaries`.

| Scope | Action |
| --- | --- |
| Documentation only | Check paths, anchors, document lengths, and directory counts. Run `python3 scripts/check_todos.py` for changes to task lists. No APK build or device operations. |
| APK changes | Run module-specific static checks and the build above. Confirm this build exported `tmp/sbk/app-debug.apk`, then [install without launching](README.md#installing-on-a-headset). For a [direct native build](docs/guides/CONFIGURATION.md#原生脚本构建), specify this build's APK with `--apk`. |
| Build or CI changes | Read [GitHub Actions](docs/guides/VIBELAB.md#github-actions). Update `producer_inputs`, snapshot mappings, and final APK inspection together. Check new Guest headers and linked libraries against the [pinned ARM sysroot](docs/guides/PATCH-AND-APK-BUILD.md). |
| Authorized push | Track Android Actions build and package inspection for the pushed SHA. Report the first error or an unfinished run. Local Debug success is not CI evidence. |

## Testing and installation

The [delivery policy](docs/maintenance/DELIVERY.md) applies across modules, scripts, plugins, and skills. An acceptance criterion is not permission to run it.

- Default to static checks, Debug packaging, and a data-preserving installation without launch. Leave manual startup and testing to the user. **Without explicit test authorization in this session, do not launch or restart the app, initialize the Guest, operate windows, take screenshots, or run unit tests, the full `build-linux.sh`, smoke checks, regressions, probes, or benchmarks.** When the user chooses manual testing, do not add tests or ask repeatedly for permission.
- When authorized, read the [device test and window budget](scripts/AGENTS.md#device-test-and-window-budget) first. State the scope, rounds, window count, and stopping condition. Cover only affected paths. Device claims require evidence from the target hardware. Neither installation nor testing authorizes uninstall, data clearing, or resets. On a signing conflict, preserve data and report it.
- Only an explicit Android Release request in the current turn authorizes local Release work. Publishing a Linux package or changing a catalog revision does not count. Report actual checks, builds, installation, distribution sources, and test results separately. Identify outstanding manual checks. Installation is not proof of a fix.

## Task-specific instructions

| Task | Read and apply |
| --- | --- |
| Major technical choice, PICO platform, permissions, compatibility | [Evidence and fault isolation](docs/maintenance/DECISIONS.md), [official sources and skills](docs/maintenance/SPECIALTIES.md) |
| Windows, desktop, gestures, graphics | [Desktop](docs/design/desktop/README.md), [input](docs/design/input/README.md), [engineering contracts](docs/engineering/README.md). Begin immersive rendering optimization with the [rendering worklist](docs/work/rendering.md). Follow [upstream rules](upstream/AGENTS.md) for Mesa. |
| App issues, recipes, review | [App index](docs/work/apps/README.md), [issue format](docs/progress/todo-format.md), [distribution](docs/maintenance/DISTRIBUTION.md), [server rules](AppCenterServer/AGENTS.md), [recipe skill](.agents/skills/spatialstudio-app-release/SKILL.md) |
| Local App Center or headset connection failure | Load the [local service skill](.agents/skills/spatialstudio-appcenter/SKILL.md). |
| Remote catalog preparation, publication, readback | Load the [OTA skill](.agents/skills/spatialstudio-ota-publish/SKILL.md). Preparation does not authorize publication. |
| Vibe Lab source, cloud builds, branch, submission | Load the [delivery skill](.agents/skills/spatialstudio-vibelab/SKILL.md). The user submits for review by default. |
| Environment patches, GitCode, test assets | [Distribution rules](docs/maintenance/DISTRIBUTION.md), [patches](docs/guides/PATCH-AND-APK-BUILD.md), [GitCode](docs/guides/GITCODE.md), [test assets](docs/guides/TEST-CASES.md) |

## Documentation and commits

Follow [documentation maintenance](docs/maintenance/DOCUMENTATION.md). Keep four root documents. Sync English `README.md` and Simplified Chinese `README.zh-CN.md`. Write `PHILOSOPHY.md` and all `AGENTS.md` in English, other docs in Simplified Chinese. Limit `AGENTS.md` to 10,000 characters, other docs to 15,000 and each directory to 15 direct documents. Split by topic and link from an index. Use one line per paragraph, list item, or Bash command. Preserve historical experiments, development records, unresolved issues, and acceptance status.

Commit only on explicit request to commit or prepare a commit. Include only this session's changes unless asked for all work. Documentation cleanup alone does not authorize commits. Do not push, upload, publish, submit for review, remove remote assets, or clear user data without explicit permission.

Read local context only for installed PICO plugins.

<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:start -->
## Plugin Context

Also read `docs/agent-context/PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md` for PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:end -->

<!-- pico-cli:plugin-context:pico-general-agentic-tools:start -->
## Plugin Context

Also read `docs/agent-context/PICO-GENERAL-AGENTIC-TOOLS.AGENTS.md` for PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-general-agentic-tools:end -->
