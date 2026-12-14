#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成纠错差分输入 + 标签表 + 别名表。

在 tools/difftest/gen_corrector_inputs.py 的变异基础上，补上 tags.json 的
ocrAliases（原 348 组用例用空别名表构造，从未覆盖别名路径）以及
hasExactLine / extractTagsFromWholeText 需要的多行样本。

用法：python3 gen_corrector_inputs.py <out_dir>
写出 corrector.inputs.txt / validtags.txt / aliases.tsv（均为 UTF-8，⏎ 表示换行）。
"""
import json
import random
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[2]
tags_file = json.loads((root / "data" / "tags.json").read_text(encoding="utf-8"))
TAGS = tags_file["validTags"]
ALIASES = tags_file.get("ocrAliases", {})

CONFUSE = {
    "械": "槭", "移": "栘", "位": "佗", "复": "夏", "速": "遡", "援": "揾", "深": "探",
    "资": "姿", "费": "赞", "干": "千", "员": "元", "术": "朮", "重": "垂", "装": "裝",
    "卫": "衛", "锋": "鋒", "狙": "阻", "控": "空", "场": "場", "群": "羣", "攻": "功",
}

out = []
random.seed(7)
for tag in TAGS:
    out.append(tag)
    out.append(" " + tag + " ")
    out.append("（" + tag + "）")
    for i in range(len(tag)):
        if len(tag) >= 2:
            out.append(tag[:i] + tag[i + 1:])
    for i, ch in enumerate(tag):
        if ch in CONFUSE:
            out.append(tag[:i] + CONFUSE[ch] + tag[i + 1:])
    for cut in range(2, len(tag)):
        out.append(tag[:cut])
    for cut in range(2, len(tag)):
        out.append(tag[len(tag) - cut:])
    for _ in range(2):
        i = random.randrange(len(tag))
        bogus = random.choice("的一是了我不人在他有这个上们")
        out.append(tag[:i] + bogus + tag[i + 1:])
    other = random.choice(TAGS)
    out.append(tag + other)

pairs = random.sample(TAGS, 10)
for i in range(0, 10, 2):
    out.append(pairs[i] + "⏎" + pairs[i + 1])
    out.append("近战⏎位移")
    out.append("资深⏎干员")

out += ["干员", "资深", "近战", "远程", "医疗", "辅助", "费用", "快速", "支援", "高", "高級",
        "高级资深", "资深干", "级资深干员", "", " ", "123", "招募", "公开招募", "开始招募",
        "职业需求", "位移位移", "元素元素", "新", "新干员", "手", "a", "abc", "★", "干员干员"]

# 别名表：每条错字形态原样、加空白、加括号；以及和别的标签跨行
alias_forms = []
for tag, forms in ALIASES.items():
    for form in forms:
        alias_forms.append((tag, form))
for tag, form in alias_forms:
    out.append(form)
    out.append(" " + form + " ")
    out.append("（" + form + "）")
other_pick = random.Random(11)
for tag, form in alias_forms:
    out.append(form + "⏎" + other_pick.choice(TAGS))

# Kotlin 清洗类 = [\s\u00a0]：NBSP 应被剥除，U+3000 不应被剥除。
# 这几条让 golden 真正覆盖 NBSP 语义，避免 TS 用纯 ASCII 字符类也能全绿。
out += [
    "\u00a0位移\u00a0",
    "\u00a0近卫干员\u00a0",
    "\u00a0辅助干员\u00a0",
    "\u00a0支援机械\u00a0",
    "近卫\u00a0干员",
    "辅\u00a0助",
    "\u00a0支援机槭\u00a0",
    "近卫\u3000干员",
    "辅助\u3000",
]

# hasExactLine：一行精确、另一行需要纠错；以及行内嵌精确标签
out += [
    "近战⏎远程位",
    "远程⏎近战位",
    "资深⏎干员",
    "近卫干员 远程位",
    "输出输出",
    "支援机械⏎支援",
    "高级资深干员⏎资深干员",
]

out = list(dict.fromkeys(out))

out_dir = Path(sys.argv[1])
out_dir.mkdir(parents=True, exist_ok=True)
(out_dir / "corrector.inputs.txt").write_text("\n".join(out) + "\n", encoding="utf-8")

(out_dir / "validtags.txt").write_text("\n".join(TAGS) + "\n", encoding="utf-8")

seen_forms = {}
rows = []
for tag, forms in ALIASES.items():
    for form in forms:
        if form in seen_forms and seen_forms[form] != tag:
            raise SystemExit(f"别名同时映射到多个标签: {form!r} -> {seen_forms[form]!r}/{tag!r}")
        seen_forms[form] = tag
        if "\t" in form or "\n" in form:
            raise SystemExit(f"别名含制表符/换行: {form!r}")
        rows.append(f"{form}\t{tag}")
(out_dir / "aliases.tsv").write_text("\n".join(rows) + "\n", encoding="utf-8")

print(f"inputs={len(out)} aliases={len(rows)}", file=sys.stderr)
