# V4L2 codec adapter

Implement the host-backed userspace V4L2 multiplanar queue contract. Decode through the real versioned host codec protocol. Do not create kernel devices, proxy unrelated ioctls, modify Chromium or host windows, or misrepresent memfd as dma-buf. Separate explicit queue and libc diagnostic entry points. There is no complete kernel/SRT device integration; document the call boundary explicitly. Apps consume only V4L2 structures, queues and real buffers. Never fabricate host identity, budgets, errors or disconnects.

## Dependencies and ownership

- Depend on Linux UAPI and libc, not Android/PICO or app-specific FFmpeg. Test clients may use FFmpeg for bitstream parsing and EGL for presentation. A private FFmpeg decoder does not count as a V4L2 consumer.
- Bound memory. One thread owns the explicit library. One worker manages the libc entry's protocol. Release and reset must wait for in-flight transactions. Close explicitly after failure. Return real errno for unsupported standard operations. Assess CPU upload separately from Chromium's required dma-buf import.
- Enable the libc entry only by explicit diagnostic configuration, never in default guest LD_PRELOAD or by app name. Judge native FFmpeg's standard backend, custom-built GPU consumers and full Chromium compatibility separately. Direct syscalls and cross-process FDs remain unsupported. Never use an eventfd carrier to claim a character device or encoding capability.

## Frames and descriptors

- H264 size parsing supports only a complete Annex-B SPS in one packet, progressive 8-bit 4:2:0. Check upstream semantics and reject malformed inputs within bounds. Only a real first host frame may trigger initial SOURCE_CHANGE, not parsing SPS, creating the codec or knowing fixed fixture dimensions.
- Keep first-frame storage independent of CAPTURE allocation. Discard internal pending frames when INPUT stops. Pack output according to the actual host crop. Never report original coded padding as still present.
- For same-process dup2/dup3 require atomic FD replacement by the kernel. Update the registry only on success and leave the target intact on failure. Reference counts and in-flight calls retain overwritten objects. Stop the worker and release host resources only after the last reference.
- Serialize alias changes with fork. Continue to reject use of inherited media FDs. Same-process duplication does not imply support for SCM_RIGHTS, exec or raw syscalls.
