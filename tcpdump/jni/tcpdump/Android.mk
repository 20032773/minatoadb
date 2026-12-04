# tcpdump 4.99.7, built with the AOSP external/tcpdump configuration (config.h from AOSP,
# without libcrypto: ESP decryption is not needed to log DNS queries).
LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)

LOCAL_MODULE := tcpdump

LOCAL_SRC_FILES := \
	tcpdump.c \
	addrtoname.c \
	addrtostr.c \
	af.c \
	ascii_strcasecmp.c \
	checksum.c \
	cpack.c \
	fptype.c \
	gmpls.c \
	in_cksum.c \
	ipproto.c \
	l2vpn.c \
	machdep.c \
	netdissect-alloc.c \
	netdissect.c \
	nlpid.c \
	ntp.c \
	oui.c \
	parsenfsfh.c \
	print.c \
	signature.c \
	smbutil.c \
	strtoaddr.c \
	util-print.c \
	$(notdir $(wildcard $(LOCAL_PATH)/print-*.c))

LOCAL_CFLAGS := \
	-D_BSD_SOURCE \
	-DHAVE_CONFIG_H \
	-Wall \
	-Wno-sign-compare \
	-Wno-address-of-packed-member \
	-Wno-incompatible-pointer-types-discards-qualifiers \
	-Wno-unused-but-set-variable

# tcpdump config.h must come before the libpcap one
LOCAL_C_INCLUDES := $(LOCAL_PATH) $(LOCAL_PATH)/../libpcap
LOCAL_STATIC_LIBRARIES := libpcap

include $(BUILD_EXECUTABLE)
