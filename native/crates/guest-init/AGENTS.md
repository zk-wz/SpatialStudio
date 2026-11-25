# guest-init crate 约定

## 责任
PRoot 会话根进程（aarch64-unknown-linux-musl 静态，zig 构建）：guest 内 bind FILESYSTEM 控制
socket（`/run/spatialdesktop/control.sock`），代理 launch/started/exit/shutdown。

## 并发与协议（不可回退）
- 单线程 poll：socket + SIGCHLD 自管道 + 每 launch 一条 CLOEXEC exec-fail pipe。
- **协议 writer 只有父进程**：子进程 fork 后关 socket fd；execve 失败写 pipe 1 字节后 `_exit(127)`，
  父进程转成 `exit(127)`；成功 exec 后 CLOEXEC 自动关写端。
- `protocol::decode` 单点校验 `v == PROTOCOL_VERSION`（**7**）；root 默认 HOME=/root、USER=root，普通进程由宿主传入实际账户环境；附加组按 UID 解析用户名。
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
host 单测：protocol v7/golden、launch 身份序列化、exec_helpers（PATH/env 默认/argv0
铁律）；需要验证设备 runtime 改动时运行 `scripts/smoke-device-linux.sh`，涉及窗口/GPU
才显式追加 `--full`。

- v7 供给 Launch 携带 protect_on_disconnect，私有 subreaper 监管者等待全部后代
  回收后正常退出；Started 是监管者 PID。主进程也核实 subreaper，以接收异常死亡的
  监管者后代。建立失败拒绝供给；保护存在时拒绝该 launch 的 kill 与 shutdown。
- EOF 不杀受保护进程：杀普通直接 launch 的进程组，等待监管者/孤儿到 ECHILD。
  tree_exited 只来自正常监管者退出或未 fork 的前置失败；未知 wait 错误不发成功。
  控制自管道非阻塞/CLOEXEC，监管者不持有协议 writer。Android 强停不能由此抵抗。
- scripts/test-guest-init-linux.sh 的 18 项真实 socket/进程测试纳入宿主总 Gate，
  包括根命令非零/信号退出后保留失败状态、未消费 Started 及部分下一帧的失联；
  native 原生模拟器结果不替代 ARM PRoot 的 subreaper/实际供给验收。
- 异常监管者的未知结果不补成功。控制连接存续时，只有 waitpid(-1, __WALL) 明确
  ECHILD、登记子进程与保护监管者均已回收才自然结束失败会话；有普通应用仍等待，
  不强杀。Host 仍需观察实际 Process 退出才能释放使用权。__WALL 覆盖非 SIGCHLD clone。
- --with-host-proot 可用项目已有宿主 PRoot 复验同一矩阵，不能继承为 ARM 设备 Gate。

以`spatial-host-open`名称执行同一静态ELF时分派Host应用启动CLI：独立argv与可选本地file URI，真实路径及普通文件检查后发送有界v1请求，校验响应版本/请求ID并真实返回失败。不执行shell，不改变会话控制v7，不打印请求或文件路径；协议见[Host启动v1](../../../protocol/host-open/v1.md)。
