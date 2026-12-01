# oboe 1.11.0 (Apache 2.0) from its AAR's prefab, for ndk-build without Gradle.
LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := oboe
LOCAL_SRC_FILES := ../oboe-module/libs/android.$(TARGET_ARCH_ABI)/liboboe.so
LOCAL_EXPORT_C_INCLUDES := $(LOCAL_PATH)/../oboe-module/include
include $(PREBUILT_SHARED_LIBRARY)
