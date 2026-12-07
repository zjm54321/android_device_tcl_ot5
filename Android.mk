LOCAL_PATH := $(call my-dir)

ifeq ($(TARGET_DEVICE),t508n)
include $(call all-subdir-makefiles,$(LOCAL_PATH))
endif
