#!/usr/bin/env python3
"""Prepare minimally patched prebuilt vendor.img and odm.img for TCL T508N LineageOS 24.0.

Takes clean stock Android 13 (508NCM5N) vendor_b.img and odm_b.img EROFS backups,
applies only the surgical Linux 5.15 / Android 17 Treble compatibility patches,
and repacks EROFS preserving exact uid/gid/mode and SELinux file_contexts.
"""

from __future__ import annotations

import argparse
import os
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

DEVICE_DIR = Path(__file__).resolve().parent.parent
LINEAGE_ROOT = DEVICE_DIR.parents[2]
VENDOR_DIR = LINEAGE_ROOT / "vendor/tcl/t508n"
META_DIR = VENDOR_DIR / "metadata"
OUT_DIR = VENDOR_DIR / "prebuilt"

STOCK_DIR_DEFAULT = Path("/mnt/d/TCLT508N/backup/system")
SHIM_OUT_DEFAULT = Path("/mnt/d/TCLT508N/ksu-compat/out")
MKFS_EROFS = LINEAGE_ROOT / "prebuilts/kernel-build-tools/linux-x86/bin/mkfs.erofs"
ENV_BIN = LINEAGE_ROOT / "result-env/bin/lineageos-24-env"


def run(cmd: list[str], **kwargs) -> None:
    print("+", " ".join(str(c) for c in cmd))
    subprocess.run(cmd, check=True, **kwargs)


def escape_regex_path(path: str) -> str:
    return re.escape(path)


def write_fs_config_and_contexts(
    mount_point: str,
    meta_file: Path,
    root_dir: Path,
    extra_entries: dict[str, tuple[int, int, str, str]],
    fs_config_path: Path,
    file_contexts_path: Path,
) -> None:
    """Generate exact fs_config and file_contexts for every existing path under root_dir."""
    meta: dict[str, tuple[int, int, str, str]] = {}
    if mount_point == "/vendor":
        meta["/vendor"] = (0, 2000, "0755", "u:object_r:vendor_file:s0")
    elif mount_point == "/odm":
        meta["/odm"] = (0, 0, "0755", "u:object_r:vendor_file:s0")

    for line in meta_file.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        parts = line.split("|")
        if len(parts) != 5:
            continue
        p, uid, gid, mode, ctx = parts
        if ctx == "?" or not ctx:
            ctx = "u:object_r:vendor_file:s0"
        meta[p] = (int(uid), int(gid), f"0{mode}" if len(mode) == 3 else mode, ctx)

    meta.update(extra_entries)

    fs_lines: list[str] = []
    fc_lines: list[str] = []

    mp_name = mount_point.lstrip("/")
    root_uid, root_gid, root_mode, root_ctx = meta[mount_point]
    fs_lines.append(f"/ {root_uid} {root_gid} {root_mode}")
    fs_lines.append(f"{mp_name} {root_uid} {root_gid} {root_mode}")
    fc_lines.append(f"{escape_regex_path(mount_point)} {root_ctx}")

    all_paths: list[Path] = []
    for dirpath, dirnames, filenames in os.walk(root_dir):
        dp = Path(dirpath)
        for d in sorted(dirnames):
            all_paths.append(dp / d)
        for f in sorted(filenames):
            all_paths.append(dp / f)

    default_ctx = "u:object_r:vendor_file:s0"
    missing = 0
    for item in sorted(all_paths):
        rel = item.relative_to(root_dir).as_posix()
        abs_p = f"{mount_point}/{rel}"
        if abs_p in meta:
            uid, gid, mode, ctx = meta[abs_p]
        else:
            missing += 1
            if item.is_symlink():
                uid, gid, mode, ctx = 0, 0, "0777", default_ctx
            elif item.is_dir():
                uid, gid, mode, ctx = 0, 2000, "0755", default_ctx
            else:
                uid, gid, mode, ctx = 0, 0, "0644", default_ctx
        fs_lines.append(f"{mp_name}/{rel} {uid} {gid} {mode}")
        fc_lines.append(f"{escape_regex_path(abs_p)} {ctx}")

    # Fallback catch-all at bottom (in case mkfs checks parent/root)
    fc_lines.append(f"{escape_regex_path(mount_point)}(/.*)? {default_ctx}")

    fs_config_path.write_text("\n".join(fs_lines) + "\n", encoding="utf-8")
    file_contexts_path.write_text("\n".join(fc_lines) + "\n", encoding="utf-8")
    print(f"  [{mp_name}] wrote {len(all_paths)} entries ({missing} fallback defaults)")


