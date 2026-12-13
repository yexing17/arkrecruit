#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成 OCR 纠错差分测试输入：每个标签的删除/替换/截断/拼接变异 + 噪声"""
import random
import sys

TAGS = ["近卫干员","狙击干员","重装干员","医疗干员","辅助干员","术师干员","特种干员","先锋干员",
        "近战位","远程位","控场","爆发","治疗","支援","费用回复","输出","生存","群攻","防护","减速",
        "削弱","快速复活","位移","召唤","支援机械","元素","新手","资深干员","高级资深干员"]

# OCR 常见易混字（形近/音近）
CONFUSE = {
    '械': '槭', '移': '栘', '位': '佗', '复': '夏', '速': '遡', '援': '揾', '深': '探',
    '资': '姿', '费': '赞', '干': '千', '员': '元', '术': '朮', '重': '垂', '装': '裝',
    '卫': '衛', '锋': '鋒', '狙': '阻', '控': '空', '场': '場', '群': '羣', '攻': '功',
}

out = []
random.seed(7)
for tag in TAGS:
    out.append(tag)  # 原样
    out.append(" " + tag + " ")  # 空白
    out.append("（" + tag + "）")  # 括号
    # 删除每个位置的字（抽字）
    for i in range(len(tag)):
        if len(tag) >= 2:
            out.append(tag[:i] + tag[i+1:])
    # 替换为易混字
    for i, ch in enumerate(tag):
        if ch in CONFUSE:
            out.append(tag[:i] + CONFUSE[ch] + tag[i+1:])
    # 前缀截断（OCR 尾部丢失）
    for cut in range(2, len(tag)):
        out.append(tag[:cut])
    # 后缀（裁到半个按钮右侧）
    for cut in range(2, len(tag)):
        out.append(tag[len(tag)-cut:])
    # 随机单字替换
    for _ in range(2):
        i = random.randrange(len(tag))
        bogus = random.choice("的一是了我不人在他有这个上们")
        out.append(tag[:i] + bogus + tag[i+1:])
    # 标签后粘连下一个标签（chip 间距太近）
    other = random.choice(TAGS)
    out.append(tag + other)

# 跨行组合（⏎ 表示换行）
pairs = random.sample(TAGS, 10)
for i in range(0, 10, 2):
    out.append(pairs[i] + "⏎" + pairs[i+1])
    out.append("近战⏎位移")
    out.append("资深⏎干员")

# 纯噪声/残片
out += ["干员", "资深", "近战", "远程", "医疗", "辅助", "费用", "快速", "支援", "高", "高級",
        "高级资深", "资深干", "级资深干员", "", " ", "123", "招募", "公开招募", "开始招募",
        "职业需求", "位移位移", "元素元素", "新", "新干员", "手", "a", "abc", "★", "干员干员"]

print("\n".join(dict.fromkeys(out)))  # 去重保序
