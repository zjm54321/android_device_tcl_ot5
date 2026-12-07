/*
 * Open-source 32-bit ARM LD_PRELOAD ABI shim for TCL T508N (UMS9620)
 * stock Android 13 (Linux 5.4) camera HAL on native Linux 5.15 kernel.
 *
 * Translates legacy Linux 5.4 /dev/sprd_sensor VDD enums and
 * /dev/sprd_image ioctl structs to native Linux 5.15 uAPI so the kernel
 * camera/sensor drivers stay 100% unmodified native 5.15 while preserving
 * 100% of stock camera features (3A, HDR, MFNR, FaceBeauty, Flash, JPEG).
 *
 * Compiled freestanding directly against Android 13 32-bit Bionic libc.so
 * and libdl.so (no host glibc headers).
 *
 * SPDX-License-Identifier: MIT
 */

#include <stdarg.h>
#include <stdint.h>
#include <stddef.h>

/* ARM32 Linux / Android Bionic constants */
#define ARM_O_CREAT    00000100
#define ARM_O_TMPFILE  020040000
#define RTLD_LAZY      1
#define RTLD_NOLOAD    4

#define _IOC_NRBITS    8
#define _IOC_TYPEBITS  8
#define _IOC_SIZEBITS  14
#define _IOC_DIRBITS   2

#define _IOC_NRSHIFT   0
#define _IOC_TYPESHIFT (_IOC_NRSHIFT + _IOC_NRBITS)
#define _IOC_SIZESHIFT (_IOC_TYPESHIFT + _IOC_TYPEBITS)
#define _IOC_DIRSHIFT  (_IOC_SIZESHIFT + _IOC_SIZEBITS)

#define _IOC_WRITE     1U
#define _IOC_READ      2U

#define _IOC(dir, type, nr, size) \
	(((dir)  << _IOC_DIRSHIFT)  | \
	 ((type) << _IOC_TYPESHIFT) | \
	 ((nr)   << _IOC_NRSHIFT)   | \
	 ((size) << _IOC_SIZESHIFT))

#define _IOR(type, nr, sz) _IOC(_IOC_READ,  (type), (nr), (sz))
#define _IOW(type, nr, sz) _IOC(_IOC_WRITE, (type), (nr), (sz))

#define _IOC_TYPE(nr) (((nr) >> _IOC_TYPESHIFT) & ((1U << _IOC_TYPEBITS) - 1U))
#define _IOC_NR(nr)   (((nr) >> _IOC_NRSHIFT)   & ((1U << _IOC_NRBITS) - 1U))
#define _IOC_SIZE(nr) (((nr) >> _IOC_SIZESHIFT) & ((1U << _IOC_SIZEBITS) - 1U))

/* Bionic libc.so / libdl.so imports */
extern void *dlopen(const char *filename, int flags);
extern void *dlsym(void *handle, const char *symbol);
extern int strcmp(const char *s1, const char *s2);
extern void *memcpy(void *dst, const void *src, size_t n);
extern void *memset(void *dst, int c, size_t n);
extern int uname(void *buf);

#define MAX_TRACKED_FD 4096

enum fd_kind {
	FD_NONE = 0,
	FD_SENSOR = 1,
	FD_IMAGE = 2,
};

static volatile uint8_t fd_table[MAX_TRACKED_FD];
static int shim_active = -1; /* 1 on Linux >= 5.15, 0 on stock 5.4 */
static void *libc_handle;

static int (*real_open)(const char *, int, ...);
static int (*real_open64)(const char *, int, ...);
static int (*real_openat)(int, const char *, int, ...);
static int (*real_openat64)(int, const char *, int, ...);
static int (*real___open_2)(const char *, int);
static int (*real___openat_2)(int, const char *, int);
static int (*real_close)(int);
static int (*real_dup)(int);
static int (*real_dup2)(int, int);
static int (*real_dup3)(int, int, int);
static int (*real_ioctl)(int, int, ...);

