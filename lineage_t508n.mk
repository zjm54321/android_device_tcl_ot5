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

# Inherit from t508n device
$(call inherit-product, device/tcl/t508n/device.mk)

PRODUCT_DEVICE := t508n
PRODUCT_NAME := lineage_t508n
PRODUCT_BRAND := TCL
PRODUCT_MODEL := T508N
PRODUCT_MANUFACTURER := FIH

PRODUCT_GMS_CLIENTID_BASE := android-tcl

PRODUCT_BUILD_PROP_OVERRIDES += \
    PRIVATE_BUILD_DESC="OT5_CM_FIH-user 13 TP1A.220624.014 508NCM5N release-keys"

BUILD_FINGERPRINT := TCL/OT5_CM_FIH/OT5:13/TP1A.220624.014/508NCM5N:user/release-keys
