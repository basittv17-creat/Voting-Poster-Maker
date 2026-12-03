#!/usr/bin/env bash
set -euo pipefail

apk=${1:?Usage: check-16kb-alignment.sh <apk>}
[[ -s "$apk" ]] || { echo "APK not found or empty: $apk" >&2; exit 2; }
command -v unzip >/dev/null || { echo "unzip is required" >&2; exit 2; }
command -v readelf >/dev/null || { echo "readelf (binutils) is required" >&2; exit 2; }

tmp_dir=$(mktemp -d)
trap 'rm -rf "$tmp_dir"' EXIT
unzip -qq "$apk" 'lib/arm64-v8a/*.so' 'lib/x86_64/*.so' -d "$tmp_dir"

mapfile -d '' libraries < <(
  find "$tmp_dir/lib/arm64-v8a" "$tmp_dir/lib/x86_64" -type f -name '*.so' -print0 2>/dev/null || true
)

if ((${#libraries[@]} == 0)); then
  echo "No arm64-v8a or x86_64 shared libraries found; 16 KB ELF check is not applicable."
  exit 0
fi

for library in "${libraries[@]}"; do
  relative=${library#"$tmp_dir/"}
  mapfile -t alignments < <(readelf -lW "$library" | awk '$1 == "LOAD" { print $NF }')
  if ((${#alignments[@]} == 0)); then
    echo "ERROR: no ELF LOAD segments found in $relative" >&2
    exit 1
  fi
  for alignment in "${alignments[@]}"; do
    value=$((alignment))
    if ((value < 16384)); then
      echo "UNALIGNED: $relative has a LOAD segment alignment of $alignment (requires at least 0x4000)." >&2
      exit 1
    fi
  done
  echo "ALIGNED: $relative (${#alignments[@]} LOAD segments, all at least 16 KB)"
done

echo "All 64-bit native libraries support 16 KB ELF segment alignment."
