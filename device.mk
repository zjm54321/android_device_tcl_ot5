#
# Copyright (C) 2026 The LineageOS Project
#
# SPDX-License-Identifier: Apache-2.0
#

# A/B & Virtual A/B
$(call inherit-product, $(SRC_TARGET_DIR)/product/virtual_ab_ota/launch_with_vendor_ramdisk.mk)
PRODUCT_USE_DYNAMIC_PARTITIONS := true
PRODUCT_SHIPPING_API_LEVEL := 33

# Screen density: use crisp 160 dpi (1.0x integer scale on 320x480 49x74mm LCD)
PRODUCT_AAPT_CONFIG := normal
PRODUCT_AAPT_PREF_CONFIG := mdpi
PRODUCT_PROPERTY_OVERRIDES += \
    ro.sf.lcd_density=160

# Ramdisk / fstab
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/rootdir/etc/fstab.OT5:$(TARGET_COPY_OUT_VENDOR)/etc/fstab.OT5 \
    $(LOCAL_PATH)/rootdir/etc/fstab.OT5:$(TARGET_COPY_OUT_VENDOR_RAMDISK)/first_stage_ramdisk/fstab.OT5

# Physical T9 keypad & side keys
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/keylayout/gpio-keys.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/gpio-keys.kl \
    $(LOCAL_PATH)/keylayout/sprd-keypad.kl:$(TARGET_COPY_OUT_VENDOR)/usr/keylayout/sprd-keypad.kl
