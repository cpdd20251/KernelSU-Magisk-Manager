#!/system/bin/sh
# Magisk boot image patcher for the Magisk backend fork.
#
# The values below are replaced by the app before this script is executed.
M=/data/adb/magisk
D=/storage/emulated/0/Download
# Work in /cache when possible: it is a separate partition and on these pens
# /data is routinely within a few MB of full. Fall back to /data/local/tmp.
if mkdir -p /cache/magisk-patch 2>/dev/null && [ -w /cache/magisk-patch ]; then
  W=/cache/magisk-patch
else
  W=/data/local/tmp/magisk-patch
fi

# awk is not present in this ROM's toybox, so parse df with the shell itself.
avail_kb() {
  set -- $(df -k "$1" 2>/dev/null | tail -n +2 | head -n 1)
  echo "${4:-0}"
}

SOURCE="@SOURCE@"
PARTITION="@PARTITION@"
BOOTMODE="@BOOTMODE@"
KEEPVERITY="@KEEPVERITY@"
KEEPFORCEENCRYPT="@KEEPFORCEENCRYPT@"
PATCHVBMETAFLAG="@PATCHVBMETAFLAG@"
RECOVERYMODE="@RECOVERYMODE@"

export KEEPVERITY KEEPFORCEENCRYPT PATCHVBMETAFLAG

# Never leave the workspace (boot dump + repacked image, tens of MB) behind:
# /data on these devices is tiny and fills up quickly.
cleanup() { cd / 2>/dev/null; rm -rf "$W"; }
trap cleanup EXIT INT TERM HUP

if [ -n "$PARTITION" ]; then
  BYNAME=$(ls -d /dev/block/by-name /dev/block/platform/*/by-name /dev/block/platform/*/*/by-name 2>/dev/null | head -n1)
  [ -n "$BYNAME" ] || { echo "__ERR 找不到分区表"; exit 13; }
  PART="$BYNAME/$PARTITION"
  [ -e "$PART" ] || { echo "__ERR 分区不存在: $PART"; exit 13; }
fi

rm -rf "$W"
mkdir -p "$W" || { echo "__ERR 创建临时目录失败"; exit 10; }

# Unpacking and repacking needs roughly three copies of the image plus slack.
# Check up front so the user gets a real message instead of a bare ENOSPC
# somewhere in the middle of the patch.
if [ -n "$PARTITION" ]; then
  PSIZE=$(blockdev --getsize64 "$PART" 2>/dev/null)
else
  PSIZE=$(stat -c %s "$SOURCE" 2>/dev/null)
fi
case "$PSIZE" in ''|*[!0-9]*) PSIZE=33554432 ;; esac
NEED_KB=$(( PSIZE / 1024 * 3 + 8192 ))
WAVAIL=$(avail_kb "$W")
case "$WAVAIL" in ''|*[!0-9]*) WAVAIL=0 ;; esac
if [ "$WAVAIL" -lt "$NEED_KB" ]; then
  echo "__ERR 存储空间不足：$W 只剩 $(( WAVAIL / 1024 )) MB，修补需要 $(( NEED_KB / 1024 )) MB"
  exit 15
fi

cp -af "$M/." "$W/" || { echo "__ERR 复制 Magisk 工具失败"; exit 11; }
cd "$W" || { echo "__ERR 进入临时目录失败"; exit 10; }

if [ -n "$PARTITION" ]; then
  dd if="$PART" of=boot.img bs=4096 2>/dev/null || { echo "__ERR 读取 boot 分区失败"; exit 12; }
  [ -s boot.img ] || { echo "__ERR 读取 boot 分区为空"; exit 12; }
  BK="$D/boot_backup-$(date +%Y%m%d_%H%M%S).img"
  DBACK=$(avail_kb "$D")
  case "$DBACK" in ''|*[!0-9]*) DBACK=0 ;; esac
  NEEDB_KB=$(( PSIZE / 1024 + 4096 ))
  if [ "$DBACK" -lt "$NEEDB_KB" ]; then
    echo "__ERR Download 空间不足，放不下 boot 备份（约需 $(( NEEDB_KB / 1024 )) MB，可用 $(( DBACK / 1024 )) MB）"
    exit 14
  fi
  cp -f boot.img "$BK" || { echo "__ERR 备份 boot 分区到 Download 失败"; exit 14; }
  chmod 0644 "$BK"
  echo "__BACKUP $BK"
else
  cp -f "$SOURCE" boot.img || { echo "__ERR 复制所选镜像失败"; exit 12; }
fi

# magiskboot mis-detects this MTK zImage kernel as gzip, so unpack without any
# decompression and only handle the ramdisk ourselves.
./magiskboot unpack -n boot.img > unpack.log 2>&1 || { cat unpack.log; echo "__ERR 解包 boot 镜像失败"; exit 20; }

RD=ramdisk.cpio
if [ -f "$RD" ] && ./magiskboot decompress "$RD" ramdisk.raw >/dev/null 2>&1; then
  RD=ramdisk.raw
