#
# Copyright (C) 2026 The LineageOS Project
#
# SPDX-License-Identifier: Apache-2.0
#

DEVICE_PATH := device/tcl/ot5

# Architecture
TARGET_ARCH := arm64
TARGET_ARCH_VARIANT := armv8-2a-dotprod
TARGET_CPU_ABI := arm64-v8a
TARGET_CPU_VARIANT := cortex-a76

TARGET_2ND_ARCH := arm
TARGET_2ND_ARCH_VARIANT := armv8-2a
TARGET_2ND_CPU_ABI := armeabi-v7a
TARGET_2ND_CPU_ABI2 := armeabi
TARGET_2ND_CPU_VARIANT := cortex-a55

# Bootloader / Platform
TARGET_BOOTLOADER_BOARD_NAME := OT5
TARGET_NO_BOOTLOADER := true
TARGET_BOARD_PLATFORM := ums9620

# Kernel (Linux 5.15.227 LTS with native T508N DTB & DTBO, pure LLVM)
BOARD_BOOT_HEADER_VERSION := 4
BOARD_KERNEL_PAGESIZE := 4096
BOARD_KERNEL_BASE := 0x00000000
BOARD_KERNEL_OFFSET := 0x00008000
BOARD_RAMDISK_OFFSET := 0x05400000
BOARD_TAGS_OFFSET := 0x00000100
BOARD_DTB_OFFSET := 0x01f00000
BOARD_KERNEL_CMDLINE := console=ttyS1,115200n8 buildvariant=user
BOARD_RAMDISK_USE_XZ := true

BOARD_KERNEL_IMAGE_NAME := Image
TARGET_KERNEL_SOURCE := kernel/tcl/ums9620
TARGET_KERNEL_CONFIG := t508n_defconfig
TARGET_KERNEL_CLANG_VERSION := r547379
TARGET_KERNEL_DTB := sprd/ums9620-t508n.dtb sprd/ums9620-t508n-overlay.dtbo
BOARD_KERNEL_SEPARATED_DTBO := true
BOARD_INCLUDE_DTB_IN_BOOTIMG := true
BOARD_DTB_CFG := $(DEVICE_PATH)/dtb.cfg
BOARD_DTBO_CFG := $(DEVICE_PATH)/dtbo.cfg
TARGET_KERNEL_ADDITIONAL_FLAGS += \
    BSP_BUILD_DT_OVERLAY=y \
    BSP_BUILD_ANDROID_OS=y \
    BSP_BUILD_FAMILY=qogirn6pro \
    CONFIG_DTB_ORIGINAL=y \
    DTC_FLAGS=-@ \
    KCFLAGS="-Wno-error -Wno-strict-prototypes -Wno-implicit-int -Wno-frame-larger-than -Wno-deprecated-declarations -Wno-constant-conversion -Wno-unused-function -Wno-gnu-variable-sized-type-not-at-end"

BOARD_MKBOOTIMG_ARGS += --header_version $(BOARD_BOOT_HEADER_VERSION)
BOARD_MKBOOTIMG_ARGS += --ramdisk_offset $(BOARD_RAMDISK_OFFSET)
BOARD_MKBOOTIMG_ARGS += --dtb_offset $(BOARD_DTB_OFFSET)

# Kernel modules split: first-stage boot/recovery in vendor_boot, full peripheral set in vendor_dlkm
TARGET_AUTO_COLLECT_KERNEL_MODULE_DEPS := true
BOARD_KERNEL_MODULES_LOAD_ALLOW_MISSING := true

