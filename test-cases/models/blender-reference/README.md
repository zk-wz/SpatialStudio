# Blender简单参考模型

三个模型均来自[Khronos官方样例库](https://github.com/KhronosGroup/glTF-Sample-Assets/tree/edc7c9e67c639d230715049ee31f9a96a6babbbe)，采用[CC0-1.0](LICENSE-CC0-1.0.txt)许可。固定来源、原始大小、SHA-256及作者见[sources.json](sources.json)；原始GLB保持上游字节，贴图全部内嵌，无外部下载依赖。

|文件名|内容|三角形|原始GLB大小|作者|
|---|---|---|---|---|
|BoxVertexColors|顶点着色方块|12|1,924字节|Marco Hutter，2023|
|Avocado|带果核的半个牛油果，基础色、法线与材质贴图|682|8,110,040字节|Microsoft，2017|
|BarramundiFish|带贴图的鱼|3,864|12,488,144字节|Microsoft，2017|

## 在Blender查看

真机Linux目录为`/home/spatialdesktop/SpatialStudioTestCases/models/blender-reference/`。用“文件 → 打开”选择同名`.blend`，例如`Avocado.blend`；保存当前作品后再打开另一个案例。文件已居中、统一展示尺寸并设置材质预览，滚轮缩放，中键旋转视角；看不到贴图时可用`Z`菜单选择“材质预览”。

也可通过“文件 → 导入 → glTF 2.0”选择原始`.glb`，见[Blender导入说明](https://docs.blender.org/manual/en/5.1/addons/import_export/scene_gltf2.html)。原始文件保留原尺寸和场景；导入前先删除默认方块或在空场景导入，避免遮挡。

## 准备与上传

按[测试集说明](../../../docs/guides/TEST-CASES.md)生成原始文件；只补充本目录时同步新增小文件并按`.remote-files`下载核验，无需清空已有生成目录。GLB大文件及派生`.blend`只留在被忽略的生成目录，不纳入Git。

派生文件由本目录脚本用Blender5.2.2 LTS离线导入生成，不是上游提供的原生工程。脚本保留网格、贴图和材质，以父对象统一居中缩放，增加相机和区域光，内嵌全部贴图；保存后重新打开并检查网格及贴图。已有同名`.blend`会拒绝覆盖，先保存需要保留的编辑结果。

```bash
blender --background --factory-startup --disable-autoexec --python-exit-code 1 --python SpatialStudioTestCases/models/blender-reference/prepare.py -- SpatialStudioTestCases/models/blender-reference
./scripts/push-test-case-linux.sh device diff
```

生成回执`prepared.json`记录Blender版本、派生文件大小、SHA-256与贴图数量。上传后逐文件核对设备SHA-256；模型准备和文件部署不代表真机Blender运行、GPU或材质显示已验证。
