"""Compile the candidate's actual wait functions against deterministic ioctl mocks.

This checks control flow, not target kernel support or Vulkan conformance.
"""
from pathlib import Path
import hashlib
import json
import subprocess
import os
import tempfile

repo = Path(__file__).resolve().parents[1]
mesa = json.loads((repo / 'versions/manifest.json').read_text())['upstream']['mesa']
tarball = repo / 'downloads/mesa' / ('mesa-' + mesa['version'] + '.tar.xz')
if not tarball.is_file():
    subprocess.run(['bash', str(repo / 'scripts/fetch-mesa-source-linux.sh')], check=True)
with tarball.open('rb') as stream:
    if hashlib.file_digest(stream, 'sha256').hexdigest() != mesa['sha256']:
        raise SystemExit('Mesa tarball hash mismatch')
(repo / 'tmp').mkdir(exist_ok=True)
temporary = tempfile.TemporaryDirectory(prefix='kgsl-poll-test-', dir=repo / 'tmp')
root = Path(temporary.name)
member = 'mesa-' + mesa['version'] + '/src/freedreno/vulkan/tu_knl_kgsl.cc'
subprocess.run(['tar', '-xf', str(tarball), '-C', str(root), member], check=True)
subprocess.run(['patch', '--force', '--fuzz=0', '-p1', '-d', str(root / ('mesa-' + mesa['version'])),
                '-i', str(repo / 'upstream/patches/mesa/0003-kgsl-nonblocking-timestamp-poll.patch')],
               check=True)
