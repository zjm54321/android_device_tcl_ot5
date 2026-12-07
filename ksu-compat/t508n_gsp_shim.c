/*
 * Open-source 64-bit ARM64 global ABI shim for TCL T508N (UMS9620)
 * stock Android 13 (Linux 5.4) GSP HAL (gsp.unisoc.so) on native Linux 5.15.
 *
 * Translates legacy Linux 5.4 /dev/dri/card0 DRM_IOCTL_SPRD_GSP_GET_CAPABILITY
 * and DRM_IOCTL_SPRD_GSP_TRIGGER structs (including 9708B -> 17900B R9P0
 * hdr10_para layout expansion and output release fence copyback) to native
 * Linux 5.15 uAPI so the kernel GSP driver stays unmodified native 5.15.
 *
 * Compiled freestanding directly against Android 13 64-bit Bionic libc.so
 * and libdl.so. Automatically bypasses on Linux 5.4.* (stock slot _b).
 *
 * SPDX-License-Identifier: MIT
 */

#include <stdarg.h>
#include <stdint.h>
#include <stddef.h>

/* ARM64 Linux / Android Bionic constants */
#define ARM64_O_CREAT    00000100
#define ARM64_O_TMPFILE  020040000
#define RTLD_LAZY        1
#define RTLD_NOLOAD      4

#define _IOC_NRBITS      8
#define _IOC_TYPEBITS    8
#define _IOC_SIZEBITS    14
#define _IOC_DIRBITS     2

#define _IOC_NRSHIFT     0
#define _IOC_TYPESHIFT   (_IOC_NRSHIFT + _IOC_NRBITS)
#define _IOC_SIZESHIFT   (_IOC_TYPESHIFT + _IOC_TYPEBITS)
#define _IOC_DIRSHIFT    (_IOC_SIZESHIFT + _IOC_SIZEBITS)

#define _IOC_WRITE       1U
#define _IOC_READ        2U

#define _IOC(dir, type, nr, size) \
	(((dir)  << _IOC_DIRSHIFT)  | \
	 ((type) << _IOC_TYPESHIFT) | \
	 ((nr)   << _IOC_NRSHIFT)   | \
	 ((size) << _IOC_SIZESHIFT))

#define _IOWR(type, nr, sz) _IOC(_IOC_READ | _IOC_WRITE, (type), (nr), (sz))

#define _IOC_TYPE(nr) (((nr) >> _IOC_TYPESHIFT) & ((1U << _IOC_TYPEBITS) - 1U))
#define _IOC_NR(nr)   (((nr) >> _IOC_NRSHIFT)   & ((1U << _IOC_NRBITS) - 1U))
#define _IOC_SIZE(nr) (((nr) >> _IOC_SIZESHIFT) & ((1U << _IOC_SIZEBITS) - 1U))

#define DRM_IOCTL_BASE   'd'
#define DRM_GSP_CAP_NR   0x40
#define DRM_GSP_TRIG_NR  0x41

/* Legacy 5.4 vs native 5.15 struct sizes on aarch64 */
#define GSP_CAP_SIZE_54          16U
#define GSP_CAP_SIZE_515         48U
#define GSP_TRIG_SIZE_54         24U
#define GSP_TRIG_SIZE_515        56U

#define R9P0_CFG_SIZE_54         9708U
#define R9P0_CFG_SIZE_515        17900U
#define R9P0_LAYERS_SIZE         732U
#define R9P0_MISC_HDR_SIZE       32U
#define R9P0_HDR10_SIZE_54       4472U
#define R9P0_HDR10_SIZE_515      8568U
#define R9P0_IMGL_NUM            2U

/* Bionic libc.so / libdl.so imports */
extern void *dlopen(const char *filename, int flags);
extern void *dlsym(void *handle, const char *symbol);
extern int strcmp(const char *s1, const char *s2);
extern void *memcpy(void *dst, const void *src, size_t n);
extern void *memset(void *dst, int c, size_t n);
extern void *malloc(size_t size);
extern void free(void *ptr);
extern int uname(void *buf);

