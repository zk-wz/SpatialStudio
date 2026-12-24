# 文档保存与关闭请求

[首页、窗口与系统协作](README.md)

## 容器关闭与未保存文档

2026-10-05，PICO Swan / Android16 API36 / OS6.2.0，固件构建20260929123621，
冻结Spatial BOM 6.0.0。供给`note-apps-catalog-20261004`：Mousepad 0.7.0-1、
LibreOffice fresh 26.8.0-2。通用关闭方案已接入Debug，P6-003按管理员决定完成当前阶段任务；本节实际交互证据与Release未证明项分别保留。

### 当前关闭契约

- 正常关闭及默认Back只发`xdg_toplevel.close`，保留父模型、Surface、输入与client；
  保存、文件选择或取消交互没有强退倒计时。正常退出由guest销毁窗口后收敛资源。
- PICO系统叉号在本固件绕过finish/Back，不能由onDestroy否决原容器销毁。Host先detach
  旧Surface并保留同一Linux窗口，发正常close；700ms后若guest仍在，新建一次容器。
  稳定WindowId、进程、父子关系和中央透明frame/小圆角保留，generation隔离旧端点回调。
  普通客户端已退出时取消重建，不因每次正常关闭闪回窗口。
- 新端点等待Surface没有退出期限。休眠/后台期间显示未就绪不能授权丢弃未保存文档。
  SDK创建失败或尚未就绪的端点再次销毁只记录失败、保留文档，不自动循环；运行列表
  “显示窗口”允许显式重试。恢复不承诺原容器或空间位置保持。
- 运行列表独立“强制退出”要求确认整个实例、其它窗口及未保存内容的影响；不发正常
  close。native从已校验同UID的Wayland socket取得`SO_PEERPIDFD`，TERM并断开client，
  两秒后仍活才KILL，以pidfd poll确认真实退出；待退出身份独立于模型和关闭票。
  无pidfd时只可回退supervisor已登记launchId，不按应用名或数值PID猜进程。
- 全部Linux应用共用此流程；正常关闭一份Office文档不能终止同实例其它文档。

### Debug真机证据

同签名覆盖安装保留app数据、rootfs/home。只编辑本轮临时文档，用户已有文档不用于
自动强退实验；Thunar/imv等其它窗口保留至覆盖安装重启会话。Release未安装。

|场景|已验证范围|未证明范围|
|---|---|---|
|Mousepad容器丢失后重新承载|两次同WindowId、同peer恢复，旧容器销毁至新Surface约767/802ms；实际PixelCopy显示保存提示|最终空间位置与连续高频关闭|
|Mousepad保存交互|实际点击取消可回编辑器；再次关闭可重现提示；Save进入真实GTK文件选择，等待超50秒仍在；取消选择可回编辑器；Don't Save正常退出|文件落盘复验待完成|
|Writer容器丢失|同WindowId、同peer恢复约761ms，正文及Save Document提示实际出图，Debug点击Cancel返回|ODT保存、共享文档与首次重启复验待完成|
|用户实际PICO系统叉号|用户确认Writer和Mousepad均先消失约一秒、随后重新出现保存提示|回复未明确确认实体鼠标保存/取消按钮，不能将出图写为完整交互验收|
|受信任进程身份|真机Linux6.12内核日志`client_process_identity.pidfd=true`；主机真实Unix socket子进程身份、SIGKILL与退出测试通过|其它设备不在本次验证范围|
|暂时没有Surface|主机generation/显式重试/终态竞态单测通过；没有Surface的等待不会在产品中转为强退|最新APK未补测休眠→唤醒交互|

JVM两构建类型单测、模块边界及窗口契约检查通过，非Android依赖Rust workspace测试
通过。按用户要求暂停设备补测、不扩展异常场景；最新Debug完整smoke及文件保存尚未
完成。基础smoke已通过rootfs/overlay、
API36/arm64与Debug入口。测试程序临时文件/隔离Office profile在验证结束后清理，
私有日志和PixelCopy仅留项目tmp，不提交正文或机器身份。

### 复验入口与边界

```bash
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
python3 scripts/device_debug.py windows
python3 scripts/device_debug.py capture --window-id <本轮临时文档窗口ID>
```

正常交互从运行列表“请求关闭”或应用内关闭进入；系统X需在头显实际点击。仅用临时
文档验证保存/不保存/取消、两级文件选择与等待、共享实例的一窗正常退出、明确强退及
同会话首次重启。静态smoke不覆盖这些交互，也不证明空间位置或最终实体鼠标体验。
Android Release不在该验证范围，当前实验使用Debug。
P6-003按管理员决定已完成当前阶段任务；逐款应用审核独立维护，本节不证明完整Office发布验收。

资料于2026-10-05通过Linux HTTPS核对：PICO中文llms索引声明OS6.1语料；
[容器生命周期](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)、
[打开/关闭容器](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)
及本地6.0.0 AAR没有确认可取消系统关闭的前置接口；真机OS6.2实际叉号走销毁通知。
[Android onDestroy](https://developer.android.com/reference/android/app/Activity#onDestroy())是清理通知；
[xdg-shell](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)
允许close后询问保存或忽略，没有独立保存/取消回执。
[Linux6.6 socket UAPI](https://raw.githubusercontent.com/torvalds/linux/v6.6/include/uapi/asm-generic/socket.h)
定义SO_PEERPIDFD，目标内核实际支持与权限以真机日志/信号和退出证据判断。

---

[前篇：窗口身份、首帧与尺寸（3）](windows-3.md) · [后篇：侧栏、拖动滚动与防误触（1）](side.md)
