#!/usr/bin/env bash
# usage: manifest-test.sh <src.apk>   -> patches the manifest with the release-dex patcher, rebuilds a test APK, dumps it with aapt2
set -e
cd "$(dirname "$0")"
source /workspace/work/Daphne/setup-env.sh >/dev/null 2>&1; source env.txt
CP=cls:kxml2.jar:json.jar:$APKSIG:apk/fpa-d2j.jar:apk/classes-d2j.jar:$AJ
n=$(basename "$1" .apk); mkdir -p out
java $JOPTS -cp $CP harness.ManifestOnly "$1" out/$n.AndroidManifest.xml
cp "$1" out/$n.manifest-test.apk
(cd out && rm -rf mt && mkdir mt && cp $n.AndroidManifest.xml mt/AndroidManifest.xml && cd mt && zip -q ../$n.manifest-test.apk AndroidManifest.xml)
"$BT/aapt2" dump xmltree --file AndroidManifest.xml out/$n.manifest-test.apk > out/$n.xmltree.txt
"$BT/aapt2" dump badging out/$n.manifest-test.apk 2>&1 | head -3
grep -n "appComponentFactory\|E: queries" -A3 out/$n.xmltree.txt | grep -E "appComponentFactory|queries|moe.shizuku" | head -5
