# VS Code vendor packaging

The [recipe](app.json) preserves Microsoft's ARM64 main program and license without running Deb maintainer scripts. [Revision 8](versions/1.140.0-8.json) maintains pacman-managed `/usr/bin/code`. Check the unique CLI script revision marker and preserve argv. Do not compare the locally modified script against a fixed hash.

The host cannot provide Electron's original SUID/user namespace isolation. The user explicitly accepted disabling Electron's internal sandbox. Pass `--no-sandbox` through both the structured GUI entry and packaged CLI. Keep Wayland/ANGLE arguments consistent. Do not add GPU sandbox flags, ignore the GPU blocklist or apply these changes to other apps.

The [CLI text patch](patches/README.md) only switches WSL detection to real `uname` data and adds recognition of three Chromium arguments. Leave the main ELF and user configuration unchanged. Never fake `/proc` versions, skip root checks or hide unknown arguments or real errors.

Apply GC settings for extension installation and updates only to the original vendor verifier subprocess. See the [helper packaging notes](patches/README.md#%E6%89%A9%E5%B1%95%E7%AD%BE%E5%90%8D%E5%B7%A5%E5%85%B7). Preserve the original tool and failure results. Never inject this variable into VS Code, the terminal or the global Guest environment.
