#!/usr/bin/env bash
# Builds HaidarTV.apk without Gradle, using Ubuntu's Android packages:
#   apt-get install -y aapt apksigner zipalign dalvik-exchange android-sdk-platform-23
# The signing key is read from $KEYSTORE (default: android/haidartv.jks, kept out of git).
# Updates must be signed with the same key, or Android refuses to install them over the old version.
set -euo pipefail
cd "$(dirname "$0")"

SDK=/usr/lib/android-sdk/platforms/android-23/android.jar
KEYSTORE=${KEYSTORE:-haidartv.jks}
KSPASS=${KSPASS:-haidartv}

if [ ! -f "$KEYSTORE" ]; then
  echo "Creating signing key $KEYSTORE (keep it to sign future updates)"
  keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KSPASS" -keypass "$KSPASS" -alias haidartv \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Haidar TV" >/dev/null
fi

rm -rf build && mkdir -p build/gen build/obj build/assets
cp ../home.html build/assets/home.html

aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -A build/assets -I "$SDK" -F build/unsigned.apk
javac -nowarn --release 8 -classpath "$SDK" -d build/obj \
  build/gen/com/haidar/tvhome/R.java src/com/haidar/tvhome/MainActivity.java
dalvik-exchange --dex --output=build/classes.dex build/obj
(cd build && cp unsigned.apk app.apk && aapt add app.apk classes.dex >/dev/null)
zipalign -f 4 build/app.apk build/aligned.apk
apksigner sign --ks "$KEYSTORE" --ks-pass "pass:$KSPASS" --out HaidarTV.apk build/aligned.apk
apksigner verify HaidarTV.apk && echo "Built android/HaidarTV.apk"
