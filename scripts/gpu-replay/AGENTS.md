# GPU workload capture and replay

Use only for authorized Debug investigations of GPU timeouts. Use the pinned GFXReconstruct release and the existing guest Vulkan/Turnip/KGSL path. Do not change production drivers or GPU safeguards. App Center distribution is out of scope.

Unlike the metadata-only `gpu-trace` tool, this workflow may retain test-model shaders, textures, buffers and API state for the explicitly requested Blender capture and replay. Keep captures only in the ignored private diagnostics directory. Never commit or upload them.

Capture only a Blender diagnostic process you start and the fixed CC0 reference project. Never capture other apps, user projects, input content or credentials. Specify the steps and bound the operation count, duration and storage before automation. Never capture indefinitely or loop replays. GPU timeouts can trigger system recovery; the user's current authorization determines how many actual faults are permitted.

API logs alone are not a replayable workload. Never report a pass for a replay that did not run, used different hardware or skipped failing calls.
