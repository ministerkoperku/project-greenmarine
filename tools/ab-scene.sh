#!/usr/bin/env bash
# Runs one A/B scene script (iris = OpenGL Iris, irisvk = Iris 1.12+ on Vulkan): ab-scene.sh <iris|irisvk|gm> <script.json> <output-dir>
# Windows are moved off the active workspace so the desktop stays usable. AB_HIDDEN=1 renders on a private X display
# instead: exact window size and two clients at once, for image comparison only (presenting there costs fps).
set -u
mode=$1; script=$(realpath "$2"); out=$(realpath -m "$3"); root=$(cd "$(dirname "$0")/.." && pwd)
run="$root/build/verification/ab/$mode"; mkdir -p "$out"
backend=vulkan; [ "$mode" = iris ] && backend=opengl
side=$mode; [ "$mode" = irisvk ] && side=iris
cd "$root"
# The client is a child of the Gradle daemon, so an interrupted run has to stop it by its unique output path.
trap 'pkill -9 -f -- "-Dscene.output=$out" 2>/dev/null; [ -n "${xvfb:-}" ] && kill "$xvfb" 2>/dev/null' EXIT
trap "exit 124" TERM INT
if [ -n "${AB_HIDDEN:-}" ]; then
  Xvfb -displayfd 7 -screen 0 2560x1440x24 -nolisten tcp 7> "$out/display" 2>/dev/null & xvfb=$!
  for _ in $(seq 50); do [ -s "$out/display" ] && break; sleep 0.1; done
  export DISPLAY=":$(cat "$out/display")"; unset WAYLAND_DISPLAY
  # Without this RADV cannot present to Xvfb and the game would silently pick the software renderer.
  export MESA_VK_WSI_DEBUG=sw VK_LOADER_DRIVERS_DISABLE="*lvp*"
fi
[ -n "${AB_HIDDEN:-}" ] || (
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
nice -n 5 ./gradlew runClient -PsceneRun="$side" -PsceneScript="$script" -PsceneOutput="$out" \
  -PgraphicsBackend=$backend -PprobeRunDir="${run#"$root"/}" ${GM_ARGS:-} > "$out/run.log" 2>&1 &
gradle=$!
wait $gradle
code=$?
grep -E 'SCENE |ERROR|Exception|Caused by|FAILED|Pack failed|fail' "$out/run.log" | grep -viE 'realms|narrator|flite|authlib|signedjwt|telemetry' | cut -c1-300 | head -${LINES_MAX:-40}
exit $code
