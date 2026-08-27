# guest-init crate 约定

## 责任
PRoot 会话根进程（aarch64-unknown-linux-musl 静态，zig 构建）：guest 内 bind FILESYSTEM 控制
socket（`/run/spatialdesktop/control.sock`），代理 launch/started/exit/shutdown。

## 并发与协议（不可回退）
- 单线程 poll：socket + SIGCHLD 自管道 + 每 launch 一条 CLOEXEC exec-fail pipe。
- **协议 writer 只有父进程**：子进程 fork 后关 socket fd；execve 失败写 pipe 1 字节后 `_exit(127)`，
  父进程转成 `exit(127)`；成功 exec 后 CLOEXEC 自动关写端。
- `protocol::decode` 单点校验 `v == PROTOCOL_VERSION`（**6**）；默认 HOME=/home/spatialdesktop、USER=spatialdesktop。
- **launch 含可选 uid/gid（成对）**：子进程 fork 后 `PR_SET_KEEPCAPS→setgroups(video/render/… from /etc/group)→setresgid→setresuid→
  getuid/getgid 自校验`，失败 stderr + 'E' + `_exit(127)`。禁止 `setgroups(0)`：会丢掉 video 组，Turnip 打不开 kgsl。只出现一个 → `err` 4009 + `exit`(pid=0,127)。
- **argv[0]==su 分派 su 模式**：/etc/shadow root 行 `$6$` 校验（musl crypt，extern 声明）→
  `setgroups(0)→setresgid(0)→setresuid(0)→getuid()==0` 自校验 → exec 目标 shell；只支持 root 目标与
  `-`/`-c CMD`；tty 关回显读密码、非 tty 读 stdin（供 smoke）；3 次失败 `su: authentication failure`。

## 约定
不 setsid/daemonize（强停与 --kill-on-exit 语义依赖进程组）；shutdown：SIGTERM→2s→SIGKILL，不发协议 exit；
构建由 `scripts/build-guest-rust.sh guest-init` 完成（cargo-zigbuild 0.23.0 +
项目内 Linux Zig）。

## 测试
host 单测：protocol v6/golden、launch 身份序列化、exec_helpers（PATH/env 默认/argv0
铁律）；需要验证设备 runtime 改动时运行 `scripts/smoke-device-linux.sh`，涉及窗口/GPU
才显式追加 `--full`。
