#
# Copyright (C) 2026 The LineageOS Project
#
# SPDX-License-Identifier: Apache-2.0
#

# Inherit from those products. Most specific first.
$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/full_base_telephony.mk)

# Inherit some common Lineage stuff.
$(call inherit-product, vendor/lineage/config/common_full_phone.mk)

# LineageOS common.mk sets PRODUCT_NOT_DEBUGGABLE_IN_USERDEBUG := true by default.
# Restore ro.debuggable=1 in userdebug builds while keeping user release builds non-debuggable.
ifeq ($(TARGET_BUILD_VARIANT),userdebug)
PRODUCT_NOT_DEBUGGABLE_IN_USERDEBUG :=
endif

# Inherit from ot5 (TCL T508N) device
$(call inherit-product, device/tcl/ot5/device.mk)

PRODUCT_DEVICE := ot5
PRODUCT_NAME := lineage_ot5
PRODUCT_BRAND := TCL
PRODUCT_MODEL := T508N
PRODUCT_MANUFACTURER := TCL

PRODUCT_GMS_CLIENTID_BASE := android-tcl

PRODUCT_PRODUCT_PROPERTIES += \
    ro.product.marketname=TCL T508N

PRODUCT_BUILD_PROP_OVERRIDES += \
    BuildDesc="OT5_CM_FIH-user 13 TP1A.220624.014 508NCM5N release-keys" \
    BuildFingerprint=TCL/OT5_CM_FIH/OT5:13/TP1A.220624.014/508NCM5N:user/release-keys
