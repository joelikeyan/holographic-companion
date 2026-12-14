#!/usr/bin/env bash
set -euo pipefail
sdk_root=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
: "${sdk_root:?Set ANDROID_HOME to the installed Android SDK}"
tools="$sdk_root/build-tools/36.0.0"
if [[ $# == 0 ]]; then
    echo "Usage: $0 companion.apk [additional companion build variants]" >&2
    exit 2
fi
for apk in "$@"; do
    "$tools/apksigner" verify --verbose --print-certs "$apk"
    "$tools/zipalign" -c -P 16 4 "$apk"
    permissions=$("$tools/aapt" dump permissions "$apk")
    if [[ "$permissions" == *"android.permission.INTERNET"* ]]; then
        echo "APK unexpectedly declares INTERNET" >&2
        exit 1
    fi
    info=$("$tools/aapt" dump badging "$apk")
    [[ "$info" == *"package: name='${EXPECTED_APP_ID:-com.cortana.hologram}'"* && "$info" == *"sdkVersion:'30'"* ]]
    [[ "$info" == *"targetSdkVersion:'36'"* && "$info" == *"native-code: 'arm64-v8a' 'x86_64'"* ]]
    manifest=$("$tools/aapt" dump xmltree "$apk" AndroidManifest.xml)
    for component in FixtureActivity LocalChatActivity WorkspaceActivity AgentAccessibilityService HolographicOverlayService; do
        [[ "$manifest" == *"$component"* ]]
    done
    [[ "$manifest" != *"TransportBackendDiscovery"* ]]
    contents=$("$tools/aapt" list "$apk")
    [[ "$contents" == *"assets/index.html"* && "$contents" == *"assets/form.html"* ]]
    for item in assets/zoey/{model.int8.onnx,voices.bin,tokens.txt,lexicon-us-en.txt,phonemes.zip} lib/{arm64-v8a,x86_64}/libsherpa-onnx-jni.so; do
        [[ "$contents" == *"$item"* ]] || { echo "Missing $item" >&2; exit 1; }
    done
    sha256sum "$apk"
done