BOOT_KERNEL_MODULES := \
    sysdump.ko \
    sprd_sip_svc.ko \
    sprd_systimer.ko \
    clk-sprd.ko \
    ums9620-clk.ko \
    spi-sprd-adi.ko \
    sprd-pmic-spi.ko \
    ump9620-regulator.ko \
    ump9621-regulator.ko \
    rtc-sc27xx.ko \
    sprd_7sreset.ko \
    sprd_hwspinlock.ko \
    nvmem-sc27xx-efuse.ko \
    nvmem_sprd_efuse.ko \
    i2c-sprd.ko \
    pinctrl-sprd.ko \
    pinctrl-sprd-qogirn6pro.ko \
    gpio-eic-sprd.ko \
    gpio-sprd.ko \
    gpio-pmic-eic-sprd.ko \
    sdhci-sprd.ko \
    mmc_hsq.ko \
    mmc_swcq.ko \
    unisoc-mailbox.ko \
    sprd-sipc-virt-bus.ko \
    sipc-core.ko \
    spipe.ko \
    sprd_pmic_wdt.ko \
    trusty.ko \
    trusty-pm.ko \
    trusty-log.ko \
    trusty-irq.ko \
    trusty-ipc.ko \
    trusty-virtio.ko \
    sprd_shm.ko \
    sprd_pmic_syscon.ko \
    sprd_soc_id.ko \
    sprd_manufacturer_module.ko \
    sipa-sys.ko \
    sprd-pamu3.ko \
    extcon-usb-gpio.ko \
    phy-sprd-dummy.ko \
    phy-sprd-commonphy.ko \
    sprd-bc1p2.ko \
    sprd_usbm.ko \
    sprd_usbpinmux.ko \
    phy-sprd-usb31-qogirn6pro.ko \
    sprd_tcpm.ko \
    sc27xx_typec.ko \
    sc27xx_pd.ko \
    dwc3-sprd-core.ko \
    dwc3-sprd.ko \
    sprd_keypad.ko \
    edt-ft5x06.ko \
    leds-sc27xx-keypad.ko \
    pwm-sprd.ko \
    sc27xx_adc.ko \
    sc27xx-poweroff.ko \
    sprd_battery_info.ko \
    ump96xx_fuel_gauge.ko \
    bq2560x-charger.ko \
    sprd-charger-manager.ko \
    unisoc-iommu.ko \
    sprd-dmabuf.ko \
    sprd-ion.ko \
    ion_cma_heap.ko \
    sprd_vpu_pw_domain.ko \
    apsys-dvfs.ko \
    sprd_soc_thm.ko \
    sprd_ump96xx_tsensor.ko \
    sprd_thermal_ctl.ko \
    unisoc_mm_emem.ko \
    sprd-gsp.ko \
    sprd-drm.ko \
    mali_kbase.ko

BOARD_VENDOR_RAMDISK_KERNEL_MODULES_LOAD := $(BOOT_KERNEL_MODULES)

BOARD_VENDOR_KERNEL_MODULES_LOAD := \
    sprd_time_sync.ko \
    sprd_time_sync_cp.ko \
    sprd_pdbg.ko \
    sprd_power_manager.ko \
    spool.ko \
    sipx.ko \
    sprd_modem_loader.ko \
    sipa-core.ko \
    sipa-dele.ko \
    sipa_eth.ko \
    sipa_usb.ko \
    ims_bridge.ko \
    sfp_core.ko \
    slog_bridge.ko \
    sbuf_bridge.ko \
    sblock_bridge.ko \
    sprd_u_serial.ko \
    sprd_u_ether.ko \
    sprd_usb_f_serial.ko \
    sprd_usb_f_rndis.ko \
    usb_f_vser.ko \
    vpu.ko \
    sc27xx-vibra.ko \
    leds-sc27xx-bltc.ko \
    zsmalloc.ko \
    zram.ko \
    wcn_bsp.ko \
    gnss_common_ctl_all.ko \
    gnss_pmnotify_ctl.ko \
    gnss_dbg.ko \
    sprd_wlan_combo.ko \
    sprdbt_tty.ko \
    sprd-dma.ko \
    agdsp_pd.ko \
    audio_mem.ko \
    audio_sipc.ko \
    sprd_audcp_boot.ko \
    sprd_audcp_dvfs.ko \
    audio-pipe.ko \
    sprd_apipe.ko \
    audio-dsp-dump.ko \
    voice_trigger_irq.ko \
    mcdt_hw_r2p0.ko \
    sprd-dmaengine-pcm.ko \
    sprd-compr-2stage-dma.ko \
    sprd-platform-pcm-routing.ko \
    snd-soc-sprd-dummy-codec.ko \
    snd-soc-sprd-pdm-r2p0.ko \
    snd-soc-sprd-codec-ump9620-power-dev.ko \
    snd-soc-sprd-codec-ump9620-power.ko \
    snd-soc-sprd-codec-ump9620.ko \
    snd-soc-sprd-pa-aw87xxx.ko \
    snd-soc-fsa4480.ko \
    snd-soc-sprd-tdm.ko \
    snd-soc-sprd-vbc-fe.ko \
    snd-soc-sprd-vbc-v4.ko \
    snd-soc-sprd-card.ko \
    sprd_flash_drv.ko \
    flash_ic_ocp8137.ko \
    sprd_camsys_pw_domain.ko \
    mmdvfs.ko \
    jpg.ko \
    sprd_sensor.ko \
    sprd_camera.ko \
    sprd_cpp.ko \
    sprd-cpufreq-v2.ko \
    sprd_ddr_dvfs.ko

