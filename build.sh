#!/usr/bin/env bash
# Compila Musse-Quest3.apk v2 sin Gradle: aapt2 + javac + d8 + zipalign + apksigner.
# Dependencias de voz offline: Vosk Android 0.3.75 + JNA 5.13.0 (Maven Central,
# Apache-2.0), solo arm64-v8a. El modelo de voz se descarga en el primer uso.
# Descarga un toolchain mínimo (JDK 17 + platform 34 + build-tools 34) en ./toolchain
# solo si no existe. La clave de firma vive en ./signing (fuera del ZIP de fuentes).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
TC="$ROOT/toolchain"
OUT="${OUT:-$ROOT/../your_files/Musse-Quest3.apk}"
mkdir -p "$TC" "$ROOT/build" "$(dirname "$OUT")"

if [ ! -x "$TC/jdk/bin/javac" ]; then
  echo "Descargando JDK 17 (Temurin)…"
  curl -fsSL -o "$TC/jdk.tar.gz" \
    "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
  mkdir -p "$TC/jdk" && tar xzf "$TC/jdk.tar.gz" -C "$TC/jdk" --strip-components=1
fi
export JAVA_HOME="$TC/jdk" PATH="$TC/jdk/bin:$PATH"

SDK="$TC/android-sdk"
if [ ! -f "$SDK/platforms/android-34/android.jar" ]; then
  echo "Descargando platform android-34…"
  curl -fsSL -o "$TC/plat.zip" \
    "https://dl.google.com/android/repository/platform-34-ext7_r03.zip"
  mkdir -p "$SDK/platforms" && unzip -qo "$TC/plat.zip" -d "$SDK/platforms"
fi
BT="$SDK/build-tools/34.0.0"
if [ ! -x "$BT/aapt2" ]; then
  echo "Descargando build-tools 34…"
  curl -fsSL -o "$TC/bt.zip" \
    "https://dl.google.com/android/repository/build-tools_r34-linux.zip"
  mkdir -p "$BT" "$ROOT/build/bt-tmp"
  unzip -qo "$TC/bt.zip" -d "$ROOT/build/bt-tmp"
  cp -r "$ROOT/build/bt-tmp/android-14/." "$BT/"
fi
ANDROID_JAR="$SDK/platforms/android-34/android.jar"


# --- Dependencias Vosk/JNA (voz offline) ---
DEPS="$TC/deps"; mkdir -p "$DEPS"
if [ ! -f "$DEPS/vosk/classes.jar" ]; then
  echo "Descargando Vosk Android 0.3.75…"
  curl -fsSL -o "$DEPS/vosk.aar" "https://repo1.maven.org/maven2/com/alphacephei/vosk-android/0.3.75/vosk-android-0.3.75.aar"
  mkdir -p "$DEPS/vosk" && unzip -qo "$DEPS/vosk.aar" -d "$DEPS/vosk"
fi
if [ ! -f "$DEPS/jna/classes.jar" ]; then
  echo "Descargando JNA 5.13.0…"
  curl -fsSL -o "$DEPS/jna.aar" "https://repo1.maven.org/maven2/net/java/dev/jna/jna/5.13.0/jna-5.13.0.aar"
  mkdir -p "$DEPS/jna" && unzip -qo "$DEPS/jna.aar" -d "$DEPS/jna"
fi

# --- Clave de firma (se genera una sola vez; consérvala para actualizar) ---
mkdir -p "$ROOT/signing"
if [ ! -f "$ROOT/signing/keystore.jks" ]; then
  head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 32 > "$ROOT/signing/keystore.pass"
  echo >> "$ROOT/signing/keystore.pass"
  chmod 600 "$ROOT/signing/keystore.pass"
  keytool -genkeypair -keystore "$ROOT/signing/keystore.jks" -alias mussequest \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass:file "$ROOT/signing/keystore.pass" \
    -keypass:file "$ROOT/signing/keystore.pass" \
    -dname "CN=Musse Quest, O=Z, C=ES" >/dev/null
  chmod 600 "$ROOT/signing/keystore.jks"
  echo "Keystore nuevo creado en signing/ (no lo compartas ni lo borres)."
fi

# --- Compilación ---
rm -rf "$ROOT/build/gen" "$ROOT/build/classes" "$ROOT/build/dex"
mkdir -p "$ROOT/build/gen" "$ROOT/build/classes" "$ROOT/build/dex"
"$BT/aapt2" compile --dir "$ROOT/res" -o "$ROOT/build/res.zip"
"$BT/aapt2" link -o "$ROOT/build/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" --java "$ROOT/build/gen" "$ROOT/build/res.zip"
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR:$DEPS/vosk/classes.jar:$DEPS/jna/classes.jar" \
  -d "$ROOT/build/classes" \
  $(find "$ROOT/src" "$ROOT/build/gen" -name '*.java')
"$BT/d8" --release --min-api 29 --lib "$ANDROID_JAR" --output "$ROOT/build/dex" \
  $(find "$ROOT/build/classes" -name '*.class') \
  "$DEPS/vosk/classes.jar" "$DEPS/jna/classes.jar"
(cd "$ROOT/build/dex" && zip -q "$ROOT/build/unsigned.apk" classes.dex)
mkdir -p "$ROOT/build/native/lib/arm64-v8a"
cp "$DEPS/vosk/jni/arm64-v8a/libvosk.so" "$DEPS/jna/jni/arm64-v8a/libjnidispatch.so" \
  "$ROOT/build/native/lib/arm64-v8a/"
(cd "$ROOT/build/native" && zip -q -r "$ROOT/build/unsigned.apk" lib)
"$BT/zipalign" -f -p 4 "$ROOT/build/unsigned.apk" "$ROOT/build/aligned.apk"
KS_PASS="$(cat "$ROOT/signing/keystore.pass")"
export KS_PASS
"$BT/apksigner" sign --ks "$ROOT/signing/keystore.jks" --ks-key-alias mussequest \
  --min-sdk-version 24 --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --ks-pass env:KS_PASS --key-pass env:KS_PASS \
  --out "$OUT" "$ROOT/build/aligned.apk"
"$BT/apksigner" verify --verbose --min-sdk-version 24 "$OUT" | head -8
echo "OK: $OUT"
sha256sum "$OUT"; ls -lh "$OUT"