#define MAX_TRACKED_FD 4096

static volatile uint8_t drm_fd_table[MAX_TRACKED_FD];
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
	if (strcmp(path, "/dev/dri/card0") == 0)
		drm_fd_table[fd] = 1;
	else
		drm_fd_table[fd] = 0;
}

__attribute__((visibility("default")))
int open(const char *path, int flags, ...)
{
	unsigned int mode = 0;
	int fd;

	resolve_syms();
	if (flags & (ARM64_O_CREAT | ARM64_O_TMPFILE)) {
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
	if (flags & (ARM64_O_CREAT | ARM64_O_TMPFILE)) {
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
	if (flags & (ARM64_O_CREAT | ARM64_O_TMPFILE)) {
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
	if (flags & (ARM64_O_CREAT | ARM64_O_TMPFILE)) {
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
		drm_fd_table[fd] = 0;
	return real_close(fd);
}

__attribute__((visibility("default")))
int dup(int oldfd)
{
	int newfd;

	resolve_syms();
	newfd = real_dup(oldfd);
	if (newfd >= 0 && newfd < MAX_TRACKED_FD)
		drm_fd_table[newfd] = (oldfd >= 0 && oldfd < MAX_TRACKED_FD) ? drm_fd_table[oldfd] : 0;
	return newfd;
}

__attribute__((visibility("default")))
int dup2(int oldfd, int newfd)
{
	int r;

	resolve_syms();
	r = real_dup2(oldfd, newfd);
	if (r >= 0 && r < MAX_TRACKED_FD)
		drm_fd_table[r] = (oldfd >= 0 && oldfd < MAX_TRACKED_FD) ? drm_fd_table[oldfd] : 0;
	return r;
}

__attribute__((visibility("default")))
int dup3(int oldfd, int newfd, int flags)
{
	int r;

	resolve_syms();
	r = real_dup3(oldfd, newfd, flags);
	if (r >= 0 && r < MAX_TRACKED_FD)
		drm_fd_table[r] = (oldfd >= 0 && oldfd < MAX_TRACKED_FD) ? drm_fd_table[oldfd] : 0;
	return r;
}

struct drm_gsp_cap_54 {
	uint8_t gsp_id;
	uint8_t pad[3];
	uint32_t size;
	void *cap;
};

struct drm_gsp_cap_515 {
	uint8_t gsp_id;
	uint8_t pad[3];
	uint32_t size;
	char version[32];
	void *cap;
};

struct drm_gsp_trig_54 {
	uint8_t gsp_id;
	uint8_t async;
	uint8_t pad0[2];
	uint32_t size;
	uint32_t num;
	uint8_t split;
	uint8_t pad1[3];
	void *config;
};

struct drm_gsp_trig_515 {
	uint8_t gsp_id;
	uint8_t async;
	uint8_t pad0[2];
	uint32_t size;
	uint32_t num;
	uint8_t split;
	char version[32];
	uint8_t pad1[3];
	void *config;
};

_Static_assert(sizeof(struct drm_gsp_cap_54) == GSP_CAP_SIZE_54, "cap54 size");
_Static_assert(sizeof(struct drm_gsp_cap_515) == GSP_CAP_SIZE_515, "cap515 size");
_Static_assert(offsetof(struct drm_gsp_cap_515, cap) == 40, "cap515 offset");
_Static_assert(sizeof(struct drm_gsp_trig_54) == GSP_TRIG_SIZE_54, "trig54 size");
_Static_assert(sizeof(struct drm_gsp_trig_515) == GSP_TRIG_SIZE_515, "trig515 size");
_Static_assert(offsetof(struct drm_gsp_trig_515, config) == 48, "trig515 offset");

static int handle_drm_gsp_ioctl(int fd, unsigned int cmd, void *arg)
{
	unsigned int nr;
	unsigned int sz;

	if (_IOC_TYPE(cmd) != DRM_IOCTL_BASE || !arg)
		return real_ioctl(fd, (int)cmd, arg);

	nr = _IOC_NR(cmd);
	sz = _IOC_SIZE(cmd);

	/* DRM_IOCTL_SPRD_GSP_GET_CAPABILITY (16B -> 48B) */
	if (nr == DRM_GSP_CAP_NR && sz == GSP_CAP_SIZE_54) {
		const struct drm_gsp_cap_54 *in = (const struct drm_gsp_cap_54 *)arg;
		struct drm_gsp_cap_515 out;

		memset(&out, 0, sizeof(out));
		out.gsp_id = in->gsp_id;
		out.size = in->size;
		out.cap = in->cap;
		return real_ioctl(fd, (int)_IOWR(DRM_IOCTL_BASE, DRM_GSP_CAP_NR, sizeof(out)), &out);
	}

	/* DRM_IOCTL_SPRD_GSP_TRIGGER (24B -> 56B + R9P0 9708B -> 17900B expansion) */
	if (nr == DRM_GSP_TRIG_NR && sz == GSP_TRIG_SIZE_54) {
		const struct drm_gsp_trig_54 *in = (const struct drm_gsp_trig_54 *)arg;
		struct drm_gsp_trig_515 out;
		uint32_t num = in->num;
		uint8_t *src = (uint8_t *)in->config;
		uint8_t *dst = NULL;
		uint8_t stack_buf[R9P0_CFG_SIZE_515];
		int ret;

		memset(&out, 0, sizeof(out));
		out.gsp_id = in->gsp_id;
		out.async = in->async;
		out.size = in->size;
		out.num = num;
		out.split = in->split;
		out.config = in->config;

		if (in->size == R9P0_CFG_SIZE_54 && src && num > 0 && num <= 64) {
			uint32_t i;

			dst = (num == 1) ? stack_buf : (uint8_t *)malloc((size_t)num * R9P0_CFG_SIZE_515);
			if (!dst)
				return -1;

			memset(dst, 0, (size_t)num * R9P0_CFG_SIZE_515);
			for (i = 0; i < num; i++) {
				const uint8_t *s = src + (size_t)i * R9P0_CFG_SIZE_54;
				uint8_t *d = dst + (size_t)i * R9P0_CFG_SIZE_515;
				unsigned int k;

				/* Layers + misc header before hdr10_para[2] */
				memcpy(d, s, R9P0_LAYERS_SIZE + R9P0_MISC_HDR_SIZE);
				/* Expand each hdr10_para[k] from 4472B to 8568B (zero hdr_regamma_lut_table) */
				for (k = 0; k < R9P0_IMGL_NUM; k++) {
					memcpy(d + R9P0_LAYERS_SIZE + R9P0_MISC_HDR_SIZE + k * R9P0_HDR10_SIZE_515,
					       s + R9P0_LAYERS_SIZE + R9P0_MISC_HDR_SIZE + k * R9P0_HDR10_SIZE_54,
					       R9P0_HDR10_SIZE_54);
				}
			}

			out.size = R9P0_CFG_SIZE_515;
			out.config = dst;
			ret = real_ioctl(fd, (int)_IOWR(DRM_IOCTL_BASE, DRM_GSP_TRIG_NR, sizeof(out)), &out);
			if (ret == 0) {
				/* Copy back layer headers including ld1.common.sig_fd release fence */
				for (i = 0; i < num; i++) {
					uint8_t *s = src + (size_t)i * R9P0_CFG_SIZE_54;
					const uint8_t *d = dst + (size_t)i * R9P0_CFG_SIZE_515;
					memcpy(s, d, R9P0_LAYERS_SIZE);
				}
			}
			if (dst != stack_buf)
				free(dst);
			return ret;
		}

		return real_ioctl(fd, (int)_IOWR(DRM_IOCTL_BASE, DRM_GSP_TRIG_NR, sizeof(out)), &out);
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

	if (shim_active == 1 && fd >= 0 && fd < MAX_TRACKED_FD && drm_fd_table[fd])
		return handle_drm_gsp_ioctl(fd, (unsigned int)request, arg);

	return real_ioctl(fd, request, arg);
}
