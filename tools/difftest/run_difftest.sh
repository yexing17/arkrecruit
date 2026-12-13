#!/usr/bin/env bash
# 差分测试：参考实现（Java 原版）vs Kotlin 移植版
# 对所有 1~3 标签组合 + 随机 4/5 标签输入，比对 analyze() 全部输出字段。
set -euo pipefail
cd "$(dirname "$0")/../.."

ROOT=/opt/ws/arkrecruit
WORK=$ROOT/tools/difftest/work
XML=$ROOT/_reference/res_values_operators.xml
TAGS="近卫干员,狙击干员,重装干员,医疗干员,辅助干员,术师干员,特种干员,先锋干员,近战位,远程位,控场,爆发,治疗,支援,费用回复,输出,生存,群攻,防护,减速,削弱,快速复活,位移,召唤,支援机械,元素,新手,资深干员,高级资深干员"

rm -rf "$WORK"; mkdir -p "$WORK/ref" "$WORK/kt"

echo "== 编译参考实现 =="
# 参考源码文件名被扁平化过，javac 要求 public 类与文件名一致 → 复制成标准路径
mkdir -p "$WORK/refsrc/com/ark/recruit"
cp "$ROOT/_reference/src_com_ark_recruit_Recruit.java" "$WORK/refsrc/com/ark/recruit/Recruit.java"
javac -encoding UTF-8 -d "$WORK/ref" \
    "$WORK/refsrc/com/ark/recruit/Recruit.java" \
    "$ROOT/tools/difftest/ReferenceDump.java" 2>&1 | grep -v "deprecat" || true

echo "== 编译 Kotlin 版调用器 =="
CORE_JAR=$(ls "$ROOT"/core/build/libs/core.jar "$ROOT"/core/build/libs/core-*.jar 2>/dev/null | head -1) || true
if [ -z "$CORE_JAR" ]; then
    echo "core jar 不存在，先跑 ./gradlew :core:jar"
    ./gradlew :core:jar -q
    CORE_JAR=$(ls "$ROOT"/core/build/libs/core.jar "$ROOT"/core/build/libs/core-*.jar 2>/dev/null | head -1) || true
fi
if [ -z "$CORE_JAR" ]; then
    echo "core jar 构建失败"; exit 1
fi
KOTLIN_STDLIB=$(find ~/.gradle/caches/modules-2 -name "kotlin-stdlib-2.4.20.jar" 2>/dev/null | head -1)
if [ -z "$KOTLIN_STDLIB" ]; then
    KOTLIN_STDLIB=$(find ~/.gradle/caches/modules-2 -name "kotlin-stdlib-2.*.jar" 2>/dev/null | sort -V | tail -1)
fi
if [ -z "$KOTLIN_STDLIB" ]; then
    echo "找不到 kotlin-stdlib jar"; exit 1
fi
echo "core jar: $CORE_JAR"
echo "stdlib: $KOTLIN_STDLIB"
javac -encoding UTF-8 -cp "$CORE_JAR:$KOTLIN_STDLIB" -d "$WORK/kt" \
    "$ROOT/tools/difftest/KotlinDump.java"

echo "== 生成输入 =="
python3 - "$TAGS" > "$WORK/inputs.txt" <<'EOF'
import sys, itertools, random
tags = sys.argv[1].split(",")
out = []
# 全部 1/2/3 标签组合
for k in (1, 2, 3):
    for c in itertools.combinations(tags, k):
        out.append(",".join(c))
# 随机 4/5 标签输入（游戏实际一次 5 个）
random.seed(42)
for _ in range(300):
    out.append(",".join(random.sample(tags, 5)))
for _ in range(100):
    out.append(",".join(random.sample(tags, 4)))
# 边界：未知标签、重复标签、空标签混入
out.append("爆发,不存在的标签,控场")
out.append("爆发,爆发,爆发")
out.append("输出,,近战位")
print("\n".join(out))
EOF
wc -l "$WORK/inputs.txt"

echo "== 跑参考实现 =="
java -Dfile.encoding=UTF-8 -cp "$WORK/ref" ReferenceDump "$XML" < "$WORK/inputs.txt" > "$WORK/ref.out" 2>"$WORK/ref.err" || { echo "参考实现失败"; cat "$WORK/ref.err"; exit 1; }

echo "== 跑 Kotlin 移植版 =="
java -Dfile.encoding=UTF-8 -cp "$WORK/kt:$CORE_JAR:$KOTLIN_STDLIB" KotlinDump "$XML" < "$WORK/inputs.txt" > "$WORK/kt.out" 2>"$WORK/kt.err" || { echo "Kotlin 版失败"; cat "$WORK/kt.err"; exit 1; }

echo "== 比对 =="
if diff -q "$WORK/ref.out" "$WORK/kt.out" > /dev/null; then
    echo "DIFFTEST PASS: $(grep -c '^INPUT' "$WORK/ref.out") 组输入，输出完全一致"
else
    echo "DIFFTEST FAIL: 输出不一致"
    diff "$WORK/ref.out" "$WORK/kt.out" | head -40
    exit 1
fi
