#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
logo=docs/mockups/tepetl-logo-512.png
resources=androidApp/src/main/res

while read -r density canvas width; do
    destination="$resources/mipmap-$density"
    mkdir -p "$destination"
    foreground="$destination/ic_launcher_foreground.png"
    magick "$logo" -resize "${width}x${width}" -background none -gravity center \
        -extent "${canvas}x${canvas}" -strip "PNG32:$foreground"
    magick "$foreground" -channel RGB -evaluate set 0 +channel -strip \
        "PNG32:$destination/ic_launcher_monochrome.png"
done <<'SIZES'
mdpi 108 62
hdpi 162 93
xhdpi 216 124
xxhdpi 324 186
xxxhdpi 432 248
SIZES
