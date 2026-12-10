#!/usr/bin/env python3
"""Pack TCL T508N slot-A boot images and trial/permanent slot selectors."""

from __future__ import annotations

import argparse
import re
import shutil
import struct
import subprocess
import tempfile
import zlib
from collections.abc import Iterator
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "out"
BK = ROOT / "reference/backup"
STOCK_FS = ROOT / "reference/vendor_ramdisk_stock/fs"
IMAGES = ROOT / "images"

PAGE = 4096
LK_GAP = 0x180000
LZ4_LEGACY = b"\x02\x21\x4c\x18"
AVB_FOOTER_SIZE = 64
NEWC_HEADER_SIZE = 110
BOOT_CONTROL_OFFSET = 2048
BOOT_CONTROL_SIZE = 32
BOOT_CONTROL_CRC_OFFSET = 28

OBSOLETE_MODULES = {"musb_hdrc.ko", "musb_sprd.ko"}
SKIP_DURING_BRINGUP = {"sprd_wdt_fiq.ko", "sc27xx_fuel_gauge.ko"}
STOCK_RENAMES = {
    "sprd-ump96xx-spi.ko": "sprd-pmic-spi.ko",
    "sprd_manufacturer_model.ko": "sprd_manufacturer_module.ko",
}

# Early USB and core bring-up: leave g_serial out so Android ADB/MTP can bind.
EARLY_MODULES = (
    "sysdump.ko",
    "sprd_sip_svc.ko",
    "sprd_systimer.ko",
    "clk-sprd.ko",
    "ums9620-clk.ko",
    "spi-sprd-adi.ko",
    "sprd-pmic-spi.ko",
    "ump9620-regulator.ko",
    "ump9621-regulator.ko",
    # The PMIC watchdog notifier needs the PM_SYS TTY ring created by spipe.
    "sprd-sipc-virt-bus.ko",
    "sipc-core.ko",
    "spipe.ko",
    "sprd_pmic_wdt.ko",
    "i2c-sprd.ko",
    "pinctrl-sprd.ko",
    "pinctrl-sprd-qogirn6pro.ko",
    "gpio-eic-sprd.ko",
    "gpio-sprd.ko",
    "gpio-pmic-eic-sprd.ko",
    "sipa-sys.ko",
    "sprd-pamu3.ko",
    "extcon-usb-gpio.ko",
    "phy-sprd-dummy.ko",
    "phy-sprd-commonphy.ko",
    "sprd-bc1p2.ko",
    "sprd_usbm.ko",
    "sprd_usbpinmux.ko",
    "phy-sprd-usb31-qogirn6pro.ko",
    "sprd_tcpm.ko",
    "sc27xx_typec.ko",
    "dwc3-sprd-core.ko",
    "dwc3-sprd.ko",
    "sprd_usb_f_serial.ko",
    "sprd_usb_f_rndis.ko",
    "usb_f_obex.ko",
)

