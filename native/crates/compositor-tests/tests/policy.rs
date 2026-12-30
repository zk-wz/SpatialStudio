// Use the production policies directly without linking Android's renderer.
#![cfg(target_os = "linux")]

#[path = "../../wayland-core/src/callbacks.rs"]
mod callbacks;
#[path = "../../wayland-core/src/clipboard.rs"]
mod clipboard;
#[path = "../../wayland-core/src/close.rs"]
mod close;
#[path = "../../wayland-core/src/input.rs"]
mod input;
#[path = "../../host-renderer/src/lifetime.rs"]
mod lifetime;
#[path = "../../wayland-core/src/peer_process.rs"]
mod peer_process;
#[path = "../../wayland-core/src/selection_transfer.rs"]
mod selection_transfer;
#[path = "../../wayland-core/src/stop_barrier.rs"]
mod stop_barrier;
#[path = "../../host-renderer/src/sync_wait.rs"]
mod sync_wait;
