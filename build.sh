#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:?Set ANDROID_HOME}
export PATH="$sdk/build-tools/34.0.0:$PATH"
jar="$sdk/platforms/android-34/android.jar"
ip=$(python3 -c "import ipaddress; print(ipaddress.IPv4Address(open('desktop/state/address').read().strip()))")
mkdir -p build
tmp=$(mktemp -d build/tmp.XXXXXXXX)
trap 'rm -rf -- "$tmp"' EXIT
mkdir -p "$tmp"/{src,classes,dex,res/raw}
cp -r android/res/drawable "$tmp/res/"
cp desktop/state/cert.pem "$tmp/res/raw/desktop.pem"
sed "s/__LAN_IP__/$ip/g" android/Main.java > "$tmp/src/Main.java"
aapt2 compile --dir "$tmp/res" -o "$tmp/res.zip"
aapt2 link -I "$jar" --manifest android/AndroidManifest.xml --java "$tmp/src" -o "$tmp/base.apk" "$tmp/res.zip"
javac --release 8 -encoding UTF-8 -cp "$jar" -d "$tmp/classes" "$tmp/src/Main.java" "$tmp/src/org/suisheng/community/R.java"
d8 --min-api 26 --lib "$jar" --output "$tmp/dex" "$tmp/classes"/org/suisheng/community/*.class
zip -qj "$tmp/base.apk" "$tmp/dex/classes.dex"
zipalign -f 4 "$tmp/base.apk" "$tmp/aligned.apk"
if [[ ! -f desktop/state/sign.p12 ]]; then
  openssl rand -hex 24 > desktop/state/sign.pass
  keytool -genkeypair -keystore desktop/state/sign.p12 -storepass:file desktop/state/sign.pass -alias voice -keyalg RSA -keysize 3072 -validity 9000 -dname "CN=Suisheng Local" -storetype PKCS12
fi
apksigner sign --ks desktop/state/sign.p12 --ks-pass file:desktop/state/sign.pass --v4-signing-enabled false --out build/Suisheng.apk "$tmp/aligned.apk"
apksigner verify --verbose build/Suisheng.apk
cp build/Suisheng.apk desktop/state/release.apk
printf '{"code":2,"name":"2.0"}\n' > desktop/state/release.json
