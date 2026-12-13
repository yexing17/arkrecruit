#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
从 MAA (MaaAssistantArknights) 拉取公招干员数据，生成本项目的 operators.json / tags.json。

用法：
    python3 tools/fetch_maa_data.py [--out data] [--source <url|file>]

输出（写入 --out 目录，并复制到 app/src/main/assets/）：
    operators.json   干员池（含版本号/更新时间/校验和）
    tags.json        合法标签表 + OCR 易混别名

数据口径（与参考项目 TttMc/arknights-recruit-helper 一致）：
  · 数据源为简中服公招池；
  · 5★ 干员带「资深干员」标签，6★ 带「高级资深干员」标签 —— MAA 数据本身已包含；
  · 只做校验与格式转换，不增删干员。
"""
import argparse
import hashlib
import json
import sys
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

MAA_URL = "https://raw.githubusercontent.com/MaaAssistantArknights/MaaAssistantArknights/dev/resource/recruitment.json"

# 与参考项目 TagFinder.VALID 一致的合法标签全集（简中服）。
# 任何干员标签不在这个集合里，都视为数据源漂移，必须人工确认。
VALID_TAGS = [
    # 职业（8）
    "近卫干员", "狙击干员", "重装干员", "医疗干员", "辅助干员",
    "术师干员", "特种干员", "先锋干员",
    # 部署位置（2）
    "近战位", "远程位",
    # 特性标签（16）
    "控场", "爆发", "治疗", "支援", "费用回复", "输出", "生存",
    "群攻", "防护", "减速", "削弱", "快速复活", "位移", "召唤",
    "支援机械", "元素",
    # 干员资历（3）
    "新手", "资深干员", "高级资深干员",
]

# OCR 易混字别名表：键为合法标签，值为相机 OCR 高频误识别形态。
# 供 TagCorrector 在第一轮匹配前做快速替换；这里只收「真实测到过」的错字。
OCR_ALIASES = {
    "支援机械": ["支援机槭", "支揾机械", "支援机棫"],
    "高级资深干员": ["高级资深深干员", "高级资深干员员", "高级姿深干员"],
    "资深干员": ["姿深干员", "资深干元"],
    "费用回复": ["费用回夏", "赞用回复", "费用回覆"],
    "快速复活": ["快速夏活", "抉速复活"],
    "近战位": ["近战立", "近站位"],
    "远程位": ["远挰位", "远程立"],
    "位移": ["佗移", "位秽", "位栘"],
    "医疗干员": ["医疗干元", "医疔干员"],
    "术师干员": ["术士干员", "术师干元"],
    "重装干员": ["重裝干员", "重装干元"],
    "狙击干员": ["狙击干元", "阻击干员"],
    "辅助干员": ["辅功干员", "辅助干元"],
    "先锋干员": ["先鋒干员", "先锋干元"],
    "特种干员": ["特种干元"],
    "近卫干员": ["近卫干元", "近衛干员"],
}

DATA_VERSION = 1  # 数据结构版本，结构变化时 +1


def fail(msg):
    print(f"ERROR: {msg}", file=sys.stderr)
    sys.exit(1)


def load_source(source: str) -> dict:
    if source.startswith("http"):
        req = urllib.request.Request(source, headers={"User-Agent": "arkrecruit-data-tool"})
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.loads(r.read().decode("utf-8"))
    return json.loads(Path(source).read_text(encoding="utf-8"))


def validate(ops: list) -> list:
    """校验并归一化干员数据。任何一条非法都整体失败 —— 宁可不更新，不用坏数据。"""
    valid_set = set(VALID_TAGS)
    out = []
    seen_names = set()
    for i, o in enumerate(ops):
        name = str(o.get("name", "")).strip()
        try:
            rarity = int(o["rarity"])
        except (KeyError, TypeError, ValueError):
            fail(f"第 {i} 条（{name or '?'}）稀有度非法: {o.get('rarity')!r}")
        if not 1 <= rarity <= 6:
            fail(f"{name} 稀有度越界: {rarity}")
        if not name:
            fail(f"第 {i} 条干员名为空")
        if name in seen_names:
            fail(f"干员名重复: {name}")
        seen_names.add(name)
        tags = [str(t).strip() for t in o.get("tags", []) if str(t).strip()]
        unknown = [t for t in tags if t not in valid_set]
        if unknown:
            fail(f"{name} 出现未知标签 {unknown} —— 请人工核对是否游戏新增标签，"
                 f"确认后在 fetch_maa_data.py 与 TagDictionary 中同步添加")
        # 校验资历标签与星级一致：6★ 必有高级资深、5★ 必有资深、低星不可有
        if rarity == 6 and "高级资深干员" not in tags:
            fail(f"6★ {name} 缺少「高级资深干员」标签")
        if rarity == 5 and "资深干员" not in tags:
            fail(f"5★ {name} 缺少「资深干员」标签")
        if rarity <= 4 and ("资深干员" in tags or "高级资深干员" in tags):
            fail(f"{rarity}★ {name} 不应带资深系标签")
        out.append({
            "name": name,
            "rarity": rarity,
            "tags": sorted(tags),  # 排序保证输出稳定，便于 diff
        })

    # 完整性下限：公招池历史上 ~150+ 人，突然少太多基本是数据源坏了
    if len(out) < 100:
        fail(f"干员总数 {len(out)} 过少（<100），疑似数据源不完整，拒绝生成")
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="data", help="输出目录（默认 data/）")
    ap.add_argument("--source", default=MAA_URL, help="MAA recruitment.json 的 URL 或本地路径")
    ap.add_argument("--also-assets", default="app/src/main/assets",
                    help="同时复制到的 assets 目录（不存在则跳过）")
    args = ap.parse_args()

    raw = load_source(args.source)
    ops_raw = raw.get("operators")
    if not isinstance(ops_raw, list):
        fail("数据源缺少 operators 数组")

    ops = validate(ops_raw)
    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    # 内容哈希只覆盖数据本体，不含时间戳，便于判断「数据是否真的变了」
    body = json.dumps(ops, ensure_ascii=False, sort_keys=True)
    digest = hashlib.sha256(body.encode("utf-8")).hexdigest()

    operators_json = {
        "version": DATA_VERSION,
        "server": "cn",
        "source": "MaaAssistantArknights resource/recruitment.json",
        "updatedAt": now,
        "sha256": digest,
        "operators": ops,
    }
    tags_json = {
        "version": DATA_VERSION,
        "server": "cn",
        "updatedAt": now,
        "validTags": VALID_TAGS,
        "ocrAliases": OCR_ALIASES,
    }

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    for name, obj in (("operators.json", operators_json), ("tags.json", tags_json)):
        text = json.dumps(obj, ensure_ascii=False, indent=1) + "\n"
        (out_dir / name).write_text(text, encoding="utf-8")
        assets = Path(args.also_assets)
        if assets.is_dir():
            (assets / name).write_text(text, encoding="utf-8")

    by_rarity = {}
    for o in ops:
        by_rarity[o["rarity"]] = by_rarity.get(o["rarity"], 0) + 1
    print(f"OK: {len(ops)} 名干员（星级分布 {dict(sorted(by_rarity.items()))}）")
    print(f"    sha256={digest[:16]}…  写入 {out_dir}/operators.json, tags.json")


if __name__ == "__main__":
    main()
