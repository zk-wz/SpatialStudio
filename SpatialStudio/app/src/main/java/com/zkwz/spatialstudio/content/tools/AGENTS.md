# 应用级工具任务

- 仅持有媒体扫描、基准部署、诊断导出、rootfs 安装、会话只读检查及停止确认的运行中/结果/失败状态；实际操作仍由既有服务执行。
- Application scope + IO dispatcher；UI 只观察快照并显式发起操作，不用页面 coroutine scope。
- 每类任务单飞，迟到完成按 token 校验；离开页面不取消任务，应用重启不自动重放导出/部署。
- 不承担包事务、guest 启动、窗口身份或渲染，不把异常正文作为状态/日志。产品 UI 的失败反馈应支持重试。

- rootfs 安装走 RootfsInstallWorkflow：确认前不做资产/文件操作，request token 拒绝迟到
  确认和取消。仅显式 confirm 执行安装；安装成功后的目录刷新失败单列 REFRESH_FAILED，
  retryRefresh 绝不重发安装。异常不假定安装未发生，进程重启不重放确认/安装。

- sessionInspection 只调用 supervisor.inspectMaintenance，保存上次观察结果；实时维护
  计数仍观察 supervisor.maintenanceState。检查不重发供给或自动停止，UI 不把历史观察
  当成当前状态。

- SessionStopWorkflow 的确认无副作用；批量正常 close 只处理当时快照，不能自动等待后停止或关闭后来出现的保存对话框。再次显式确认才请求停止；当前窗口与独占停止准入内的复查都必须为空。取消不能撤回已发 close，异常/包忙/退出未确认均需重新确认；Application 重建不重放。
