#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
从 PRTS.wiki 抓取公招干员头像，压缩为 128px WebP 打进 app assets。

流程：
  1. 读取 app/src/main/assets/operators.json 的干员名单；
  2. MediaWiki API 批量（50/批）解析 File:头像_<名字>.png 的直链；
  3. 下载到临时目录（不信任数据隔离），PIL 解码校验 + 缩放到 96px + WebP；
  4. 文件名安全化（ASCII 直用，非 ASCII 用 sha1 短哈希），写入
     app/src/main/assets/avatars/，并生成 avatars.json 名称→文件名映射。

版权说明：头像为鹰角网络游戏素材，经 PRTS.wiki 分发。本工具是非商业开源
fan 工具（与 MAA 生态同一通行做法），assets 内附 NOTICE 说明来源与权利归属。
"""
import hashlib
import json
import os
import sys
import time
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WORK = "/tmp/arkrecruit-avatars"
OUT_DIR = os.path.join(ROOT, "app/src/main/assets/avatars")
API = "https://prts.wiki/api.php"
UA = {"User-Agent": "arkrecruit-asset-fetch/1.0 (open-source fan tool; contact via github)"}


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
        return json.loads(resp.read().decode("utf-8"))


def safe_filename(name):
    if all(ord(c) < 128 and (c.isalnum() or c in "-_") for c in name):
        return name.replace(" ", "_") + ".webp"
    h = hashlib.sha1(name.encode("utf-8")).hexdigest()[:10]
    return "op_" + h + ".webp"


def main():
    os.makedirs(WORK, exist_ok=True)
    os.makedirs(OUT_DIR, exist_ok=True)
    from PIL import Image

    data = json.load(open(os.path.join(ROOT, "app/src/main/assets/operators.json")))
    names = [op["name"] for op in data["operators"]]
    print(f"干员数: {len(names)}")

    # 1. 批量解析直链
    title_to_name = {}
    titles = []
    for n in names:
        t = "File:头像_" + n + ".png"
        titles.append(t)
        title_to_name[t] = n

    urls = {}  # name -> url
    missing = []
    for i in range(0, len(titles), 50):
        batch = titles[i:i + 50]
        res = api_query(batch)
        # normalized 映射需要反解 —— 直接按返回 title 匹配
        for page in res.get("query", {}).get("pages", {}).values():
            title = page.get("title", "")
            # 返回的 title 形如「文件:头像 德克萨斯.png」（空格化、本地化命名空间）
            matched = None
            for t, n in title_to_name.items():
                # 原 title 的标准化形式：去命名空间、下划线→空格
                core = t.split(":", 1)[1].replace("_", " ")
                if core in title:
                    matched = n
                    break
            if matched is None:
                continue
            if "missing" in page:
                missing.append(matched)
            elif page.get("imageinfo"):
                urls[matched] = page["imageinfo"][0]["url"]
        time.sleep(0.5)

    print(f"解析到直链: {len(urls)}, 缺失: {len(missing)}")
    if missing:
        print("缺失名单:", missing[:20])

    # 2. 下载 + 缩放 + WebP
    mapping = {}
    failures = []
    total_bytes = 0
    for idx, (name, url) in enumerate(sorted(urls.items())):
        try:
            req = urllib.request.Request(url, headers=UA)
            raw_path = os.path.join(WORK, f"raw_{idx}.bin")
            with urllib.request.urlopen(req, timeout=30) as resp:
                with open(raw_path, "wb") as f:
                    f.write(resp.read())
            img = Image.open(raw_path)
            img.load()  # 强制解码校验 —— 不信任数据在这里爆炸而不是进资产
            img = img.convert("RGBA")
            # 等比缩放到 96px 宽（头像源多为 120~180px 正方形）
            if img.width > 128:
                h = round(img.height * 128 / img.width)
                img = img.resize((128, h), Image.LANCZOS)
            fname = safe_filename(name)
            out_path = os.path.join(OUT_DIR, fname)
            img.save(out_path, "WEBP", quality=82, method=6)
            size = os.path.getsize(out_path)
            total_bytes += size
            mapping[name] = fname
            os.remove(raw_path)
        except Exception as e:
            failures.append((name, str(e)[:80]))
        if idx % 20 == 19:
            time.sleep(0.5)

    print(f"成功: {len(mapping)}, 失败: {len(failures)}, 总体积: {total_bytes/1024:.0f}KB")
    if failures:
        for n, e in failures[:10]:
            print("  FAIL:", n, e)

    # 3. 映射文件
    with open(os.path.join(ROOT, "app/src/main/assets/avatars.json"), "w", encoding="utf-8") as f:
        json.dump({"version": 1, "map": mapping}, f, ensure_ascii=False, separators=(",", ":"))

    # 4. 版权 NOTICE
    with open(os.path.join(OUT_DIR, "NOTICE.txt"), "w", encoding="utf-8") as f:
        f.write("本目录头像素材版权归上海鹰角网络科技有限公司所有，源自《明日方舟》游戏，\n"
                "经 PRTS.wiki（玩家共建 wiki）分发。本工具为非商业开源 fan 工具，\n"
                "仅用于游戏内公开招募标签识别辅助，不用于任何商业用途。\n")

    if missing or failures:
        print("WARN: 有缺口，缺失头像的干员将回退为色块卡片")
    return 0


if __name__ == "__main__":
    sys.exit(main())
