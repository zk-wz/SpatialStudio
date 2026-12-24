# SpatialStudio 真机应用

[使用空间工作台](README.md)

本指南用于在真机上启动管理页和应用。所有命令从项目根目录的 WSL2/Linux Bash 执行。

## 公共前提

- 按[本机配置指南](../CONFIGURATION.md)配置连接并填写 `device.serial`，在头显上允许 USB 调试。
- 按 [README](../../../README.zh-CN.md#构建与验证)构建、安装 Debug，并完成 rootfs 安装；下方启动入口仅用于 Debug。
- 宿主播放器和内置文件管理器随 APK 提供；终端 foot、Firefox、imv 和 Mousepad 由首次运行环境准备提供。Thunar 等其他应用可按需安装。

## 窗口工具与拖动滚动

应用窗口右侧的透明小窗口收起时实际只有24×40dp，仅覆盖白色箭头，减少对相邻应用的遮挡。鼠标移入先将箭头左移淡出，再把同一个窗口放大为64dp宽及按钮自然高度，防误触（开启时）、内置键盘和翻译（开启时）图标从左向右淡入；完全展开后才允许点击及显示单按钮原生悬停细圆环。移出立即禁用按钮与圆环，功能区完全隐藏并完成透明画面交接后恢复小尺寸，之后才以原尺寸淡入箭头，收回中不因重新进入事件反向展开；再次实际移动到箭头时重新打开。左边和纵向中心固定，箭头区域始终位于展开区域内。普通图标白色，功能激活后变蓝；键盘按钮未打开时点击展开，蓝色时再次点击关闭，直接关闭键盘也会恢复白色图标。无提示气泡、填充背景或常驻最大画布；被动目光不触发实际窗口展开。实体鼠标连续操作、圆环及最终头显观感仍需确认。

设置→功能→眼手控制→拖动滚动模式每次应用进程启动时默认关闭，运行中保留开关状态；开启即使当前和新开的应用窗口进入实际拖动滚动，手部滑动转为滚动，轻点仍为单击。Shared仅在设置中统一启停，不再从窗口侧栏切换；Full导航快捷项仍操作同一总开关，不保存应用选择。防误触开启即禁用业务窗口的眼手正文点击，仍可从侧栏解锁单窗；Full设置页可操作开关。各开关旁的浅灰色细线圆圈 i 提供说明；Full 的注视光标也使用相同入口，仅控制视觉提示。

全局拖动滚动模式开启时，眼手、手柄扳机或鼠标主键拖动都会滚动内容，轻点仍点击；需要选择文字、拖动滑块或拖放文件时到设置中关闭模式。滚轮和触控板双指滚动保持原操作；原生多点触控与应用平板布局不在当前范围。

## 内置文件管理器与文件选择

在应用中心的“全部”或“工具”中打开“文件管理器”。它随APK提供，Linux主目录和已授权的共享存储使用同一浅色界面；文件夹的系统默认打开入口也指向它，已有Thunar安装和用户明确设置的关联保留。

路径栏可直接输入绝对路径、相对路径或`~`，回车或点击“前往”跳转；上箭头返回上一级，“主目录”进入当前账户的实际 HOME，“共享存储”进入`/mnt/shared`。根目录只展示可访问来源，不能浏览Guest系统目录或其它Android应用私有文件；“显示隐藏文件”开关显示以点开头的项目，长路径未编辑时优先显示末尾。

单击项目选中，双击文件夹进入目录，双击文件使用默认应用打开；点击列表或窗口空白处取消选择。长按或右键项目弹出当前可用的操作，包括打开、打开方式、复制、剪切、重命名和删除；顶部直接提供多选、新建文件夹、新建文件和刷新；长按或右击空白处也可创建、刷新，并在有待粘贴内容时提供粘贴。长列表到底仍保留一段可操作空白，菜单从实际按下的位置弹出。不会显示当前无法执行的文件操作。常见文件以完整后缀文字作类型标识，覆盖文档、图片、音视频、归档、代码、配置、字体、三维模型和数据等；未知或无后缀文件留空。

“打开方式”在指针旁的紧凑空间菜单列举当前识别到的已安装Linux应用与内置播放器，并显示可读取的应用图标，选择后只打开这一次，不改变默认关联。在未收藏文件夹的长按或右键菜单中点击“加入快捷访问”将其记住；共享存储旁的“快捷访问”只列已添加文件夹的名称，点击名称进入目录，右侧叉号只移除快捷记录，不删除文件夹。“显示隐藏文件”位于同一导航行，开关和快捷访问都跨窗口/重启保存。

点击多选后，文件前出现圆形选择钮，顶部显示“完成”和“全选”；有选择时，底部居中且约六成高度位于主内容内的前景子窗显示创建副本、拷贝、剪切和红色删除图标。创建副本在当前目录产生不覆盖已有文件的副本，新建文件产生空文件。

删除须确认，确认后不可撤销；复制或剪切后进入目标目录，从目录菜单粘贴，同名目标不会覆盖。批量操作如有部分失败会显示完成/失败数量，失败项保留，不把部分完成报为全部成功。跨文件系统剪切当前明确失败并保留源文件，需要时可复制后再自行确认删除。文件管理器是APK内置基础组件，应用中心不显示卸载操作。

播放器的“选择文件”及外部字幕选择、截图和贴图的“保存”都调用这一共享组件，以依附原窗口的空间子窗显示。文件筛选分别匹配视频、字幕或PNG；路径栏、主目录、共享存储及隐藏文件操作保持一致。视频/字幕面板保持360×400dp，以右下角文件按钮向左上弹出并超出父窗右侧24dp，父窗缩放不改变子窗尺寸及按钮偏移；截图编辑的保存面板保持360×480dp，从保存按钮右上方弹出。关闭文件选择只关闭子窗，播放器保留；取消截图保存保留编辑稿，小贴图的保存子窗仍保持完整尺寸。

## 截图、编辑与空间贴图

Shared及Full均可使用；Full只截当前窗口内容，选区与工具栏呈现在原窗口前方，贴图在同一Stage中独立存在，不截环境或其它应用。聚焦SpatialStudio中的Linux应用、内置文件管理器或播放器，按`F1`冻结当前窗口并显示灰色遮罩，整窗吸附候选也保留变暗提示。移动鼠标可吸附识别到的矩形区域，滚轮切换包含区域，单击确认；也可直接拖拽框选。识别依据可见图像边界，不保证识别全部控件。尺寸提示以独立浮层显示在选框左上方，半透明黑底、白字、直角；自动吸附预览、手动拖拽和确认后编辑均显示当前宽×高，并随调整实时更新。

蓝色选框的四角、每条边中点及细边线可拖动，命中范围贴近可见线条和手柄，选区工具下拖动内部空白可移动整个选框；添加标注后仍可调整，扩大选区会恢复原截图对应区域。选择画笔、矩形、椭圆、直线、箭头或文字；选择文字后点击选区内的落点直接输入，Enter或点击画面空白确认，输入框不挤动工具栏；工具栏用加减按钮调整粗细，文字选中后直接拖动文本框四角缩放、拖动上方圆形手柄自由旋转，拖动文本本身移动，长按再次编辑文字。编辑控制栏使用独立SDK浮层，始终在选区下方，左端比选区左沿向左伸出约一个多按钮的距离，再向右展开；宽度不被原窗口压缩，允许伸出原窗口左右和下方，不覆盖图像；文字输入直接位于图像中，长按已有文字可原位修改。悬停按钮的提示气泡跟随按钮，可伸出原窗口左右，与控制栏使用同一前景层级。撤销/重做只在可用时启用。框选阶段失焦取消，进入编辑后切换焦点保留；窗口尺寸变化、关闭或Esc取消本次编辑。

- 复制：双击选区内的图像空白处，或点击复制/按`Ctrl+C`/回车，将PNG写入Android与Linux图片剪贴板；直接双击吸附窗口也可完成选择和复制。文字与调整手柄保留原操作，导出不包含遮罩、蓝框和工具栏。
- 保存：点击保存或按`Ctrl+S`，在原窗口的[共享文件选择子窗](#内置文件管理器与文件选择)中选择Linux主目录或共享存储的目录，并设置文件名；保存窗位于编辑控制栏前方，小贴图也保持完整尺寸，取消后保留编辑稿。保存到共享存储的文件可通过Linux的`/mnt/shared`访问，贴图的`Ctrl+S`使用相同流程；同名文件须点击“替换”确认，不会启动系统文件管理Activity。
- 贴图：编辑时点击贴图或按`F3`，将当前选区和标注变成独立空间图片窗口；Full下新贴图初始显示在源应用右侧、竖直居中并留32dp间距，朝向与普通新建窗口规则一致，之后可独立移动；未在编辑时按`F3`，将剪贴板中的PNG图片或文字贴图。
- 贴图窗口：新建时默认具备置顶属性，Full下可用窗口原置顶按钮取消；取消后恢复窗口或重进Full保持选择。`Ctrl+C`直接复制并提示，`Ctrl+S`保存，`Esc`关闭；没有底部工具栏。鼠标滚轮或双指可缩小图片并恢复，范围为初始显示大小的25%～100%，不能继续放大；使用系统窗口操作移动和调整窗口大小；关闭源应用不影响贴图。
Full前台内，贴图快捷键不要求选中窗口。点击空白后按`F3`仍会响应：优先导出当前选中窗口的截图稿，否则导出最近编辑或点击过的仍存活截图稿，没有稿才贴剪贴板；取消或关闭源窗后不再使用旧稿。

- 关闭全部贴图：按`Shift+F3`，只关闭空间贴图，保留源应用及已经保存的文件。

设置→功能→截图与贴图中可关闭截图功能，默认开启；开启后可分别设置或删除截图、贴图、关闭所有贴图三个快捷键，点快捷键后按所需按键或组合键确认。“恢复默认”将三项快捷键恢复为`F1`、`F3`和`Shift+F3`，不改变功能开关。

主页面（含设置、应用中心等管理页）不参与截图，默认或自定义截图键均不会在主页面框选；截图范围限于Linux应用、内置播放器和文件管理器的内容窗口。贴图关闭后不恢复，复制缓存独立于贴图窗口寿命；读取剪贴板图片只发生在用户显式触发贴图时，不在焦点切换时读取文件内容。

## 公共准备

### 初始化设备变量

在执行下方 ADB 命令的终端中初始化变量，并检查设备连接：

```bash
export ADB="$PWD/scripts/adb-linux.sh"
export SERIAL="$(./scripts/config-linux.sh get device.serial)"
export NS='com.zkwz.spatialstudio'
export PKG="$NS.debug"
export RUNTIME_SERVICE="$PKG/$NS.supervisor.RuntimeProbeService"
"$ADB" devices -l
```

以上命令只针对日常 Debug。`PKG` 是安装包名，`NS` 是类名和 action 的固定前缀。正式版仍使用 `com.zkwz.spatialstudio`；独立初始化验收包仍用 `com.zkwz.spatialstudio.initialization` 或其子包名。没有设备条目时，按[ADB 连接说明](../CONFIGURATION.md#adb-连接)检查。

### 准备测试文件

按[测试集指南](../TEST-CASES.md)生成素材并上传到 `device`。

### 安装需要的应用

日常在应用中心选中软件直接安装，Debug 默认也使用公开目录。只有调试明确标记在 `appcenter.debug_packages` 里的本地合集时，才需按[应用中心指南](../APP-CENTER.md)准备服务并连接 USB：

```bash
python3 AppCenterServer/scripts/service.py start
```

下面是针对 Debug 真机的安装检查。按需要选择一条；第一条会主动启动本地服务，其余命令直接按已安装 APK 的来源配置操作。

```bash
./scripts/provision-test-apps-linux.sh device
python3 scripts/appcenter_device_gate.py --app thunar --mode install
python3 scripts/appcenter_device_gate.py --app gimp --mode install
python3 scripts/appcenter_device_gate.py --app mpv --mode install
python3 scripts/appcenter_device_gate.py --app imv --mode install
python3 scripts/appcenter_device_gate.py --app libreoffice-writer --mode install
python3 scripts/appcenter_device_gate.py --app chromium --mode install
```

`provision-test-apps-linux.sh device` 使用脚本的默认候选，存在 Mousepad 时优先选它。Writer、Calc、Impress 共用一个套件，安装一次出现三个入口，卸载任一项会移除整个套件。

### Blender命令行候选

Blender已从应用中心正式下架，手动安装后也不会出现在应用中心或“其他应用”。已证实Blender5.2.2-1加载牛油果工程后可能触发平台级GPU恢复并结束SpatialStudio、OpenXR及其它GPU进程；SpatialStudio无法将影响限制在Blender，以下命令只保留给明确接受该风险的开发者，不能作为兼容或隔离验证。构建固定候选并上传完整合集；不准备应用签名信任：

```bash
AppCenterServer/apps/blender/build.sh 5.2.2-1
export BLENDER_BUNDLE='AppCenterServer/apps/blender/workspace/5.2.2-1/bundles/blender-5.2.2-1-f0327927dbf9f742-aarch64.tar.gz'
test "$(sha256sum "$BLENDER_BUNDLE" | cut -d' ' -f1)" = '864c399b570ad9561ea71b8d6b8e21d4576115ee0dbb26d1fb16c47ec29fa41c'
"$ADB" -s "$SERIAL" push "$BLENDER_BUNDLE" /sdcard/Download/
```

在SpatialStudio内置终端中安装；`su -`使用首次创建账户时设置的管理员密码或后来修改的 root 密码，进入的是现有单SRT会话的root身份，不会创建第二个会话：

```bash
su -
install -d -m 700 /var/tmp/blender-manual-repo
tar -xzf /mnt/shared/Download/blender-5.2.2-1-f0327927dbf9f742-aarch64.tar.gz -C /var/tmp/blender-manual-repo
printf '%s\n' '[options]' 'Architecture = aarch64' 'SigLevel = Required' 'DisableDownloadTimeout' '[spatial]' 'Server = file:///var/tmp/blender-manual-repo' > /var/tmp/blender-manual-pacman.conf
pacman --config /var/tmp/blender-manual-pacman.conf -Syu --needed --noconfirm blender
```

卸载仍在内置终端中执行：

```bash
su -
pacman -Rns --noconfirm blender
```

仅在明确接受设备空间栈可能被GPU恢复重启时，从项目根目录显式启动；不要把该命令加入自动测试或启动项：

```bash
./scripts/launch-guest-app-linux.sh /usr/lib/blender/blender --gpu-backend opengl
```

## 主窗口与运行时

启动 SpatialStudio 管理页：

```bash
export ACTIVITY="$PKG/$NS.platform.LaunchActivity"
"$ADB" -s "$SERIAL" shell am start -n "$ACTIVITY"
```

可选：提前启动 Linux 图形运行时。应用启动脚本也会自动启动运行时。

```bash
export ACTION="$NS.action.service.START_RUNTIME"
"$ADB" -s "$SERIAL" shell am startservice -n "$RUNTIME_SERVICE" -a "$ACTION"
```

## 应用启动

示例使用已上传的[测试集](../TEST-CASES.md)。Linux 应用接收当前账户 HOME 下的绝对路径，宿主播放器则接收相对 Android `files/` 的 `linux/home/` 路径。用宿主 Bash 从设备上的 UID 1000 账户取得两种路径，不要假定用户名：

```bash
GUEST_HOME=$(PYTHONPATH=scripts python3 -c 'from lib.device_common import Adb; print(Adb.connect().guest_account()[1])')
PRIVATE_HOME=$(PYTHONPATH=scripts python3 -c 'from lib.device_common import Adb; print(Adb.connect().guest_account()[2].removeprefix("files/"))')
```

以下播放器示例要求该账户的 HOME 位于 `/home` 树内。

### foot（终端）

```bash
export ACTION="$NS.action.service.LAUNCH_TERMINAL"
"$ADB" -s "$SERIAL" shell am startservice -n "$RUNTIME_SERVICE" -a "$ACTION"
```

### SpatialStudio 媒体播放器

从应用中心打开播放器，点击“选择文件”浏览视频；更换视频使用底部文件夹按钮，设置中的字幕页可选择外部字幕，均使用[共享文件选择](#内置文件管理器与文件选择)。也可直接指定测试文件：

```bash
export FILE_PATH="$PRIVATE_HOME/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4"
./scripts/open-media-player-linux.sh "$FILE_PATH" 'BigBuckBunny-1080p60'
```

### mpv（视频播放器）

```bash
export FILE_PATH="$GUEST_HOME/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4"
./scripts/launch-guest-app-linux.sh /usr/bin/mpv --player-operation-mode=pseudo-gui -- "$FILE_PATH"
```

### imv（图片查看器）

```bash
export FILE_PATH="$GUEST_HOME/SpatialStudioTestCases/images/real/landscape-gosaikunda-snow.jpg"
./scripts/launch-guest-app-linux.sh /usr/bin/imv "$FILE_PATH"
```

### GIMP（图像编辑器）

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash
```

打开测试文件：

```bash
export FILE_PATH="$GUEST_HOME/SpatialStudioTestCases/images/real/portrait-mountain-road.jpg"
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash "$FILE_PATH"
```

当前未包含 PostScript/FITS、JavaScript 脚本、增强打印和远程 URI 所需的可选依赖。

### Thunar（可选文件管理器）

仅在主动安装Thunar后使用；系统默认使用[内置文件管理器](#内置文件管理器与文件选择)。启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/thunar "$GUEST_HOME"
```

打开测试目录：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/thunar "$GUEST_HOME/SpatialStudioTestCases"
```

### Mousepad（文本编辑器）

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad
```

打开测试文件：

```bash
export FILE_PATH="$GUEST_HOME/SpatialStudioTestCases/text/utf8-sample.txt"
./scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad "$FILE_PATH"
```

当前未安装拼写检查插件。

### LibreOffice Calc

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/localc
```

打开测试文件：

```bash
export FILE_PATH="$GUEST_HOME/SpatialStudioTestCases/spreadsheets/calc-sample.ods"
./scripts/launch-guest-app-linux.sh /usr/local/bin/localc "$FILE_PATH"
```

### LibreOffice Impress

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/loimpress
```

打开测试文件：

```bash
export FILE_PATH="$GUEST_HOME/SpatialStudioTestCases/presentations/impress-sample.odp"
./scripts/launch-guest-app-linux.sh /usr/local/bin/loimpress "$FILE_PATH"
```

### LibreOffice Writer

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/lowriter
```

打开测试文件：

```bash
export FILE_PATH="$GUEST_HOME/SpatialStudioTestCases/documents/writer-sample.odt"
./scripts/launch-guest-app-linux.sh /usr/local/bin/lowriter "$FILE_PATH"
```

### Chromium（浏览器）

```bash
export URL='https://www.baidu.com/'
./scripts/launch-guest-app-linux.sh /usr/bin/chromium "$URL"
```

