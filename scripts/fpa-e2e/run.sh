#!/usr/bin/env bash
# usage: run.sh <src.apk> <out.apk> <bypass 0-3> <dynamic true|false> [official.apk]
cd "$(dirname "$0")"
source /workspace/work/Daphne/setup-env.sh >/dev/null 2>&1; source env.txt
rm -rf /tmp/fpa-e2e-cache
CP=cls:kxml2.jar:json.jar:$APKSIG:apk/fpa-d2j.jar:apk/classes.jar:$AJ
java $JOPTS -Daapt2=$BT/aapt2 -cp $CP harness.Main "$1" "$2" apk/assets "$3" "$4" 1 "${5:-}"
