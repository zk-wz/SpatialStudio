# 应用级工具任务

- 只持有环境准备、内部会话停止及应用重启的确认令牌、运行状态和结果；实际操作由既有服务执行。
- Application scope + IO dispatcher；UI 只观察快照并显式发起操作，不用页面 coroutine scope。
- 每类任务单飞，迟到完成按 token 校验；离开页面不取消任务，进程重建不自动重放操作。
- 不承担包事务、guest 启动、窗口身份或渲染，不把异常正文作为状态/日志。产品 UI 的失败反馈应支持重试。

- rootfs 安装走 RootfsInstallWorkflow：确认前不做资产/文件操作，request token 拒绝迟到
  确认和取消。仅显式 confirm 执行安装；安装成功后的目录刷新失败单列 REFRESH_FAILED，
  retryRefresh 绝不重发安装。异常不假定安装未发生，进程重启不重放确认/安装。

- EnvironmentRecoveryWorkflow仅在对应初始化或环境准备任务失败后接受清理请求；两次确认及输入指定文字必须绑定本次失败请求号，最终确认时以RESETTING状态排除重试竞争。取消、迟到、重复确认及进程重建不得触发删除；完整清理由组合根注入Android系统接口执行，不能在UI递归删除文件或从日志推断成功。系统接受清理请求不代表删除完成，清理后由用户重新打开应用进入首次安装。

- SessionStopWorkflow 的确认无副作用；批量正常 close 只处理当时快照，不能自动等待后停止或关闭后来出现的保存对话框。再次显式确认才请求停止；当前窗口与独占停止准入内的复查都必须为空。取消不能撤回已发 close，异常/包忙/退出未确认均需重新确认；Application 重建不重放。

- ApplicationRestartWorkflow只持有“所有工作已保存”的一次性确认、单飞及结果，不杀进程或调用窗口SDK；实际维护/停止/重开由StoreController和既有服务执行。取消/迟到/重复确认不执行重启，失败必须重新确认，进程重建不重放；app_restart只记录固定结果和请求号。

rootfs提取成功后还须经过PREPARING完成默认应用，再刷新目录；PREPARE_FAILED只能重试准备，不重发rootfs安装。已有READY树在Application启动时补齐该一次性准备；完成标记保留用户后续软件选择。首次引导以整个工作流成功为就绪，不能只据rootfs READY提前完成。

初始化聚合进度属于本次工作流，真实文件系统状态仍由RootfsManager拥有。报告器按请求绑定，失败不完成当前段，关闭后拒绝迟到事件；PREPARE_FAILED重试只跳过镜像/原子初始供给，REFRESH_FAILED重试保留成功分段且只执行刷新。通用补丁更新必须另有显式确认，不能由prepareExisting冒充。
