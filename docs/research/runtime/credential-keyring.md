# Linux凭据密钥环

[运行时与平台兼容](README.md)

工作台进入桌面时不要求再次登录 Linux。[首次建户和终端提权](../../design/platform/GUEST-IDENTITY.md#身份与凭据)使用 Guest 账户密码，不把它当作应用密钥环的解锁密钥。凭据服务属于共享会话基础能力：镜像/APK提供固定程序，每台安装在环境准备完成前生成独立随机密钥和加密密钥环，不将同一保险箱或口令复制给所有用户。

## 接口与边界

依据Android16的[Android Keystore](https://developer.android.com/privacy-and-security/keystore)、固定[GNOME Keyring51.1](https://github.com/GNOME/gnome-keyring/tree/51.1)与[libsecret0.21.8.2编码接口](https://gnome.pages.gitlab.gnome.org/libsecret/method.Service.encode_dbus_secret.html)实现。GNOME创建与带主密码解锁使用固定实现的[InternalUnsupportedGuiltRiddenInterface](https://github.com/GNOME/gnome-keyring/blob/51.1/daemon/dbus/org.gnome.keyring.InternalUnsupportedGuiltRiddenInterface.xml)接口，不把生成代码的C简称误作D-Bus接口名；libsecret的对象路径接口需要显式接受其API变更约定，编译及真机验证必须与冻结供给一起核对，不假定任意第三方Secret Service具有同一接口。

`GuestCredentialKey`在Android Keystore生成无需交互认证的AES256密钥，以GCM和固定版本AAD封存每次安装独立的32字节随机密钥及UUID；密文位于noBackupFilesDir，Guest HOME只保存GNOME原有加密格式。缺少或失效的已有Keystore密钥、密文篡改不生成替代密钥。完整恢复需要保留同一应用的Keystore与封存记录，仅备份HOME不足以恢复自动解锁能力。Keystore主密钥不可直接导出，卸载换签前必须另行安排旧进程仍可解密时的安全迁移；该恢复流程属于维护与恢复，不在本轮宣称已支持。

`GuestCredentialSession`通过同真实Android UID、随机抽象Unix端点、SKR1固定长度协议交付密钥；秘密不进入argv、环境、日志、IPC状态或明文临时文件。Guest 助手在现有 SRT 会话和共享 D-Bus 中运行，复用已有凭据服务，否则只启动离线私有前缀的无界面GNOME守护程序；不启动额外桌面、合成器或Linux会话。libsecret必须建立DH/AES加密会话，拒绝明文协商；关闭core dump并清理持有的密钥缓冲。

普通GUI启动在真实准备响应后继续；终端不被凭据失败阻断。初始化和每次会话RUNNING使用同一入口，后续应用再次核对真实状态；失败记录固定原因，不吞错误或假报已解锁。没有默认密钥环时创建本机独立保险箱并设为默认，已有本机保险箱则用封存密钥解锁。

## 旧环境

旧默认密钥环带未知密码时无法无损绕过解密。锁定时返回LEGACY_LOCKED，保留原默认与原提示行为；不会因引入新保险箱就隐藏旧凭据。用户正常解锁后，helper复制条目及属性到本机受管保险箱，逐项核验秘密并检查源元数据未变化，再读回默认别名；中断重试通过源身份属性保持幂等，原加密保险箱不删除。迁移期间应避免其它应用写入旧保险箱；已有进程持有的旧条目对象不自动改绑，保留原数据供核对，不能把复制等同所有应用的完整凭据审核。

## 验证

停止线为真实Keystore封存/篡改拒绝、新空白环境创建、真实凭据存取、会话重启后恢复及原Zotero入口无新增解锁提示；旧密码未完成解锁时单列迁移未验证。详细设备结果写入[设备记录](../../evidence/README.md)，不以编译或协议单测替代运行证据。

