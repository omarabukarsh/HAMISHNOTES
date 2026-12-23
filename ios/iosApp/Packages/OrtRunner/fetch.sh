#!/bin/bash
# ينزّل مكتبة ONNX Runtime الرسمية لـ iOS من حزمة مايكروسوفت على NuGet ويتحقق من بصمتها.
# يُشغَّل مرة قبل xcodegen (سير البناء يشغّله تلقائيًا). الملف كبير فلا يدخل المستودع.
set -euo pipefail
cd "$(dirname "$0")"
V=1.20.1
SHA=396d5842536d8ff2f3838ac31ccafa7650f86fdbff180e47fe505165a0233890
[ -d onnxruntime.xcframework ] && exit 0
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
curl -fsSL --retry 5 --retry-all-errors -o "$T/ort.zip" "https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime/$V/microsoft.ml.onnxruntime.$V.nupkg"
unzip -qo "$T/ort.zip" runtimes/ios/native/onnxruntime.xcframework.zip -d "$T"
echo "$SHA  $T/runtimes/ios/native/onnxruntime.xcframework.zip" | shasum -a 256 -c -
unzip -qo "$T/runtimes/ios/native/onnxruntime.xcframework.zip" -d "$T/out"
mv "$T/out/onnxruntime.xcframework" .
