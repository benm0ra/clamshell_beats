#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Google Play needs every 64-bit native library to load on devices with 16 KB memory pages. zipalign only checks where a
# library sits in the APK; this checks the library itself: every LOAD segment aligned to 16 KB or more.
#   tools/check-16kb.sh app-release.apk app-play.aab …
set -euo pipefail
[ $# -gt 0 ] || { echo "usage: $0 <apk or aab>…" >&2; exit 2; }
fail=0
for f in "$@"; do
  d=$(mktemp -d)
  unzip -qo "$f" '*.so' -d "$d" || { echo "::error::$f: no native libraries could be read"; exit 1; }
  while IFS= read -r so; do
    case "$so" in */arm64-v8a/*|*/x86_64/*) ;; *) continue ;; esac
    aligns=$(readelf -lW "$so" | awk '$1 == "LOAD" { print $NF }')
    [ -n "$aligns" ] || { echo "::error::$(basename "$f"): ${so#"$d"/} has no LOAD segments"; fail=1; continue; }
    low=$(for a in $aligns; do echo $((a)); done | sort -n | head -1)
    if [ "$low" -lt 16384 ]; then echo "::error::$(basename "$f"): ${so#"$d"/} is aligned to $low bytes, Play needs 16384"; fail=1
    else echo "ok  $(basename "$f"): ${so#"$d"/} ($low)"; fi
  done < <(find "$d" -name '*.so' | sort)
  rm -rf "$d"
done
exit $fail
