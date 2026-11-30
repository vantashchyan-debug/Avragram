#!/usr/bin/env bash
# Turns a Swiftgram checkout into Avragram for iPhone.
#   prepare.sh <swiftgram dir>
# Needs AVRA_API_ID and AVRA_API_HASH in the environment (GitHub secrets in CI; never committed).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
SG="$1"
: "${AVRA_API_ID:?AVRA_API_ID is not set}"
: "${AVRA_API_HASH:?AVRA_API_HASH is not set}"

# 1. Build configuration with our own api_id / api_hash
python3 - "$SG" <<'PY'
import json, os, sys
sg = sys.argv[1]
cfg = json.load(open(os.path.join(sg, "build-system/appstore-configuration.json")))
cfg["api_id"] = os.environ["AVRA_API_ID"]
cfg["api_hash"] = os.environ["AVRA_API_HASH"]
cfg.setdefault("sg_config", "")  # Swiftgram's own server settings: none for Avragram
# Sideloaded with a free Apple ID (SideStore, Impactor) the app has no iCloud / Siri entitlements:
# CloudKit throws an exception right after launch (crash ~1 s in, after the intro) and Siri asserts.
cfg["enable_icloud"] = False
cfg["enable_siri"] = False
json.dump(cfg, open(os.path.join(sg, "build-system/avragram-configuration.json"), "w"), indent=2)
PY

# 2. Name on the home screen
python3 - "$SG" <<'PY'
import os, sys
p = os.path.join(sys.argv[1], "Telegram/BUILD")
s = open(p).read()
for fragment in ("AppNameInfoPlist", "TelegramInfoPlist"):
    a = s.index('name = "%s"' % fragment)
    b = s.index('"""', s.index('"""', a) + 3)
    part = s[a:b]
    part = part.replace("<key>CFBundleDisplayName</key>\n    <string>Swiftgram</string>", "<key>CFBundleDisplayName</key>\n    <string>Avragram</string>")
    part = part.replace("<key>CFBundleName</key>\n    <string>Swiftgram</string>", "<key>CFBundleName</key>\n    <string>Avragram</string>")
    s = s[:a] + part + s[b:]
open(p, "w").write(s)
PY

# 2b. "Swiftgram" in the welcome screen and in texts that name the app
for f in "$SG"/Telegram/Telegram-iOS/*.lproj/Localizable.strings; do
  sed -i '' -e 's/^"Tour.Title1" = "Swiftgram";/"Tour.Title1" = "Avragram";/' -e 's/^"Application.Name" = "Swiftgram";/"Application.Name" = "Avragram";/' "$f" 2>/dev/null \
    || sed -i -e 's/^"Tour.Title1" = "Swiftgram";/"Tour.Title1" = "Avragram";/' -e 's/^"Application.Name" = "Swiftgram";/"Application.Name" = "Avragram";/' "$f"
done

# 2c. Every other UI text: "Swiftgram" → "Avragram" in the VALUES of Telegram's and Swiftgram's strings
#     (keys stay, the code looks texts up by them)
python3 - "$SG" <<'PY'
import glob, os, re, sys
sg = sys.argv[1]
files = glob.glob(os.path.join(sg, "Telegram/Telegram-iOS/*.lproj/*.strings")) + glob.glob(os.path.join(sg, "Swiftgram/SGStrings/Strings/*.lproj/*.strings"))
line = re.compile(r'^(\s*"(?:[^"\\]|\\.)*"\s*=\s*)(".*)$')
changed = 0
for f in files:
    raw = open(f, "rb").read()
    enc = "utf-16" if raw[:2] in (b"\xff\xfe", b"\xfe\xff") else "utf-8"
    text = raw.decode(enc)
    out = []
    for l in text.split("\n"):
        m = line.match(l)
        if m and ("Swiftgram" in m.group(2) or "SWIFTGRAM" in m.group(2)):
            l = m.group(1) + m.group(2).replace("Swiftgram", "Avragram").replace("SWIFTGRAM", "AVRAGRAM")
            changed += 1
        out.append(l)
    open(f, "wb").write("\n".join(out).encode(enc))
print("Avragram strings: %d texts renamed" % changed)
PY

# 2d. The Settings → Avragram row icon is ours (overlay adds Avragram.png; drop Swiftgram's PDF)
rm -f "$SG/Swiftgram/SGSettingsUI/Images.xcassets/SwiftgramSettings.imageset/Swiftgram.pdf"

# 3. App icon
cp "$HERE/branding/AppIcon.png" "$SG/Telegram/Telegram-iOS/DefaultAppIcon.xcassets/AppIconLLC.appiconset/Swiftgram.png"
# iOS 26+ takes the home screen icon from the Icon Composer package (glass layers)
rm -rf "$SG/Telegram/Telegram-iOS/Swiftgram.icon/Assets"
mkdir -p "$SG/Telegram/Telegram-iOS/Swiftgram.icon/Assets"
cp "$HERE/branding/icon/icon.json" "$SG/Telegram/Telegram-iOS/Swiftgram.icon/icon.json"
cp "$HERE/branding/icon/Assets/"* "$SG/Telegram/Telegram-iOS/Swiftgram.icon/Assets/"
# the default alternate icon (Settings → Appearance → App Icon) is ours too
for f in "$SG"/Telegram/Telegram-iOS/SGDefault.alticon/*.png; do
  python3 - "$HERE/branding/AppIcon.png" "$f" <<'PY' || cp "$HERE/branding/AppIcon.png" "$f"
import sys, subprocess
src, dst = sys.argv[1], sys.argv[2]
size = subprocess.check_output(["sips", "-g", "pixelWidth", dst]).decode().split()[-1]
subprocess.check_call(["sips", "-z", size, size, src, "--out", dst], stdout=subprocess.DEVNULL)
PY
done

# 3b. Test signing profiles: the ones in Swiftgram/Telegram expired on 2026-10-30; ours are the same
#     profiles re-signed with the same self-signed test certificate, valid until 2030-10-01
cp "$HERE"/codesigning/profiles/*.mobileprovision "$SG/build-system/fake-codesigning/profiles/"

# 4. Avragram sources and resources
if [ -d "$HERE/overlay" ] && [ -n "$(ls -A "$HERE/overlay")" ]; then
  cp -R "$HERE/overlay/." "$SG/"
fi

# 4b. Postbox only lets listed packages depend on it: add Avragram's
python3 - "$SG" <<'PY'
import os, sys
p = os.path.join(sys.argv[1], "submodules/Postbox/BUILD")
s = open(p).read()
if '"//Avragram/AvraUI",' not in s:
    s = s.replace('        "//Telegram",\n', '        "//Telegram",\n        "//Avragram/AvraUI",\n', 1)
    open(p, "w").write(s)
PY

# 5. Patches to Swiftgram / Telegram code
shopt -s nullglob
for p in "$HERE"/patches/*.patch; do
  echo "applying $(basename "$p")"
  git -C "$SG" apply --whitespace=nowarn "$p"
done
echo "Avragram iOS prepared in $SG"
