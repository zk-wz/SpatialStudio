# 模型窗口实验与 Linux 内容（2）

[场景、透视与小组件](README.md)

## 自有模型窗口最小探针

2026-11-01，PICO Swan B3110、PICO OS 6.2.0、Android16/API36；本机BOM6.1.9、Kotlin2.0.0、JDK21.0.12、BuildTools36.0.0，全部为独立arm64 Debug。用户进一步要求普通应用共存且完全没有系统底部按钮；单个或大Volumetric仍保留外层控件，已被用户否决，当前未找到同时满足条件的公开方案。未安排生产迁移，也不改主应用、rootfs或用户Linux窗口。设计与官方依据见[模型窗口可行性](../../research/workspace/model-window-feasibility.md)。G0～G6及生产验收不继承本探针结果，Android Release不在本轮范围。

先前Stage探针使用独立包com.zkwz.spatialstudio.modelprobe，GPU平面、附属UI与圆柄实际显示，Adreno840的EGL window surface提交成功。用户明确确认“能点击，拖动”，同时指出平面朝向固定；这是原实现仅更新position的真实缺口。回调检查只证明计数/菜单/位姿与GPU标记更新，不冒充物理输入；设备另收到Pointer拖动314次及非自动调用产生的后续点击。用户提出共存要求后，该分支已停止，不再主动打开；朝向修订的Stage版本仅编译、未部署，不能写成已修复。该独立Stage安装和临时源码/APK按结束分支清理，生产应用及数据保持。

独立包com.zkwz.spatialstudio.volumeprobe由本机CLI的volumetric模板创建，未打开Stage；一个系统容器内只有GPU平面、AttachmentPanel正文及圆柄三个子实体。manifest明确style=2、defaultsize=1.8x1.2x0.6、unit=meters、WorldScale.Fixed、隐藏体积底座；内部父组原点为(0,0,0)。通过公开convertPosition从View局部角点转换到米制SpatialView坐标，实测半宽0.9、半高约0.6、半深约0.3，不能将这些局部尺寸当成全部世界缩放/光学尺寸的证明。

最终Volumetric Debug APK SHA-256为ba5c57d4f4930ed2e086e405b095ab8c99f8039d49ac9a716fd6724867a98dd8，安装及冷启动成功。SDK正式context.getSelfSpaceState()返回SHARED_SPACE；GPU日志vendor=Qualcomm、renderer=Adreno(TM)840，首帧eglSwapBuffers=true。1920×1080有效空间FOV实际显示模型平面、正文及底部圆柄，同时显示原有PICO串流窗口，证明模型呈现时没有强制进入Full Space；没有通过shell启动其它应用或用特权任务重排代替普通用户操作。

平面由1280×720 SurfaceRenderTexture、VideoMaterial与VideoComponent组成，producer用GLES直接绘制角标及随点击更新的标记，无CPU像素上传；首个Stage已验证点击后提交新GPU帧，Volumetric的首帧和同一路径显示已验。600×320dp附件只对UI实体统一缩放到目标范围，避免默认字号过小。纯模型网格与附件的getVisualBounds联合查询在本轮只返回圆柄0.07m尺寸，不能作为视频平面或UI的完整包围盒；后续吸附/裁剪需要按真实内容范围定义几何证据。

Volumetric的局部左移0.15米与归位通过Debug回调检查，模式始终为SHARED_SPACE；这不代表移动系统外层容器。圆柄拖动期已接LookAtComponent.setViewerAsTarget并保持Y向上，结束移除该组件并尝试保留最后姿态；本轮程序化开始/移动/结束时Kotlin回读yaw仍为0，尚不能证明实际旋转或最终姿态冻结。真实鼠标的Volumetric点击、拖动朝向、裁剪边界以及其它应用同时可操作仍待用户确认，不能沿用Stage的确认覆盖新容器，也不能把LookAt接口调用成功写为PICO窗口行为等价。

本轮预算为先前单Stage场景及一次字号修正重开，随后按用户新要求关闭Stage并创建一个Volumetric；没有批量探针、多Linux窗口或生产仪器矩阵。Volumetric实际仍显示外层系统底部按钮，用户明确否决；一个大容器容纳多个平面的结构只核对文档，仍有整个工作区的系统按钮，没有追加该多模型实验。两个独立实验安装及临时源码/APK均已清理，本轮自有设备端PNG已精确删除，不入库用户画面。没有转为生产实现。

本轮所有设备操作通过scripts/adb-linux.sh：使用install安装独立Debug、am start启动自己的LaunchActivity、DUMP保护的content call读取getSelfSpaceState和调用隔离回调、按标签读取INFO日志，screencap --spatial --size 1920x1080取证。结束仅force-stop/uninstall本轮独立包及删除自有截图，不操作其它应用。原复现安装已经清理，不能继续调用旧包名冒充可运行入口；重新实验须用同版CLI模板重建并重新限定范围。


当前配置、构建、安装及后续实验统一使用Debug APK和本地testing来源；未获用户当轮明确要求，不进入Android Release专项或交接换装命令。已有用户明确安排且实际执行过的Release事实保持其原验证范围。

> 实现基线：单 APK、离线 rootfs/overlay、单 PRoot/Smithay。真机证据须按软件版本和固件使用。

---

[前篇：模型窗口实验与 Linux 内容（1）](prototype.md)
