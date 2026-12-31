#!/usr/bin/env bash
# Compiles the engine to WebAssembly with GraalVM Web Image. Run it through "mise run engine:wasm".
set -euo pipefail
cd "$(dirname "$0")/.."

graalvm="$(mise where http:oracle-graalvm)"
[ -d "$graalvm/Contents/Home" ] && graalvm="$graalvm/Contents/Home"

engine="jdplus-main-web-engine/target"
output="$engine/wasm"
jar="$(ls "$engine"/jdplus-main-web-engine-*.jar | grep -vE -- '-(sources|javadoc|tests)\.jar$')"

mkdir -p "$output"
"$graalvm/bin/native-image" --tool:svm-wasm -J-Xmx4g \
    -H:+UnlockExperimentalVMOptions -H:-AutoRunVM \
    -cp "$jar:$(cat "$engine/runtime-classpath.txt")" \
    -o "$output/jdplus" jdplus.main.web.engine.WebMain
# textual form of the module: several hundred MB and never used
rm -f "$output/jdplus.js.wat"
