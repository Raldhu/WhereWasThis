#!/usr/bin/env bash
# Grab README media from a USB-connected phone.
#   ./scripts/capture.sh shot library      -> docs/screenshots/library.png
#   ./scripts/capture.sh record demo 30    -> docs/screenshots/demo.mp4 (+ demo.gif if ffmpeg exists)
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=docs/screenshots; mkdir -p "$OUT"
case "${1:-}" in
  shot)   adb exec-out screencap -p > "$OUT/$2.png"; echo "saved $OUT/$2.png" ;;
  record)
    secs="${3:-30}"; echo "recording ${secs}s… use the app now"
    adb shell screenrecord --time-limit "$secs" --bit-rate 6000000 "/sdcard/$2.mp4"
    adb pull "/sdcard/$2.mp4" "$OUT/$2.mp4" >/dev/null && adb shell rm "/sdcard/$2.mp4"
    if command -v ffmpeg >/dev/null; then
      ffmpeg -loglevel error -y -i "$OUT/$2.mp4" -vf "fps=12,scale=360:-1:flags=lanczos,split[a][b];[a]palettegen[p];[b][p]paletteuse" "$OUT/$2.gif"
      echo "saved $OUT/$2.mp4 and $OUT/$2.gif"
    else echo "saved $OUT/$2.mp4 (install ffmpeg for a GIF)"; fi ;;
  *) echo "usage: $0 shot <name> | record <name> [seconds]"; exit 1 ;;
esac
