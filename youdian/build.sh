#!/bin/bash
# Builds 游典's J2ME runtime (J2ME Loader's MIDP runtime without its UI) into youdian/out:
#   j2me-runtime-<commit>.zip = runtime.jar (classes.dex + assets/, no Android resources)
#                               + lib/arm64-v8a/*.so
#   j2me-runtime-<commit>.json = each file's size and sha256 (the App checks them before loading).
# Needs JDK 17, the Android SDK (build-tools 36, android-35) and NDK 27.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}
SDK=${ANDROID_SDK:-/opt/homebrew/share/android-commandlinetools}
NDK=${NDK:-$SDK/ndk/27.2.12479018}
BT=$SDK/build-tools/36.0.0
ABIS=${ABIS:-arm64-v8a}
COMMIT=$(git rev-parse --short=7 HEAD)
if [ -n "$(git status --porcelain -- app dexlib youdian/src youdian/libretro youdian/*.sh youdian/*.txt)" ]; then COMMIT="$COMMIT-dirty"; fi
OUT=youdian/out; WORK=youdian/out/work
rm -rf "$WORK"; mkdir -p "$WORK/stage/lib" "$OUT"

echo "== javac"
youdian/compile.sh "$WORK/classes"
echo "== d8"
"$BT/d8" --release --min-api 24 --output "$WORK" \
  --lib "$SDK/platforms/android-35/android.jar" \
  $(find "$WORK/classes" -name '*.class') \
  youdian/deps/zip4j-*.jar youdian/deps/asm-*.jar youdian/deps/pngj-*.jar youdian/deps/gson-*.jar
echo "== runtime.jar"
mkdir -p "$WORK/jar/assets"
cp "$WORK/classes.dex" "$WORK/jar/"
cp -R app/src/main/assets/shaders app/src/main/assets/defaults app/src/main/assets/Roboto-Regular.ttf "$WORK/jar/assets/"
# Java resources the libraries carry (zip4j, gson: none needed at run time beyond classes).
find "$WORK/jar" -exec touch -t 202601010000 {} +   # same bytes for the same sources
(cd "$WORK/jar" && rm -f ../runtime.jar && zip -q -X -r -D ../runtime.jar classes.dex assets)
cp "$WORK/runtime.jar" "$WORK/stage/runtime.jar"

echo "== ndk-build ($ABIS)"
"$NDK/ndk-build" -j8 -C app/src/main/cpp \
  NDK_PROJECT_PATH=null APP_BUILD_SCRIPT=Android.mk NDK_APPLICATION_MK=Application.mk \
  APP_ABI="$ABIS" APP_PLATFORM=android-24 NDK_MODULE_PATH="$PWD/youdian" \
  NDK_OUT="$PWD/$WORK/ndk-obj" NDK_LIBS_OUT="$PWD/$WORK/ndk-libs" >"$WORK/ndk.log" 2>&1 || { tail -40 "$WORK/ndk.log"; exit 1; }
for abi in $ABIS; do
  mkdir -p "$WORK/stage/lib/$abi"
  cp "$WORK/ndk-libs/$abi/"*.so "$WORK/stage/lib/$abi/"
  # The player's way in: the runtime as a libretro core (youdian/libretro).
  "$NDK"/toolchains/llvm/prebuilt/*/bin/clang++ --target=aarch64-linux-android24 -std=c++17 -O2 -fPIC -shared \
    -static-libstdc++ -s -Wl,-z,max-page-size=16384 -Wl,--build-id=none -o "$WORK/stage/lib/$abi/j2me_libretro_android.so" \
    youdian/libretro/j2me_libretro.cpp -llog
done

echo "== package"
find "$WORK/stage" -exec touch -t 202601010000 {} +
NAME=j2me-runtime-$COMMIT
(cd "$WORK/stage" && rm -f "../../$NAME.zip" && find . -type f | sed 's|^\./||' | sort | zip -q -X -D "../../$NAME.zip" -@)
python3 - "$WORK/stage" "$OUT/$NAME.json" "$COMMIT" <<'PY'
import hashlib, json, os, sys
root, out, commit = sys.argv[1:4]
files = {}
for d, _, names in os.walk(root):
    for n in sorted(names):
        p = os.path.join(d, n)
        rel = os.path.relpath(p, root)
        files[rel] = {"size": os.path.getsize(p), "sha256": hashlib.sha256(open(p, "rb").read()).hexdigest()}
json.dump({"build": commit, "files": files}, open(out, "w"), indent=1, sort_keys=True)
PY
sha256sum "$OUT/$NAME.zip" 2>/dev/null || shasum -a 256 "$OUT/$NAME.zip"
ls -la "$OUT/$NAME.zip"
