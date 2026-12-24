"""校验应用问题不能误关、失去可追溯证据或违反摘要边界。"""
import importlib.util
from pathlib import Path
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "check_todos.py"
SPEC = importlib.util.spec_from_file_location("check_todos", SCRIPT)
CHECKER = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(CHECKER)


class ApplicationIssueValidationTest(unittest.TestCase):
    def setUp(self):
        project = SCRIPT.parents[1]
        (project / "tmp").mkdir(exist_ok=True)
        self.temp = tempfile.TemporaryDirectory(prefix="todo-check-", dir=project / "tmp")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        for directory in ("docs/work/apps", "docs/research", "AppCenterServer/docs/tasks", "tmp"):
            (self.root / directory).mkdir(parents=True)
        (self.root / "docs/research/proof.md").write_text("# 启动证据\n")
        (self.root / "tmp/proof.md").write_text("临时日志\n")
        (self.root / "AppCenterServer/docs/TODO.md").write_text("[协议](tasks/protocol.md)")
        (self.root / "AppCenterServer/docs/tasks/protocol.md").write_text(self.task("SRV-A0-001"))
        self.path = self.root / "docs/work/apps/media.md"

    def task(self, identity="P6.3-004"):
        return f"""> 专题状态：进行中

- [ ] `{identity}` 测试应用
  - 状态：进行中
  - 优先级：P1
  - 依赖：—
  - 验收：原故障复验通过。
  - 进展：2026-10-08｜已取得启动证据；根因待查。
  - 证据：[证据](../../research/proof.md)
"""

    def issue(self, identity="P6.3-004-I01", state="待定位", updated="2026-10-08",
              handling="待核对SRT信号传递", verification="未执行", evidence="—"):
        return (f"    | `{identity}` | {state} | {updated} | 问题：启动崩溃；"
                f"处理：{handling}；验证：{verification} | {evidence} |\n")

    def run_check(self, rows=None, task=None, header=None):
        table = "  - 问题记录：\n\n"
        table += header or "    | 编号 | 状态 | 更新 | 问题与处理 | 证据 |\n"
        table += "    |---|---|---|---|---|\n"
        self.path.write_text((task or self.task()) + table + (self.issue() if rows is None else rows))
        return CHECKER.check(self.root)[0]

    def test_unconfirmed_report_can_remain_open_without_proof(self):
        self.assertEqual([], self.run_check())

    def test_verified_fix_can_be_retained_under_unfinished_application(self):
        row = self.issue(state="已解决", handling="SRT修正信号传递", verification="原崩溃复验通过",
                         evidence="[证据](../../research/proof.md)")
        self.assertEqual([], self.run_check(row))

    def test_fix_without_reproduction_or_proof_cannot_close(self):
        self.assertTrue(self.run_check(self.issue(state="已解决", handling="已修改代码")))
        row = self.issue(state="已解决", handling="SRT修正信号传递", verification="待复验",
                         evidence="[证据](../../research/proof.md)")
        self.assertTrue(self.run_check(row))

    def test_closed_issue_requires_permanent_in_project_evidence(self):
        for evidence in ("[日志](../../../tmp/proof.md)", "[证据](../../research/missing.md)",
                         "[证据](../../../outside.md)"):
            with self.subTest(evidence=evidence):
                row = self.issue(state="已解决", handling="SRT修正信号传递", verification="原崩溃复验通过",
                                 evidence=evidence)
                self.assertTrue(self.run_check(row))

    def test_wrong_parent_duplicate_and_zero_number_are_rejected(self):
        self.assertTrue(self.run_check(self.issue(identity="P6.3-005-I01")))
        self.assertTrue(self.run_check(self.issue() + self.issue()))
        self.assertTrue(self.run_check(self.issue(identity="P6.3-004-I00")))

    def test_bad_state_calendar_date_and_header_are_rejected(self):
        self.assertTrue(self.run_check(self.issue(state="已跑通")))
        self.assertTrue(self.run_check(self.issue(updated="2026-02-30")))
        self.assertTrue(self.run_check(header="    | 编号 | 状态 | 更新 | 日志 | 证据 |\n"))

    def test_empty_issue_table_is_rejected(self):
        self.assertTrue(self.run_check(rows=""))

    def test_duplicate_tables_and_unknown_fields_are_rejected(self):
        duplicate = self.issue() + "\n  - 问题记录：\n\n"
        duplicate += "    | 编号 | 状态 | 更新 | 问题与处理 | 证据 |\n"
        duplicate += "    |---|---|---|---|---|\n" + self.issue()
        self.assertTrue(self.run_check(rows=duplicate))
        self.assertTrue(self.run_check(task=self.task() + "  - 历史：任意自定义字段\n"))

    def test_short_summary_boundaries_are_enforced(self):
        self.assertEqual([], self.run_check(self.issue(handling="修" * 48)))
        self.assertTrue(self.run_check(self.issue(handling="修" * 49)))
        long_progress = self.task().replace("已取得启动证据；根因待查。", "结" * 98 + "；未验")
        self.assertTrue(self.run_check(task=long_progress))

    def test_open_failure_cannot_coexist_with_completed_application(self):
        completed = self.task().replace("- [ ]", "- [x]").replace("状态：进行中", "状态：已完成")
        self.assertTrue(self.run_check(task=completed))

    def test_new_rules_preserve_tasks_without_application_issues(self):
        self.path.write_text(self.task())
        self.assertEqual(([], 2), CHECKER.check(self.root))


if __name__ == "__main__":
    unittest.main()