def build_erofs(src_dir: Path, out_img: Path, mount_point: str, fs_config: Path, file_contexts: Path) -> None:
    out_img.parent.mkdir(parents=True, exist_ok=True)
    if out_img.exists():
        out_img.unlink()
    cmd = [
        str(ENV_BIN),
        "-c",
        " ".join(
            [
                str(MKFS_EROFS),
                "-zlz4hc,9",
                "-T",
                "1230768000",
                f"--mount-point={mount_point}",
                f"--fs-config-file={fs_config}",
                f"--file-contexts={file_contexts}",
                str(out_img),
                str(src_dir),
            ]
        ),
    ]
    run(cmd)


def patch_vendor(vendor_root: Path, shim_dir: Path) -> dict[str, tuple[int, int, str, str]]:
    extra: dict[str, tuple[int, int, str, str]] = {}

    # 1. Install 32-bit Camera ABI shim & 64-bit GSP ABI shim
    cam_shim = shim_dir / "libt508n_cam_shim.so"
    gsp_shim = shim_dir / "libt508n_gsp_shim.so"
    cam_svc = shim_dir / "android.hardware.camera.provider@2.4-service"
    gsp_svc = shim_dir / "android.hardware.graphics.composer@2.4-service"

    shutil.copy2(cam_shim, vendor_root / "lib/libt508n_cam_shim.so")
    shutil.copy2(gsp_shim, vendor_root / "lib64/libt508n_gsp_shim.so")
    shutil.copy2(cam_svc, vendor_root / "bin/hw/android.hardware.camera.provider@2.4-service")
    shutil.copy2(gsp_svc, vendor_root / "bin/hw/android.hardware.graphics.composer@2.4-service")

    extra["/vendor/lib/libt508n_cam_shim.so"] = (0, 0, "0644", "u:object_r:vendor_file:s0")
    extra["/vendor/lib64/libt508n_gsp_shim.so"] = (0, 0, "0644", "u:object_r:vendor_file:s0")

    # 2. Install T508N keylayouts (sprd-keypad.kl + AOSP-standard gpio-keys.kl)
    kl_dir = vendor_root / "usr/keylayout"
    shutil.copy2(DEVICE_DIR / "keylayout/sprd-keypad.kl", kl_dir / "sprd-keypad.kl")
    shutil.copy2(DEVICE_DIR / "keylayout/gpio-keys.kl", kl_dir / "gpio-keys.kl")
    extra["/vendor/usr/keylayout/sprd-keypad.kl"] = (0, 0, "0644", "u:object_r:vendor_keylayout_file:s0")
    extra["/vendor/usr/keylayout/gpio-keys.kl"] = (0, 0, "0644", "u:object_r:vendor_keylayout_file:s0")

    # 3. Strip stale stock AVB hashtree flags from vendor/etc/fstab.OT5
    fstab_path = vendor_root / "etc/fstab.OT5"
    fstab = fstab_path.read_text(encoding="utf-8")
    fstab = re.sub(r",?avb_keys=[^,\s]+", "", fstab)
    fstab = re.sub(r",?avb=[^,\s]+", "", fstab).replace(",,", ",")
    fstab_path.write_text(fstab, encoding="utf-8")

    # 3b. Fix USB UDC controller for native Linux 5.15 DWC3 (stock 5.4 used musb-hdrc.0.auto)
    #     and disable Unisoc DPU super-resolution/enhance post-processing that softens 320x480 text
    vbp_path = vendor_root / "build.prop"
    vbp = vbp_path.read_text(encoding="utf-8")
    vbp = vbp.replace("sys.usb.controller=musb-hdrc.0.auto", "sys.usb.controller=25100000.dwc3")
    vbp = vbp.replace("ro.vendor.display.sr=true", "ro.vendor.display.sr=false")
    vbp = vbp.replace("ro.vendor.displayenhance=true", "ro.vendor.displayenhance=false")
    vbp = vbp.replace("ro.surface_flinger.has_HDR_display=true", "ro.surface_flinger.has_HDR_display=false")
    vbp = vbp.replace("ro.product.vendor.manufacturer=FIH", "ro.product.vendor.manufacturer=TCL")
    vbp = vbp.replace("persist.sys.usb.config=mtp,mass_storage", "persist.sys.usb.config=adb")
    vbp_path.write_text(vbp, encoding="utf-8")

    usb_rc_path = vendor_root / "etc/init/hw/init.OT5.usb.rc"
    clean_usb_rc = """# SPDX-FileCopyrightText: 2026 TCL T508N (ot5) LineageOS Contributors
# SPDX-License-Identifier: Apache-2.0
# Clean AOSP/Google ConfigFS USB Gadget for TCL T508N (25100000.dwc3)
# Proper TCL T508N USB descriptors, MSFT100 OS descriptors (os_desc/use 1) for native
# Windows WPD/MTP recognition, standard Google VID 0x18d1 PIDs, zero ghost serial ports.

on init
    mount configfs none /config
    mkdir /config/usb_gadget/g1 0770 shell shell
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee7
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bcdUSB 0x0200
    mkdir /config/usb_gadget/g1/strings/0x409 0770 shell shell
    write /config/usb_gadget/g1/strings/0x409/serialnumber ${ro.serialno}
    write /config/usb_gadget/g1/strings/0x409/manufacturer ${ro.product.manufacturer}
    write /config/usb_gadget/g1/strings/0x409/product ${ro.product.marketname}
    mkdir /config/usb_gadget/g1/configs/b.1 0770 shell shell
    mkdir /config/usb_gadget/g1/configs/b.1/strings/0x409 0770 shell shell
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "Conf 1"
    write /config/usb_gadget/g1/configs/b.1/MaxPower 500
    write /config/usb_gadget/g1/configs/b.1/bmAttributes 0xc0

    mkdir /config/usb_gadget/g1/functions/ffs.adb 0770 shell shell
    mkdir /config/usb_gadget/g1/functions/ffs.mtp 0770 mtp mtp
    mkdir /config/usb_gadget/g1/functions/ffs.ptp 0770 mtp mtp
    mkdir /config/usb_gadget/g1/functions/rndis.gs4 0770 shell shell
    mkdir /config/usb_gadget/g1/functions/accessory.gs2 0770 shell shell
    mkdir /config/usb_gadget/g1/functions/audio_source.gs3 0770 shell shell
    mkdir /config/usb_gadget/g1/functions/midi.gs5 0770 shell shell

    mkdir /dev/usb-ffs 0775 shell shell
    mkdir /dev/usb-ffs/adb 0770 shell shell
    mount functionfs adb /dev/usb-ffs/adb uid=2000,gid=2000
    mkdir /dev/usb-ffs/mtp 0770 mtp mtp
    mkdir /dev/usb-ffs/ptp 0770 mtp mtp
    mount functionfs mtp /dev/usb-ffs/mtp rmode=0770,fmode=0660,uid=1024,gid=1024,no_disconnect=1
    mount functionfs ptp /dev/usb-ffs/ptp rmode=0770,fmode=0660,uid=1024,gid=1024,no_disconnect=1

    setprop sys.usb.mode normal
    setprop sys.usb.mtp.device_type 3
    setprop sys.usb.mtp.batchcancel 1

    write /config/usb_gadget/g1/os_desc/b_vendor_code 0x1
    write /config/usb_gadget/g1/os_desc/qw_sign "MSFT100"
    write /config/usb_gadget/g1/os_desc/use 1
    symlink /config/usb_gadget/g1/configs/b.1 /config/usb_gadget/g1/os_desc/b.1

on boot
    write /config/usb_gadget/g1/strings/0x409/manufacturer ${ro.product.manufacturer}
    write /config/usb_gadget/g1/strings/0x409/product ${ro.product.marketname}
    setprop sys.usb.configfs 1
    setprop sys.usb.config none
    trigger post-boot

on post-boot && property:sys.usb.config=none
    setprop sys.usb.config ${persist.sys.usb.config}

on property:sys.usb.config=none && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/UDC "none"
    stop adbd
    setprop sys.usb.ffs.ready 0
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/bDeviceSubClass 0
    write /config/usb_gadget/g1/bDeviceProtocol 0
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    setprop sys.usb.state ${sys.usb.config}

on property:init.svc.adbd=stopped
    setprop sys.usb.ffs.ready 0

on property:sys.usb.config=adb && property:sys.usb.configfs=1
    start adbd

on property:sys.usb.ffs.ready=1 && property:sys.usb.config=adb && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee7
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 1
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "adb"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/ffs.adb /config/usb_gadget/g1/configs/b.1/f1
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=mtp && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee1
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 1
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "mtp"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/ffs.mtp /config/usb_gadget/g1/configs/b.1/f1
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=mtp,adb && property:sys.usb.configfs=1
    start adbd

on property:sys.usb.ffs.ready=1 && property:sys.usb.config=mtp,adb && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee2
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 1
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "mtp_adb"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/ffs.mtp /config/usb_gadget/g1/configs/b.1/f1
    symlink /config/usb_gadget/g1/functions/ffs.adb /config/usb_gadget/g1/configs/b.1/f2
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=ptp && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee5
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 1
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "ptp"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/ffs.ptp /config/usb_gadget/g1/configs/b.1/f1
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=ptp,adb && property:sys.usb.configfs=1
    start adbd

on property:sys.usb.ffs.ready=1 && property:sys.usb.config=ptp,adb && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee6
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 1
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "ptp_adb"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/ffs.ptp /config/usb_gadget/g1/configs/b.1/f1
    symlink /config/usb_gadget/g1/functions/ffs.adb /config/usb_gadget/g1/configs/b.1/f2
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=rndis && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee3
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 0
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "rndis"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/rndis.gs4 /config/usb_gadget/g1/configs/b.1/f1
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=rndis,adb && property:sys.usb.configfs=1
    start adbd

on property:sys.usb.ffs.ready=1 && property:sys.usb.config=rndis,adb && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee4
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 0
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "rndis_adb"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/rndis.gs4 /config/usb_gadget/g1/configs/b.1/f1
    symlink /config/usb_gadget/g1/functions/ffs.adb /config/usb_gadget/g1/configs/b.1/f2
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=midi && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee8
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 0
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "midi"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/midi.gs5 /config/usb_gadget/g1/configs/b.1/f1
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=midi,adb && property:sys.usb.configfs=1
    start adbd

on property:sys.usb.ffs.ready=1 && property:sys.usb.config=midi,adb && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x4ee9
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 0
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "midi_adb"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/midi.gs5 /config/usb_gadget/g1/configs/b.1/f1
    symlink /config/usb_gadget/g1/functions/ffs.adb /config/usb_gadget/g1/configs/b.1/f2
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=accessory && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x2d00
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 0
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "accessory"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/accessory.gs2 /config/usb_gadget/g1/configs/b.1/f1
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}

on property:sys.usb.config=accessory,adb && property:sys.usb.configfs=1
    start adbd

on property:sys.usb.ffs.ready=1 && property:sys.usb.config=accessory,adb && property:sys.usb.configfs=1
    write /config/usb_gadget/g1/idVendor 0x18d1
    write /config/usb_gadget/g1/idProduct 0x2d01
    write /config/usb_gadget/g1/bcdDevice 0x0440
    write /config/usb_gadget/g1/bDeviceClass 0
    write /config/usb_gadget/g1/os_desc/use 0
    write /config/usb_gadget/g1/configs/b.1/strings/0x409/configuration "accessory_adb"
    rm /config/usb_gadget/g1/configs/b.1/f1
    rm /config/usb_gadget/g1/configs/b.1/f2
    rm /config/usb_gadget/g1/configs/b.1/f3
    symlink /config/usb_gadget/g1/functions/accessory.gs2 /config/usb_gadget/g1/configs/b.1/f1
    symlink /config/usb_gadget/g1/functions/ffs.adb /config/usb_gadget/g1/configs/b.1/f2
    write /config/usb_gadget/g1/UDC ${sys.usb.controller}
    setprop sys.usb.state ${sys.usb.config}
"""
    usb_rc_path.write_text(clean_usb_rc, encoding="utf-8")

    # 3c. Remove dead reference-board fingerprint & 2D face HALs (no hardware on T508N; saves ~24 MB RAM)
    for rel_fp in (
        "etc/init/android.hardware.biometrics.fingerprint@2.1-service.rc",
        "etc/init/vendor-fingerprintmmi-default.rc",
        "etc/permissions/android.hardware.fingerprint.xml",
        "etc/vintf/manifest/android.hardware.biometrics.fingerprint@2.1-service.xml",
        "etc/vintf/manifest/vendor-fingerprintmmi-default.xml",
        "etc/init/face-default.rc",
        "etc/vintf/manifest/face-default.xml",
        "etc/permissions/android.hardware.biometrics.face.xml",
    ):
        fp = vendor_root / rel_fp
        if fp.exists():
            fp.unlink()

    # 3d. Replace stock Unisoc /vendor/bin/charge with native LineageOS /system/bin/charger
    charge_rc_path = vendor_root / "etc/init/charge.rc"
    if charge_rc_path.exists():
        crc = charge_rc_path.read_text(encoding="utf-8")
        crc = crc.replace("    wait_for_prop vendor.all.modules.ready 1\n", "")
        crc = crc.replace("    start vendor.charge\n", "    class_start charger\n")
        charge_rc_path.write_text(crc, encoding="utf-8")

    # 4. Ensure torch + keyboard-backlight sysfs nodes are writable by system_server / KeypadParts
    init_ot5 = vendor_root / "etc/init/hw/init.OT5.rc"
    rc = init_ot5.read_text(encoding="utf-8")
    torch_lines = (
        "    chown system system /sys/class/leds/torch/brightness\n"
        "    chmod 0666 /sys/class/leds/torch/brightness\n"
        "    chown system system /sys/class/leds/keyboard-backlight/brightness\n"
        "    chmod 0666 /sys/class/leds/keyboard-backlight/brightness\n"
    )
    if "chown system system /sys/class/leds/torch/brightness" not in rc:
        rc = rc.replace(
            "    chmod 0666 /sys/class/leds/torch/brightness\n    chmod 0666 /sys/class/leds/keyboard-backlight/brightness\n",
            torch_lines,
        )
        init_ot5.write_text(rc, encoding="utf-8")

    # 5. Add vendor_file_contexts + vendor_sepolicy.cil entries for 5.15 native torch-leds, keyboard-backlight & /dev/ion (removed from A17 plat_file_contexts)
    vfc_path = vendor_root / "etc/selinux/vendor_file_contexts"
    vfc = vfc_path.read_text(encoding="utf-8")
    additions = [
        "/dev/ion u:object_r:ion_device:s0",
        "/sys/devices/platform/torch-leds/leds/torch/brightness u:object_r:sysfs_fih:s0",
        "/sys/devices/platform/soc/soc:aon/64400000.spi/spi_master/spi4/spi4.0/64400000.spi:pmic@0:led-controller@2388/leds/keyboard-backlight/brightness u:object_r:sysfs_fih:s0",
    ]
    for line in additions:
        if line not in vfc:
            vfc = vfc.rstrip("\n") + "\n" + line + "\n"
    vfc_path.write_text(vfc, encoding="utf-8")

    vcil_path = vendor_root / "etc/selinux/vendor_sepolicy.cil"
    vcil = vcil_path.read_text(encoding="utf-8")
    cil_additions = [
        '(genfscon sysfs "/devices/platform/torch-leds/leds/torch/brightness" (u object_r sysfs_fih ((s0) (s0))))',
        '(genfscon sysfs "/devices/platform/soc/soc:aon/64400000.spi/spi_master/spi4/spi4.0/64400000.spi:pmic@0:led-controller@2388/leds/keyboard-backlight/brightness" (u object_r sysfs_fih ((s0) (s0))))',
        '(genfscon sysfs "/devices/platform/soc/soc:aon/64400000.spi/spi_master/spi4/spi4.0/64400000.spi:pmic@0:fgu@800/power_supply/sc27xx-fgu/wakeup23" (u object_r sysfs_wakeup ((s0) (s0))))',
        '(genfscon sysfs "/devices/platform/soc/soc:aon/64400000.spi/spi_master/spi4/spi4.0/64400000.spi:pmic@0:typec@380/wakeup" (u object_r sysfs_wakeup ((s0) (s0))))',
        '(genfscon sysfs "/devices/platform/soc/soc:aon/64400000.spi/spi_master/spi4/spi4.0/64400000.spi:pmic@0:watchdog@40/wakeup" (u object_r sysfs_wakeup ((s0) (s0))))',
        '(typeattributeset mlstrustedobject (sysfs_fih))',
        '(allow init_33_0 sysfs_fih (file (setattr)))',
        '(allow hal_audio_default audio_prop_33_0 (file (read open getattr map)))',
        '(allow hal_camera_default vendor_fdtop_prop (file (read open getattr map)))',
        '(allow hal_camera_default sysfs_dpu_vsp (file (read open getattr)))',
        '(allow system_server_33_0 sysfs_leds_33_0 (dir (search)))',
        '(allow system_server_33_0 sysfs_leds_33_0 (lnk_file (read)))',
        '(allow system_server_33_0 sysfs_fih (file (read write getattr open)))',
        '(allow platform_app_33_0 sysfs_leds_33_0 (dir (search)))',
        '(allow platform_app_33_0 sysfs_leds_33_0 (lnk_file (read)))',
        '(allow platform_app_33_0 sysfs_fih (file (read write getattr open)))',
        '(allow system_app_33_0 sysfs_leds_33_0 (dir (search)))',
        '(allow system_app_33_0 sysfs_leds_33_0 (lnk_file (read)))',
        '(allow system_app_33_0 sysfs_fih (file (read write getattr open)))',
    ]
    for line in cil_additions:
        if line not in vcil:
            vcil = vcil.rstrip("\n") + "\n" + line + "\n"
    vcil_path.write_text(vcil, encoding="utf-8")

    return extra


