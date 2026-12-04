# libpcap 1.10.7, built with the AOSP external/libpcap configuration
# (config.h and the bison/flex generated grammar.c/scanner.c from AOSP, updated for 1.10.7).
LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)

LOCAL_MODULE := libpcap

LOCAL_SRC_FILES := \
	bpf_dump.c \
	bpf_filter.c \
	bpf_image.c \
	etherent.c \
	fad-getad.c \
	fmtutils.c \
	gencode.c \
	grammar.c \
	nametoaddr.c \
	optimize.c \
	pcap-common.c \
	pcap-linux.c \
	pcap-usb-linux.c \
	pcap-util.c \
	pcap.c \
	savefile.c \
	scanner.c \
	sf-pcap.c \
	sf-pcapng.c

LOCAL_CFLAGS := \
	-D_BSD_SOURCE \
	-DHAVE_CONFIG_H \
	-Dlint \
	-D_U_="__attribute__((__unused__))" \
	-Wall \
	-Wno-macro-redefined \
	-Wno-pointer-arith \
	-Wno-sign-compare \
	-Wno-unused-parameter \
	-Wno-unused-result \
	-Wno-tautological-compare \
	-Wno-unused-but-set-variable

LOCAL_C_INCLUDES := $(LOCAL_PATH)

include $(BUILD_STATIC_LIBRARY)
