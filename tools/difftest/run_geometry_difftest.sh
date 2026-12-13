#!/usr/bin/env bash
# 几何检测差分：参考 pickTagGroup/safeCropRect oracle vs Kotlin ChipDetector
set -euo pipefail
cd "$(dirname "$0")/../.."
ROOT=/opt/ws/arkrecruit
WORK=$ROOT/tools/difftest/work-geom
rm -rf "$WORK"; mkdir -p "$WORK/ref" "$WORK/kt"

python3 tools/difftest/gen_geometry_inputs.py > "$WORK/inputs.txt"
echo "输入数: $(wc -l < "$WORK/inputs.txt")"

javac -encoding UTF-8 -d "$WORK/ref" tools/difftest/ReferenceGeometry.java tools/difftest/RefGeomDump.java

VISION_CLASSES=$(ls -d "$ROOT"/vision/build/intermediates/runtime_library_classes_dir/debug/bundleLibRuntimeToDirDebug 2>/dev/null || echo "")
if [ -z "$VISION_CLASSES" ]; then
    ./gradlew :vision:compileDebugKotlin -q
    VISION_CLASSES=$(ls -d "$ROOT"/vision/build/intermediates/runtime_library_classes_dir/debug/bundleLibRuntimeToDirDebug)
fi
STDLIB=$(find ~/.gradle/caches/modules-2 -name "kotlin-stdlib-2.4.20.jar" 2>/dev/null | head -1)
CORE_JAR="$ROOT/core/build/libs/core.jar"
# android.graphics.Rect 在 android.jar 里（stub），JVM 编译期够用
ANDROID_JAR=/opt/android-sdk/platforms/android-37.2/android.jar
javac -encoding UTF-8 -cp "$VISION_CLASSES:$CORE_JAR:$STDLIB:$ANDROID_JAR" -d "$WORK/kt" tools/difftest/KtGeomDump.java

java -Dfile.encoding=UTF-8 -cp "$WORK/ref" RefGeomDump < "$WORK/inputs.txt" > "$WORK/ref.out"
java -Dfile.encoding=UTF-8 -cp "$WORK/kt:$VISION_CLASSES:$CORE_JAR:$STDLIB:$ANDROID_JAR" KtGeomDump < "$WORK/inputs.txt" > "$WORK/kt.out"

if diff -q "$WORK/ref.out" "$WORK/kt.out" > /dev/null; then
    echo "GEOMETRY DIFFTEST PASS: $(wc -l < "$WORK/ref.out") 条输入输出完全一致"
else
    echo "GEOMETRY DIFFTEST FAIL:"
    diff "$WORK/ref.out" "$WORK/kt.out" | head -20
    echo "不一致条数: $(diff "$WORK/ref.out" "$WORK/kt.out" | grep -c '^<')"
    exit 1
fi
