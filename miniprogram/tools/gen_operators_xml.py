#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 data/operators.json 转成 KotlinDump 兼容的 XML（156 人上线数据）。

KotlinDump 原本读 _reference/res_values_operators.xml（160 人），本脚本让
Kotlin 侧 oracle 使用小程序实际发布的数据集，避免「golden 验证的是另一套数据」。
"""
import json
import sys
from pathlib import Path
from xml.sax.saxutils import escape

root = Path(__file__).resolve().parents[2]
data = json.loads((root / "data" / "operators.json").read_text(encoding="utf-8"))
ops = data["operators"]

seen = set()
for op in ops:
    name = op["name"]
    if name in seen:
        raise SystemExit(f"干员名重复: {name}")
    seen.add(name)
    if not op["tags"]:
        raise SystemExit(f"干员 {name} 没有标签")
    for field in (name, *op["tags"]):
        if "|" in field or "," in field or "<" in field or ">" in field:
            raise SystemExit(f"字段含分隔符，无法写入 XML: {field!r}")

sys.stdout.write("<data>\n")
for op in ops:
    row = f"{op['name']}|{op['rarity']}|{','.join(op['tags'])}"
    sys.stdout.write(f"  <item>{escape(row)}</item>\n")
sys.stdout.write("</data>\n")
