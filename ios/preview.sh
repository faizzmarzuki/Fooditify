#!/bin/sh
# Build the same SwiftUI views with the macOS SDK for a local preview.
set -eu
cd "$(dirname "$0")/.."
app="${1:-build/Foodify Preview.app}"
mkdir -p "$app/Contents/MacOS" "$app/Contents/Resources"
swiftc -module-cache-path "${MODULE_CACHE:-build/modules}" ios/*.swift -o "$app/Contents/MacOS/Foodify"
cp android/app/src/main/assets/menu.json android/app/src/main/res/drawable-nodpi/*.jpg android/app/src/main/res/drawable-nodpi/*.png "$app/Contents/Resources/"
cat > "$app/Contents/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleExecutable</key><string>Foodify</string>
<key>CFBundleIdentifier</key><string>my.foodify.preview</string>
<key>CFBundleName</key><string>Foodify Preview</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>CFBundleVersion</key><string>1</string>
<key>LSMinimumSystemVersion</key><string>14.0</string>
</dict></plist>
PLIST
codesign --force --sign - "$app"