EXTRA_MODULES = (
    "pinctrl-sprd.ko",
    "pinctrl-sprd-qogirn6pro.ko",
    "pwm-sprd.ko",
    "unisoc-iommu.ko",
    "sprd-dmabuf.ko",
    "sprd-ion.ko",
    "ion_cma_heap.ko",
    "sprd_vpu_pw_domain.ko",
    "vpu.ko",
    "sprd-gsp.ko",
    "mali_kbase.ko",
    "sprd_keypad.ko",
    "edt-ft5x06.ko",
    "phy-sprd-commonphy.ko",
    "phy-sprd-dummy.ko",
    "phy-sprd-usb31-qogirn6pro.ko",
    "sprd-bc1p2.ko",
    "sc27xx_adc.ko",
    "sc27xx-poweroff.ko",
    "sc27xx-vibra.ko",
    "leds-sc27xx-bltc.ko",
    "sprd_usbm.ko",
    "sprd_tcpm.ko",
    "sc27xx_typec.ko",
    "sc27xx_pd.ko",
    "sprd_battery_info.ko",
    "ump96xx_fuel_gauge.ko",
    "bq2560x-charger.ko",
    "sprd-charger-manager.ko",
    "zsmalloc.ko",
    "zram.ko",
    # WCN, SC2355 SDIO Wi-Fi, and Bluetooth.
    "wcn_bsp.ko",
    "sprd_wlan_combo.ko",
    "sprdbt_tty.ko",
    # Audio (UMS9620 VBC v4, UMP9620 codec, AUDCP).
    "sprd-dma.ko",
    "agdsp_pd.ko",
    "audio_mem.ko",
    "audio_sipc.ko",
    "sprd_audcp_boot.ko",
    "sprd_audcp_dvfs.ko",
    "audio-pipe.ko",
    "sprd_apipe.ko",
    "audio-dsp-dump.ko",
    "voice_trigger_irq.ko",
    "mcdt_hw_r2p0.ko",
    "sprd-dmaengine-pcm.ko",
    "sprd-compr-2stage-dma.ko",
    "sprd-platform-pcm-routing.ko",
    "snd-soc-sprd-dummy-codec.ko",
    "snd-soc-sprd-pdm-r2p0.ko",
    "snd-soc-sprd-codec-ump9620-power-dev.ko",
    "snd-soc-sprd-codec-ump9620-power.ko",
    "snd-soc-sprd-codec-ump9620.ko",
    "snd-soc-sprd-pa-aw87xxx.ko",
    "snd-soc-fsa4480.ko",
    "snd-soc-sprd-tdm.ko",
    "snd-soc-sprd-vbc-fe.ko",
    "snd-soc-sprd-vbc-v4.ko",
    "snd-soc-sprd-card.ko",
    # Camera (DCAM/ISP/CPP/Sensor/MMDVFS/OCP8137 flash).
    "sprd_flash_drv.ko",
    "flash_ic_ocp8137.ko",
    "sprd_camsys_pw_domain.ko",
    "mmdvfs.ko",
    "jpg.ko",
    "sprd_sensor.ko",
    "sprd_camera.ko",
    "sprd_cpp.ko",
    "sprd-cpufreq-v2.ko",
    "sprd_ddr_dvfs.ko",
    "sprd_soc_thm.ko",
    "sprd_ump96xx_tsensor.ko",
)


def _align(size: int, boundary: int = PAGE) -> int:
    return size + (-size % boundary)


def _append_padded(body: bytearray, data: bytes, boundary: int = PAGE) -> None:
    body.extend(data)
    body.extend(b"\0" * (-len(body) % boundary))


def _lz4(data: bytes | bytearray, *, compress: bool = False) -> bytes:
    args = ("-l", "-9", "-c") if compress else ("-dc",)
    if not compress and not data.startswith(LZ4_LEGACY):
        raise ValueError("stock ramdisk does not use legacy LZ4")
    result = subprocess.run(["lz4", *args], input=data, stdout=subprocess.PIPE, check=True).stdout
    if compress and not result.startswith(LZ4_LEGACY):
        raise ValueError("repacked ramdisk does not use legacy LZ4")
    return result


