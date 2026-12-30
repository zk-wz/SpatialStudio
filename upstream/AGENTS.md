# Upstream sources and patches

Default to static analysis, patch maintenance, necessary compilation and packaging, and Debug installation without launch. The user tests manually. Host tests, smoke runs and device regression require explicit authorization in the current session. The procedures below define acceptance evidence, not permission to run. Without authorization, leave runtime checks pending for the user; do not block edits or install-only delivery. See [Testing and installation](../AGENTS.md#testing-and-installation).

## Ownership

- Use submodules for Git upstreams. `smithay/` is the current submodule. Keep project patches only in `patches/<project>/`.
- Do not commit source tarballs or build caches. Track this file, patches, `.gitmodules`, the parent repository's submodule pin and entries in `versions/manifest.json`.
- Reference implementations are not reusable source by default. For reuse, pin provenance, version and hash, record the license and retain patches.
- The device uses `SpatialStudio/spatial-runtime` for a single Spatial Runtime (SRT) session. The old host-only termux/proot v5.1.107.90 (`894e5789`, GPL-2.0) and Samba talloc 2.4.3 (GPL-3.0) pins are historical, not submodule, bootstrap or APK inputs.

## Setting up another machine

```
./scripts/sync-submodules.sh
```

The script initializes Smithay, checks out the pinned commit and applies `patches/smithay/` patches 0001-0006 through `scripts/lib/apply-patch.sh`. Keep the changes in the submodule worktree. Never commit them inside the submodule.

- `native/Cargo.toml` uses `smithay/` as a `[patch.crates-io]` path dependency. The compositor cannot build without the checkout.
- `build/` is an ignored cache for native build intermediates. `scripts/prepare-usvg-linux.sh` unpacks the pinned crates.io archive into `build/usvg-0.51.0` and applies hash-pinned patches. Gradle native builds and full builds prepare it first. Run the script before direct Cargo checks as well. Keep changes only in `patches/usvg/`, never in the Cargo registry cache. See the manifest for provenance, license and hashes.
- `foot-1.27.0/` is not a product build input. The guest-base overlay supplies the product's `foot`.
- `scripts/build-mesa-linux.sh` fetches the pinned Mesa tarball into `downloads/mesa/`. Mesa is not a submodule. Each build extracts a clean tree and applies `patches/mesa/` in order.

## Maintaining upstream changes

- Validate Git upstream changes in the submodule worktree first, then produce a standalone `.patch`. Never leave a fix only in a clone. For a submodule upgrade, check out the new commit, record the gitlink in the parent repository, rebuild and install without launching. Leave device regression to the user unless this session explicitly authorizes agent testing.
- Put Mesa source changes in `patches/mesa/000N-*.patch` before editing build scripts. To upgrade Mesa, first update the URL, version and tarball SHA-256 in `versions/manifest.json`, then replay or rework the series against the new pristine tarball.

## Mesa GPU patches

`upstream.mesa` in `versions/manifest.json` is authoritative for the guest Mesa version, tarball URL and SHA-256, Meson options, artifact SHA-256 and ordered patch list. For repeatable manual application, use `apply_patches_dir` from `scripts/lib/apply-patch.sh` (`LC_ALL=C sort`, `-p1`, safe to reapply). The production build checks the series and hashes, extracts fresh source and applies each patch with `-p1` and zero fuzz.

### What belongs in a patch

Behavior changes to Mesa source, including `meson.build` and `src/**`, belong in `upstream/patches/mesa/000N-short-name.patch`. Keep these outside Mesa patches:

- Post-install ICD/EGL JSON rewrites and the `$ORIGIN` RUNPATH for `libEGL_mesa`. These belong in `reshape_mesa_prefix` in `scripts/mesa/build-in-wsl.sh`.
- Meson options, recorded in `mesonOptions` in the manifest and used by `build-in-wsl.sh`.
- Guest environment variables such as `MESA_LOADER_DRIVER_OVERRIDE=zink` and `VK_DRIVER_FILES`, owned by `GuestAppLauncher`.
- Host compositor, `BufferBridge` and renderer changes.

### Adding a patch

1. Start from a clean extraction of the pinned tarball. Never layer edits on an already patched `/opt/sd-build/mesa-*` tree.
2. Produce a standard `-p1` unified diff relative to the Mesa source root. Use `a/meson.build`, not `a/mesa-26.1.6/meson.build` or an absolute project path.
3. Use `000N-short-kebab.patch` with the next sequence number in the directory. Make one change per patch.
4. Comments in patches must explain technical reasons only. Omit project paths, ticket numbers and the name `SpatialDesktop`.
5. Apply `apply_patches_dir` twice to a clean tree to establish both applicability and safe reapplication.
6. Register `file`, `sha256` and `note` in `upstream.mesa.patches[]` in `versions/manifest.json`.
7. Remove the old `downloads/mesa-artifacts/gpu-mesa.tar.zst` before running `scripts/build-mesa-linux.sh`. An existing artifact is not evidence of a current build. The script rebuilds and checks the ELF outputs.
8. Update `upstream.mesa.artifactSha256`. Advance the GPU revision in the new environment patch's `gpu-provision.json` and account for the previous `gpu-provision-v1` marker. Without a distinct revision the guest may keep the old `/opt/spatial-gpu`. Do not reuse a published patch identity.
9. Build and install without launching, then hand off Debug device regression to the user. Only with explicit current-session authorization may the agent run `scripts/smoke-device-linux.sh --full --quick` and affected runtime checks. The read-only smoke command does not exercise windows. Record actual results in `docs/evidence/baseline/gpu.md`. Never claim verification without rebuilding and testing on hardware.

The current build clears old source, objects and staging before extraction. Tarballs restore old header mtimes; Ninja timestamps cannot establish that object layouts still match after a field is removed. Any build cache reuse must match digests of the pinned source archive, patches, build scripts and compilation mode, invalidate stale objects on input changes and record digests only after a successful build.

Never use `sed` in `build-in-wsl.sh` or another script to edit Mesa source. Never use `grep` on patch text to decide whether a patch is applied. Do not leave edits only in a build tree or dirty source tree, or put JSON or RUNPATH changes in `.patch` files.

## Current pins and evidence

- Smithay v0.7.0, commit `96e0fa26`, MIT, patches 0001-0005. Patch 0002 retains the committed caret rectangle and editor generation for Android system IME anchoring. Reset the relevant state on enable, disable, leave and destroy. Never transmit or log document text.
- Smithay 0004 adds explicit pixel stride to GLES memory texture updates, preserving format conversion, texture fences and GL state restoration. Patch 0005 handles the first upload of aligned padded buffers while retaining size, fourcc and fence semantics. Avoiding repeated row packing for L1 does not make it zero-copy. These are not Mesa changes and do not warrant a guest GPU revision bump.
- Mesa 26.3.3 retains 0001 KGSL Wayland WSI, 0002 fd-less Wayland Kopper, 0003 finite millisecond timeout clamping, 0004 fd-less surfaceless Kopper, 0005 deferred depth/stencil clear synchronization, 0006 A840 GPU blit clears and 0007 A8xx GMEM resolve mode initialization. Patch 0008 imports compositor-allocated images into the existing WSI. Generate both ends from the [same protocol](../native/crates/wayland-core/spatial-image-allocator-v1.xml). Share the actual pitch with swapchain aliases and preserve native allocation on older compositors.
- Upstream 26.3.0 already included KGSL zero-timeout polling, absolute deadline handling and present semaphore recycling per swapchain image. Do not layer the old algorithms onto the new implementation. Keep live series consecutive from 0001 and preserve original numbering in release provenance.
- The general environment starts at `260815`. Full patch `261214` supplies Mesa 26.3.0 (rev 19); incremental patch `261215` updates it to 26.3.2 (rev 20). The [261115 investigation](../docs/research/graphics/mesa-261115-upgrade.md) covers the earlier source migration, incremental upgrade and Debug testing of 26.3.0. The [GPU baseline](../docs/evidence/baseline/gpu.md) retains the older 26.2.2 A840 clear and A8xx resolve evidence. Neither establishes a full matrix pass on the current driver or a Release pass.
