#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-/mnt/c/Users/Zhang/Downloads/platform-tools/adb.exe}"
SERIAL="${1:-}"
ADB_CMD=("$ADB")
[ -n "$SERIAL" ] && ADB_CMD+=(-s "$SERIAL")

"${ADB_CMD[@]}" push "$ROOT/shim/out/libt508n_cam_shim.so" /data/local/tmp/libt508n_cam_shim.so
"${ADB_CMD[@]}" push "$ROOT/shim/out/libt508n_gsp_shim.so" /data/local/tmp/libt508n_gsp_shim.so
"${ADB_CMD[@]}" push "$ROOT/shim/out/android.hardware.camera.provider@2.4-service" /data/local/tmp/cam_provider
"${ADB_CMD[@]}" push "$ROOT/shim/out/android.hardware.graphics.composer@2.4-service" /data/local/tmp/hwcomposer

"${ADB_CMD[@]}" shell '/system/bin/su -c "
  rm -rf /data/adb/modules/t508n-cam-shim
  MOD=/data/adb/modules/t508n-515-compat
  rm -rf \$MOD
  mkdir -p \$MOD/files

  cat > \$MOD/module.prop <<\"EOF\"
id=t508n-515-compat
name=TCL T508N Native 5.15 Userspace ABI Shims
version=v2.0
versionCode=2
author=t508n-5.15
description=Open-source userspace ABI shims (32-bit Camera + 64-bit GSP) bridging stock Android 13 5.4 HALs to unmodified native Linux 5.15 uAPI
EOF

  cat > \$MOD/post-fs-data.sh <<\"EOF\"
#!/system/bin/sh
# Only activate on Linux >= 5.15 (leave stock 5.4 slot _b untouched)
case \"\$(uname -r)\" in
  5.4.*) exit 0 ;;
esac

MODDIR=\"\${0%/*}\"
STAGE=/dev/t508n_515_compat

mkdir -p \"\$STAGE\"
mount -t tmpfs -o mode=0755 tmpfs \"\$STAGE\" || exit 0
mkdir -p \"\$STAGE/lib\" \"\$STAGE/lib64\" \"\$STAGE/bin\"

cp \"\$MODDIR/files/libt508n_cam_shim.so\" \"\$STAGE/lib/libt508n_cam_shim.so\"
cp \"\$MODDIR/files/libt508n_gsp_shim.so\" \"\$STAGE/lib64/libt508n_gsp_shim.so\"
cp \"\$MODDIR/files/android.hardware.camera.provider@2.4-service\" \"\$STAGE/bin/android.hardware.camera.provider@2.4-service\"
cp \"\$MODDIR/files/android.hardware.graphics.composer@2.4-service\" \"\$STAGE/bin/android.hardware.graphics.composer@2.4-service\"

chmod 0644 \"\$STAGE/lib/libt508n_cam_shim.so\" \"\$STAGE/lib64/libt508n_gsp_shim.so\"
chmod 0755 \"\$STAGE/bin/android.hardware.camera.provider@2.4-service\" \"\$STAGE/bin/android.hardware.graphics.composer@2.4-service\"
chown 0:0 \"\$STAGE/lib/libt508n_cam_shim.so\" \"\$STAGE/lib64/libt508n_gsp_shim.so\"
chown 0:2000 \"\$STAGE/bin/android.hardware.camera.provider@2.4-service\" \"\$STAGE/bin/android.hardware.graphics.composer@2.4-service\"

chcon u:object_r:vendor_file:s0 \"\$STAGE/lib\" \"\$STAGE/lib/libt508n_cam_shim.so\" \"\$STAGE/lib64\" \"\$STAGE/lib64/libt508n_gsp_shim.so\"
chcon u:object_r:hal_camera_default_exec:s0 \"\$STAGE/bin/android.hardware.camera.provider@2.4-service\"
chcon u:object_r:hal_graphics_composer_default_exec:s0 \"\$STAGE/bin/android.hardware.graphics.composer@2.4-service\"

mount -t overlay overlay -o ro,lowerdir=\"\$STAGE/lib:/vendor/lib\" /vendor/lib
mount -t overlay overlay -o ro,lowerdir=\"\$STAGE/lib64:/vendor/lib64\" /vendor/lib64
mount --bind \"\$STAGE/bin/android.hardware.camera.provider@2.4-service\" /vendor/bin/hw/android.hardware.camera.provider@2.4-service
mount --bind \"\$STAGE/bin/android.hardware.graphics.composer@2.4-service\" /vendor/bin/hw/android.hardware.graphics.composer@2.4-service
EOF

  cp /data/local/tmp/libt508n_cam_shim.so \$MOD/files/libt508n_cam_shim.so
  cp /data/local/tmp/libt508n_gsp_shim.so \$MOD/files/libt508n_gsp_shim.so
  cp /data/local/tmp/cam_provider \$MOD/files/android.hardware.camera.provider@2.4-service
  cp /data/local/tmp/hwcomposer \$MOD/files/android.hardware.graphics.composer@2.4-service
  chmod 0644 \$MOD/module.prop \$MOD/files/*.so
  chmod 0755 \$MOD/post-fs-data.sh \$MOD/files/android.hardware.*
  rm -f /data/local/tmp/libt508n_cam_shim.so /data/local/tmp/libt508n_gsp_shim.so /data/local/tmp/cam_provider /data/local/tmp/hwcomposer
  ls -la \$MOD \$MOD/files
"'
