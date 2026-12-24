# Plants vs. Zombies Fusion recipe

Pin digests for the original user-supplied 4.1 ZIP and Windows x86-64 PE. `mode=windows` denotes Wine launch packaging on an ARM64 host, not a native ARM64 PE. Declare the minimum `wine` version explicitly in client `prerequisites`. Never bundle Wine with the game, download runtime capabilities from the game installer or install them implicitly.

Preserve the original PE, unrelated resources and all logical resource bytes. Change only UnityFS block storage to the verified `None` layout. Do not enable counterproductive Crunch predecoded copies or alter game logic. Extract the icon from the same PE's `RT_GROUP_ICON`/`RT_ICON`, retaining the largest original dimensions and source digest. Never redraw or simulate higher resolution. Install to `/opt/spatial-apps/pvz-fusion`. Keep the prefix and saves in user data, neither packaged nor cleared.

After installation, move aside only the same-ID user desktop entry created by the old validation tool and identified by its fixed digest, so it cannot shadow the installed entry. Preserve unknown or modified entries. Never delete user files by title or name. This entry migration belongs to the recipe, not window or compositor modules. Ordinary uninstall removes only this package's files. Preserve HOME, prefix and saves.
