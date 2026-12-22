#!/usr/bin/env bash
# Regenerates the converted pack for the GreenMarine side of the A/B run from the same ZIP Iris uses.
set -eu
cd "$(dirname "$0")/.."
ab=$PWD/build/verification/ab; zip=${1:-$ab/iris/shaderpacks/Eclipse-Shader-Unstable.zip}
work=$ab/converted-$(date +%s)
nice -n 5 ./gradlew jar -q
nice -n 5 ./gradlew -p development-tools irisConvert -PirisPack="$zip" -PirisDestination="$work" -PirisCompileCache="$ab/spirv-cache" -PirisOptions="${OPTIONS:-}" 2>&1 | grep -vE '^WARNING|^$' | tail -8
id=$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1]))["id"])' "$work/assets/iris_imported/greenmarine/packs/native.json")
rm -rf "$ab/gm/shaderpacks/greenmarine/ab-converted" "$ab/gm/shaderpacks/greenmarine/eclipse-converted"
mv "$work" "$ab/gm/shaderpacks/greenmarine/ab-converted"
printf '{"pack":"%s","quality":"high","rays":"%s","profiling":false,"parameters":{}}' "$id" "${RAYS:-off}" > "$ab/gm/config/greenmarine-shaders.json"
echo "$id"