def patch_odm(odm_root: Path) -> dict[str, tuple[int, int, str, str]]:
    # 1. Upgrade ODM kernel VINTF target-level 6 -> 7 for Android 17 (FCM 6 removed in A17)
    mk = odm_root / "etc/vintf/manifest/manifest_kernel.xml"
    text = mk.read_text(encoding="utf-8")
    if 'target-level="6"' in text:
        mk.write_text(text.replace('target-level="6"', 'target-level="7"'), encoding="utf-8")

    # 1b. Fix blurry 0.75x 120 DPI in stock ODM build.prop -> crisp 1.0x native 160 DPI
    odm_bp = odm_root / "etc/build.prop"
    if odm_bp.exists():
        obp = odm_bp.read_text(encoding="utf-8")
        obp = obp.replace("ro.sf.lcd_density=120", "ro.sf.lcd_density=160")
        obp = obp.replace("ro.product.odm.manufacturer=FIH", "ro.product.odm.manufacturer=TCL")
        odm_bp.write_text(obp, encoding="utf-8")

    # 2. Remove stale Android 13 precompiled_sepolicy so Android 17 init compiles fresh 33.0+37.0 CIL
    selinux_dir = odm_root / "etc/selinux"
    for name in (
        "precompiled_sepolicy",
        "precompiled_sepolicy.plat_sepolicy_and_mapping.sha256",
        "precompiled_sepolicy.system_ext_sepolicy_and_mapping.sha256",
    ):
        p = selinux_dir / name
        if p.exists():
            p.unlink()

    return {}


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--stock-dir", type=Path, default=STOCK_DIR_DEFAULT)
    ap.add_argument("--shim-dir", type=Path, default=SHIM_OUT_DEFAULT)
    args = ap.parse_args()

    with tempfile.TemporaryDirectory(prefix="t508n_repack_") as tmp:
        tmp_path = Path(tmp)

        for name, img_name, patch_fn, meta_file in (
            ("vendor", "vendor_b.img", lambda r: patch_vendor(r, args.shim_dir), META_DIR / "vendor_meta.txt"),
            ("odm", "odm_b.img", patch_odm, META_DIR / "odm_meta.txt"),
        ):
            src_img = args.stock_dir / img_name
            extract_dir = tmp_path / name
            print(f"=== Extracting {src_img} ===")
            run(["nix", "shell", "nixpkgs#erofs-utils", "-c", "fsck.erofs", f"--extract={extract_dir}", str(src_img)])
            extra = patch_fn(extract_dir)
            fs_cfg = tmp_path / f"{name}_fs_config.txt"
            fc_cfg = tmp_path / f"{name}_file_contexts.txt"
            write_fs_config_and_contexts(f"/{name}", meta_file, extract_dir, extra, fs_cfg, fc_cfg)
            out_img = OUT_DIR / f"{name}.img"
            print(f"=== Packing {out_img} ===")
            build_erofs(extract_dir, out_img, f"/{name}", fs_cfg, fc_cfg)
            print(f"=== Verifying {out_img} ({out_img.stat().st_size:,} bytes) ===")
            run(["nix", "shell", "nixpkgs#erofs-utils", "-c", "dump.erofs", str(out_img)])


if __name__ == "__main__":
    main()
