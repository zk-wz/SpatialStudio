# Firefox 共享内存适配

`0001-sealed-memfd-readonly.patch`适用于Firefox 157.0和157.0.1，均已通过补丁前后源码检查。Android应用环境中，真实memfd及大小封印可用，但通过`/proc/self/fd`重新打开只读句柄被拒绝；上游父进程因此回退POSIX共享内存，子进程仍选择memfd并拒绝缺少大小封印的句柄，触发IPDL致命错误。

补丁保留真实memfd和接收端安全检查。当父进程或GPU进程只读重开失败时，先在一次性memfd上验证内核支持`F_SEAL_FUTURE_WRITE | F_SEAL_SHRINK | F_SEAL_GROW | F_SEAL_SEAL`，通过后才使用复制句柄。复制句柄保存在私有FreezableHandle内；Freeze按每个句柄的实际访问模式识别复制路径，必须成功添加并读取验证全部封印，之后才能交付，失败不能回退到仅大小封印。此判断不依赖进程全局模式，避免forkserver继承缓存后改变进程角色导致误判。既有可信写入映射遵循上游`FreezeWithMutableMapping`语义，接收端不能通过写入、扩缩容、新建可写共享映射、mprotect或打洞修改共享内容。普通Linux只读重开成功时沿用上游路径。

补丁不修改PRoot、其它应用、沙箱等级、namespace结果或`MOZ_SHM_NO_SEALS`，也不代表Android已支持Firefox要求的user namespace隔离。`check-source.py`检查适用性；`tests/memfd-readonly.cpp`直接使用补丁中的实现，验证跨进程FD传递、接收端再次复制、可信生产者写入、私有复制隔离和封印失败时拒绝交付。

依据：[Firefox 157.0.1共享内存实现](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_1_RELEASE/ipc/glue/SharedMemoryPlatform_posix.cpp)、[Linux封印接口](https://man7.org/linux/man-pages/man2/F_ADD_SEALS.2const.html)、[Linux 6.12 memfd实现](https://github.com/torvalds/linux/blob/v6.12/mm/memfd.c)。版本锁固定官方源码的远程摘要；补丁与编译脚本按Git版本维护，本地构建结果不作固定哈希比较；构建与运行证据分别维护。