static void resolve_syms(void)
{
	if (!libc_handle)
		libc_handle = dlopen("libc.so", RTLD_NOLOAD | RTLD_LAZY);
	if (shim_active < 0) {
		char uts[390]; /* Linux struct utsname: 6 x 65B, release @ +130 */
		memset(uts, 0, sizeof(uts));
		if (uname(uts) == 0 &&
		    uts[130] == '5' && uts[131] == '.' &&
		    uts[132] == '4' && uts[133] == '.')
			shim_active = 0;
		else
			shim_active = 1;
	}
	if (!real_ioctl)
		real_ioctl = dlsym(libc_handle, "ioctl");
	if (!real_open)
		real_open = dlsym(libc_handle, "open");
	if (!real_open64)
		real_open64 = dlsym(libc_handle, "open64");
	if (!real_openat)
		real_openat = dlsym(libc_handle, "openat");
	if (!real_openat64)
		real_openat64 = dlsym(libc_handle, "openat64");
	if (!real___open_2)
		real___open_2 = dlsym(libc_handle, "__open_2");
	if (!real___openat_2)
		real___openat_2 = dlsym(libc_handle, "__openat_2");
	if (!real_close)
		real_close = dlsym(libc_handle, "close");
	if (!real_dup)
		real_dup = dlsym(libc_handle, "dup");
	if (!real_dup2)
		real_dup2 = dlsym(libc_handle, "dup2");
	if (!real_dup3)
		real_dup3 = dlsym(libc_handle, "dup3");
}

static void tag_fd(int fd, const char *path)
{
	if (fd < 0 || fd >= MAX_TRACKED_FD || !path)
		return;
	if (strcmp(path, "/dev/sprd_sensor") == 0)
		fd_table[fd] = FD_SENSOR;
	else if (strcmp(path, "/dev/sprd_image") == 0)
		fd_table[fd] = FD_IMAGE;
	else
		fd_table[fd] = FD_NONE;
}

__attribute__((visibility("default")))
int open(const char *path, int flags, ...)
{
	unsigned int mode = 0;
	int fd;

	resolve_syms();
	if (flags & (ARM_O_CREAT | ARM_O_TMPFILE)) {
		va_list ap;
		va_start(ap, flags);
		mode = va_arg(ap, unsigned int);
		va_end(ap);
		fd = real_open(path, flags, mode);
	} else {
		fd = real_open(path, flags);
	}
	tag_fd(fd, path);
	return fd;
}

__attribute__((visibility("default")))
int open64(const char *path, int flags, ...)
{
	unsigned int mode = 0;
	int fd;

	resolve_syms();
	if (flags & (ARM_O_CREAT | ARM_O_TMPFILE)) {
		va_list ap;
		va_start(ap, flags);
		mode = va_arg(ap, unsigned int);
		va_end(ap);
		fd = real_open64(path, flags, mode);
	} else {
		fd = real_open64(path, flags);
	}
	tag_fd(fd, path);
	return fd;
}

__attribute__((visibility("default")))
int openat(int dirfd, const char *path, int flags, ...)
{
	unsigned int mode = 0;
	int fd;

	resolve_syms();
	if (flags & (ARM_O_CREAT | ARM_O_TMPFILE)) {
		va_list ap;
		va_start(ap, flags);
		mode = va_arg(ap, unsigned int);
		va_end(ap);
		fd = real_openat(dirfd, path, flags, mode);
	} else {
		fd = real_openat(dirfd, path, flags);
	}
	tag_fd(fd, path);
	return fd;
}

__attribute__((visibility("default")))
int openat64(int dirfd, const char *path, int flags, ...)
{
	unsigned int mode = 0;
	int fd;

	resolve_syms();
	if (flags & (ARM_O_CREAT | ARM_O_TMPFILE)) {
		va_list ap;
		va_start(ap, flags);
		mode = va_arg(ap, unsigned int);
		va_end(ap);
		fd = real_openat64(dirfd, path, flags, mode);
	} else {
		fd = real_openat64(dirfd, path, flags);
	}
	tag_fd(fd, path);
	return fd;
}

__attribute__((visibility("default")))
int __open_2(const char *path, int flags)
{
	int fd;

	resolve_syms();
	fd = real___open_2(path, flags);
	tag_fd(fd, path);
	return fd;
}

__attribute__((visibility("default")))
int __openat_2(int dirfd, const char *path, int flags)
{
	int fd;

	resolve_syms();
	fd = real___openat_2(dirfd, path, flags);
	tag_fd(fd, path);
	return fd;
}

__attribute__((visibility("default")))
int close(int fd)
{
	resolve_syms();
	if (fd >= 0 && fd < MAX_TRACKED_FD)
		fd_table[fd] = FD_NONE;
	return real_close(fd);
}

