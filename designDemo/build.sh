#!/bin/bash
set -euo pipefail

demo_dir="$(cd "$(dirname "$0")" && pwd)"
source_assets="$demo_dir/../iosApp/TogethaMap"
app_dir="${TGTHR_DEMO_OUTPUT:-${TMPDIR:-/tmp}/tgthr-design-demo}/TgthrDemo.app"
mkdir -p "$app_dir"
cp "$demo_dir/Info.plist" "$app_dir/"
cp "$source_assets/togetha_logo.png" "$app_dir/"
cp "$source_assets"/Fonts/Manrope-*.ttf "$source_assets/Fonts/Google-Sans-Mono-Medium.ttf" "$app_dir/"

sdk="$(xcrun --sdk iphonesimulator --show-sdk-path)"
xcrun --sdk iphonesimulator swiftc -g -Onone -parse-as-library \
    -sdk "$sdk" -target "$(uname -m)-apple-ios17.0-simulator" \
    "$demo_dir/TgthrDemo.swift" -o "$app_dir/TgthrDemo"
codesign --force --sign - "$app_dir"
if [[ "${1:-}" == "--install" ]]; then
    device="${2:-booted}"
    xcrun simctl install "$device" "$app_dir"
    xcrun simctl launch "$device" com.togetha.design-demo
fi
printf '%s\n' "$app_dir"
