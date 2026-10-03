"""真实临时 Markdown 语料验证状态、证据和跨项目依赖，不固定计划措辞。"""
from pathlib import Path
import tempfile
import unittest

from check_todos import check


def task(identity, state="待办", dependency="—", evidence="—", checked=False):
    return (f"- [{'x' if checked else ' '}] `{identity}` 一个功能\n"
            f"  - 状态：{state}\n  - 优先级：P0\n  - 依赖：{dependency}\n"
            f"  - 验收：可复现功能通过。\n  - 进展：2026-10-03｜具体结果。\n"
            f"  - 证据：{evidence}\n")


class ChecklistTests(unittest.TestCase):
    def setUp(self):
        repo = Path(__file__).resolve().parents[4]
        scratch = repo / "tmp/todo-skill-tests"
        scratch.mkdir(parents=True, exist_ok=True)
        self.temp = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.client = self.root / "docs/progress/phases/phase-6.1.md"
        self.server = self.root / "AppCenterServer/docs/TODO.md"
        self.client.parent.mkdir(parents=True)
        self.server.parent.mkdir(parents=True)
        self.artifacts = self.root / "ArtifactStore/docs/TODO.md"
        self.artifacts.parent.mkdir(parents=True)
        self.artifacts.write_text("# 制品\n\n> 阶段状态：进行中\n\n" + task("ART-S0-001"))
        self.proof = self.root / "docs/proof.md"
        self.proof.write_text("公开的实验结论")

    def write(self, client, server=None, state="进行中"):
        self.client.write_text(f"# 阶段\n\n> 阶段状态：{state}\n\n" + client)
        self.server.write_text("# 服务\n\n> 阶段状态：进行中\n\n" +
                               (server or task("SRV-A0-001")))

    def errors(self):
        return "\n".join(check(self.root)[0])

    def test_cross_project_valid_dependency(self):
        self.write(task("P6.1-001", dependency="SRV-A0-001"))
        self.assertEqual(check(self.root), ([], 3))

    def test_artifact_branch_dependency_and_missing_list(self):
        self.write(task("P6.1-001", dependency="ART-S0-001"))
        self.assertEqual(check(self.root), ([], 3))
        self.artifacts.unlink()
        self.assertIn("缺少清单", self.errors())

    def test_duplicate_identity_in_another_project(self):
        self.write(task("P6.1-001"), task("P6.1-001"))
        self.assertIn("重复 ID", self.errors())

    def test_completion_requires_matching_checkbox_and_evidence(self):
        self.write(task("P6.1-001", state="已完成"))
        self.assertIn("勾选与状态不一致", self.errors())
        self.assertIn("缺少证据链接", self.errors())

    def test_completion_with_real_persistent_evidence(self):
        self.write(task("P6.1-001", state="已完成", checked=True,
                        evidence="[实验](../../proof.md)"), state="已完成")
        self.assertEqual(check(self.root), ([], 3))

    def test_broken_and_temporary_evidence_rejected(self):
        self.write(task("P6.1-001", state="已完成", checked=True,
                        evidence="[实验](../../missing.md)"))
        self.assertIn("证据链接不存在", self.errors())
        (self.root / "tmp").mkdir()
        (self.root / "tmp/proof.md").write_text("临时结果")
        self.write(task("P6.1-001", state="已完成", checked=True,
                        evidence="[临时](../../../tmp/proof.md)"))
        self.assertIn("不能作为永久完成证据", self.errors())

    def test_finished_task_cannot_skip_execution_dependency(self):
        self.write(task("P6.1-001", state="已完成", checked=True,
                        dependency="SRV-A0-001", evidence="[实验](../../proof.md)"))
        self.assertIn("执行依赖尚未完成", self.errors())

    def test_unknown_dependency_and_cross_project_cycle(self):
        self.write(task("P6.1-001", dependency="SRV-A0-999"))
        self.assertIn("未知依赖", self.errors())
        self.write(task("P6.1-001", dependency="SRV-A0-001"),
                   task("SRV-A0-001", dependency="P6.1-001"))
        self.assertIn("依赖循环", self.errors())

    def test_closed_stage_cannot_hide_deferred_task(self):
        self.write(task("P6.1-001", state="延期"), state="已完成")
        self.assertIn("阶段已完成但条目未完成", self.errors())

    def test_missing_field_and_date_rejected(self):
        self.write(task("P6.1-001").replace("  - 验收：可复现功能通过。\n", ""))
        self.assertIn("缺少 验收", self.errors())
        self.write(task("P6.1-001", state="已完成", checked=True,
                        evidence="[实验](../../proof.md)").replace("2026-10-03", "今日"))
        self.assertIn("缺少日期", self.errors())


if __name__ == "__main__":
    unittest.main()
