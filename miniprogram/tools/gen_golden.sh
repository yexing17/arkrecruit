#!/usr/bin/env bash
# 生成小程序 TS 移植的 Kotlin golden（需要 JDK + 已配好的 Android SDK/Gradle）。
#
# 产物（提交进仓库，测试不依赖 Java）：
#   test/golden/solver.inputs.txt        4,495 组求解输入
#   test/golden/solver.golden.txt        Kotlin RecruitSolver 的 analyze/match 全字段
#   test/golden/solver.extra.inputs.txt  代表性输入
#   test/golden/solver.extra.golden.txt  advice/summaryLine/countText/render
#   test/golden/corrector.inputs.txt     OCR 纠错输入（含 tags.json 别名）
#   test/golden/corrector.golden.txt     normalize/plausible/exact/hasExact/extract
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
MINI=$(cd "$HERE/.." && pwd)
ROOT=$(cd "$MINI/.." && pwd)
GOLD="$MINI/test/golden"

"$ROOT/gradlew" -q -p "$ROOT" :core:jar

CORE_JAR=$(ls "$ROOT"/core/build/libs/core.jar "$ROOT"/core/build/libs/core-*.jar 2>/dev/null | head -1 || true)
if [ -z "$CORE_JAR" ]; then echo "找不到 core jar"; exit 1; fi
STDLIB=$(find "$HOME/.gradle/caches/modules-2" -name "kotlin-stdlib-2.4.20.jar" 2>/dev/null | head -1 || true)
if [ -z "$STDLIB" ]; then
    STDLIB=$(find "$HOME/.gradle/caches/modules-2" -name "kotlin-stdlib-2.*.jar" 2>/dev/null | sort -V | tail -1 || true)
fi
if [ -z "$STDLIB" ]; then echo "找不到 kotlin-stdlib jar"; exit 1; fi

mkdir -p "$GOLD/build"
javac -encoding UTF-8 -cp "$CORE_JAR:$STDLIB" -d "$GOLD/build" \
    "$HERE/KtSolverDump.java" "$HERE/KtCorrectorDump.java"

python3 "$HERE/gen_operators_xml.py" > "$GOLD/operators156.xml"
python3 "$HERE/gen_solver_inputs.py" "$GOLD"
python3 "$HERE/gen_corrector_inputs.py" "$GOLD"

CP="$GOLD/build:$CORE_JAR:$STDLIB"
# 固定 locale：Kotlin 的 "%d:%02d".format() 按 JVM 默认 locale 本地化数字
# （ar/fa/bn 等会输出非 ASCII 数字），不锁定的话 golden 取决于生成机。
JAVA_LOCALE=(-Duser.language=en -Duser.country=US)
java "${JAVA_LOCALE[@]}" -Dfile.encoding=UTF-8 -cp "$CP" KtSolverDump "$GOLD/operators156.xml" \
    < "$GOLD/solver.inputs.txt" > "$GOLD/solver.golden.txt"
java "${JAVA_LOCALE[@]}" -Dfile.encoding=UTF-8 -cp "$CP" KtSolverDump "$GOLD/operators156.xml" --extra \
    < "$GOLD/solver.extra.inputs.txt" > "$GOLD/solver.extra.golden.txt"
java "${JAVA_LOCALE[@]}" -Dfile.encoding=UTF-8 -cp "$CP" KtCorrectorDump "$GOLD/validtags.txt" "$GOLD/aliases.tsv" \
    < "$GOLD/corrector.inputs.txt" > "$GOLD/corrector.golden.txt"

wc -l "$GOLD/solver.inputs.txt" "$GOLD/solver.golden.txt" \
      "$GOLD/solver.extra.inputs.txt" "$GOLD/solver.extra.golden.txt" \
      "$GOLD/corrector.inputs.txt" "$GOLD/corrector.golden.txt"
echo "GOLDEN OK"
