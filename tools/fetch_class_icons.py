#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
从 PRTS.wiki 抓取 8 个职业标志，无损压缩为 48px WebP 打进 app assets。

流程：
  1. MediaWiki API 解析 File:Class <职业>.png 的直链；
  2. 下载到独立临时目录（不信任数据隔离），PIL 解码校验 + 缩放到 48px + 无损 WebP；
  3. 写入 app/src/main/assets/classes/，附 NOTICE 说明来源与权利归属。

版权说明：职业标志为鹰角网络游戏素材，经 PRTS.wiki 分发。本工具是非商业开源
fan 工具（与 MAA 生态同一通行做法），assets 内附 NOTICE。
"""
import os
import time
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WORK = "/tmp/arkrecruit-classicons"
OUT_DIR = os.path.join(ROOT, "app/src/main/assets/classes")
API = "https://prts.wiki/api.php"
UA = {"User-Agent": "arkrecruit-asset-fetch/1.0 (open-source fan tool; contact via github)"}

# 职业中文名 → 资产文件名（UI 侧 ClassIcons.kt 与此一一对应）
CLASSES = [
    ("先锋", "vanguard"),
    ("近卫", "guard"),
    ("狙击", "sniper"),
    ("重装", "defender"),
    ("医疗", "medic"),
    ("辅助", "supporter"),
    ("术师", "caster"),
    ("特种", "specialist"),
]

NOTICE = """职业标志素材来源与权利说明
================================

本目录下 8 个职业标志（先锋/近卫/狙击/重装/医疗/辅助/术师/特种）
来自游戏《明日方舟》（Arknights），版权归上海鹰角网络科技有限公司所有。
素材经 PRTS.wiki（https://prts.wiki/）分发获取，仅用于非商业性质的
粉丝工具（公招标签识别与推荐），与鹰角网络及 PRTS.wiki 均无隶属关系。

若权利人认为本仓库的使用不妥，请通过 GitHub issue 联系，我们会立即移除。
"""


def api_query(titles):
    params = {
        "action": "query",
        "titles": "|".join(titles),
        "prop": "imageinfo",
        "iiprop": "url",
        "format": "json",
    }
    url = API + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=30) as resp:
        return __import__("json").loads(resp.read().decode("utf-8"))


def main():
    os.makedirs(WORK, exist_ok=True)
    os.makedirs(OUT_DIR, exist_ok=True)
    from PIL import Image

    titles = ["File:Class {}.png".format(cn) for cn, _ in CLASSES]
    res = api_query(titles)

    urls = {}  # cn -> url
    for page in res.get("query", {}).get("pages", {}).values():
        title = page.get("title", "")
        for cn, _ in CLASSES:
            if "Class " + cn in title and page.get("imageinfo"):
                urls[cn] = page["imageinfo"][0]["url"]
    print("解析到直链: {}/{}".format(len(urls), len(CLASSES)))

    total = 0
    for idx, (cn, fname) in enumerate(CLASSES):
        if cn not in urls:
            print("缺失:", cn)
            continue
        req = urllib.request.Request(urls[cn], headers=UA)
        raw_path = os.path.join(WORK, "raw_{}.bin".format(idx))
        with urllib.request.urlopen(req, timeout=30) as resp, open(raw_path, "wb") as f:
            f.write(resp.read())
        img = Image.open(raw_path)
        img.load()  # 解码校验：坏数据死在这里，不进 assets
        img = img.convert("RGBA")
        if img.width > 48:
            h = max(1, round(img.height * 48 / img.width))
            img = img.resize((48, h), Image.LANCZOS)
        out_path = os.path.join(OUT_DIR, fname + ".webp")
        # 线稿图标用无损，避免高对比边缘糊掉
        img.save(out_path, "WEBP", lossless=True, method=6)
        size = os.path.getsize(out_path)
        total += size
        print("  {} -> {}.webp {}B".format(cn, fname, size))
        time.sleep(0.3)

    with open(os.path.join(OUT_DIR, "NOTICE.txt"), "w", encoding="utf-8") as f:
        f.write(NOTICE)
    print("总体积: {}KB".format(total // 1024))


if __name__ == "__main__":
    main()
