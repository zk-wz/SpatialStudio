// Copyright 2026 SpatialStudio contributors.
// Use of this source code is governed by a BSD-style license.
#include "media/renderers/spatial_codec_client.h"
#include <arpa/inet.h>
#include <cerrno>
#include <chrono>
#include <cstring>
#include <cstdlib>
#include <fcntl.h>
#include <poll.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>
namespace media::spatial {
namespace {
constexpr size_t kMaxPacket = 4 * 1024 * 1024;
constexpr uint32_t kMagic = 0x53434431;
constexpr auto kTimeout = std::chrono::seconds(2);
uint64_t Micros() {
  return std::chrono::duration_cast<std::chrono::microseconds>(
      std::chrono::steady_clock::now().time_since_epoch()).count();
}
bool Dimensions(uint32_t w, uint32_t h) {
  return w >= 64 && w <= 4096 && h >= 64 && h <= 2160 && !(w & 1) && !(h & 1);
}
}
std::shared_ptr<Frame> FramePool::Acquire() {
  std::unique_ptr<Frame> frame;
  {
    std::lock_guard guard(mutex_);
    if (!available_.empty()) {
      frame = std::move(available_.back()); available_.pop_back();
    } else {
      if (allocated_ >= 8) return nullptr;
      frame = std::make_unique<Frame>(); ++allocated_;
    }
  }
  return std::shared_ptr<Frame>(frame.release(),
      [pool = shared_from_this()](Frame* returned) {
        std::lock_guard guard(pool->mutex_);
        pool->available_.emplace_back(returned);
      });
}
size_t FramePool::allocated() const {
  std::lock_guard guard(mutex_); return allocated_;
}
Client::~Client() { Close(); }
void Client::Close() {
  // Do not wait for an OP_CLOSE reply during cancellation/destruction.
  if (fd_ >= 0) { shutdown(fd_, SHUT_RDWR); close(fd_); fd_ = -1; }
  codec_name_.clear();
}
bool Client::Transfer(void* data, size_t size, bool sending) {
  auto* bytes = static_cast<uint8_t*>(data);
  while (size && fd_ >= 0) {
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        deadline_ - std::chrono::steady_clock::now()).count();
    if (ms <= 0) break;
    // Nonblocking I/O first: readiness polling before every successful word or
    // payload chunk doubles intercepted syscalls in PRoot. Poll only on EAGAIN.
    auto wait = [&]() {
      pollfd p{fd_, static_cast<short>(sending ? POLLOUT : POLLIN), 0};
      ++metrics_.polls;
      int result = poll(&p, 1, static_cast<int>(ms));
      if (result < 0 && errno == EINTR) return -1;
      return result > 0 && !(p.revents & (POLLERR | POLLNVAL)) ? 1 : 0;
    };
    if (legacy_) {
      int ready = wait();
      if (ready < 0) continue;
      if (!ready) break;
    }
    if (sending) ++metrics_.writes; else ++metrics_.reads;
    ssize_t n = sending ? send(fd_, bytes, size, MSG_NOSIGNAL) : recv(fd_, bytes, size, 0);
    if (n < 0 && errno == EINTR) continue;
    if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
      if (!legacy_) {
        int ready = wait();
        if (ready < 0) continue;
        if (!ready) break;
      }
      continue;
    }
    if (n <= 0) break;
    bytes += n; size -= n;
  }
  if (size) { Close(); return false; }
  return true;
}
bool Client::WriteWords(std::initializer_list<uint32_t> words) {
  if (legacy_) { for (auto word : words) if (!Write32(word)) return false; return true; }
  uint32_t wire[8];
  if (words.size() > 8) return false;
  size_t i = 0;
  for (auto word : words) wire[i++] = htonl(word);
  return Transfer(wire, words.size() * sizeof(uint32_t), true);
}
bool Client::ReadWords(uint32_t* words, size_t count) {
  if (legacy_) { for (size_t i = 0; i < count; ++i) if (!Read32(words[i])) return false; return true; }
  if (!Transfer(words, count * sizeof(uint32_t), false)) return false;
  for (size_t i = 0; i < count; ++i) words[i] = ntohl(words[i]);
  return true;
}
bool Client::Write32(uint32_t value) {
  value = htonl(value); return Transfer(&value, sizeof(value), true);
}
bool Client::Read32(uint32_t& value) {
  if (!Transfer(&value, sizeof(value), false)) return false;
  value = ntohl(value); return true;
}
int Client::Command(uint32_t operation) {
  deadline_ = std::chrono::steady_clock::now() + kTimeout;
  uint32_t status;
  if (!Write32(operation) || !Read32(status)) return kError;
  return static_cast<int32_t>(status);
}
bool Client::Open(const std::string& name, uint32_t uid, int kind, int w, int h) {
  Close();
  metrics_ = {};
  const char* legacy = std::getenv("SPATIAL_CODEC_TRANSPORT_LEGACY");
  legacy_ = legacy && std::strcmp(legacy, "1") == 0;
  if (name.empty() || name.size() >= sizeof(sockaddr_un::sun_path) ||
      name.find('\0') != std::string::npos || !Dimensions(w, h) || (kind != 1 && kind != 2)) return false;
  fd_ = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
  if (fd_ < 0) return false;
  sockaddr_un address{}; address.sun_family = AF_UNIX;
  memcpy(address.sun_path + 1, name.data(), name.size());
  int rc = connect(fd_, reinterpret_cast<sockaddr*>(&address),
      offsetof(sockaddr_un, sun_path) + 1 + name.size());
  if (rc < 0 && errno == EINPROGRESS) {
    pollfd pending{fd_, POLLOUT, 0};
    int error = 0; socklen_t size = sizeof(error);
    rc = poll(&pending, 1, 2000) > 0 && getsockopt(fd_, SOL_SOCKET, SO_ERROR, &error, &size) == 0 && error == 0 ? 0 : -1;
  }
  ucred peer{}; socklen_t length = sizeof(peer);
  if (rc < 0 || getsockopt(fd_, SOL_SOCKET, SO_PEERCRED, &peer, &length) ||
      length != sizeof(peer) || peer.uid != uid) { Close(); return false; }
  deadline_ = std::chrono::steady_clock::now() + kTimeout;
  // CSD arrives in Annex-B packets via NeedsBitstreamConversion, not avcC/hvcC.
  if (!WriteWords({kMagic, 2u, static_cast<uint32_t>(kind),
      static_cast<uint32_t>(w), static_cast<uint32_t>(h), 8u, 60u, 0u})) return false;
  uint32_t status, bytes;
  if (!Read32(status) || status != 0 || !Read32(bytes) || bytes == 0 || bytes > 256) {
    Close(); return false;
  }
  codec_name_.resize(bytes);
  if (!Transfer(codec_name_.data(), bytes, false) || codec_name_.find('\0') != std::string::npos) {
    Close(); return false;
  }
  return true;
}
int Client::Submit(const uint8_t* data, size_t size, int64_t pts) {
  const auto start = Micros(); ++metrics_.submit_calls;
  int status = SubmitPacket(data, size, pts);
  metrics_.submit_us += Micros() - start;
  return status;
}
int Client::SubmitPacket(const uint8_t* data, size_t size, int64_t pts) {
  deadline_ = std::chrono::steady_clock::now() + kTimeout;
  if (size > kMaxPacket || (size && !data)) return kError;
  const uint64_t stamp = static_cast<uint64_t>(pts);
  if (!WriteWords({1u, static_cast<uint32_t>(size), static_cast<uint32_t>(stamp >> 32), static_cast<uint32_t>(stamp & 0xffffffffu)}) ||
      (size && !Transfer(const_cast<uint8_t*>(data), size, true))) return kError;
  uint32_t status;
  if (!Read32(status)) return kError;
  if (status != kAccepted && status != kAgain) { Close(); return kError; }
  return status;
}
int Client::Receive(Frame& frame) {
  const auto start = Micros(); ++metrics_.receive_calls;
  int status = ReceiveFrame(frame);
  metrics_.receive_us += Micros() - start;
  return status;
}
int Client::ReceiveFrame(Frame& frame) {
  deadline_ = std::chrono::steady_clock::now() + kTimeout;
  uint32_t status;
  if (!WriteWords({2u, 0u}) || !Read32(status)) return kError;
  if (status == kAgain) ++metrics_.again;
  if (status == kAgain || status == kEos) return status;
  uint32_t header[8];
  if (status != kFrame || !ReadWords(header, 8)) { Close(); return kError; }
  const auto [w, h, hi, lo, range, standard, transfer, bytes] = header;
  if (
      !Dimensions(w, h) || bytes != static_cast<uint64_t>(w) * h * 3 / 2 ||
      range > 2 || (standard != 0 && standard != 1 && standard != 2 && standard != 4 && standard != 6) ||
      (transfer != 0 && transfer != 3)) { Close(); return kError; }
  frame.width = w; frame.height = h;
  uint64_t stamp = (static_cast<uint64_t>(hi) << 32) | lo;
  memcpy(&frame.pts, &stamp, sizeof(stamp));
  frame.range = range; frame.standard = standard; frame.transfer = transfer;
  const auto allocation = Micros();
  frame.pixels.resize(bytes);
  metrics_.allocation_us += Micros() - allocation;
  if (!Transfer(frame.pixels.data(), bytes, false)) return kError;
  ++metrics_.frames; metrics_.bytes += bytes;
  return kFrame;
}
bool Client::Flush() { return Command(3) == kAccepted; }
bool Client::Renew() { return Command(5) == kAccepted; }
}  // namespace media::spatial
