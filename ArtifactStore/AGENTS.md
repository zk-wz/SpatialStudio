# 开发者制品共享支线

- 独立于 AppCenterServer 和 Android，负责经授权的候选制品上传、清单登记和缓存同步。
- 用户指定的公网 endpoint 可入共享 config；密钥仅在 gitignored tmp，证书公钥可跟踪。
- media-manifest.json 是唯一介质文档；MEDIA.md 派生；大包不能入 Git。
- 上传 hash 校验和同步成功不代表应用已审核；发布仍经 AppCenterServer 准入。
- 不调用设备、自动安装、云端构建或应用发布；不持有包签名私钥。
- docs/TODO.md 为支线唯一清单；按共享 TODO skill 更新真实证据。
