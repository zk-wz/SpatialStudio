#!/usr/bin/env python3
"""检查客户端、应用审核与服务专题清单的状态和依赖；只读，不验证实验真实性。"""
import argparse
from datetime import date
from pathlib import Path
import re
import sys
from urllib.parse import unquote, urlsplit

ITEM = re.compile(r"^- \[([ x])\] `((?:P\d+(?:\.\d+)?|SRV-A\d+)-\d{3})` (.+)$")
ID = re.compile(r"(?:P\d+(?:\.\d+)?|SRV-A\d+)-\d{3}")
FIELD = re.compile(r"^  - (状态|优先级|依赖|验收|进展|证据)：(.*)$")
STATES = {"待办", "进行中", "阻塞", "已完成", "延期"}
ISSUE_HEADER = ["编号", "状态", "更新", "问题与处理", "证据"]
ISSUE_STATES = {"待定位", "处理中", "待验证", "已解决", "受限"}


def visible(text):
    return re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", text).replace("`", "")


def check_issues(root, record):
    errors, seen = [], set()
    where, fields = record["where"], record["fields"]
    if not record.get("issue_table"):
        return errors
    if not record.get("issues_header") or not record["issues"]:
        errors.append(f"{where} 问题表缺少固定表头或问题行")
    if not record.get("issues_separator"):
        errors.append(f"{where} 问题表缺少分隔行")
    if len(visible(fields.get("验收", ""))) > 100:
        errors.append(f"{where} 应用验收超过100字符")
    progress = fields.get("进展", "")
    progress_match = re.fullmatch(r"(\d{4}-\d{2}-\d{2})｜(.+；.+)", progress)
    if not progress_match:
        errors.append(f"{where} 应用进展必须为日期｜当前结果；剩余事项")
    elif len(visible(progress_match[2])) > 100:
        errors.append(f"{where} 应用进展正文超过100字符")
    if progress_match:
        try:
            date.fromisoformat(progress_match[1])
        except ValueError:
            errors.append(f"{where} 应用进展日期无效")
    for cells, issue_where in record["issues"]:
        identity, state, updated, summary, evidence = cells
        if not re.fullmatch(r"`" + re.escape(record["identity"]) + r"-I(?:0[1-9]|[1-9]\d)`", identity):
            errors.append(f"{issue_where} 问题编号必须属于当前应用并使用两位非零序号")
        if identity in seen:
            errors.append(f"{issue_where} 重复问题编号 {identity}")
        seen.add(identity)
        if state not in ISSUE_STATES:
            errors.append(f"{issue_where} 非法问题状态 {state}")
        try:
            if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", updated):
                raise ValueError
            date.fromisoformat(updated)
        except ValueError:
            errors.append(f"{issue_where} 问题更新日期无效")
        parts = re.fullmatch(r"问题：([^；]+)；处理：([^；]+)；验证：([^；]+)", summary)
        if not parts:
            errors.append(f"{issue_where} 摘要必须为问题：…；处理：…；验证：…")
        else:
            for name, value, limit in zip(("问题", "处理", "验证"), parts.groups(), (32, 48, 32)):
                if len(visible(value)) > limit:
                    errors.append(f"{issue_where} {name}超过{limit}字符")
            if state == "已解决" and (parts[2].rstrip("。") in {"未实施", "未修复", "待处理", "—"} or
                                       parts[3].rstrip("。") in {"未执行", "未验证", "未复验", "待验证", "待复验", "—"}):
                errors.append(f"{issue_where} 已解决但没有修复方法或复验结果")
        links = re.findall(r"\[[^\]]+\]\(([^)]+)\)", evidence)
        evidence_form = r"\[[^\]]+\]\([^)]+\)(?:；\[[^\]]+\]\([^)]+\))?"
        if (evidence != "—" and not re.fullmatch(evidence_form, evidence)) or (state == "已解决" and not links):
            errors.append(f"{issue_where} 证据须为最多两个链接，已解决不能填—")
        for link in links:
            parsed = urlsplit(link)
            if parsed.scheme in {"https", "http"}:
                continue
            target = (record["path"].parent / unquote(parsed.path)).resolve()
            if parsed.scheme or parsed.path.startswith("/") or not target.is_relative_to(root) or not target.is_file():
                errors.append(f"{issue_where} 问题证据不存在或越界")
            elif target.relative_to(root).parts[0] in {"tmp", "downloads", "tools"}:
                errors.append(f"{issue_where} 问题证据不能指向临时文件")
        if fields.get("状态") == "已完成" and state in {"待定位", "处理中", "待验证"}:
            errors.append(f"{issue_where} 未解决问题对应的应用不能保持已完成")
    return errors


def check(root):
    work = root / "docs/work"
    server = root / "AppCenterServer/docs"
    errors, records, sections = [], {}, []
    if not (server / "TODO.md").is_file():
        errors.append("缺少清单：AppCenterServer/docs/TODO.md")
    client_files = sorted(p for p in work.rglob("*.md") if p.name not in {"AGENTS.md", "README.md"})
    server_files = sorted((server / "tasks").glob("*.md"))
    if not server_files:
        errors.append("缺少清单：AppCenterServer/docs/tasks/")
    for path in client_files + server_files:
        if not path.is_file():
            errors.append(f"缺少清单：{path.relative_to(root)}")
            continue
        current, section = None, None
        count = 0
        for number, line in enumerate(path.read_text().splitlines(), 1):
            if line.startswith("#"):
                current = None
            if line.startswith("> 专题状态："):
                state = line.split("：", 1)[1].strip()
                if state not in {"未开始", "进行中", "已完成"}:
                    errors.append(f"{path.name}:{number} 非法专题状态")
                section = {"state": state, "ids": [], "where": f"{path.name}:{number}"}
                sections.append(section)
            match = ITEM.match(line)
            if match:
                count += 1
                mark, identity, title = match.groups()
                current = {"mark": mark, "title": title, "fields": {}, "identity": identity, "issues": [],
                           "where": f"{path.name}:{number}", "path": path}
                if identity in records:
                    errors.append(f"{current['where']} 重复 ID {identity}")
                else:
                    records[identity] = current
                if section is None:
                    errors.append(f"{current['where']} 缺少专题状态")
                else:
                    section["ids"].append(identity)
                continue
            if line.startswith("- [") and not match:
                errors.append(f"{path.name}:{number} 非法条目格式")
            if line == "  - 问题记录：":
                if current is None or path.parent != work / "apps":
                    errors.append(f"{path.name}:{number} 问题表必须属于逐款应用条目")
                elif current.get("issue_table"):
                    errors.append(f"{path.name}:{number} 重复问题表")
                else:
                    if len(current["fields"]) != 6:
                        errors.append(f"{path.name}:{number} 问题表必须放在六个主字段之后")
                    current["issue_table"] = True
                continue
            if current is not None and current.get("issue_table") and line.strip():
                issue_where = f"{path.name}:{number}"
                if not line.startswith("    |") or not line.endswith("|"):
                    errors.append(f"{issue_where} 问题记录必须为单行五列表格")
                    continue
                cells = [cell.strip() for cell in line.strip()[1:-1].split("|")]
                if cells == ISSUE_HEADER and not current.get("issues_header"):
                    current["issues_header"] = True
                elif current.get("issues_header") and not current.get("issues_separator") and len(cells) == 5 and all(
                        re.fullmatch(r":?-+:?", cell) for cell in cells):
                    current["issues_separator"] = True
                elif len(cells) != 5 or not current.get("issues_header") or not current.get("issues_separator"):
                    errors.append(f"{issue_where} 问题表必须使用固定表头、分隔行和五列")
                else:
                    current["issues"].append((cells, issue_where))
                continue
            field = FIELD.match(line)
            if field and current is not None:
                key, value = field.groups()
                if key in current["fields"]:
                    errors.append(f"{current['where']} 重复字段 {key}")
                current["fields"][key] = value.strip()
            elif current is not None and re.match(r"^  - [^：]+：", line):
                errors.append(f"{path.name}:{number} 未知主字段")
        if not count:
            errors.append(f"{path.name} 没有任务")
    graph = {}
    for identity, record in records.items():
        fields, where = record["fields"], record["where"]
        errors.extend(check_issues(root, record))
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
            errors.append(f"{section['where']} 专题已完成但条目未完成")
        if not section["ids"]:
            errors.append(f"{section['where']} 专题没有任务")
    return errors, len(records)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args()
    errors, count = check(args.root.resolve())
    for error in errors:
        print(error, file=sys.stderr)
    if errors:
        sys.exit(1)
    print(f"TODO 校验通过：{count} 项；ID、状态、字段、证据、依赖及应用问题记录一致。")