__attribute__((visibility("default")))
int dup(int oldfd)
{
	int newfd;

	resolve_syms();
	newfd = real_dup(oldfd);
	if (newfd >= 0 && newfd < MAX_TRACKED_FD)
		fd_table[newfd] = (oldfd >= 0 && oldfd < MAX_TRACKED_FD) ? fd_table[oldfd] : FD_NONE;
	return newfd;
}

__attribute__((visibility("default")))
int dup2(int oldfd, int newfd)
{
	int r;

	resolve_syms();
	r = real_dup2(oldfd, newfd);
	if (r >= 0 && r < MAX_TRACKED_FD)
		fd_table[r] = (oldfd >= 0 && oldfd < MAX_TRACKED_FD) ? fd_table[oldfd] : FD_NONE;
	return r;
}

__attribute__((visibility("default")))
int dup3(int oldfd, int newfd, int flags)
{
	int r;

	resolve_syms();
	r = real_dup3(oldfd, newfd, flags);
	if (r >= 0 && r < MAX_TRACKED_FD)
		fd_table[r] = (oldfd >= 0 && oldfd < MAX_TRACKED_FD) ? fd_table[oldfd] : FD_NONE;
	return r;
}

/* Native 5.15 cam_core.c ioctl_cmds_table populated command numbers (0..89). */
static int cam_515_has_handler(unsigned int nr)
{
	switch (nr) {
	case 0:  case 1:  case 2:  case 3:  case 4:  case 5:  case 6:  case 7:
	case 9:  case 10: case 11: case 12: case 13: case 14: case 15: case 16:
	case 17: case 18: case 19: case 20: case 22: case 24: case 27: case 28:
	case 31: case 32: case 40: case 41: case 45: case 46: case 47: case 50:
	case 54: case 56: case 63: case 64: case 65: case 66: case 67: case 68:
	case 69: case 70: case 71: case 72: case 73: case 74: case 75: case 76:
	case 77: case 78: case 79: case 80: case 81: case 82: case 83: case 84:
	case 87: case 88: case 89:
		return 1;
	default:
		return 0;
	}
}

static int handle_sensor_ioctl(int fd, unsigned int cmd, void *arg)
{
	if (_IOC_TYPE(cmd) == 'R' && arg != NULL) {
		unsigned int nr = _IOC_NR(cmd);
		/*
		 * Native 5.15 inserted SPRD_SENSOR_VDD_2200MV at index 5 in
		 * enum sprd_sensor_vdd_e, shifting 5.4 values >= 5 (2000mV..CLOSED)
		 * up by +1.
		 */
		if (nr == 1 || nr == 2 || nr == 3 || nr == 15 || nr == 28) {
			uint32_t vdd = *(const uint32_t *)arg;
			if (vdd >= 5) {
				uint32_t vdd515 = vdd + 1;
				return real_ioctl(fd, (int)cmd, &vdd515);
			}
		}
	}
	return real_ioctl(fd, (int)cmd, arg);
}

