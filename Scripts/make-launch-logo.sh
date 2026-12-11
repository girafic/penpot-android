#!/bin/bash
# The launch logo, as the iOS app's LaunchLogo: the eye above "Viewer" and "for Penpot",
# black on light, white on dark (Scripts/launch-logo/lockup-b-*.svg, the iOS app's
# ~/DEV/viewer-for-penpot-promo/icon-source/round5-gradient). 104 × 114 dp, drawn at 4× (xxxhdpi); Android scales
# it for lower densities. Its even-odd clip path has no VectorDrawable equivalent, hence PNG.
# Needs rsvg-convert (librsvg).
set -euo pipefail
cd "$(dirname "$0")/.."
rsvg-convert -w 416 -h 456 Scripts/launch-logo/lockup-b-black.svg -o app/src/main/res/drawable-xxxhdpi/launch_logo.png
rsvg-convert -w 416 -h 456 Scripts/launch-logo/lockup-b-white.svg -o app/src/main/res/drawable-night-xxxhdpi/launch_logo.png
echo "launch_logo.png written"
