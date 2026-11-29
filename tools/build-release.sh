#!/bin/zsh
set -eu
cd "${0:A:h:h}"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
if [[ -z "${DOUGA_STORE_PASSWORD:-}" ]]; then
  read -rs 'DOUGA_STORE_PASSWORD?署名鍵のパスワード: '
  print
  export DOUGA_STORE_PASSWORD
fi
export DOUGA_KEYSTORE="${DOUGA_KEYSTORE:-$HOME/my-release-key.jks}"
export DOUGA_KEY_ALIAS="${DOUGA_KEY_ALIAS:-my-key-alias}"
export DOUGA_KEY_PASSWORD="${DOUGA_KEY_PASSWORD:-$DOUGA_STORE_PASSWORD}"
export DOUGA_OFFLINE="${DOUGA_OFFLINE:-1}"
python3 tools/build-unsigned.py
BT="$ANDROID_HOME/build-tools/35.0.0"
"$BT/apksigner" sign --ks "$DOUGA_KEYSTORE" --ks-key-alias "$DOUGA_KEY_ALIAS" \
  --ks-pass env:DOUGA_STORE_PASSWORD --key-pass env:DOUGA_KEY_PASSWORD \
  --out kantan-douga.apk kantan-douga-unsigned.apk
cp kantan-douga-unsigned.aab kantan-douga.aab
"$JAVA_HOME/bin/jarsigner" -keystore "$DOUGA_KEYSTORE" -storepass:env DOUGA_STORE_PASSWORD \
  -keypass:env DOUGA_KEY_PASSWORD -sigalg SHA256withRSA -digestalg SHA-256 \
  kantan-douga.aab "$DOUGA_KEY_ALIAS"
"$BT/apksigner" verify --verbose --print-certs kantan-douga.apk
"$JAVA_HOME/bin/jarsigner" -verify kantan-douga.aab
"$BT/zipalign" -c -P 16 4 kantan-douga.apk
shasum -a 256 kantan-douga.apk kantan-douga.aab > SHA256SUMS
rm kantan-douga-unsigned.apk kantan-douga-unsigned.aab