fi
[ -f "$RD" ] || { echo "__ERR 镜像中没有 ramdisk"; exit 21; }

./magiskboot cpio "$RD" test
STATUS=$?
case $STATUS in
  0)
    SHA1=$(./magiskboot sha1 boot.img 2>/dev/null)
    cp -af "$RD" ramdisk.orig
    ;;
  1)
    ./magiskboot cpio "$RD" "extract .backup/.magisk config.orig" "restore" >/dev/null 2>&1
    cp -af "$RD" ramdisk.orig
    ;;
  *)
    echo "__ERR 不支持的 ramdisk（可能被其他工具修补过），请使用原厂 boot 镜像"
    exit 22
    ;;
esac

PREINIT=""
if [ -f config.orig ]; then
  S=$(grep '^SHA1=' config.orig 2>/dev/null | cut -d= -f2-)
  [ -n "$S" ] && SHA1=$S
  if [ "$BOOTMODE" != "true" ]; then
    PREINIT=$(grep '^PREINITDEVICE=' config.orig 2>/dev/null | cut -d= -f2-)
  fi
  rm -f config.orig
fi
if [ "$BOOTMODE" = "true" ] && [ -z "$PREINIT" ]; then
  PREINIT=$(./magisk --preinit-device 2>/dev/null)
fi

./magiskboot compress=xz magisk magisk.xz >/dev/null 2>&1 || { echo "__ERR 压缩 magisk 失败"; exit 23; }
./magiskboot compress=xz init-ld init-ld.xz >/dev/null 2>&1 || { echo "__ERR 压缩 init-ld 失败"; exit 23; }

{
  echo "KEEPVERITY=$KEEPVERITY"
  echo "KEEPFORCEENCRYPT=$KEEPFORCEENCRYPT"
  echo "RECOVERYMODE=$RECOVERYMODE"
  echo "VENDORBOOT=false"
  [ -n "$PREINIT" ] && echo "PREINITDEVICE=$PREINIT"
  [ -n "$SHA1" ] && echo "SHA1=$SHA1"
} > config

./magiskboot cpio "$RD" \
  "add 0750 init magiskinit" \
  "mkdir 0750 overlay.d" \
  "mkdir 0750 overlay.d/sbin" \
  "add 0644 overlay.d/sbin/magisk.xz magisk.xz" \
  "add 0644 overlay.d/sbin/init-ld.xz init-ld.xz" \
  "patch" \
  "backup ramdisk.orig" \
  "mkdir 000 .backup" \
  "add 000 .backup/.magisk config" > cpio.log 2>&1 || { cat cpio.log; echo "__ERR 修补 ramdisk 失败"; exit 24; }

for dt in dtb kernel_dtb extra; do
  if [ -f "$dt" ]; then
    ./magiskboot dtb "$dt" test >/dev/null 2>&1 || { echo "__ERR 不支持的 $dt（可能被旧版 Magisk 修补过）"; exit 25; }
    ./magiskboot dtb "$dt" patch >/dev/null 2>&1 || true
  fi
done

./magiskboot compress=gzip "$RD" ramdisk.new >/dev/null 2>&1 || { echo "__ERR 重新压缩 ramdisk 失败"; exit 26; }
cp -f ramdisk.new ramdisk.cpio

./magiskboot repack -n boot.img new-boot.img > repack.log 2>&1 || { cat repack.log; echo "__ERR 重新打包失败"; exit 27; }
[ -s new-boot.img ] || { echo "__ERR 输出镜像为空"; exit 27; }

if [ -n "$PARTITION" ]; then
  rm -rf verify && mkdir -p verify
  cp -f new-boot.img verify/ && cd verify
  "$M/magiskboot" unpack -n new-boot.img >/dev/null 2>&1 || { cd ..; echo "__ERR 校验输出镜像失败"; exit 28; }
  if [ -f ramdisk.cpio ] && "$M/magiskboot" decompress ramdisk.cpio ramdisk.raw >/dev/null 2>&1; then :; fi
  "$M/magiskboot" cpio ramdisk.raw test >/dev/null 2>&1
  [ $? -eq 1 ] || { cd ..; echo "__ERR 校验输出镜像 ramdisk 失败"; exit 28; }
  cd ..
  S1=$(wc -c < boot.img)
  S2=$(wc -c < new-boot.img)
  [ "$S2" -le "$S1" ] || { echo "__ERR 输出镜像大于分区"; exit 29; }
  dd if=new-boot.img of="$PART" bs=4096 2>/dev/null || { echo "__ERR 写入 boot 分区失败"; exit 30; }
  sync
  echo "__OK 已写入 $PART；重启后生效。原 boot 备份：$BK"
else
  OUT="$D/magisk_patched-$(date +%Y%m%d_%H%M%S).img"
  cp -f new-boot.img "$OUT" || { echo "__ERR 保存到 Download 失败"; exit 31; }
  chmod 0644 "$OUT"
  echo "__OK $OUT"
fi

rm -rf "$W"
exit 0
