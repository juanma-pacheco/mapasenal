#!/usr/bin/env bash
# Private contact sheet of an export's debug photos (8x6 tiles, every 8th photo). Needs ffmpeg.
# Usage: tools/analysis/contact_sheet.sh <export-folder> <out.png>
# The photos show the inside of a home or workplace: keep the sheet private, never commit it.
set -euo pipefail
cd "${1:?export folder}/debug/images"
ffmpeg -loglevel error -y -framerate 1 -pattern_type glob -i '*.jpg' \
  -vf "select='not(mod(n\,8))',scale=200:150,tile=8x6" -frames:v 1 "${2:?out.png}"
