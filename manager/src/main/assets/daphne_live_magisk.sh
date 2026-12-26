#!/system/bin/sh
#####################################################################
# Daphne "live Magisk" (实时面具)
#
# Adapted for Daphne from topjohnwu/Magisk scripts/avd_setup.sh
# (GPL-3.0, Magisk commit abfc693, 2026-12-17), the official "live"
# setup Magisk uses on the Android emulator. Same idea as
# voidnullvalue/SnuSnuRoot on real hardware.
#
# Nothing is written to boot, system or vendor: it stops the Android
# framework, mounts a tmpfs as MAGISKTMP, live-patches SELinux policy
# with magiskpolicy, starts magiskd (post-fs-data, service,
# boot-complete) and starts the framework again (one soft restart).
# A reboot undoes everything.
#
# Usage (as root, run by Daphne's root service):
#   sh live.sh detect   print key=value facts, change nothing
#   sh live.sh test     check uid 0 + global mount ns + live policy load
#   sh live.sh run      the full live start (detached by the caller)
#
# Daphne changes vs. avd_setup.sh: work dir /data/local/tmp/daphne-magisk,
# no su re-exec (Daphne already runs as root), enter init's mount
# namespace with busybox nsenter, preflight policy load before the
# framework is stopped, try to continue in the magisk SELinux domain,
# and always start the framework again on exit.
#####################################################################

W=/data/local/tmp/daphne-magisk
MODE="$1"

log() { echo "[daphne $(date +%H:%M:%S 2>/dev/null)] $*"; }

if [ "$MODE" = "detect" ]; then
  echo "uid=$(id -u)"
  echo "ns1=$(readlink /proc/1/ns/mnt 2>/dev/null)"
  echo "nsself=$(readlink /proc/self/ns/mnt 2>/dev/null)"
  echo "selinux=$(getenforce 2>/dev/null)"
  echo "context=$(cat /proc/self/attr/current 2>/dev/null | tr -d '\0')"
  [ -e /system/bin/linker ] && echo "linker=1"
  [ -e /system/bin/linker64 ] && echo "linker64=1"
  echo "abi=$(getprop ro.product.cpu.abi)"
  echo "abilist=$(getprop ro.product.cpu.abilist)"
  echo "sdk=$(getprop ro.build.version.sdk)"
  [ -d /sys/fs/selinux ] && echo "selinuxfs=1"
  [ -w /sys/fs/selinux/load ] && echo "loadw=1"
  [ -f /vendor/etc/selinux/precompiled_sepolicy ] && echo "precompiled=1"
  [ -d /debug_ramdisk ] && echo "debug_ramdisk=1"
  [ -e /sbin ] && echo "sbin=1"
  pidof magiskd >/dev/null 2>&1 && echo "magiskd=1"
  [ -e /data/adb/magisk ] && echo "adbmagisk=1"
  for d in /debug_ramdisk /sbin; do
    [ -e "$d/.magisk/live" ] && echo "live=$d"
  done
  [ -x "$W/magisk" ] && echo "staged=1"
  [ -f "$W/version" ] && echo "version=$(cat $W/version)"
  [ -f "$W/policy_ok" ] && echo "policy=$(cat $W/policy_ok)"
  exit 0
fi

cd "$W" || { echo "ERROR: $W missing"; exit 1; }
chmod 755 busybox magisk* 2>/dev/null

if [ -z "$DAPHNE_STAGE" ]; then
  export DAPHNE_STAGE=1
  export ASH_STANDALONE=1
  if [ "$(./busybox id -u)" -ne 0 ]; then
    echo "ERROR: not running as root (uid $(./busybox id -u)). Live Magisk needs Daphne started with root."
    exit 2
  fi
  if [ "$(readlink /proc/1/ns/mnt)" != "$(readlink /proc/self/ns/mnt)" ]; then
    log "entering init's mount namespace"
    exec ./busybox nsenter -t 1 -m -- ./busybox sh "$0" "$@"
  fi
  exec ./busybox sh "$0" "$@"
fi

cd "$W" || exit 1

if [ "$(readlink /proc/1/ns/mnt)" != "$(readlink /proc/self/ns/mnt)" ]; then
  echo "ERROR: still not in the global mount namespace (nsenter refused)."
  exit 4
fi

policy_test() {
  # An allow rule that every policy already has: reloading proves the policy can be live-loaded
  # without changing what it allows.
  if ./magiskpolicy --live "allow shell shell process fork" 2>&1; then
    echo ok > "$W/policy_ok"
    return 0
  fi
  echo fail > "$W/policy_ok"
  return 1
}

if [ "$MODE" = "test" ]; then
  log "uid $(./busybox id -u), context $(cat /proc/self/attr/current 2>/dev/null | tr -d '\0'), SELinux $(getenforce 2>/dev/null)"
  if policy_test; then echo "POLICY_OK"; exit 0; fi
  echo "POLICY_FAIL"; exit 3
fi

[ "$MODE" = "run" ] || { echo "usage: live.sh detect|test|run"; exit 64; }

mount_tmpfs() {
  # If a file name 'magisk' is in current directory, mount will fail
  mv magisk magisk.tmp
  mount -t tmpfs -o 'mode=0755' magisk $1
  mv magisk.tmp magisk
}

mount_sbin() {
  mount_tmpfs /sbin
  chcon u:object_r:rootfs:s0 /sbin
}

log "live Magisk start (Daphne), $(cat $W/version 2>/dev/null)"

if pidof magiskd >/dev/null 2>&1; then
  log "magiskd is already running, nothing to do"
  exit 0
