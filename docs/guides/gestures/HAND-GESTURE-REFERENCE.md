# APK手势参考集

[手势采集与模型维护](README.md)

2026-11-18退役说明：用户已明确清除旧手势模型与轨迹，本文保留历史实现/验证事实；资源、旧导入/训练工具已移除，不再执行下文命令。当前仅右手采集及新存储协议见[采集指南](RIGHT-HAND-GESTURE-CAPTURE.md)，不得恢复历史样本或权重。

`reference-v1.jsonl` 是用户明确授权固化的识别输入，首行是schema、参考revision和已回放的22项初始参数，其余每行一例。首版包含2026-11-17当前右手LEFT/RIGHT/UP/DOWN各4例，共16条完整视野正例，以及schema4/10的两段完整右手无意图会话（约166.720秒、80.942秒）。正例保留真实RIGHT身份，不镜像成LEFT；两手可共享这组参数先验，左手效果需真实左手个人数据确认。

格式复用个人轨迹的九项帧：观察时间、SDK采样时间、掌心、观察者右轴、掌面倾角、SDK捏合强度、拇食分离比、后三指伸展比、头部局部掌心位置。direction=null为无意图，整段任意四方向事件均计误触。个人文件仍必须有合法方向；引用数据不写入个人八组，页面与持久匹配计数仅反映个人记录。首版两段负例缺头部位置，view_required=false，不补造视野证据；schema4的伸展比未知，schema10仅由完全相同hand/sample_ns对应的原关节点经生产HandFingerShape派生。

已去掉原UUID、机器/路径、绝对运行时间和全局掌心平移原点，保留相对时间、真实右轴和实际头部局部位置。case ID的内容摘要仅用于开发合并去重，不是运行验证/签名门槛。source_schema/evidence保留证据范围；旧日志没有完整recorded_model时用空数组表示，运行解码的基础参数仅供字段占位，不伪造原录制模型或用于负例参数起点。

开发合并入口为根目录`scripts/import-hand-gesture-reference.py`，在已编译生产识别类后显式运行。初始导入使用`--positive-profiles 项目内归档.tar --negative-traces 项目内诊断.tar --default-model 已完整回放的参数.json --revision 1 --output SpatialStudio/spatial-window-host/src/main/resources/hand-gesture/reference-v1.jsonl`；未来追加负例使用`--append 现有参考.jsonl --negative-traces 新归档.tar --revision 新版本 --output 输出.jsonl`。重复输入按规范化内容去重，不截断负例或重置成小片段；工具不操作设备、不下载或上传数据。资源文件名保持，内容revision变化使应用重新联合拟合，个人文件/启用保持。参数改变后需再次主机回放有效正例与负例，并构建/仅安装交用户测试；不声称有限搜索得到全局最优。

实现与数据来源、回放成绩和证据边界以根目录`docs/design/input/gestures/README.md`第17节、`docs/plans/gestures/HAND-GESTURE-REFERENCE-PLAN.md`及`docs/research/input/gestures/README.md`第25节为准。

2026-11-17左手适配后，逐例拟合按真实手别筛选内置参考；另一手参考通过资源里的预拟合模型提供初始值与参数偏好，不强制该手重现另一手的姿态。首版仍RIGHT16+2，LEFT没有内置例但全清后仍从资源先验起步，页面只计本手个人。将来获授权加入真实LEFT例后自动走同手联合路径；本轮用户LEFT16仅保留个人档案，没有自动复制进资源。详见控制设计§18。

## 左手训练模型

2026-11-17按用户要求使用全部当前LEFT44（10左/14右/10上/10下）训练left-sequence-v2，替代上一段v15仅资源先验路线。APK的left-model-v1.bin为数值权重，left-model-v1.json为特征、来源数量与默认参数；不把这44条个人原档作为reference-v1.jsonl条目，页面及个人清空仍只管理用户档案。已有RIGHT16+2参考内容保持。旧无意图可显式--include-disabled-hands导入真实关闭手流作为反事实运动对照，保留source_online_enabled，不能宣称该手当时在线误触。开发训练、按整条分组验证及制品格式见[左手模型维护](LEFT-HAND-GESTURE-MODEL.md)。

