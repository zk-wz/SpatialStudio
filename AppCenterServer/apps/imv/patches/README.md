# imv 鼠标缩放灵敏度

## 0001-wheel-sensitivity.patch

目标：鼠标滚轮缩放灵敏度为上游默认的0.05，允许小幅输入连续改变比例。当前原生
Wayland输入距离直接用作`1.04^amount`的指数，反控鼠标较大的距离会产生过大缩放。
仅修改`src/imv.c`的`IMV_EVENT_MOUSE_SCROLL`分支：通过浮点缩放接口调用
`pow(1.04, -dy * 0.05)`，避免先转整数丢失小幅输入。键盘zoom、拖动和宿主公共输入保持
各自契约；0.05是本测试配方的统一灵敏度，不检测或猜测鼠标来源。

上游版本：5.0.1。适用检查只读取`src/imv.c`的鼠标事件分支、`src/viewport.c/.h`的缩放
接口与`doc/imv.5.txt`相关配置。若上游增加可用的滚轮灵敏度配置，优先采用配置并移除
此补丁；若分支/接口漂移，检查失败，agent按本理由做最小读取并重新生成补丁。
检查通过证明结构及补丁适用，实际鼠标舒适度仍需头显复测。

```bash
python3 AppCenterServer/apps/imv/check-source.py AppCenterServer/apps/imv/workspace/5.0.1/source
git -C AppCenterServer/apps/imv/workspace/5.0.1/source apply --check <补丁绝对路径>
git -C AppCenterServer/apps/imv/workspace/5.0.1/source apply <补丁绝对路径>
```

每个版本文件固定对应补丁SHA-256。维护已发布版本时提升包修订；不能覆盖现有制品。
依据：[imv5.0.1源码](https://git.sr.ht/~exec64/imv/tree/v5.0.1/item/src/imv.c)。