fi

# Preflight: never stop the framework when the policy cannot be loaded.
if ! policy_test; then
  echo "ERROR: magiskpolicy --live failed: this root cannot load SELinux policy. Nothing was changed."
  exit 3
fi

# Load Magisk's rules now and try to continue in the magisk domain, which can do everything
# below even where the vendor su domain cannot (untested on real hardware).
./magiskpolicy --live --magisk 2>&1
if [ -z "$DAPHNE_CTX" ] && ./busybox runcon u:r:magisk:s0 ./busybox true 2>/dev/null; then
  export DAPHNE_CTX=1
  log "continuing in u:r:magisk:s0"
  exec ./busybox runcon u:r:magisk:s0 ./busybox sh "$0" "$@"
fi

pm install --user current -r -g "$W/magisk.apk" 2>&1

FRAMEWORK_STOPPED=0
restart_framework() {
  if [ "$FRAMEWORK_STOPPED" = "1" ]; then
    log "starting the framework"
    start
    FRAMEWORK_STOPPED=0
  fi
}
trap restart_framework EXIT

# Stop zygote (and previous setup if exists)
magisk --stop 2>/dev/null
FRAMEWORK_STOPPED=1
stop
if [ -d /debug_ramdisk ]; then
  umount -l /debug_ramdisk 2>/dev/null
fi

# Make sure boot completed props are not set to 1
setprop sys.boot_completed 0

# Mount /cache if not already mounted
if ! grep -q ' /cache ' /proc/mounts; then
  mount -t tmpfs -o 'mode=0755' tmpfs /cache
fi

MAGISKTMP=/sbin

# Setup bin overlay
if mount | grep -q rootfs; then
  # Legacy rootfs
  mount -o rw,remount /
  rm -rf /root
  mkdir /root /sbin 2>/dev/null
  chmod 750 /root /sbin
  ln /sbin/* /root
  mount -o ro,remount /
  mount_sbin
  ln -s /root/* /sbin
elif [ -e /sbin ]; then
  # Legacy SAR
  mount_sbin
  mkdir -p /dev/sysroot
  block=$(mount | grep ' / ' | awk '{ print $1 }')
  [ "$block" = "/dev/root" ] && block=/dev/block/vda1
  mount -o ro $block /dev/sysroot
  for file in /dev/sysroot/sbin/*; do
    [ ! -e $file ] && break
    if [ -L $file ]; then
      cp -af $file /sbin
    else
      sfile=/sbin/$(basename $file)
      touch $sfile
      mount -o bind $file $sfile
    fi
  done
  umount -l /dev/sysroot
  rm -rf /dev/sysroot
else
  # Android Q+ without sbin
  MAGISKTMP=/debug_ramdisk
  mount_tmpfs /debug_ramdisk
fi
log "MAGISKTMP=$MAGISKTMP"

# Magisk stuff
MAGISKBIN=/data/adb/magisk
mkdir -p $MAGISKBIN 2>/dev/null
./busybox unzip -oj magisk.apk 'assets/*.sh' -d $MAGISKBIN
mkdir /data/adb/modules 2>/dev/null
mkdir /data/adb/post-fs-data.d 2>/dev/null
mkdir /data/adb/service.d 2>/dev/null

MAGISK_FILES="magisk magiskpolicy"
if [ -e /system/bin/linker ] && [ -e /system/bin/linker64 ] && [ -f ./magisk32 ]; then
  MAGISK_FILES="$MAGISK_FILES magisk32"
fi

for file in $MAGISK_FILES; do
  chmod 755 ./$file
  cp -af ./$file $MAGISKTMP/$file
  cp -af ./$file $MAGISKBIN/$file
done
cp -af ./magiskboot $MAGISKBIN/magiskboot
cp -af ./magiskinit $MAGISKBIN/magiskinit
cp -af ./busybox $MAGISKBIN/busybox

ln -s ./magisk $MAGISKTMP/su
ln -s ./magisk $MAGISKTMP/resetprop
ln -s ./magiskpolicy $MAGISKTMP/supolicy

mkdir -p $MAGISKTMP/.magisk/device
mkdir -p $MAGISKTMP/.magisk/worker
mount_tmpfs $MAGISKTMP/.magisk/worker
mount --make-private $MAGISKTMP/.magisk/worker
touch $MAGISKTMP/.magisk/config
# Create a marker file to understand it is a live setup
touch $MAGISKTMP/.magisk/live

export MAGISKTMP
MAKEDEV=1 $MAGISKTMP/magisk --preinit-device 2>&1

RULESCMD=""
rule="$MAGISKTMP/.magisk/preinit/sepolicy.rule"
[ -f "$rule" ] && RULESCMD="--apply $rule"

# SELinux stuffs
if [ -d /sys/fs/selinux ]; then
  if [ -f /vendor/etc/selinux/precompiled_sepolicy ]; then
    ./magiskpolicy --load /vendor/etc/selinux/precompiled_sepolicy --live --magisk $RULESCMD 2>&1
  elif [ -f /sepolicy ]; then
    ./magiskpolicy --load /sepolicy --live --magisk $RULESCMD 2>&1
  else
    ./magiskpolicy --live --magisk $RULESCMD 2>&1
  fi
fi

# Boot up
log "magisk --post-fs-data"
$MAGISKTMP/magisk --post-fs-data
restart_framework
log "magisk --service"
$MAGISKTMP/magisk --service
# Make sure reset nb prop after zygote starts
sleep 2
log "magisk --boot-complete"
$MAGISKTMP/magisk --boot-complete
log "done"
