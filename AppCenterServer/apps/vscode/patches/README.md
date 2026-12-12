# VS Code 命令入口兼容修订

`0001-cli-kernel-and-electron-options.json`适用于官方ARM64 Deb `1.140.0-1790759479`。它是精确文本补丁，每个文件校验远程原始输入SHA256及唯一匹配片段，不比较修改后输出哈希，构建器先核验全部文件再写入，拒绝漂移、越界、重复和二进制目标。

启动脚本仅为判断WSL读取`/proc/version`，Android普通应用UID不能读取该宿主文件。改用真实`uname -r -v`信息保留Microsoft检测及确认流程，不伪造内核版本或权限，不全局替换/proc，不改变root检查和远程CLI分流。

`cli.js`的已知选项表补齐`use-gl`、`use-angle`、`disable-features`三项字符串参数。它们由受管命令入口添加，最终由Electron/Chromium解释；VS Code CLI继续使用原始argv启动GUI，补丁仅使解析器正确识别它们。未知参数、空值和真实运行错误仍报告，不增加通配排除或屏蔽stderr。

主ELF与显示参数值保持。`check-source.py <stage> --patch <patch>`校验远程原始文件摘要或修改后的唯一特征；升级Deb时重新核对上游选项表和WSL判断，上游完成对应修复后删除本补丁。原厂CLI变更须同步命令目标身份和安装包修订。

上游依据：[参数表](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/platform/environment/node/argv.ts)、[CLI使用原始argv启动Electron](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/code/node/cli.ts)、[Linux启动脚本](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/resources/linux/bin/code.sh)。

## 扩展签名工具

[修订8](../versions/1.140.0-8.json)通过 build.helperEnvironment 声明原厂 vsce-sign 入口的进程环境。微软 ARM64 Deb 中图形界面和 CLI 都加载 @vscode/vsce-sign，模块通过 execFile 调用 node_modules.asar.unpacked 下的同一程序。封装时把原程序原样移入相邻私有目录，以相同文件名执行，公开路径由脚本使用 exec 传递全部参数、标准流及退出结果。保留原厂扩展校验和包内 CLI 补丁。

[真机记录](../../../../docs/research/device-validation-phase6.md#vs-code-remote-ssh扩展签名校验失败)表明该校验器在默认 GC 配置下无法初始化 CoreCLR。按[微软 GC 配置](https://learn.microsoft.com/en-us/dotnet/core/runtime-config/garbage-collector#heap-hard-limit)，DOTNET_GCHeapHardLimit 的 10000000 为十六进制，表示 256 MiB。升级上游时重新核对模块调用入口和 GC 初始化表现。
