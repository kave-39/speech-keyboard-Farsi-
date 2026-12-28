#!/usr/bin/env bash
# Fetches tinyasr (pinned), builds it for Android and unpacks the Persian model into the app assets.
set -euo pipefail
cd "$(dirname "$0")"
REV=39021c5372df3d311c9968583c60331e03ab097b
if [ ! -d tinyasr ]; then
  git init -q tinyasr
  git -C tinyasr fetch -q --depth 1 https://github.com/dkaraush/tinyasr.git "$REV"
  git -C tinyasr checkout -q FETCH_HEAD
fi
mkdir -p app/src/main/assets
for f in fa.tzf silero_vad.onnx tinypar.tpar; do
  gzip -dc "tinyasr/models/$f.gz" > "app/src/main/assets/$f"
done
rustup target add aarch64-linux-android
# 64-bit only: tinyasr does not compile for armv7.
cargo build --manifest-path tinyasr/Cargo.toml --release --features c-api --lib --target aarch64-linux-android
# The Gradle wrapper is generated here (in an empty project) when it is not committed.
if [ ! -f gradlew ]; then
  d="$(mktemp -d)"; touch "$d/settings.gradle"
  (cd "$d" && gradle wrapper -q --gradle-version 8.11.1)
  cp -r "$d/gradlew" "$d/gradlew.bat" "$d/gradle" .
fi
