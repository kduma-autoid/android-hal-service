#!/bin/bash
# Renders the app store listing images into branding/store/sunmi/ (stable) and branding/store/sunmi-dev/
# (development build). Needs macOS (sips) and Google Chrome (SVG → PNG with transparency; CHROME overrides).
set -euo pipefail
cd "$(dirname "$0")/../.."
chrome="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# export_icon <svg> <png>
export_icon() {
    printf '<!doctype html><style>html,body{margin:0;background:transparent;overflow:hidden}img{display:block;width:1024px;height:1024px}</style><img src="file://%s">' "$PWD/$1" >"$work/icon.html"
    "$chrome" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 \
        --default-background-color=00000000 --window-size=1024,1024 --screenshot="$work/icon.png" "file://$work/icon.html" >/dev/null 2>&1
    # sips writes a less compact PNG than Chrome, which keeps the icon above the store's 10 KB minimum.
    sips -z 144 144 "$work/icon.png" --out "$2" >/dev/null
}

# export_set <gradle variant> <icon svg> <output dir>
export_set() {
    local variant=$1 icon=$2 out=$3
    local raw="$PWD/service/hal-service/build/outputs/store/$variant"

    rm -rf "$raw"
    ./gradlew ":service:hal-service:test${variant}DebugUnitTest" --tests '*StoreScreenshotTest' \
        --rerun -Phal.screenshots=true -Phal.screenshots.dir="$raw"

    rm -rf "$out/portrait" "$out/landscape"
    mkdir -p "$out/portrait" "$out/landscape"
    export_icon "$icon" "$out/icon-144.png"

    local file name target width height
    for file in "$raw"/store/*.png; do
        name=$(basename "$file")
        case "$name" in
            *landscape*) target="$out/landscape/${name%-store-*}"; height=480; width=854 ;;
            *) target="$out/portrait/${name%-store-*}"; height=854; width=480 ;;
        esac
        sips -z "$height" "$width" "$file" --out "$target.png" >/dev/null
        # The store limit is 100 KB per screenshot.
        if [ "$(stat -f %z "$target.png")" -ge 100000 ]; then
            sips -s format jpeg -s formatOptions 85 "$target.png" --out "$target.jpg" >/dev/null
            rm "$target.png"
        fi
    done

    stat -f '%z %N' "$out/icon-144.png" "$out"/portrait/* "$out"/landscape/*
}

export_set SunmiStable branding/hal-icon.svg branding/store/sunmi
export_set SunmiDevelopment branding/hal-icon-dev.svg branding/store/sunmi-dev
