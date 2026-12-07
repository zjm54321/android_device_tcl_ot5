# Android Device Tree for TCL T508N (`OT5` / `t508n`)

LineageOS-style device configuration, native Linux `5.15.227` LTS bring-up tools, and open-source userspace ABI shims for the **TCL T508N** (China Mobile 5G physical keypad phone, FIH `OT5_CM_FIH`).

## Hardware Specifications

| Component | Details |
|---|---|
| **SoC** | Unisoc T157 / UMS9620 (`qogirn6pro`, 4× Cortex-A76 + 4× Cortex-A55) |
| **GPU** | ARM Mali-G57 (`r40p0`, UK 11.36) |
| **Memory / Storage** | 3 GB RAM / 32 GB eMMC (`erofs` system partitions + `f2fs` inlinecrypt `/data`) |
| **Display** | 3.5" 320×480 RGB888 1-lane MIPI DSI (`ST7365P`), physical size `49×74 mm` (`160 dpi`), 1-wire GPIO10 backlight (`sprd-gpio-1wire-backlight`) |
| **Touchscreen** | FocalTech FT6336U (`i2c3@0x38`, mainline `edt-ft5x06`) |
| **Keypad** | 5×6 physical T9 + D-pad matrix (`sprd-keypad`) + side keys (`gpio-keys`) |
| **PMIC / Charger** | Unisoc UMP9620 PMIC/FGU + TI BQ25601 (`i2c@0x6b`) |
| **Connectivity** | 5G `NR_SA` + VoLTE (`5G_MODEM_V2_23A_W23.50.1_P2`), Unisoc SC2355 (Marlin3-Lite) Wi-Fi 5 + Bluetooth 5.0 |
| **Cameras** | Rear 5 MP (`gc05a2`, 2592×1944) + Front 2 MP (`gc02m1`, 1600×1200) + OCP8137 Flash |
| **Audio** | Unisoc UMP9620 Codec + VBC v4 + AGDSP (`31` ALSA nodes) |
| **Kernel** | Final Linux `5.15.227` LTS (`android13-5.15-lts`) + native 5.15 DTB/DTBO + KernelSU-Next `v3.4.2` |

## Companion Kernel Repository

- [`zjm54321/android_kernel_tcl_ums9620`](https://github.com/zjm54321/android_kernel_tcl_ums9620) (branch `lineage-20`, mapped via `lineage.dependencies` to `kernel/tcl/ums9620`, defconfig `t508n_defconfig`).
- Native 5.15 device tree sources live directly in the kernel tree:
  - `arch/arm64/boot/dts/sprd/ums9620-t508n.dts`
  - `arch/arm64/boot/dts/sprd/ums9620-t508n-overlay.dts`
  - `arch/arm64/boot/dts/sprd/reserved-memory/ums9620-t508n.dtsi`
  - `arch/arm64/boot/dts/sprd/lcd/lcd_st7365p_sitronix_mipi_fhd.dtsi`

## Repository Structure

```
.
├── Android.bp / Android.mk / AndroidProducts.mk
├── BoardConfig.mk              # Verified partition sizes, boot v4, A/B & Virtual A/B, kernel target
├── device.mk                   # Product config, 160 dpi crisp LCD override, keylayouts & fstab
├── lineage_t508n.mk            # LineageOS product definition
├── lineage.dependencies        # Points to zjm54321/android_kernel_tcl_ums9620
├── rootdir/etc/fstab.OT5       # Verified fstab for eMMC/erofs/f2fs inlinecrypt
├── keylayout/                  # Full 20-key sprd-keypad.kl & gpio-keys.kl
├── ksu-compat/                 # Open-source 5.4->5.15 userspace ABI shims (Camera + GSP) for stock Android 13
└── tools/                      # Standalone kernel build (build.sh) & stock A/B image packer (pack.py)
```

## Stock Android 13 Userspace Compatibility (`ksu-compat/`)

To keep the Linux `5.15.227` kernel clean and directly reusable for future LineageOS builds without carrying legacy 5.4 HAL ioctl hacks in kernel space, all stock Android 13 (5.4) userspace ABI bridges live in `ksu-compat/`:

- **`t508n_cam_shim.c`** (32-bit ARM, 7.2 KB): Translates stock 5.4 `/dev/sprd_sensor` VDD enums and `/dev/sprd_image` ioctl structs to pure 5.15 uAPI, preserving 100% of stock camera features (5 MP rear, 2 MP front, 3A/AE/AWB/ALSC/ATM, FaceDetect, Flash, JPEG HW).
- **`t508n_gsp_shim.c`** (64-bit ARM64, 8.2 KB): Translates stock 5.4 `/dev/dri/card0` GSP capability & R9P0 trigger structs (9,708 B -> 17,900 B + release fence copyback) to pure 5.15 uAPI.
- **`install-ksu-module.sh`**: Installs both shims as a single read-only `tmpfs` + `overlayfs` KernelSU module (`t508n-515-compat`) with an automatic `uname -r` guard so booting stock Linux `5.4.*` on slot `_b` bypasses it completely.
- **Runtime slot redirect**: `init/main.c` only redirects `slot_suffix=_a -> _b` when `t508n.slot_b_super=1` is passed in `vendor_boot` cmdline (`tools/pack.py`), so the exact same compiled kernel `Image` boots LineageOS natively on any slot without recompiling.

## Standalone Kernel Build & Flash (Slot `_a`, Keeping Stock `_b` Untouched)

```bash
# 1. Build kernel + modules + native DTB/DTBO
./tools/build.sh --defconfig Image modules sprd/ums9620-t508n.dtb sprd/ums9620-t508n-overlay.dtbo

# 2. Pack boot_a.img, vendor_boot_a.img, dtbo_a.img, misc_slot_a_*.img
python3 ./tools/pack.py

# 3. Build & install unified KernelSU userspace compat module (for stock Android 13)
./ksu-compat/build.sh
./ksu-compat/install-ksu-module.sh
```

## Recovery

Switch back to untouched stock 5.4 on slot `_b` at any time via `fastboot set_active b`, or restore `misc` via Unisoc BROM `spd_dump`.