src = (root / member).read_text()
begin = src.index('static inline bool\ntimestamp_cmp(')
end = src.index('static VkResult\nkgsl_syncobj_wait(', begin)
code = src[begin:end]
prefix = r'''
#include <cassert>
#include <cerrno>
#include <cstdint>
#include <climits>
#include <cstdio>
#include <cstring>
#include <vector>
#define DIV_ROUND_UP(n,d) (((n)+(d)-1)/(d))
#define MIN2(a,b) ((a)<(b)?(a):(b))
enum VkResult { VK_SUCCESS, VK_TIMEOUT, VK_ERROR_DEVICE_LOST, VK_ERROR_UNKNOWN };
struct kgsl_device_waittimestamp_ctxtid { unsigned context_id, timestamp, timeout; };
struct kgsl_cmdstream_readtimestamp_ctxtid { unsigned context_id, type, timestamp; };
struct tu_device { int fd; int vk; };
static tu_device device{7, 0};
static VkResult vk_errorf(tu_device *, VkResult result, const char *, ...) { return result; }
static VkResult vk_device_set_lost(int *, const char *, ...) { return VK_ERROR_DEVICE_LOST; }
struct tu_queue { tu_device *device; unsigned msm_queue_id; };
constexpr int KGSL_TIMESTAMP_RETIRED=2;
constexpr int IOCTL_KGSL_CMDSTREAM_READTIMESTAMP_CTXTID=1;
constexpr int IOCTL_KGSL_DEVICE_WAITTIMESTAMP_CTXTID=2;
static uint64_t now_ns=1000000123, advance_ns;
static unsigned retired;
static int read_error, first_wait_error;
static std::vector<int> calls;
static std::vector<unsigned> timeouts;
static uint64_t os_time_get_nano() { return now_ns; }
static uint64_t os_time_get_absolute_timeout(uint64_t t) {
  return t>INT64_MAX || t>uint64_t(INT64_MAX)-now_ns ? UINT64_MAX : now_ns+t;
}
static int safe_ioctl(int fd, int op, kgsl_cmdstream_readtimestamp_ctxtid *r) {
  assert(fd==7 && op==1 && r->context_id==9 && r->type==2);
  calls.push_back(op); r->timestamp=retired;
  errno=read_error; return read_error ? -1 : 0;
}
static int ioctl(int fd, int op, kgsl_device_waittimestamp_ctxtid *w) {
  assert(fd==7 && op==2 && w->context_id==9);
  calls.push_back(op); timeouts.push_back(w->timeout);
  // The old zero-timeout ioctl is forbidden: it would wait indefinitely.
  assert(w->timeout!=0);
  if (first_wait_error) {
    errno=first_wait_error; first_wait_error=0; now_ns+=advance_ns; return -1;
  }
  return 0;
}
'''
tests = r'''
static void reset() {
  now_ns=1000000123; advance_ns=0; retired=0;
  read_error=first_wait_error=0; calls.clear(); timeouts.clear();
}
int main() {
  int passed=0;
  reset(); retired=41;
  assert(wait_timestamp_safe(&device,9,42,0)==VK_TIMEOUT);
  assert(calls==std::vector<int>{1}); ++passed;
  reset(); retired=42;
  assert(wait_timestamp_safe(&device,9,42,0)==VK_SUCCESS); ++passed;
  reset(); retired=43;
  assert(wait_timestamp_safe(&device,9,42,now_ns)==VK_SUCCESS); ++passed;
  reset(); retired=1;
  assert(wait_timestamp_safe(&device,9,UINT32_MAX,0)==VK_SUCCESS); ++passed;
  reset(); retired=UINT32_MAX;
  assert(wait_timestamp_safe(&device,9,1,0)==VK_TIMEOUT); ++passed;
  reset(); read_error=EIO;
  assert(wait_timestamp_safe(&device,9,42,0)==VK_ERROR_UNKNOWN); ++passed;
  reset(); assert(get_relative_ms(now_ns+1)==1); ++passed;
  reset(); assert(get_relative_ms(now_ns+1000001)==2); ++passed;
  reset(); assert(get_relative_ms(now_ns-1)==0); ++passed;
  reset(); assert(get_relative_ms(uint64_t(INT64_MAX)-1)==INT_MAX); ++passed;
  reset(); assert(get_relative_ms(UINT64_MAX)==-1); ++passed;
  reset(); assert(wait_timestamp_safe(&device,9,42,now_ns+1)==VK_SUCCESS);
  assert(timeouts==std::vector<unsigned>{1}); ++passed;
  reset(); assert(wait_timestamp_safe(&device,9,42,UINT64_MAX)==VK_SUCCESS);
  assert(timeouts==std::vector<unsigned>{UINT_MAX}); ++passed;
  reset(); tu_queue queue{&device,9};
  assert(kgsl_queue_wait_fence(&queue,42,UINT64_MAX)==VK_SUCCESS);
  assert(timeouts==std::vector<unsigned>{UINT_MAX}); ++passed;
  for (int err : {EINTR,EAGAIN}) {
    reset(); first_wait_error=err; advance_ns=2000000;
    assert(wait_timestamp_safe(&device,9,42,now_ns+1000000)==VK_TIMEOUT);
    assert(timeouts==std::vector<unsigned>{1}); ++passed;
  }
  reset(); first_wait_error=EINTR; advance_ns=1000000;
  assert(wait_timestamp_safe(&device,9,42,now_ns+3000000)==VK_SUCCESS);
  assert((timeouts==std::vector<unsigned>{3,2})); ++passed;
  reset(); first_wait_error=ETIMEDOUT;
  assert(wait_timestamp_safe(&device,9,42,now_ns+1000000)==VK_TIMEOUT); ++passed;
  reset(); first_wait_error=EINTR; advance_ns=1000000;
  assert(wait_timestamp_safe(&device,9,42,UINT64_MAX)==VK_SUCCESS);
  assert((timeouts==std::vector<unsigned>{UINT_MAX,UINT_MAX})); ++passed;
  for (int err : {EDEADLK,EPROTO,ENOENT}) {
    reset(); first_wait_error=err;
    assert(wait_timestamp_safe(&device,9,42,now_ns+1000000)==VK_ERROR_DEVICE_LOST); ++passed;
  }
  reset(); first_wait_error=EINVAL;
  assert(wait_timestamp_safe(&device,9,42,now_ns+1000000)==VK_ERROR_UNKNOWN); ++passed;
  printf("PASS: %d actual-source wait boundary checks\n", passed);
}
'''
env = dict(os.environ, TMPDIR=str(root))
binary = root / 'test-wait'
subprocess.run(['g++', '-std=c++20', '-O1', '-g', '-fsanitize=undefined',
                '-Wno-narrowing', '-x', 'c++', '-', '-o', str(binary)],
               input=prefix+code+tests, text=True, check=True, env=env)
subprocess.run([str(binary)], check=True, env=env)