static int handle_image_ioctl(int fd, unsigned int cmd, void *arg)
{
	unsigned int nr;
	unsigned int sz;

	if (_IOC_TYPE(cmd) != 'Z')
		return real_ioctl(fd, (int)cmd, arg);

	nr = _IOC_NR(cmd);
	sz = _IOC_SIZE(cmd);

	/* Stock 5.4 silently succeeded on unimplemented slots (e.g. nr=8, nr=29). */
	if (nr <= 89 && !cam_515_has_handler(nr))
		return 0;

	/* SPRD_IMG_IO_GET_DCAM_RES (nr=46): 5.4 HAL expects CAP|PATH bitmask (3). */
	if (nr == 46) {
		int ret = real_ioctl(fd, (int)cmd, arg);
		if (ret == 0 && arg != NULL) {
			uint32_t *res = (uint32_t *)arg;
			res[3] = 3; /* DCAM_RES_DCAM0_CAP | DCAM_RES_DCAM0_PATH */
		}
		return ret;
	}

	if (!arg)
		return real_ioctl(fd, (int)cmd, arg);

	/* SPRD_IMG_IO_START_CAPTURE (nr=27): 20B -> 40B (cap_scene +16 -> +20). */
	if (nr == 27 && sz == 20) {
		uint8_t buf[40];
		memset(buf, 0, sizeof(buf));
		memcpy(buf, arg, 16);
		memcpy(buf + 20, (const uint8_t *)arg + 16, 4);
		return real_ioctl(fd, (int)_IOW('Z', 27, sizeof(buf)), buf);
	}

	/* SPRD_ISP_IO_SET_STATIS_BUF (nr=40): 716B (11x8) -> 2092B (13x20). */
	if (nr == 40 && sz == 716) {
		uint8_t buf[2092];
		const int32_t *src_mfd = (const int32_t *)((const uint8_t *)arg + 4);
		const int32_t *src_off = (const int32_t *)((const uint8_t *)arg + 356);
		int32_t *dst_mfd = (int32_t *)(buf + 4);
		int32_t *dst_off = (int32_t *)(buf + 1044);
		unsigned int t, b;

		memset(buf, 0, sizeof(buf));
		memcpy(buf, arg, 4); /* type */
		for (t = 0; t < 11; t++) {
			for (b = 0; b < 8; b++) {
				dst_mfd[t * 20 + b] = src_mfd[t * 8 + b];
				dst_off[t * 20 + b] = src_off[t * 8 + b];
			}
		}
		memcpy(buf + 2084, (const uint8_t *)arg + 708, 8); /* mfd, offset */
		return real_ioctl(fd, (int)_IOW('Z', 40, sizeof(buf)), buf);
	}

	/* SPRD_ISP_IO_RAW_CAP (nr=45): 80B -> 100B zero-extended. */
	if (nr == 45 && sz == 80) {
		uint8_t buf[100];
		memset(buf, 0, sizeof(buf));
		memcpy(buf, arg, 80);
		return real_ioctl(fd, (int)_IOR('Z', 45, sizeof(buf)), buf);
	}

	/* SPRD_IMG_IO_SET_CAP_ZSL_INFO (nr=50): 12B -> 20B (need_share_buf +8 -> +16). */
	if (nr == 50 && sz == 12) {
		const uint32_t *in = (const uint32_t *)arg;
		uint32_t buf[5];
		memset(buf, 0, sizeof(buf));
		buf[0] = in[0]; /* zsl_num */
		buf[1] = in[1]; /* zsk_skip_num */
		buf[4] = in[2]; /* need_share_buf */
		return real_ioctl(fd, (int)_IOW('Z', 50, sizeof(buf)), buf);
	}

	/* SPRD_IMG_IO_SET_FUNCTION_MODE (nr=54): 48B -> 56B zero-extended. */
	if (nr == 54 && sz == 48) {
		uint8_t buf[56];
		memset(buf, 0, sizeof(buf));
		memcpy(buf, arg, 48);
		return real_ioctl(fd, (int)_IOW('Z', 54, sizeof(buf)), buf);
	}

	/*
	 * 3DNR / AUTO_3DNR (nr=68, 69) and POST_FDR (nr=71): kernel handlers read
	 * native payload directly; only the encoded ioctl command size differs.
	 */
	if ((nr == 68 || nr == 69) && sz == 48)
		return real_ioctl(fd, (int)_IOW('Z', nr, 56), arg);
	if (nr == 71 && sz == 2728)
		return real_ioctl(fd, (int)_IOW('Z', 71, 2752), arg);

	/*
	 * struct sprd_img_parm (nr=4,5,7,10,11,12,64,65,88):
	 * 5.15 inserted 24-byte ltm_info[6] at offset 2128 (2728B -> 2752B).
	 */
	if (sz == 2728 && (nr == 4 || nr == 5 || nr == 7 || nr == 10 ||
			   nr == 11 || nr == 12 || nr == 64 || nr == 65 || nr == 88)) {
		uint8_t buf[2752];
		memset(buf, 0, sizeof(buf));
		memcpy(buf, arg, 2128);
		memcpy(buf + 2152, (const uint8_t *)arg + 2128, 2728 - 2128);
		return real_ioctl(fd, (int)_IOW('Z', nr, sizeof(buf)), buf);
	}

	return real_ioctl(fd, (int)cmd, arg);
}

__attribute__((visibility("default")))
int ioctl(int fd, int request, ...)
{
	void *arg;
	va_list ap;

	resolve_syms();
	va_start(ap, request);
	arg = va_arg(ap, void *);
	va_end(ap);

	if (shim_active == 1 && fd >= 0 && fd < MAX_TRACKED_FD) {
		uint8_t kind = fd_table[fd];
		if (kind == FD_SENSOR)
			return handle_sensor_ioctl(fd, (unsigned int)request, arg);
		if (kind == FD_IMAGE)
			return handle_image_ioctl(fd, (unsigned int)request, arg);
	}
	return real_ioctl(fd, request, arg);
}
