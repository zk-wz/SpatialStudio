# 基准测试结果契约

在新增指标、修改报告格式、验证运行结果或决定成绩能否比较时读取本文件。

## 1. 每轮结果目录

当前 portable suite 每次运行必须创建独立目录：

```text
results/<run-id>/
├── environment.txt
├── raw/
├── metrics.tsv
├── summary.csv
└── summary.md
```

同内核/VM Gate 还应在 `tmp/benchmark-validation/<environment-id>/` 保存
`state.json` 或 `environment.json`，并把该验证 ID 记录到交付说明。若以后把验证 JSON 纳入 guest 结果目录，必须先升级 suite/schema 并同步 runner、report、文档和验证器。

结果目录不能覆盖既有 run。失败或中断的运行保留原始日志并显式标记失败，不重命名成成功目录。

## 2. 环境证据

`environment.txt` 至少包含：

- `suite_version`、profile、UTC 开始时间；
- uname/架构、CPU、内存和可用存储；
- 已安装 benchmark 工具版本；
- workload 需要的 renderer/driver/filesystem 等身份。

VM/容器验证 JSON 还应包含内核 release/base/config hash、page size、虚拟化类型、rootfs/guest-base hash、QEMU/container 版本、kernel status 和 `performanceComparable=false`。

环境字段缺失时相应比较结论为未证明，不能从文件名或人工描述补猜。

## 3. metrics.tsv

表头固定为：

```text
timestamp category target metric value unit direction status note
```

实际文件用 tab 分隔。要求：

- timestamp 是含时区的 ISO 8601；
- category/target 与注册项一致；
- metric 和 unit 非空、名称稳定；
- value 是有限数值；
- direction 只能是 `higher` 或 `lower`；
- status 只能是 `OK`、`SKIPPED`、`FAILED`；
- note 不含 tab/newline，记录 workload 和 fallback 身份；
- SKIPPED/FAILED 也保留一行机器可读指标。

`SKIPPED` 表示环境缺少声明能力且没有运行替代路径；`FAILED` 表示目标尝试运行但不满足正确性或执行契约。二者不能被 summary 抹平成 OK。

## 4. 原始输出与汇总

- 每个实际执行且产生 OK/FAILED 的 target 保存 `raw/<category>__<target>.log`；target 的额外 JSON/文本也只能放 raw。
- `summary.csv` 每个 metric group 保留 category、target、metric、unit、direction、status、samples、median、mean、min、max、note。
- `summary.md` 是人读视图，不是唯一证据；所有值应可由 metrics/raw 重建。
- 多次 sample 不删除异常样本。FAILED、fallback 和 thermal throttle 必须保留在状态或 note。

## 5. 有效性与可比较性

一次结果“格式有效”只表示文件和 schema 一致，不表示成绩可信。交付时分别判断：

- `formatValid`：文件、字段、数值和汇总一致；
- `workloadValid`：正确性断言、backend 和参数符合目标定义；
- `environmentValid`：达到声明的 V1/V2/V3/V4 层级；
- `performanceComparable`：环境和所有比较键相容，且不是 QEMU/PRoot/VM 模拟成绩。

至少匹配 suite、profile、source/tool、workload、线程、sample、I/O、分辨率、renderer/driver/winsys/present、环境类型后才能比较。真机与 VM、QEMU user-mode、不同文件系统或 fallback 结果不得放在同一性能排名中。

使用 `check-results.py` 验证格式。默认只要出现 FAILED 就返回失败；验证预期失败注入时显式使用 `--allow-failed`，并人工核对失败原因正是被注入的条件。
