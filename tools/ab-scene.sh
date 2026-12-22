#!/usr/bin/env bash
# Runs one A/B scene script: ab-scene.sh <iris|gm> <script.json> <output-dir>
# Windows are moved off the active workspace so the desktop stays usable.
set -u
mode=$1; script=$(realpath "$2"); out=$(realpath -m "$3"); root=$(cd "$(dirname "$0")/.." && pwd)
run="$root/build/verification/ab/$mode"; mkdir -p "$out"
backend=vulkan; [ "$mode" = iris ] && backend=opengl
cd "$root"
# The client is a child of the Gradle daemon, so an interrupted run has to stop it by its unique output path.
trap 'pkill -9 -f -- "-Dscene.output=$out" 2>/dev/null' EXIT
trap "exit 124" TERM INT
(
  for _ in $(seq 600); do
    pid=$(pgrep -f -- "-Dscene.output=$out" | tail -1)
    addr=$(hyprctl clients -j 2>/dev/null | python3 -c 'import json,sys
p=sys.argv[1]
print(next((c["address"] for c in json.load(sys.stdin) if str(c["pid"])==p),""))' "${pid:-0}")
    if [ -n "$addr" ]; then
      hyprctl dispatch "hl.dsp.window.move({ workspace = 9, follow = false, window = \"address:$addr\" })" >/dev/null
      break
    fi
    sleep 0.2
  done
) &
nice -n 5 ./gradlew runClient -PsceneRun="$mode" -PsceneScript="$script" -PsceneOutput="$out" \
  -PgraphicsBackend=$backend -PprobeRunDir="${run#"$root"/}" ${GM_ARGS:-} > "$out/run.log" 2>&1 &
gradle=$!
wait $gradle
code=$?
grep -E 'SCENE |ERROR|Exception|Caused by|FAILED|Pack failed|fail' "$out/run.log" | grep -viE 'realms|narrator|flite|authlib|signedjwt|telemetry' | cut -c1-300 | head -${LINES_MAX:-40}
exit $code
