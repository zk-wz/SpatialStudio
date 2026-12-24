# In-process GPU diagnostics

For Debug troubleshooting only. Observe submissions and completions through an explicit Vulkan layer and in-process `ioctl` tracing. Never install an implicit layer or change GPU commands, waits, return values or the production launch environment. Use the pinned Mesa headers and existing guest glibc build environment. App adaptation and driver fixes are out of scope.

Write only bounded, private JSONL. Never log shader, texture, vertex, file, input or clipboard contents. Use raw handles only for in-process mapping and generated IDs in logs.

Keep one Spatial Runtime (SRT) session, one Smithay compositor and the Zink/Turnip hardware path as the primary rendering path. Report capture overhead, other perturbations and any entry points not intercepted. Trace evidence alone cannot establish GPU or app compatibility.
