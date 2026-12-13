#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成几何检测差分输入：真实布局复刻 + 随机扰动 + 对抗性干扰元素"""
import random

random.seed(11)
out = []

def emit(rects):
    out.append(";".join(f"{l},{t},{r},{b}" for l, t, r, b in rects))

# ① 一加15 真实布局（参考注释原样）
base = []
for x in (464, 642, 844, 1538): base.append((x, 154, x+170, 210))
for x in (638, 840): base.append((x, 334, x+170, 402))
for x in (636, 840, 1046): base.append((x, 442, x+170, 498))
for x in (636, 840): base.append((x, 530, x+170, 586))
emit(base)

# ② 红米 KPad2 布局（第二行带「点击刷新标签」干扰）
base2 = []
for x in (636, 840, 1046): base2.append((x, 442, x+190, 498))
for x in (885, 1275, 2615): base2.append((x, 530, x+190, 586))
emit(base2)

# ③ 随机扰动版本：标准 3+2 网格 + 随机噪声元素
for trial in range(300):
    rects = []
    x0 = random.randint(400, 800)
    sp = random.randint(180, 260)
    w = random.randint(150, 195)
    h = random.randint(48, 68)
    y1 = random.randint(300, 500)
    y2 = y1 + random.randint(70, 120)
    jitter = random.randint(0, 4)
    n1 = random.choice([3, 3, 3, 4])
    for i in range(n1):
        x = x0 + i * sp + random.randint(-jitter, jitter)
        rects.append((x, y1 + random.randint(-jitter, jitter), x + w, y1 + h))
    n2 = random.choice([2, 2, 2, 3])
    for i in range(n2):
        x = x0 + i * sp + random.randint(-jitter, jitter)
        rects.append((x, y2 + random.randint(-jitter, jitter), x + w, y2 + h))
    # 噪声元素：随机位置的相似尺寸矩形（箭头/按钮/图标）
    for _ in range(random.randint(0, 5)):
        nx = random.randint(0, 2500)
        ny = random.randint(0, 1600)
        nw = random.randint(100, 260)
        nh = random.randint(30, 100)
        rects.append((nx, ny, nx + nw, ny + nh))
    # 高度略不同的干扰行（招募时限箭头，高 +21%）
    if random.random() < 0.4:
        ay = y1 - random.randint(90, 110)
        for i in range(2):
            x = x0 + i * sp
            rects.append((x, ay, x + w, ay + int(h * 1.21)))
    random.shuffle(rects)
    emit(rects)

# ④ 边界：空、单元素、两元素、巨大集合
emit([])
emit([(636, 442, 826, 498)])
emit([(636, 442, 826, 498), (840, 442, 1030, 498)])
big = []
for i in range(40):
    big.append((random.randint(0, 2500), random.randint(0, 1500), random.randint(0, 2500) + 150, random.randint(0, 1500) + 56))
emit(big)

print("\n".join(out))
