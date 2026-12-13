#!/usr/bin/env bash
# 纠错器差分测试：参考 TagFinder 文本逻辑（逐字抽取的 oracle）vs Kotlin TagCorrector
set -euo pipefail
cd "$(dirname "$0")/../.."
ROOT=/opt/ws/arkrecruit
WORK=$ROOT/tools/difftest/work-corr
rm -rf "$WORK"; mkdir -p "$WORK/ref" "$WORK/kt"

# 必须先重建 core.jar —— 否则比对的是陈旧构建产物，结果虚绿
"$ROOT/gradlew" -q -p "$ROOT" :core:jar

python3 tools/difftest/gen_corrector_inputs.py > "$WORK/inputs.txt"
echo "输入数: $(wc -l < "$WORK/inputs.txt")"

javac -encoding UTF-8 -d "$WORK/ref" \
    tools/difftest/ReferenceCorrector.java tools/difftest/RefCorrectDump.java

CORE_JAR="$ROOT/core/build/libs/core.jar"
STDLIB=$(find ~/.gradle/caches/modules-2 -name "kotlin-stdlib-2.4.20.jar" 2>/dev/null | head -1)
javac -encoding UTF-8 -cp "$CORE_JAR:$STDLIB" -d "$WORK/kt" tools/difftest/KtCorrectDump.java

java -Dfile.encoding=UTF-8 -cp "$WORK/ref" RefCorrectDump < "$WORK/inputs.txt" > "$WORK/ref.out"
java -Dfile.encoding=UTF-8 -cp "$WORK/kt:$CORE_JAR:$STDLIB" KtCorrectDump < "$WORK/inputs.txt" > "$WORK/kt.out"

if diff -q "$WORK/ref.out" "$WORK/kt.out" > /dev/null; then
    echo "CORRECTOR DIFFTEST PASS: $(wc -l < "$WORK/ref.out") 条输入输出完全一致"
else
    echo "CORRECTOR DIFFTEST FAIL:"
    diff "$WORK/ref.out" "$WORK/kt.out" | head -30
    echo "..."
    echo "不一致条数: $(diff "$WORK/ref.out" "$WORK/kt.out" | grep -c '^<')"
    exit 1
fi
