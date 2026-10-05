#!/usr/bin/env python3
"""有界检查imv鼠标分支与浮点缩放接口；上游新增灵敏度配置时要求重新评估。"""
import argparse
from pathlib import Path
import re
import subprocess


def check(source, patch=None):
    files = {}
    for name in ['src/imv.c', 'src/viewport.c', 'src/viewport.h', 'doc/imv.5.txt']:
        p = source / name
        if p.stat().st_size > 256 * 1024:
            raise ValueError('关键源码大小超出检查范围')
        files[name] = p.read_text()
    manual = files['doc/imv.5.txt'].lower()
    if re.search(r'(scroll|wheel)[_ -]*(sensitivity|speed|factor|step)', manual):
        raise ValueError('上游出现滚轮配置，需判断是否可取消补丁')
    body = files['src/imv.c']
    begin = body.index('case IMV_EVENT_MOUSE_SCROLL:')
    end = body.index('case ', begin + len('case IMV_EVENT_MOUSE_SCROLL:'))
    mouse = body[begin:end]
    if 'pow(1.04, -e->data.mouse_scroll.dy * 0.05)' in mouse:
        state = 'patched'
    elif re.search(r'imv_viewport_zoom\(imv->view, imv->current_image, IMV_ZOOM_MOUSE,\s*x, y, -e->data.mouse_scroll.dy\);', mouse):
        state = 'applicable'
    else:
        raise ValueError('鼠标消费分支已改变，需重新评估补丁')
    if 'double scale_factor' not in files['src/viewport.h'] or 'pow(1.04, amount)' not in files['src/viewport.c']:
        raise ValueError('缩放接口或算法改变，需重新评估')
    if patch:
        subprocess.run(['git', '-C', str(source), 'apply', '--check'] +
                       (['--reverse'] if state == 'patched' else []) + [str(patch.resolve())], check=True)
    return state


if __name__ == '__main__':
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('source', type=Path)
    p.add_argument('--patch', type=Path)
    args = p.parse_args()
    print(check(args.source, args.patch))
