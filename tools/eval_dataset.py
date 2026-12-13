#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
离线识别准确率评测（脚手架 —— M2 阶段启用）。

用途：对一批「公招界面照片/截图」批量跑识别流水线，统计准确率指标。
照片集要求见文末 DATASET.md 规格的说明。

为什么现在是脚手架：
  识别流水线在 Android 端（ML Kit 是 Android 库），离线评测有两条路：
    A. 在 App 内加 Debug 批量评测模式（推荐，M2 实现）：
       assets/ 或相册批量跑图，输出 JSON 报告，本脚本负责汇总统计；
    B. 用 Android 模拟器 + adb 跑 instrumentation test。
  本脚本目前实现「汇总统计」部分：读取 App 批量模式输出的 JSONL，
  对比标注文件，产出指标表。

用法：
    python3 tools/eval_dataset.py --results out/results.jsonl --labels dataset/labels.json

labels.json 格式：
    {"IMG_001.jpg": {"tags": ["输出", "近战位", ...]}, ...}

results.jsonl 每行（App 批量模式输出）：
    {"file": "IMG_001.jpg", "tags": ["输出", ...], "uncertain": false,
     "passPath": "native", "elapsedMs": 1230}
"""
import argparse
import json
import sys
from collections import defaultdict


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--results", required=True, help="App 批量评测输出的 jsonl")
    ap.add_argument("--labels", required=True, help="标注文件 labels.json")
    args = ap.parse_args()

    labels = json.load(open(args.labels, encoding="utf-8"))
    rows = [json.loads(l) for l in open(args.results, encoding="utf-8") if l.strip()]

    total = exact = wrong_conclusion = 0
    tag_total = tag_wrong = 0
    elapsed = []
    uncertain_count = 0
    per_file = []

    for r in rows:
        f = r["file"]
        if f not in labels:
            print(f"WARN: {f} 无标注，跳过", file=sys.stderr)
            continue
        total += 1
        want = sorted(labels[f]["tags"])
        got = sorted(r.get("tags", []))
        if r.get("uncertain"):
            uncertain_count += 1
        if "elapsedMs" in r:
            elapsed.append(r["elapsedMs"])

        # 5 标签全对
        if got == want and len(got) == 5:
            exact += 1
        # 单标签错误率：标注中未被正确识别的比例
        for t in want:
            tag_total += 1
            if t not in got:
                tag_wrong += 1
        # 错误结论率需要求解器输出，由 App 端直接标注 wrongConclusion 字段
        if r.get("wrongConclusion"):
            wrong_conclusion += 1
        per_file.append((f, len(set(want) & set(got)), len(want)))

    print(f"\n===== 评测结果（{total} 张）=====")
    if total:
        print(f"5 标签全对率:   {exact}/{total} = {exact/total:.1%}   （目标 ≥90%）")
        print(f"单标签错误率:   {tag_wrong}/{tag_total} = {tag_wrong/max(1,tag_total):.1%}   （目标 ≤2%）")
        print(f"错误结论率:     {wrong_conclusion}/{total}   （目标 0 —— 宁可拒识）")
        print(f"不确定占比:     {uncertain_count}/{total} = {uncertain_count/total:.1%}")
    if elapsed:
        elapsed.sort()
        p95 = elapsed[int(len(elapsed) * 0.95) - 1]
        print(f"耗时 p95:       {p95}ms   （目标 ≤3000ms）")

    worst = sorted(per_file, key=lambda x: x[1])[:10]
    print("\n识别最差的 10 张：")
    for f, hit, total_tags in worst:
        print(f"  {f}: {hit}/{total_tags}")


if __name__ == "__main__":
    main()