# Partitions (verified against live TCL T508N eMMC layout & lpdump)
BOARD_FLASH_BLOCK_SIZE := 262144
BOARD_BOOTIMAGE_PARTITION_SIZE := 67108864
BOARD_VENDOR_BOOTIMAGE_PARTITION_SIZE := 104857600
BOARD_DTBOIMG_PARTITION_SIZE := 8388608
BOARD_SUPER_PARTITION_SIZE := 5872025600
BOARD_SUPER_PARTITION_GROUPS := group_unisoc
BOARD_GROUP_UNISOC_SIZE := 5867831296
BOARD_GROUP_UNISOC_PARTITION_LIST := \
    system \
    system_ext \
    vendor \
    odm \
    product \
    vendor_dlkm

BOARD_SYSTEMIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_SYSTEM_EXTIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_PRODUCTIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_VENDOR_DLKMIMAGE_FILE_SYSTEM_TYPE := erofs
BOARD_USERDATAIMAGE_FILE_SYSTEM_TYPE := f2fs
BOARD_USES_METADATA_PARTITION := true
BOARD_ROOT_EXTRA_FOLDERS += blackbox cache
TARGET_COPY_OUT_VENDOR := vendor
TARGET_COPY_OUT_ODM := odm
TARGET_COPY_OUT_PRODUCT := product
TARGET_COPY_OUT_SYSTEM_EXT := system_ext
TARGET_COPY_OUT_VENDOR_DLKM := vendor_dlkm

# A/B & Virtual A/B
AB_OTA_UPDATER := true
AB_OTA_PARTITIONS += \
    boot \
    vendor_boot \
    dtbo \
    system \
    system_ext \
    vendor \
    odm \
    product \
    vendor_dlkm

# SELinux (ims_bridged daemon domain)
SYSTEM_EXT_PUBLIC_SEPOLICY_DIRS += $(DEVICE_PATH)/sepolicy/public
SYSTEM_EXT_PRIVATE_SEPOLICY_DIRS += $(DEVICE_PATH)/sepolicy/private
BOARD_VENDOR_SEPOLICY_DIRS += $(DEVICE_PATH)/sepolicy/vendor

ifeq ($(TARGET_BUILD_VARIANT),userdebug)
SYSTEM_EXT_PRIVATE_SEPOLICY_DIRS += $(DEVICE_PATH)/debug/sepolicy
endif

# OTA assert (accepts both canonical codename ot5 and marketing/stock names)
TARGET_OTA_ASSERT_DEVICE := ot5,t508n,OT5

# Verified Boot
BOARD_AVB_ENABLE := true
BOARD_AVB_MAKE_VBMETA_IMAGE_ARGS += --flags 3

# Display (3.5" 320x480 ST7365P 1-lane MIPI DSI, true 49x74mm physical size)
TARGET_SCREEN_WIDTH := 320
TARGET_SCREEN_HEIGHT := 480
TARGET_SCREEN_DENSITY := 160

# Recovery (no dedicated recovery partition; lives in vendor_boot)
BOARD_MOVE_RECOVERY_RESOURCES_TO_VENDOR_BOOT := true
TARGET_RECOVERY_FSTAB := $(DEVICE_PATH)/rootdir/etc/fstab.OT5
TARGET_RECOVERY_PIXEL_FORMAT := BGRA_8888
# Must exceed longest unbreakable word (~313px in af locale) for RecoveryImageGenerator.jar
TARGET_RECOVERY_UI_SCREEN_WIDTH := 480
TARGET_USERIMAGES_USE_F2FS := true
TARGET_USERIMAGES_USE_EXT4 := true

# Inherit prebuilt stock Android 13 vendor.img & odm.img (patched with 5.15 shims & VINTF 7)
include vendor/tcl/ot5/BoardConfigVendor.mk

# Allow PRODUCT_COPY_FILES for presigned KernelSU-Next arm64 JNI .so extraction
