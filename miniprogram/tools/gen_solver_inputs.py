#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成求解差分输入。

- solver.inputs.txt：与 tools/difftest/run_difftest.sh 同一口径（全部 1/2/3 组合 +
  300 组随机 5 标签 + 100 组随机 4 标签 + 边界），覆盖 analyze 的算法结果。
- solver.extra.inputs.txt：代表性输入，golden 里额外记录 advice / summaryLine /
  countText / render 的 base64，覆盖文本格式化。

用法：python3 gen_solver_inputs.py <out_dir>
"""
import itertools
import json
import random
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[2]
tags = json.loads((root / "data" / "tags.json").read_text(encoding="utf-8"))["validTags"]

out = []
for k in (1, 2, 3):
    for c in itertools.combinations(tags, k):
        out.append(",".join(c))

random.seed(42)
for _ in range(300):
    out.append(",".join(random.sample(tags, 5)))
for _ in range(100):
    out.append(",".join(random.sample(tags, 4)))

out.append("爆发,不存在的标签,控场")
out.append("爆发,爆发,爆发")
out.append("输出,,近战位")

extra = list(tags) + [
    "高级资深干员,输出",
    "资深干员,治疗",
    "支援机械,近卫干员",
    "支援机械",
    "新手,治疗",
    "新手",
    "爆发,特种干员",
    "控场,减速",
    "召唤,辅助干员",
    "位移,特种干员",
    "费用回复,先锋干员",
    "输出,生存,群攻",
    "防护,重装干员",
    "治疗,医疗干员,远程位",
    "近战位,输出,生存",
    "远程位,狙击干员,群攻",
    "减速,辅助干员,远程位",
    "削弱,术师干员,远程位",
    "快速复活,特种干员,近战位",
    "元素,术师干员",
    "支援,医疗干员,治疗",
    "高级资深干员,资深干员",
    "高级资深干员,支援机械",
    "资深干员,支援机械",
    "爆发,控场",
    "生存,输出,防护",
    "群攻,狙击干员",
    "召唤,减速,辅助干员",
    "位移,快速复活,特种干员",
    "不存在的标签",
    "",
    "输出,,近战位",
    "爆发,爆发",
]

out_dir = Path(sys.argv[1])
out_dir.mkdir(parents=True, exist_ok=True)
(out_dir / "solver.inputs.txt").write_text("\n".join(out) + "\n", encoding="utf-8")
(out_dir / "solver.extra.inputs.txt").write_text("\n".join(extra) + "\n", encoding="utf-8")
print(f"solver inputs={len(out)} extra={len(extra)}", file=sys.stderr)
