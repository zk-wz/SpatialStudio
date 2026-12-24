# 路径查询与运行时对照

[验证索引](../README.md)

## [设备枚举与串口探测](enumeration.md)

- [设备枚举调用数量来源](enumeration.md#设备枚举调用数量来源)
- [串口发现功能取舍与适配可行性](enumeration.md#串口发现功能取舍与适配可行性)
- [Tabby 设备枚举与公共路径解析](enumeration.md#tabby-设备枚举与公共路径解析)
- [PRoot 目录属性查询与 Tabby 复验](enumeration.md#proot-目录属性查询与-tabby-复验)
- [全量设备导出的首次失败与剩余扫描](enumeration.md#全量设备导出的首次失败与剩余扫描)
- [Tabby 全量导出命令入口对照](enumeration.md#tabby-全量导出命令入口对照)
- [设备枚举最小复现](enumeration.md#设备枚举最小复现)

## [PRoot 路径、属性与追踪停点（1）](stat.md)

- [PRoot高频停点与调度复核](stat.md#proot高频停点与调度复核)
- [PRoot逐进程计数与退出对象回收优化](stat.md#proot逐进程计数与退出对象回收优化)
- [PRoot目录FD单叶项原生打开](stat.md#proot目录fd单叶项原生打开)
- [Tabby文件查询的原生与最小追踪对照](stat.md#tabby文件查询的原生与最小追踪对照)

## [PRoot 路径、属性与追踪停点（2）](stat-2.md)

- [PRoot statx结果保留与重复路径查询修复](stat-2.md#proot-statx结果保留与重复路径查询修复)
- [Tabby原始设备查询的实际耗时分解](stat-2.md#tabby原始设备查询的实际耗时分解)

## [枚举计时、事件容器与目录替换](batch.md)

- [systemd 全量设备枚举分段计时](batch.md#systemd-全量设备枚举分段计时)
- [PRoot 公共路径拼接对照](batch.md#proot-公共路径拼接对照)
- [追踪事件容器与设备目录替换对照](batch.md#追踪事件容器与设备目录替换对照)
- [设备枚举的 openat2 调用条件与目录改名](batch.md#设备枚举的-openat2-调用条件与目录改名)

## [逐级解析、进程内路径与通知](syscall.md)

- [逐级解析与跨进程合并请求](syscall.md#逐级解析与跨进程合并请求)
- [进程内路径转换与 PRoot 追踪对照](syscall.md#进程内路径转换与-proot-追踪对照)
- [系统调用通知与追踪往返](syscall.md#系统调用通知与追踪往返)
