#include "media/renderers/spatial_codec_client.h"
#include <memory>
#include <thread>
#include <vector>
int main() {
  auto pool = std::make_shared<media::spatial::FramePool>();
  std::vector<std::shared_ptr<media::spatial::Frame>> held;
  for (int i = 0; i < 8; ++i) {
    auto frame = pool->Acquire();
    if (!frame) return 1;
    frame->pixels.resize(12441600);
    frame->pixels.front() = i;
    held.push_back(std::move(frame));
  }
  if (pool->allocated() != 8 || pool->Acquire()) return 2;
  auto* original = held.back()->pixels.data();
  held.pop_back();
  auto reused = pool->Acquire();
  if (!reused || reused->pixels.data() != original || reused->pixels.size() != 12441600 ||
      reused->pixels.front() != 7 || pool->allocated() != 8) return 3;
  held.push_back(std::move(reused));
  std::vector<std::thread> releases;
  for (auto& frame : held) releases.emplace_back([frame = std::move(frame)]() mutable { frame.reset(); });
  for (auto& thread : releases) thread.join();
  for (int i = 0; i < 8; ++i) { held[i] = pool->Acquire(); if (!held[i]) return 4; }
  if (pool->Acquire() || pool->allocated() != 8) return 5;
  std::weak_ptr<media::spatial::FramePool> alive = pool;
  pool.reset();
  if (alive.expired()) return 6;
  held.clear();
  return alive.expired() ? 0 : 7;
}
