# VS Code 命令入口兼容修订

`0001-cli-kernel-and-electron-options.json`适用于官方ARM64 Deb `1.140.0-1790759479`。它是精确文本补丁，每个文件校验远程原始输入SHA256及唯一匹配片段，不比较修改后输出哈希，构建器先核验全部文件再写入，拒绝漂移、越界、重复和二进制目标。

启动脚本仅为判断WSL读取`/proc/version`，Android普通应用UID不能读取该宿主文件。改用真实`uname -r -v`信息保留Microsoft检测及确认流程，不伪造内核版本或权限，不全局替换/proc，不改变root检查和远程CLI分流。

`cli.js`的已知选项表补齐`use-gl`、`use-angle`、`disable-features`三项字符串参数。它们由受管命令入口添加，最终由Electron/Chromium解释；VS Code CLI继续使用原始argv启动GUI，补丁仅使解析器正确识别它们。未知参数、空值和真实运行错误仍报告，不增加通配排除或屏蔽stderr。

主ELF、显示参数值及其它厂商文件保持。`check-source.py <stage> --patch <patch>`校验远程原始文件摘要或修改后的唯一特征；升级Deb时重新核对上游选项表和WSL判断，上游完成对应修复后删除本补丁。原厂CLI变更须同步命令目标身份和安装包修订。

上游依据：[参数表](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/platform/environment/node/argv.ts)、[CLI使用原始argv启动Electron](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/code/node/cli.ts)、[Linux启动脚本](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/resources/linux/bin/code.sh)。
