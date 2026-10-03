#!/usr/bin/env python3
"""检查唯一阶段清单的状态与依赖；不验证实验真实性。只读取文件。"""
import argparse
from pathlib import Path
import re
import sys
from urllib.parse import unquote, urlsplit

ITEM = re.compile(r"^- \[([ x])\] `((?:P\d+(?:\.\d+)?|SRV-A\d+|ART-S\d+)-\d{3})` (.+)$")
ID = re.compile(r"(?:P\d+(?:\.\d+)?|SRV-A\d+|ART-S\d+)-\d{3}")
FIELD = re.compile(r"^  - (状态|优先级|依赖|验收|进展|证据)：(.*)$")
STATES = {"待办", "进行中", "阻塞", "已完成", "延期", "取消"}


def check(root):
    files = sorted((root / "docs/progress/phases").glob("phase-*.md"))
    files.append(root / "AppCenterServer/docs/TODO.md")
    files.append(root / "ArtifactStore/docs/TODO.md")
    errors, records, sections = [], {}, []
    for path in files:
        if not path.is_file():
            errors.append(f"缺少清单：{path.relative_to(root)}")
            continue
        current, section = None, None
        count = 0
        for number, line in enumerate(path.read_text().splitlines(), 1):
            if line.startswith("#"):
                current = None
            if line.startswith("> 阶段状态："):
                state = line.split("：", 1)[1].strip()
                if state not in {"未开始", "进行中", "已完成"}:
                    errors.append(f"{path.name}:{number} 非法阶段状态")
                section = {"state": state, "ids": [], "where": f"{path.name}:{number}"}
                sections.append(section)
            match = ITEM.match(line)
            if match:
                count += 1
                mark, identity, title = match.groups()
                current = {"mark": mark, "title": title, "fields": {},
                           "where": f"{path.name}:{number}", "path": path}
                if identity in records:
                    errors.append(f"{current['where']} 重复 ID {identity}")
                else:
                    records[identity] = current
                if section is None:
                    errors.append(f"{current['where']} 缺少阶段状态")
                else:
                    section["ids"].append(identity)
                continue
            if line.startswith("- [") and not match:
                errors.append(f"{path.name}:{number} 非法条目格式")
            field = FIELD.match(line)
            if field and current is not None:
                key, value = field.groups()
                if key in current["fields"]:
                    errors.append(f"{current['where']} 重复字段 {key}")
                current["fields"][key] = value.strip()
        if not count:
            errors.append(f"{path.name} 没有任务")
    graph = {}
    for identity, record in records.items():
        fields, where = record["fields"], record["where"]
        for key in ("状态", "优先级", "依赖", "验收", "进展", "证据"):
            if not fields.get(key):
                errors.append(f"{where} 缺少 {key}")
        state = fields.get("状态")
        if state not in STATES:
            errors.append(f"{where} 非法状态 {state}")
        if (record["mark"] == "x") != (state == "已完成"):
            errors.append(f"{where} 勾选与状态不一致")
        if fields.get("优先级") not in {"P0", "P1", "P2"}:
            errors.append(f"{where} 非法优先级")
        if state == "已完成":
            evidence = fields.get("证据", "")
            links = re.findall(r"\[[^\]]+\]\(([^)]+)\)", evidence)
            if not links:
                errors.append(f"{where} 已完成但缺少证据链接")
            for link in links:
                parsed = urlsplit(link)
                if parsed.scheme in {"https", "http"}:
                    continue
                target = (record["path"].parent / unquote(parsed.path)).resolve()
                if parsed.scheme or not target.is_relative_to(root) or not target.is_file():
                    errors.append(f"{where} 证据链接不存在或越界")
                elif target.relative_to(root).parts[0] in {"tmp", "downloads", "tools"}:
                    errors.append(f"{where} 临时文件不能作为永久完成证据")
            if not re.search(r"\d{4}-\d{2}-\d{2}", fields.get("进展", "")):
                errors.append(f"{where} 已完成但缺少日期")
        dependency_text = fields.get("依赖", "—")
        dependencies = [] if dependency_text == "—" else dependency_text.split("、")
        graph[identity] = dependencies
        for dependency in dependencies:
            if not ID.fullmatch(dependency) or dependency not in records:
                errors.append(f"{where} 未知依赖 {dependency}")
            elif state == "已完成" and records[dependency]["fields"].get("状态") != "已完成":
                errors.append(f"{where} 已完成但执行依赖尚未完成 {dependency}")
    visited, active = set(), set()

    def visit(identity):
        if identity in active:
            errors.append(f"依赖循环：{identity}")
            return
        if identity in visited:
            return
        active.add(identity)
        for dependency in graph.get(identity, []):
            if dependency in records:
                visit(dependency)
        active.remove(identity)
        visited.add(identity)

    for identity in records:
        visit(identity)
    for section in sections:
        if section["state"] == "已完成" and any(
                records[i]["fields"].get("状态") != "已完成" for i in section["ids"]):
            errors.append(f"{section['where']} 阶段已完成但条目未完成")
        if not section["ids"]:
            errors.append(f"{section['where']} 阶段没有任务")
    return errors, len(records)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[4])
    args = parser.parse_args()
    errors, count = check(args.root.resolve())
    for error in errors:
        print(error, file=sys.stderr)
    if errors:
        sys.exit(1)
    print(f"TODO 校验通过：{count} 项；ID、状态、字段、证据与依赖结构一致。")
