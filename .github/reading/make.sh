#!/usr/bin/env bash
# يولّد صفحات اختبار القراءة (PDF وصور) في app/src/androidTest/assets/reading، بخطوط التطبيق نفسها. لا تُحفظ في المستودع.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
W=$(mktemp -d); cp "$ROOT"/.github/reading/*.js "$ROOT"/.github/reading/*.py "$W"; cd "$W"
F=$ROOT/app/src/main
cp $(find "$F/assets/fonts" -name 'Amiri-Regular.ttf' -o -name 'Tajawal-Regular.ttf' -o -name 'Carlito-*.ttf' -o -name 'Liberation*.ttf') .
cp "$F/res/font/almarai_regular.ttf" regular.ttf; cp "$F/res/font/almarai_bold.ttf" bold.ttf
npm i --no-audit --no-fund katex@0.19.1 playwright >/dev/null
npx playwright install --with-deps chromium >/dev/null
pip install -q opencv-python-headless numpy
node gen.js "" out; node gen.js ./held.js held; node gen.js ./mcq.js mcq
for d in out held mcq; do python3 deg.py $d; done
A=$ROOT/app/src/androidTest/assets/reading; mkdir -p "$A"
cp out/*.jpg out/*.pdf held/*.jpg held/*.pdf mcq/*.pdf "$A"
mkdir -p "$ROOT/app/build/reading"; cp out/*.jpg held/*.jpg "$ROOT/app/build/reading/"; cp out/truth.json "$ROOT/app/build/reading/truth-out.json"; cp held/truth.json "$ROOT/app/build/reading/truth-held.json"
ls "$A" | wc -l
