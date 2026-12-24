# Shared file access

Provide unified virtual paths, directory listings and file operations for Linux home and authorized shared storage. Keep the logic pure JVM. Do not depend on the player, screenshots, window SDK or guest sessions, execute shell commands or read file contents for logging. `spatial-window-host` supplies the spatial UI. The `app` composition root routes app opens.

List symlinks and their raw targets. On explicit open, resolve links component by component, allowing at most 40 hops and staying within authorized roots at every step. Report loops, broken links and escaping targets as errors. Preserve the user's logical path for navigation and listings. Resolve the authorized target only for I/O.

Writes, copies and moves must not follow final symlinks, escape the root, operate on special files or overwrite entries. Deletion may remove symlinks: read attributes with `NOFOLLOW_LINKS` and remove only the link via a directory handle. Recursive deletion treats links as leaves, never traversing targets. Virtual ancestor directories are for navigation only. Mount roots cannot be renamed or deleted. Perform writes and traversal on an I/O thread. Callers must obtain explicit confirmation for deletion. Cover affected boundaries with real-filesystem JVM tests. Parent windows and visuals require separate Debug verification on physical hardware.

Create new empty files exclusively. Duplicating preserves hidden prefixes and extensions, increments names on collision and reuses bounded tree checks, exclusive copy and failure cleanup. On copy/paste collisions for files or directories, use `<original> - Copy`, `<original> - Copy (2)` and so on, with any file extension at the end. Existing symlinks reserve names without being followed. Cut/move still rejects collisions explicitly. The caller model owns multi-selection, clipboard lists, confirmation scope and partial completion counts. Do not depend on spatial windows or claim batch atomicity.

`CommonFileTypes` returns full uppercase labels only for explicitly listed common suffixes, including listed compound suffixes. Return empty for unknown suffixes, no suffix or a bare dotfile name. Never fabricate icons from initial filename characters. The UI uses `FILE` for empty types. Callers own font size and layout.

`transfer` returns the actual destination path so the caller can select and locate the new item after paste. Never guess the renamed destination from the source name.
