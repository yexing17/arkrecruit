#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
把参考项目的 operators.xml 转成 core 模块回归测试用的固定快照夹具。

为什么测试用固定快照而不是最新 MAA 数据：
  公招池会随版本扩员，新干员可能拉低某些标签组合的必出星级，
  导致 AlgoTest 的历史期望失效 —— 那是「数据变了」而不是「算法错了」。
  回归测试钉死一个快照，期望才稳定。最新数据的正确性由
  DataIntegrityTest（只断言不变量，不断言具体星级）单独覆盖。

用法：
    python3 tools/make_fixture.py <operators.xml> <out.json>
"""
import json
import re
import sys
from pathlib import Path


def main():
    if len(sys.argv) != 3:
        print("usage: make_fixture.py <operators.xml> <out.json>", file=sys.stderr)
        sys.exit(2)
    xml = Path(sys.argv[1]).read_text(encoding="utf-8")
    ops = []
    for line in re.findall(r"<item>([^<]+)</item>", xml):
        parts = line.split("|")
        if len(parts) < 3:
            continue
        name, rarity, tags = parts[0].strip(), int(parts[1].strip()), parts[2].strip()
        ops.append({
            "name": name,
            "rarity": rarity,
            "tags": sorted(t for t in tags.split(",") if t),
        })
    if len(ops) < 100:
        print(f"ERROR: 只解析到 {len(ops)} 条，疑似输入不对", file=sys.stderr)
        sys.exit(1)
    out = {
        "version": 1,
        "server": "cn",
        "source": "pinned fixture: TttMc/arknights-recruit-helper res/values/operators.xml",
        "updatedAt": "fixture",
        "sha256": "fixture",
        "operators": ops,
    }
    Path(sys.argv[2]).parent.mkdir(parents=True, exist_ok=True)
    Path(sys.argv[2]).write_text(
        json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(f"OK: {len(ops)} 条写入 {sys.argv[2]}")


if __name__ == "__main__":
    main()
