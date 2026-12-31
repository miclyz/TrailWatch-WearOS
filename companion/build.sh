#!/usr/bin/env bash
# Build TrailWatch Companion without Gradle: aapt2 + javac + d8 + zipalign + apksigner.
#
# Usage:
#   ./build.sh
#   TOOLS_DIR=/path/to/prepared/tools ./build.sh
#
# Environment overrides:
#   TOOLS_DIR      parent directory for the portable toolchain (default: ./.tools)
#   JDK_HOME       JDK 17 root (default: $TOOLS_DIR/jdk-17.0.21.1+2)
#   BUILD_TOOLS    Android build-tools root (default: $TOOLS_DIR/android-14)
#   ANDROID_JAR    android.jar path (default: $TOOLS_DIR/android-13/android.jar)
#   KEYSTORE       signing keystore (default: ~/.android/debug.keystore)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
TOOLS="${TOOLS_DIR:-$ROOT/.tools}"
JDK="${JDK_HOME:-$TOOLS/jdk-17.0.21.1+2}"
BT="${BUILD_TOOLS:-$TOOLS/android-14}"
ANDROID_JAR="${ANDROID_JAR:-$TOOLS/android-13/android.jar}"
KS="${KEYSTORE:-$HOME/.android/debug.keystore}"

need_tools() {
  echo "Portable Android toolchain not found under $TOOLS"
  echo "Download the following and extract them there:"
  echo "  1) JDK 17            -> $JDK"
  echo "     https://adoptium.net/temurin/releases/?version=17"
  echo "  2) Android build-tools r34 -> $BT   (aapt2.exe, d8.bat, zipalign.exe, lib/apksigner.jar)"
  echo "     https://dl.google.com/android/repository/build-tools_r34-windows.zip"
  echo "  3) Android platform 33     -> $ANDROID_JAR"
  echo "     https://dl.google.com/android/repository/platform-33_r02.zip"
  echo "Or point TOOLS_DIR / JDK_HOME / BUILD_TOOLS / ANDROID_JAR to existing installations."
  exit 1
}

[ -x "$BT/aapt2.exe" ] || [ -f "$BT/aapt2.exe" ] || need_tools
[ -f "$ANDROID_JAR" ] || need_tools
[ -x "$JDK/bin/javac.exe" ] || need_tools

export JAVA_HOME="$JDK"
export PATH="$JDK/bin:$PATH"
cd "$ROOT"
rm -rf build
mkdir -p build/gen build/classes build/dex

echo "[1/6] aapt2 compile"
"$BT/aapt2.exe" compile --dir res -o build/res.zip

echo "[2/6] aapt2 link"
"$BT/aapt2.exe" link -o build/base.apk -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml build/res.zip \
  --java build/gen --min-sdk-version 25 --target-sdk-version 28

echo "[3/6] javac"
find java build/gen -name "*.java" > build/sources.txt
"$JDK/bin/javac.exe" -encoding UTF-8 -source 8 -target 8 -nowarn \
  -classpath "$ANDROID_JAR" -d build/classes @build/sources.txt

echo "[4/6] d8"
"$JDK/bin/jar.exe" cf build/classes.jar -C build/classes .
"$BT/d8.bat" --release --lib "$ANDROID_JAR" --min-api 25 --output build/dex build/classes.jar

echo "[5/6] package"
python - <<'PYEOF'
import zipfile, os
with zipfile.ZipFile('build/base.apk', 'r') as zin, \
     zipfile.ZipFile('build/unsigned.apk', 'w', zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        if item.filename == 'classes.dex':
            continue
        zi = zipfile.ZipInfo(item.filename)
        zi.compress_type = item.compress_type
        zout.writestr(zi, zin.read(item.filename))
    with open('build/dex/classes.dex', 'rb') as f:
        zout.writestr('classes.dex', f.read())
print('packaged', os.path.getsize('build/unsigned.apk'))
PYEOF

echo "[6/6] zipalign + sign"
"$BT/zipalign.exe" -f 4 build/unsigned.apk build/aligned.apk
mkdir -p "$(dirname "$KS")"
if [ ! -f "$KS" ]; then
  "$JDK/bin/keytool.exe" -genkeypair -keystore "$KS" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=TrailWatch,O=Muse,C=CN"
fi
"$JDK/bin/java.exe" -jar "$BT/lib/apksigner.jar" sign --ks "$KS" --ks-pass pass:android \
  --key-pass pass:android --ks-key-alias androiddebugkey \
  --min-sdk-version 25 --out TrailWatchCompanion.apk build/aligned.apk
ls -la TrailWatchCompanion.apk
