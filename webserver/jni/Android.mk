
LOCAL_PATH := $(call my-dir)


#
# Build stub library in order to declare shared library to include to AAR
#

include $(CLEAR_VARS)

LOCAL_MODULE           := webserver_exec
LOCAL_SRC_FILES        := stub.c

include $(BUILD_SHARED_LIBRARY)


#
# Build webserver executable
#

include $(CLEAR_VARS)

LOCAL_CFLAGS	       := -D MG_ENABLE_IPV6 -DMG_TLS=MG_TLS_OPENSSL -std=c99 -O2 -W -Wall -lcrypto -lssl -pthread -pipe $(COPT)
LOCAL_MODULE           := webserver
LOCAL_SRC_FILES        := webserver.c mongoose/mongoose.c
LOCAL_STATIC_LIBRARIES := ssl_static crypto_static
LOCAL_LDLIBS           := -llog -ldl

include $(BUILD_EXECUTABLE)

#
# NOTE: Stub library binary is replaced by webserver executable at the end of ndkbuild by gradle build script
#


#
# OpenSSL 3 static libraries built locally with the same NDK (see openssl/README.md).
# Linking them statically keeps every ELF in the APK 16 KB page aligned.
#

OPENSSL_DIR := $(LOCAL_PATH)/openssl/$(TARGET_ARCH_ABI)

include $(CLEAR_VARS)
LOCAL_MODULE            := crypto_static
LOCAL_SRC_FILES         := openssl/$(TARGET_ARCH_ABI)/lib/libcrypto.a
LOCAL_EXPORT_C_INCLUDES := $(OPENSSL_DIR)/include
include $(PREBUILT_STATIC_LIBRARY)

include $(CLEAR_VARS)
LOCAL_MODULE            := ssl_static
LOCAL_SRC_FILES         := openssl/$(TARGET_ARCH_ABI)/lib/libssl.a
LOCAL_EXPORT_C_INCLUDES := $(OPENSSL_DIR)/include
LOCAL_STATIC_LIBRARIES  := crypto_static
include $(PREBUILT_STATIC_LIBRARY)