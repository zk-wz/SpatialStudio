# APK手势参考集

`reference-v1.jsonl` 是用户明确授权固化的识别输入，首行是schema、参考revision和已回放的22项初始参数，其余每行一例。首版包含2026-11-17当前右手LEFT/RIGHT/UP/DOWN各4例，共16条完整视野正例，以及schema4/10的两段完整右手无意图会话（约166.720秒、80.942秒）。正例保留真实RIGHT身份，不镜像成LEFT；两手可共享这组参数先验，左手效果需真实左手个人数据确认。

格式复用个人轨迹的九项帧：观察时间、SDK采样时间、掌心、观察者右轴、掌面倾角、SDK捏合强度、拇食分离比、后三指伸展比、头部局部掌心位置。direction=null为无意图，整段任意四方向事件均计误触。个人文件仍必须有合法方向；引用数据不写入个人八组，页面与持久匹配计数仅反映个人记录。首版两段负例缺头部位置，view_required=false，不补造视野证据；schema4的伸展比未知，schema10仅由完全相同hand/sample_ns对应的原关节点经生产HandFingerShape派生。

已去掉原UUID、机器/路径、绝对运行时间和全局掌心平移原点，保留相对时间、真实右轴和实际头部局部位置。case ID的内容摘要仅用于开发合并去重，不是运行验证/签名门槛。source_schema/evidence保留证据范围；旧日志没有完整recorded_model时用空数组表示，运行解码的基础参数仅供字段占位，不伪造原录制模型或用于负例参数起点。

开发合并入口为根目录`scripts/import-hand-gesture-reference.py`，在已编译生产识别类后显式运行。初始导入使用`--positive-profiles 项目内归档.tar --negative-traces 项目内诊断.tar --default-model 已完整回放的参数.json --revision 1 --output SpatialStudio/spatial-window-host/src/main/resources/hand-gesture/reference-v1.jsonl`；未来追加负例使用`--append 现有参考.jsonl --negative-traces 新归档.tar --revision 新版本 --output 输出.jsonl`。重复输入按规范化内容去重，不截断负例或重置成小片段；工具不操作设备、不下载或上传数据。资源文件名保持，内容revision变化使应用重新联合拟合，个人文件/启用保持。参数改变后需再次主机回放有效正例与负例，并构建/仅安装交用户测试；不声称有限搜索得到全局最优。

实现与数据来源、回放成绩和证据边界以根目录`docs/design/HAND-GESTURE-CONTROL.md`第17节、`docs/progress/HAND-GESTURE-REFERENCE-PLAN.md`及`docs/research/HAND-GESTURE-TRACE-ANALYSIS.md`第25节为准。