def _kernel_payload(lk_stub: bool) -> bytes:
    image = (OUT / "arch/arm64/boot/Image").read_bytes()
    if len(image) < 64 or image[56:60] != b"ARMd":
        raise ValueError("out/arch/arm64/boot/Image is not an arm64 Image")
    if not lk_stub:
        return image

    image_size, flags = struct.unpack_from("<QQ", image, 16)
    # One AArch64 B instruction jumps straight to the original Image.
    start = 0x14000000 | (LK_GAP // 4)
    stub = struct.pack("<IIQQQQQQ4sI", start, 0, 0x80000, LK_GAP + image_size, flags, 0, 0, 0, b"ARMd", 0)
    return stub.ljust(LK_GAP, b"\0") + image


def _read_avb(image: bytes | bytearray) -> tuple[int, bytes, bytes]:
    footer = bytes(image[-AVB_FOOTER_SIZE:])
    if len(footer) != AVB_FOOTER_SIZE or footer[:4] != b"AVBf":
        raise ValueError("missing AVB footer at the end of the partition")
    body_size, vbmeta_offset, vbmeta_size = struct.unpack_from(">QQQ", footer, 12)
    if not 0 < body_size <= vbmeta_offset <= len(image) - AVB_FOOTER_SIZE - vbmeta_size:
        raise ValueError("invalid AVB footer offsets")
    vbmeta = bytes(image[vbmeta_offset : vbmeta_offset + vbmeta_size])
    if not vbmeta.startswith(b"AVB0"):
        raise ValueError("invalid embedded vbmeta")
    return body_size, footer, vbmeta


def _append_avb(body: bytearray, partition_size: int, footer: bytes, vbmeta: bytes) -> None:
    # Retain the stock vbmeta bytes and footer template; relocate their offsets.
    # The stock signature is not regenerated for the modified payload.
    body_size = len(body)
    footer_offset = partition_size - AVB_FOOTER_SIZE
    if body_size + len(vbmeta) > footer_offset:
        raise ValueError("repacked image and vbmeta exceed stock partition size")

    new_footer = bytearray(footer)
    struct.pack_into(">QQQ", new_footer, 12, body_size, body_size, len(vbmeta))
    body.extend(vbmeta)
    body.extend(b"\0" * (footer_offset - len(body)))
    body.extend(new_footer)

    if len(body) != partition_size or _read_avb(body) != (body_size, bytes(new_footer), vbmeta):
        raise ValueError("repacked AVB footer or embedded vbmeta does not match")


def _pack_boot(kernel: bytes) -> bytearray:
    stock = (BK / "boot_b.img").read_bytes()
    if len(stock) < PAGE or stock[:8] != b"ANDROID!" or struct.unpack_from("<I", stock, 40)[0] != 4:
        raise ValueError("backup/boot_b.img is not an Android v4 boot image")
    stock_body_size, footer, vbmeta = _read_avb(stock)
    kernel_size, ramdisk_size = struct.unpack_from("<II", stock, 8)
    ramdisk_offset = PAGE + _align(kernel_size)
    if ramdisk_offset + ramdisk_size > stock_body_size:
        raise ValueError("boot_b ramdisk extends beyond the stock boot payload")

    # Equal-length edits preserve the boot CPIO's sizes and alignment.
    cpio = _lz4(stock[ramdisk_offset : ramdisk_offset + ramdisk_size])
    ramdisk = _lz4(cpio.replace(b"508NCM5K", b"508NCM5N"), compress=True)

    body = bytearray(stock[:PAGE])
    struct.pack_into("<II", body, 8, len(kernel), len(ramdisk))
    struct.pack_into("<I", body, 1580, 0)  # Clear the v4 boot signature size.
    _append_padded(body, kernel)
    ramdisk_offset = len(body)
    _append_padded(body, ramdisk)
    if len(body) > 48 << 20:
        raise ValueError(f"boot payload exceeds 48 MiB: {len(body)} bytes")

    packed_cpio = _lz4(body[ramdisk_offset : ramdisk_offset + len(ramdisk)])
    if (
        b"508NCM5K" in packed_cpio
        or not re.search(rb"(?m)^ro\.bootimage\.build\.fingerprint=[^\n]*/508NCM5N:[^\n]+$", packed_cpio)
        or not re.search(rb"(?m)^ro\.bootimage\.build\.version\.incremental=508NCM5N$", packed_cpio)
    ):
        raise ValueError("boot_a fingerprint and incremental must both match 508NCM5N")

    _append_avb(body, len(stock), footer, vbmeta)
    return body


def _module_sources() -> dict[str, Path]:
    sources = {}
    for line in (OUT / "modules.order").read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        source = OUT / line.strip()
        if source.name in OBSOLETE_MODULES:
            continue
        if not source.is_file():
            raise ValueError(f"module listed in modules.order is missing: {source}")
        if source.name in sources:
            raise ValueError(f"duplicate module basename in modules.order: {source.name}")
        sources[source.name] = source
    if not sources:
        raise ValueError("out/modules.order does not list any packable modules")
    return sources


def _module_dependencies(dep_file: Path) -> dict[str, list[str]]:
    dependencies = {}
    for line in dep_file.read_text(encoding="utf-8").splitlines():
        module, deps = line.split(":", 1)
        dependencies[Path(module).name] = [Path(dep).name for dep in deps.split()]
    return dependencies


def _load_order(modules: set[str], dependencies: dict[str, list[str]]) -> list[str]:
    stock_order = [
        STOCK_RENAMES.get(name, name)
        for line in (STOCK_FS / "lib/modules/modules.load").read_text(encoding="utf-8").splitlines()
        if (name := line.strip()).endswith(".ko")
    ]
    seen: set[str] = set()
    visiting: set[str] = set()
    order: list[str] = []

    def add_with_deps(module: str) -> None:
        if module in seen or module not in modules:
            return
        if module in visiting:
            raise ValueError(f"circular module dependency involving {module}")
        visiting.add(module)
        for dependency in reversed(dependencies.get(module, [])):
            add_with_deps(dependency)
        visiting.remove(module)
        seen.add(module)
        order.append(module)

    for module in (*EARLY_MODULES, *stock_order, *EXTRA_MODULES, "sprd-drm.ko"):
        if module not in SKIP_DURING_BRINGUP:
            add_with_deps(module)

    positions = {module: index for index, module in enumerate(order)}
    pmic = ("spi-sprd-adi.ko", "sprd-pmic-spi.ko", "ump9620-regulator.ko")
    if not all(module in positions for module in pmic) or not (
        positions[pmic[0]] < positions[pmic[1]] < positions[pmic[2]]
    ):
        raise ValueError(f"bad PMIC load order; expected {' -> '.join(pmic)}")
    if "sprd-drm.ko" in positions and (
        positions.get("sprd_vpu_pw_domain.ko", len(order)) >= positions["sprd-drm.ko"]
    ):
        raise ValueError("sprd_vpu_pw_domain.ko must load before sprd-drm.ko")
    return order


def _stage_modules(work: Path) -> tuple[Path, list[str], dict[str, bytes]]:
    sources = _module_sources()
    vermagic = subprocess.check_output(
        ["modinfo", "-F", "vermagic", next(iter(sources.values()))], text=True,
    ).split()
    if not vermagic:
        raise ValueError("could not read kernel release from module vermagic")
    release = vermagic[0]
    module_dir = work / "lib/modules" / release
    module_dir.mkdir(parents=True)
    for name, source in sources.items():
        shutil.copyfile(source, module_dir / name)
    for name in ("modules.builtin", "modules.builtin.modinfo"):
        source = OUT / name
        if source.is_file():
            shutil.copyfile(source, module_dir / name)

    # Match the flat Android ramdisk layout when generating depmod metadata.
    order_file = module_dir / "modules.order"
    dep_file = module_dir / "modules.dep"
    depmod = ["depmod", "-b", work, release]
    order_file.write_text("".join(f"{name}\n" for name in sources), encoding="utf-8")
    subprocess.run(depmod, check=True)
    load_order = _load_order(set(sources), _module_dependencies(dep_file))

    selected = set(load_order)
    for name in sources:
        path = module_dir / name
        if name in selected:
            subprocess.run(["llvm-strip", "--strip-unneeded", path], check=True)
        else:
            path.unlink()
    order_file.write_text(
        "".join(f"{name}\n" for name in sources if name in selected), encoding="utf-8",
    )
    subprocess.run(depmod, check=True)

    android_deps = []
    for module, deps in _module_dependencies(dep_file).items():
        rhs = " ".join(f"/lib/modules/{dep}" for dep in deps)
        android_deps.append(f"/lib/modules/{module}: {rhs}".rstrip() + "\n")
    load_bytes = "".join(f"{name}\n" for name in load_order).encode()
    metadata = {
        "modules.dep": "".join(android_deps).encode(),
        "modules.load": load_bytes,
        "modules.load.recovery": load_bytes,
    }
    for name in ("modules.alias", "modules.softdep", "modules.symbols"):
        path = module_dir / name
        if path.is_file():
            metadata[name] = path.read_bytes()
    return module_dir, load_order, metadata


def _newc_entries(data: bytes) -> Iterator[tuple[bytes, bytes, bytes, bytes]]:
    offset = 0
    while offset < len(data):
        header = data[offset : offset + NEWC_HEADER_SIZE]
        if len(header) != NEWC_HEADER_SIZE or header[:6] != b"070701":
            raise ValueError(f"bad newc header at {offset:#x}")
        size = int(header[54:62], 16)
        name_start = offset + NEWC_HEADER_SIZE
        name_end = name_start + int(header[94:102], 16)
        start = _align(name_end, 4)
        end = _align(start + size, 4)
        if name_end <= name_start or end > len(data) or data[name_end - 1] != 0:
            raise ValueError(f"invalid newc entry bounds at {offset:#x}")
        name = data[name_start : name_end - 1]
        if name == b"TRAILER!!!":
            if size or any(data[end:]):
                raise ValueError("unexpected data after the stock vendor CPIO trailer")
            return
        yield name, header, data[start : start + size], data[offset:end]
        offset = end
    raise ValueError("vendor CPIO is missing its trailer")


def _newc_entry(name: bytes, data: bytes, *, header: bytes | None = None) -> bytearray:
    if header is None:
        mode = 0 if name == b"TRAILER!!!" else 0o100644
        fields = (0, mode, 0, 0, 1, 0, len(data), 0, 0, 0, 0, len(name) + 1, 0)
        header = b"070701" + b"".join(b"%08X" % value for value in fields)
    else:
        header = header[:54] + b"%08X" % len(data) + header[62:]
    entry = bytearray(header)
    _append_padded(entry, name + b"\0", 4)
    _append_padded(entry, data, 4)
    return entry


def _repack_vendor_cpio(cpio: bytes, work: Path) -> bytearray:
    module_dir, load_order, metadata = _stage_modules(work)
    archive = bytearray()
    found_modules = False
    for name, header, data, record in _newc_entries(cpio):
        if name.startswith(b"lib/modules/") or name == b"system/bin/update_engine_sideload":
            continue
        if name == b"first_stage_ramdisk/fstab.OT5":
            # Keep the existing slot-A bring-up treatment of stale pre-OTA verity flags.
            fstab = re.sub(rb",?avb_keys=[^,\s]+", b"", data)
            fstab = re.sub(rb",?avb=[^,\s]+", b"", fstab).replace(b",,", b",")
            archive.extend(_newc_entry(name, fstab, header=header))
            continue
        archive.extend(record)
        if name == b"lib/modules" and not found_modules:
            found_modules = True
            for module in sorted(load_order):
                archive.extend(_newc_entry(b"lib/modules/" + module.encode(), (module_dir / module).read_bytes()))
            for filename, content in sorted(metadata.items()):
                archive.extend(_newc_entry(b"lib/modules/" + filename.encode(), content))
    if not found_modules:
        raise ValueError("stock vendor CPIO is missing lib/modules")
    _append_padded(archive, _newc_entry(b"TRAILER!!!", b""), 512)
    return archive


def _wrap_dt_table(fdt: bytes, board_id: int = 0) -> bytes:
    """Wrap a single FDT blob in an Android dt_table v0 header (magic 0xd7b7ab1e)."""
    if fdt[:4] != b"\xd0\x0d\xfe\xed":
        raise ValueError("invalid FDT magic")
    hdr_size, entry_size, page_size = 32, 32, 2048
    data_offset = hdr_size + entry_size
    total_size = data_offset + len(fdt)
    out = bytearray()
    out += struct.pack(
        ">8I",
        0xD7B7AB1E,  # DT_TABLE_MAGIC
        total_size,
        hdr_size,
        entry_size,
        1,           # dt_entry_count
        hdr_size,    # dt_entries_offset
        page_size,
        0,           # version
    )
    out += struct.pack(">8I", len(fdt), data_offset, board_id, 0, 0, 0, 0, 0)
    out += fdt
    return bytes(out)


def _pack_vendor_boot(work: Path) -> bytearray:
    stock = (BK / "vendor_boot_b.img").read_bytes()
    if len(stock) < PAGE or stock[:8] != b"VNDRBOOT" or struct.unpack_from("<II", stock, 8) != (4, PAGE):
        raise ValueError("backup/vendor_boot_b.img is not a v4 vendor boot image with 4096-byte pages")
    stock_body_size, footer, vbmeta = _read_avb(stock)
    stock_vr_size = struct.unpack_from("<I", stock, 0x18)[0]
    dtb_size = struct.unpack_from("<I", stock, 0x834)[0]
    table_size, entries, entry_size, bootconfig_size = struct.unpack_from("<IIII", stock, 0x840)
    dtb_offset = _align(PAGE + stock_vr_size)
    table_offset = _align(dtb_offset + dtb_size)
    bootconfig_offset = _align(table_offset + table_size)
    if _align(bootconfig_offset + bootconfig_size) > stock_body_size:
        raise ValueError("vendor_boot_b sections extend beyond the stock payload")
    if (table_size, entries, entry_size) != (108, 1, 108) or struct.unpack_from(
        "<II", stock, table_offset,
    ) != (stock_vr_size, 0):
        raise ValueError("expected one vendor ramdisk table entry covering the stock ramdisk")

    cpio = _lz4(stock[PAGE : PAGE + stock_vr_size])
    ramdisk_lz4 = _lz4(_repack_vendor_cpio(cpio, work), compress=True)
    if len(ramdisk_lz4) > stock_vr_size:
        raise ValueError(f"vendor ramdisk is {len(ramdisk_lz4)} bytes; stock limit is {stock_vr_size}")

    dtb_path = OUT / "arch/arm64/boot/dts/sprd/ums9620-t508n.dtb"
    dtb_bytes = _wrap_dt_table(dtb_path.read_bytes(), board_id=0) if dtb_path.is_file() else stock[dtb_offset : dtb_offset + dtb_size]

    body = bytearray(stock[:PAGE])
    cmdline = body[0x1C:0x81C].split(b"\0", 1)[0]
    if b"t508n.slot_b_super=1" not in cmdline:
        cmdline = cmdline + b" t508n.slot_b_super=1"
        if len(cmdline) >= 2048:
            raise ValueError("vendor_boot cmdline overflow")
        body[0x1C:0x81C] = cmdline.ljust(2048, b"\0")
    struct.pack_into("<I", body, 0x18, len(ramdisk_lz4))
    struct.pack_into("<I", body, 0x834, len(dtb_bytes))
    table = bytearray(stock[table_offset : table_offset + table_size])
    struct.pack_into("<II", table, 0, len(ramdisk_lz4), 0)
    _append_padded(body, ramdisk_lz4)
    _append_padded(body, dtb_bytes)
    _append_padded(body, table)
    _append_padded(body, stock[bootconfig_offset : bootconfig_offset + bootconfig_size])
    _append_avb(body, len(stock), footer, vbmeta)
    dtb_src = dtb_path.name if dtb_path.is_file() else "stock"
    print(f"vendor ramdisk: {len(ramdisk_lz4)} bytes (stock: {stock_vr_size}), dtb: {len(dtb_bytes)} bytes ({dtb_src})")
    return body


def _pack_dtbo() -> bytearray:
    stock = (BK / "dtbo_a.img").read_bytes()
    _stock_body_size, footer, vbmeta = _read_avb(stock)
    dtbo_path = OUT / "arch/arm64/boot/dts/sprd/ums9620-t508n-overlay.dtbo"
    table = _wrap_dt_table(dtbo_path.read_bytes(), board_id=0x2700)
    orig_size = len(table)
    vbmeta_offset = _align(orig_size)
    if vbmeta_offset + len(vbmeta) > len(stock) - AVB_FOOTER_SIZE:
        raise ValueError("dtbo_a exceeds partition size")
    body = bytearray(table)
    body.extend(b"\0" * (vbmeta_offset - orig_size))
    body.extend(vbmeta)
    body.extend(b"\0" * (len(stock) - AVB_FOOTER_SIZE - len(body)))
    updated_footer = bytearray(footer)
    struct.pack_into(">QQQ", updated_footer, 12, orig_size, vbmeta_offset, len(vbmeta))
    body.extend(updated_footer)
    print(f"dtbo_a: {orig_size} bytes (id=0x2700, vbmeta@{hex(vbmeta_offset)})")
    return body


def _boot_control(misc: bytes | bytearray) -> bytearray:
    control = bytearray(misc[BOOT_CONTROL_OFFSET : BOOT_CONTROL_OFFSET + BOOT_CONTROL_SIZE])
    if (
        len(control) != BOOT_CONTROL_SIZE or control[4:8] != b"BCAB"
        or control[8] != 1 or control[9] & 0x07 != 2
    ):
        raise ValueError("misc.img does not contain the stock v1 two-slot boot control layout")
    crc = struct.unpack_from("<I", control, BOOT_CONTROL_CRC_OFFSET)[0]
    if zlib.crc32(control[:BOOT_CONTROL_CRC_OFFSET]) != crc:
        raise ValueError("misc boot control CRC32 mismatch")
    return control


def _pack_misc(stock: bytes, slot_a: int) -> bytearray:
    control = _boot_control(stock)
    control[:4] = b"_a\0\0"
    # Low nibble: priority; bits 4-6: tries; bit 7: successful boot.
    slots = bytes((slot_a, 0x00, 0x9E, 0x00))  # _b: priority 14, 1 try, successful.
    control[12:16] = slots
    crc = zlib.crc32(control[:BOOT_CONTROL_CRC_OFFSET])
    struct.pack_into("<I", control, BOOT_CONTROL_CRC_OFFSET, crc)
    image = bytearray(stock)
    image[BOOT_CONTROL_OFFSET : BOOT_CONTROL_OFFSET + BOOT_CONTROL_SIZE] = control
    packed = _boot_control(image)
    if packed[:4] != b"_a\0\0" or packed[12:16] != slots:
        raise ValueError("repacked misc does not match the requested boot slot layout")
    return image


def main() -> None:
    """Verify all four images before publishing them under images/."""
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--raw-image", dest="lk_stub", action="store_false", help="pack the raw Image (default)")
    mode.add_argument("--lk-stub", action="store_true", help="prepend the branch-only 0x180000-byte LK stub")
    parser.set_defaults(lk_stub=False)
    args = parser.parse_args()

    try:
        for command in ("lz4", "modinfo", "depmod", "llvm-strip"):
            if shutil.which(command) is None:
                raise ValueError(f"required command not found on PATH: {command}")
        IMAGES.mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(prefix=".pack-", dir=IMAGES) as temp_dir:
            work = Path(temp_dir)
            (work / "boot_a.img").write_bytes(_pack_boot(_kernel_payload(args.lk_stub)))
            (work / "vendor_boot_a.img").write_bytes(_pack_vendor_boot(work / "depmod"))
            if (OUT / "arch/arm64/boot/dts/sprd/ums9620-t508n-overlay.dtbo").is_file():
                (work / "dtbo_a.img").write_bytes(_pack_dtbo())
            stock_misc = (BK / "misc.img").read_bytes()
            # Trial: priority 15, 2 tries, not successful. Permanent: priority
            # 15, 1 try, successful (same 0x9f encoding as the stock active slot).
            (work / "misc_slot_a_trial.img").write_bytes(_pack_misc(stock_misc, 0x2F))
            (work / "misc_slot_a_permanent.img").write_bytes(_pack_misc(stock_misc, 0x9F))
            for image in sorted(work.glob("*.img")):
                destination = image.replace(IMAGES / image.name)
                print(f"{destination.relative_to(ROOT)}: {destination.stat().st_size} bytes")
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"{parser.prog}: {error}\n")


if __name__ == "__main__":
    main()
