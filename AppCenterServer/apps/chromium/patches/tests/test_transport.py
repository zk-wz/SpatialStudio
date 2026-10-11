#!/usr/bin/env python3
"""Real AF_UNIX stream tests, not hardware or Chromium acceptance."""
import os
from pathlib import Path
import socket
import struct
import subprocess
import threading
import time
import unittest

APP = Path(__file__).resolve().parents[2]
OUT = APP / 'workspace' / 'transport-tests'

def read(sock, n):
    result = b''
    while len(result) < n:
        chunk = sock.recv(n - len(result))
        if not chunk:
            raise EOFError()
        result += chunk
    return result

def words(sock, n):
    return struct.unpack('!' + 'I' * n, read(sock, 4 * n))

def send(sock, data):
    # Deliberately fragment both headers and frame bodies.
    for start in range(0, len(data), 3):
        sock.sendall(data[start:start + 3])

def ints(sock, *values):
    send(sock, struct.pack('!' + 'I' * len(values), *values))

class Transport(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        OUT.mkdir(parents=True, exist_ok=True)
        subprocess.run(['c++', '-std=c++20', '-Wall', '-Wextra', '-Werror',
            '-I', str(APP / 'patches/payload'),
            str(APP / 'patches/payload/media/renderers/spatial_codec_client.cc'),
            str(APP / 'patches/tests/client_main.cc'), '-o', str(OUT / 'client')], check=True)

    def run_peer(self, mode='normal', uid=None):
        name = 'spatial-codec-test-' + str(os.getpid()) + '-' + mode
        server = socket.socket(socket.AF_UNIX)
        server.bind('\0' + name)
        server.listen(1)
        failures = []
        def peer():
            try:
                with server.accept()[0] as sock:
                    if uid is not None and uid != os.getuid():
                        self.assertEqual(sock.recv(1), b'')
                        return
                    self.assertEqual(words(sock, 8), (0x53434431, 2, 1, 64, 64, 8, 60, 0))
                    if mode == 'stall':
                        time.sleep(2.2)
                        self.assertEqual(sock.recv(1), b'')
                        return
                    if mode == 'reject':
                        ints(sock, 0xffffffff)
                        return
                    if mode == 'name-overflow':
                        ints(sock, 0, 257)
                        return
                    if mode == 'truncated':
                        ints(sock, 0, 5)
                        sock.sendall(b'xx')
                        return
                    ints(sock, 0, 5)
                    send(sock, b'c2.hw')
                    for reply in (2, 0):
                        self.assertEqual(words(sock, 2), (1, 5))
                        self.assertEqual(struct.unpack('!q', read(sock, 8))[0], -123)
                        self.assertEqual(read(sock, 5), b'\0\0\0\1\x65')
                        ints(sock, reply)
                    self.assertEqual(words(sock, 2), (2, 0))
                    if mode == 'bad-frame':
                        ints(sock, 3, 64, 64, 0xffffffff, 0xffffff85, 2, 1, 3, 0xffffffff)
                        return
                    if mode == '4k':
                        ints(sock, 3, 3840, 2160, 0xffffffff, 0xffffff85, 2, 1, 3, 12441600)
                        # Larger than socket capacity: exercise partial nonblocking reads.
                        sock.sendall(bytes([9]) * 12441600)
                    else:
                        ints(sock, 3, 64, 64, 0xffffffff, 0xffffff85, 2, 1, 3, 6144)
                        send(sock, bytes([9]) * 6144)
                    self.assertEqual(words(sock, 2), (2, 0)); ints(sock, 2)
                    self.assertEqual(words(sock, 1), (5,)); ints(sock, 0)
                    self.assertEqual(words(sock, 1), (3,)); ints(sock, 0)
                    self.assertEqual(words(sock, 2), (1, 0))
                    self.assertEqual(read(sock, 8), bytes(8)); ints(sock, 0)
                    self.assertEqual(words(sock, 2), (2, 0)); ints(sock, 4)
                    self.assertEqual(sock.recv(1), b'')
            except BaseException as error:
                failures.append(error)
        thread = threading.Thread(target=peer, daemon=True)
        thread.start()
        result = subprocess.run([str(OUT / 'client'), name, str(os.getuid() if uid is None else uid),
            mode if mode in ('bad-frame', '4k') else 'normal'], capture_output=True, timeout=10)
        thread.join(5)
        server.close()
        self.assertFalse(thread.is_alive())
        if failures:
            raise failures[0]
        return result.returncode

    def test_fragmentation_busy_pts_frame_flush_eos(self):
        self.assertEqual(self.run_peer(), 0)
    def test_frame_pool_retention_bound_reuse_and_lifetime(self):
        subprocess.run(['c++', '-std=c++20', '-Wall', '-Wextra', '-Werror', '-pthread',
            '-I', str(APP / 'patches/payload'),
            str(APP / 'patches/payload/media/renderers/spatial_codec_client.cc'),
            str(APP / 'patches/tests/frame_pool_main.cc'), '-o', str(OUT / 'frame-pool')], check=True)
        subprocess.run([str(OUT / 'frame-pool')], check=True, timeout=10)
    def test_4k_frame_larger_than_socket_buffer(self):
        self.assertEqual(self.run_peer('4k'), 0)
    def test_peer_uid(self):
        self.assertEqual(self.run_peer(uid=os.getuid() + 1), 10)
    def test_handshake_deadline(self):
        self.assertEqual(self.run_peer('stall'), 10)
    def test_host_rejection(self):
        self.assertEqual(self.run_peer('reject'), 10)
    def test_codec_name_limit(self):
        self.assertEqual(self.run_peer('name-overflow'), 10)
    def test_truncated_handshake(self):
        self.assertEqual(self.run_peer('truncated'), 10)
    def test_frame_payload_bounds(self):
        self.assertEqual(self.run_peer('bad-frame'), 0)

if __name__ == '__main__':
    unittest.main()
