#
# Copyright (C) 2026 The LineageOS Project
#
# SPDX-License-Identifier: Apache-2.0
#

# A/B & Virtual A/B
$(call inherit-product, $(SRC_TARGET_DIR)/product/virtual_ab_ota/compression_with_xor.mk)
PRODUCT_USE_DYNAMIC_PARTITIONS := true
PRODUCT_SHIPPING_API_LEVEL := 33

# Android 13 (VNDK 33) vendor compatibility on LineageOS 24.0 (Android 17)
PRODUCT_EXTRA_VNDK_VERSIONS := 33
PRODUCT_PACKAGES += \
    hwservicemanager \
    android.hidl.allocator@1.0-service \
    android.hidl.memory@1.0-impl \
    wificond \
    system_ext_33.0.cil

# Screen density: crisp 160 dpi (1.0x integer scale on 320x480 49x74mm LCD)
PRODUCT_AAPT_CONFIG := normal
PRODUCT_AAPT_PREF_CONFIG := mdpi
PRODUCT_SYSTEM_PROPERTIES += \
    ro.sf.lcd_density=160 \
    sys.usb.mtp.device_type=3 \
    sys.usb.mtp.batchcancel=1 \
    persist.dbg.ims_volte_enable=1 \
    persist.dbg.volte_avail_ovr=1 \
    persist.dbg.vt_avail_ovr=0 \
    persist.sys.zram_enabled=1 \
    dalvik.vm.heapstartsize=8m \
    dalvik.vm.heapgrowthlimit=192m \
    dalvik.vm.heapsize=384m \
    dalvik.vm.heaptargetutilization=0.75 \
    dalvik.vm.heapminfree=512k \
    dalvik.vm.heapmaxfree=8m \
    ro.lmk.psi_partial_stall_ms=70 \
    ro.lmk.kill_heaviest_task=true \
    ro.sys.fw.bg_apps_limit=20

# Sign with private release keys when present (release-keys instead of test-keys)
ifneq ($(wildcard vendor/lineage-priv/keys/releasekey.pk8),)
PRODUCT_DEFAULT_DEV_CERTIFICATE := vendor/lineage-priv/keys/releasekey
else ifneq ($(wildcard vendor/tcl/ot5/keys/releasekey.pk8),)
PRODUCT_DEFAULT_DEV_CERTIFICATE := vendor/tcl/ot5/keys/releasekey
endif

# Ramdisk / fstab & vendor_dlkm insmod config
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/rootdir/etc/fstab.OT5:$(TARGET_COPY_OUT_VENDOR_RAMDISK)/first_stage_ramdisk/fstab.OT5 \
    $(LOCAL_PATH)/rootdir/etc/init.recovery.OT5.rc:$(TARGET_COPY_OUT_VENDOR_RAMDISK)/init.recovery.OT5.rc \
    $(LOCAL_PATH)/rootdir/etc/init.insmod.cfg:$(TARGET_COPY_OUT_VENDOR_DLKM)/lib/modules/init.insmod.cfg

# Register device Soong namespace (exposes KeypadParts)
PRODUCT_SOONG_NAMESPACES += \
    $(LOCAL_PATH)

# TCL T508N Hardware Settings & KeyHandler (SOS/shortcuts, Torch, Keypad Backlight, * Keypad Lock)
PRODUCT_PACKAGES += \
    KeypadParts \
    libshim_vt_ui

# Optional persistent boot-to-file logger (opt-in via T508N_ENABLE_BOOTLOG=true so release userdebug builds stay clean)
ifeq ($(T508N_ENABLE_BOOTLOG),true)
PRODUCT_PACKAGES += \
    t508n_bootlog.sh \
    t508n_bootlog.rc
endif

# Register T508NKeyHandler with lineage-sdk
DEVICE_PACKAGE_OVERLAYS += $(LOCAL_PATH)/overlay

# Inherit prebuilt stock apps (BCamera, T508NSOS)
$(call inherit-product, vendor/tcl/ot5/ot5-vendor.mk)

# A/B OTA updater & Recovery sideload / BootControl HAL
AB_OTA_POSTINSTALL_CONFIG += \
    RUN_POSTINSTALL_system=true \
    POSTINSTALL_PATH_system=system/bin/otapreopt_script \
    FILESYSTEM_TYPE_system=erofs \
    POSTINSTALL_OPTIONAL_system=true

PRODUCT_PACKAGES += \
    android.hardware.boot-service.default_recovery \
    checkpoint_gc \
    otapreopt_script \
    update_engine \
    update_engine_sideload \
    update_verifier
