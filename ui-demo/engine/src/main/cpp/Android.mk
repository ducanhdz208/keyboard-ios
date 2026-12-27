LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := swipe
LOCAL_SRC_FILES := swipe.cpp
# guard.h turns C++ exceptions into Java ones.
LOCAL_CPP_FEATURES := exceptions
# Fast in debug builds too: a swipe is read while the finger still moves.
LOCAL_CPPFLAGS := -std=c++17 -O3 -Wall -Wextra
LOCAL_LDFLAGS := -Wl,--version-script=$(LOCAL_PATH)/exports.map -Wl,--gc-sections
# Some phones have memory pages of 16 KB, and the NDK prepares only the libraries with 64 bits for them by itself.
LOCAL_LDFLAGS += -Wl,-z,max-page-size=16384
include $(BUILD_SHARED_LIBRARY)
