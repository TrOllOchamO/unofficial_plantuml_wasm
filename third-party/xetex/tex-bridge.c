// PROVENANCE: our own code. Category: GLUE (wasm bridge).
//
// Bridge I/O layer for xetex-bridge.wasm: measure formulas with ZERO
// runtime WASI. In the final merged wasm every non-typst_env import is
// replaced by a no-op stub, so any code path that reaches
// wasi_snapshot_preview1 at runtime is dead; this TU therefore REPLACES
// wasi-compat.c at stage-2 link time and virtualizes everything XeTeX
// touches:
//   - a read-only PACK of files (plantuml.fmt, texmf.cnf, the Latin Modern
//     OpenType set, the TFM sets, tex-text.tec, an empty "xetex" for
//     kpathsea's argv0 lstat) loaded ONCE by the host into the top reserve
//     (tex_pack_buf/tex_pack_load; built brotli-compressed as a data module
//     by build-tools/XetexPackDataGenerator.java), served by BASENAME
//     whatever directory kpathsea probes;
//   - a tiny RAM-fs for files TeX writes then possibly reads back
//     (texin.log sink, texin.aux written at \begin{document} and read
//     back by \end{document});
//   - the protocol stream is served from tex_in as the TERMINAL (stdin, no
//     input file): jobname "texput" and <*> error contexts, byte-identical
//     to the reference LatexManager xelatex process; fds 1/2 append to
//     tex_out. (The fmt was dumped -interaction=nonstopmode; it restores
//     \errorstopmode at \begin{document} - a nonstop terminal read is the
//     fatal "no legal \end found".)
//   - environment/clock pinned in-module (defining __environ here keeps
//     musl's env constructor - and its environ_get imports - out of the
//     ctor list entirely);
//   - uexit(0) RETURNS (tail of mainbody) so main() hands back to tex_measure;
//     uexit(1)/exit() abort (no setjmp/longjmp: wasmi has no wasm-EH).
// Every other path fails with a plain errno (loud in TeX's own output);
// nothing here references wasi_snapshot_preview1 at all.
//
// Fresh-process model WITHOUT re-instantiation: web2c TeX is not re-entrant
// (getopt/kpathsea statics, arrays re-allocated by mainbody, RAM-fs state),
// and the merged plantuml.wasm lives for the whole typst session while a
// diagram measures many formulas. So the first tex_measure snapshots the
// live image [0, sbrk(0)) (= data + shadow stack + heap, right after ctors,
// exactly the state a fresh process has at main entry) into a reserve at
// the top of the 512 MiB linear memory, and every later call restores it and
// zero-fills what the previous run dirtied above it: each run IS a fresh
// process, byte-for-byte. The host buffers tex_in/tex_out live in the same
// top reserve so a restore never touches them. ABI (pattern of
// harfbuzz/shim.c): write the stream into tex_in_buf(), call
// tex_measure(len) -> exit code, read tex_out_len() bytes at tex_out_buf().
//
// The __stdio_read/__stdio_write/__stdio_seek/__stdio_close overrides must
// keep musl's exact FILE-buffer protocol: they are ports of emscripten's
// musl (system/lib/libc/musl/src/stdio/, MIT) with the __wasi_fd_* calls
// replaced by the virtual layer.
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <string.h>
#include <stdlib.h>
#include <stdio.h>
#include <stdint.h>
#include <time.h>
#include <sys/stat.h>
#include <sys/time.h>
#include <unistd.h>
#include <emscripten.h>

#include "stdio_impl.h"   // musl-internal FILE layout (pinned emsdk tree)

// ---------- pack arena (loaded by the host, see XetexPackDataGenerator) ----------
// "XPK1" u32 count | count x { u32 nameOff, u32 dataOff, u32 dataLen } | names | data
// The pack lives in the top reserve (never restored by the fresh-process
// snapshot) and is loaded ONCE before the first tex_measure, so the parsed
// table below is part of the snapshot.

#define PACK_CAP (24 * 1024 * 1024)
static unsigned g_pack_count;
static const uint32_t *g_pack_tab;     // count x 3 words
static const unsigned char *g_pack_base;

// ---------- host-visible buffers ----------

#define IN_CAP  (4 * 1024 * 1024)
#define OUT_CAP (8 * 1024 * 1024)
// Top-of-memory reserve (memory is fixed-size, no growth): [snapshot][in][out].
// TeX's heap (sbrk) grows upwards from far below; a run reaching the reserve
// aborts loudly (checked after every run) instead of corrupting it.
#define MEM_TOP   ((size_t)__builtin_wasm_memory_size(0) * 65536u)
#define OUT_BASE  (MEM_TOP - OUT_CAP)
#define IN_BASE   (OUT_BASE - IN_CAP)
#define PACK_BASE (IN_BASE - PACK_CAP)
#define g_in      ((unsigned char *)IN_BASE)
#define g_out     ((unsigned char *)OUT_BASE)
static size_t g_in_len, g_in_pos, g_out_len;

// Reserve the full fixed memory ONCE, before any buffer address is used.
// The module is LINKED growable with a small initial (so a document that
// never renders LaTeX/math keeps xetex at its tiny initial instead of
// committing the whole arena); the host calls this before the first pack
// load, growing to the fixed target so MEM_TOP and the top reserve land
// exactly where the fixed-size design expects them. Idempotent; from here
// on the memory is effectively fixed (the run/snapshot model is unchanged).
#define TEX_MEM_TARGET_PAGES (512u * 1024u * 1024u / 65536u)   /* 512 MiB */
EMSCRIPTEN_KEEPALIVE int tex_reserve(void) {
    size_t have = __builtin_wasm_memory_size(0);
    if (have < TEX_MEM_TARGET_PAGES) {
        if (__builtin_wasm_memory_grow(0, TEX_MEM_TARGET_PAGES - have) == (size_t)-1)
            return -1;
    }
    return (int)__builtin_wasm_memory_size(0);
}

EMSCRIPTEN_KEEPALIVE int tex_in_buf(void)        { return (int)IN_BASE; }
EMSCRIPTEN_KEEPALIVE int tex_in_capacity(void)   { return IN_CAP; }
EMSCRIPTEN_KEEPALIVE int tex_out_buf(void)       { return (int)OUT_BASE; }
EMSCRIPTEN_KEEPALIVE int tex_out_len(void)       { return (int)g_out_len; }
EMSCRIPTEN_KEEPALIVE int tex_pack_buf(void)      { return (int)PACK_BASE; }
EMSCRIPTEN_KEEPALIVE int tex_pack_capacity(void) { return PACK_CAP; }

/** Validate the pack written at tex_pack_buf() and index it. Returns the
 *  file count, or a negative code (-1 bad size, -2 bad magic, -3 bad table). */
EMSCRIPTEN_KEEPALIVE int tex_pack_load(int len) {
    const unsigned char *b = (const unsigned char *)PACK_BASE;
    if (len < 8 || len > PACK_CAP) return -1;
    if (memcmp(b, "XPK1", 4) != 0) return -2;
    uint32_t count; memcpy(&count, b + 4, 4);
    if (count == 0 || 8u + count * 12u > (uint32_t)len) return -3;
    const uint32_t *tab = (const uint32_t *)(b + 8);
    for (uint32_t i = 0; i < count; i++) {
        if (tab[i * 3] >= (uint32_t)len) return -3;
        if ((uint64_t)tab[i * 3 + 1] + tab[i * 3 + 2] > (uint64_t)len) return -3;
    }
    g_pack_count = count; g_pack_tab = tab; g_pack_base = b;
    return (int)count;
}
static const char *pack_name(unsigned i) { return (const char *)(g_pack_base + g_pack_tab[i * 3]); }
// Pack enumeration for fcstub's font list (weakly imported there: the native
// build links fcstub without this TU).
unsigned texpack_count(void) { return g_pack_count; }
const char *texpack_name(unsigned i) { return pack_name(i); }
static const unsigned char *pack_data(unsigned i) { return g_pack_base + g_pack_tab[i * 3 + 1]; }
static size_t pack_len(unsigned i) { return g_pack_tab[i * 3 + 2]; }

// ---------- pinned environment ----------

// "/" roots make every kpathsea candidate "/name": served by basename.
static char *g_envp[] = {
    "TEXMFCNF=/", "TEXFORMATS=/", "TEXINPUTS=/", "TEXFONTS=/",
    "OPENTYPEFONTS=/", "TTFONTS=/", "T1FONTS=/", "MISCFONTS=/", "TEXFONTMAPS=/",
    "ENCFONTS=/", NULL
};
char **__environ = g_envp;
extern char **environ __attribute__((__weak__, __alias__("__environ")));

// ---------- pinned clock (determinism; TeX only stamps the log) ----------

time_t time(time_t *t) { if (t) *t = 0; return 0; }
int gettimeofday(struct timeval *tv, void *tz) {
    (void)tz;
    if (tv) { tv->tv_sec = 0; tv->tv_usec = 0; }
    return 0;
}
int clock_gettime(clockid_t c, struct timespec *ts) {
    (void)c;
    if (ts) { ts->tv_sec = 0; ts->tv_nsec = 0; }
    return 0;
}

// ---------- RAM-fs for written files ----------

#define MAX_RAM_FILES 32
#define RAM_TOTAL_CAP (16 * 1024 * 1024)
typedef struct { char name[128]; unsigned char *data; size_t len, cap; } RamFile;
static RamFile g_ram[MAX_RAM_FILES];
static size_t g_ram_total;

static const char *basename_of(const char *p) {
    const char *b = strrchr(p, '/');
    return b ? b + 1 : p;
}

static RamFile *ram_find(const char *base) {
    for (int i = 0; i < MAX_RAM_FILES; i++)
        if (g_ram[i].data && strcmp(g_ram[i].name, base) == 0) return &g_ram[i];
    return NULL;
}

static RamFile *ram_create(const char *base) {
    RamFile *f = ram_find(base);
    if (f) { f->len = 0; return f; }
    for (int i = 0; i < MAX_RAM_FILES; i++)
        if (!g_ram[i].data) {
            f = &g_ram[i];
            strncpy(f->name, base, sizeof f->name - 1);
            f->cap = 4096;
            f->data = malloc(f->cap);
            f->len = 0;
            return f->data ? f : NULL;
        }
    return NULL;
}

// ---------- virtual fd table ----------

enum { VK_FREE = 0, VK_PACK, VK_RAM_W, VK_RAM_R, VK_IN };
static ssize_t v_write(int fd, const void *buf, size_t n);
typedef struct { int kind; int idx; size_t pos; } VFd;
#define VFD_BASE 64
#define MAX_VFD  256
static VFd g_vfd[MAX_VFD];

static int vfd_alloc(int kind, int idx) {
    for (int i = 0; i < MAX_VFD; i++)
        if (g_vfd[i].kind == VK_FREE) {
            g_vfd[i].kind = kind; g_vfd[i].idx = idx; g_vfd[i].pos = 0;
            return VFD_BASE + i;
        }
    return -ENFILE;
}
static VFd *vfd_get(int fd) {
    if (fd < VFD_BASE || fd >= VFD_BASE + MAX_VFD) return NULL;
    VFd *v = &g_vfd[fd - VFD_BASE];
    return v->kind == VK_FREE ? NULL : v;
}

static int pack_find(const char *base) {
    for (unsigned int i = 0; i < g_pack_count; i++)
        if (strcmp(pack_name(i), base) == 0) return (int)i;
    return -1;
}

// ---------- open / close / read / write / seek ----------

int __syscall_openat(int dirfd, intptr_t cpath, int flags, ...) {
    (void)dirfd;
    const char *base = basename_of((const char *)cpath);
    int acc = flags & O_ACCMODE;
    if (acc == O_RDONLY) {
        if (strcmp(base, "texin.tex") == 0) return vfd_alloc(VK_IN, 0);
        RamFile *rf = ram_find(base);        // read-back of a written file
        if (rf) {
            int i = (int)(rf - g_ram);
            return vfd_alloc(VK_RAM_R, i);
        }
        int p = pack_find(base);
        if (p < 0) return -ENOENT;
        return vfd_alloc(VK_PACK, p);
    }
    if (acc == O_WRONLY) {                   // any TeX output: RAM (log, aux, ...)
        RamFile *rf = ram_create(base);
        if (!rf) return -ENFILE;
        return vfd_alloc(VK_RAM_W, (int)(rf - g_ram));
    }
    return -EACCES;
}

// Synthetic terminal input once the real stream is exhausted. Only the ERROR
// path ever gets here (a successful run ends at the stream's \end{document}):
// after the reference-identical halt transcript is captured, TeX continues
// (uexit returns) and keeps asking the terminal. The cycle answers every
// state: "}" is the ONLY thing that terminates a runaway \long macro
// argument (\sbox's is \long: \par does not stop it, and \end{document} is
// swallowed as argument text - each unmatched "{" of the formula needs one),
// \end{document} ends the job at the next clean input request, "s" turns an
// error-advice prompt into scrollmode (auto-recovery from then on), the
// empty line answers prompts as a no-op. Hard-capped; past the cap, EOF ->
// TeX's own fatal path -> the uexit guard traps.
static const char SYN_CYCLE[] = "}\n\\end{document}\ns\n\n";
#define SYN_CAP (64 * 1024)
static size_t g_syn_pos;
static int g_in_measure;   // tentative; owned by the entry-point section below

static ssize_t v_read(int fd, void *buf, size_t n) {
    if (fd == 0) {
        size_t left = g_in_len - g_in_pos;
        if (left == 0 && g_in_measure) {
            size_t cyc = sizeof SYN_CYCLE - 1, done = 0;
            unsigned char *dst = buf;
            while (done < n && g_syn_pos < SYN_CAP) {
                dst[done++] = (unsigned char)SYN_CYCLE[g_syn_pos % cyc];
                g_syn_pos++;
            }
            return (ssize_t)done;
        }
        if (n > left) n = left;
        memcpy(buf, g_in + g_in_pos, n);
        g_in_pos += n;
        return (ssize_t)n;
    }
    VFd *v = vfd_get(fd);
    if (!v) return -EBADF;
    const unsigned char *data; size_t len;
    if (v->kind == VK_PACK) { data = pack_data(v->idx); len = pack_len(v->idx); }
    else if (v->kind == VK_RAM_R) { data = g_ram[v->idx].data; len = g_ram[v->idx].len; }
    else if (v->kind == VK_IN) { data = g_in; len = g_in_len; }
    else return -EBADF;
    size_t left = v->pos < len ? len - v->pos : 0;
    if (n > left) n = left;
    memcpy(buf, data + v->pos, n);
    v->pos += n;
    return (ssize_t)n;
}

static ssize_t v_write(int fd, const void *buf, size_t n) {
    if (fd == 1 || fd == 2) {
        if (g_out_len + n > OUT_CAP) n = OUT_CAP - g_out_len;   // hard cap: truncate terminal
        memcpy(g_out + g_out_len, buf, n);
        g_out_len += n;
        return (ssize_t)n;
    }
    VFd *v = vfd_get(fd);
    if (!v || v->kind != VK_RAM_W) return -EBADF;
    RamFile *rf = &g_ram[v->idx];
    size_t end = v->pos + n;
    if (end > rf->cap) {
        size_t ncap = rf->cap;
        while (ncap < end) ncap *= 2;
        if (g_ram_total + (ncap - rf->cap) > RAM_TOTAL_CAP) return -ENOSPC;
        unsigned char *nd = realloc(rf->data, ncap);
        if (!nd) return -ENOMEM;
        g_ram_total += ncap - rf->cap;
        rf->data = nd; rf->cap = ncap;
    }
    memcpy(rf->data + v->pos, buf, n);
    v->pos = end;
    if (end > rf->len) rf->len = end;
    return (ssize_t)n;
}

static off_t v_seek(int fd, off_t off, int whence) {
    VFd *v = vfd_get(fd);
    if (!v) return -EBADF;
    size_t len = v->kind == VK_PACK ? pack_len(v->idx)
               : v->kind == VK_IN   ? g_in_len
               : g_ram[v->idx].len;
    off_t npos;
    switch (whence) {
    case SEEK_SET: npos = off; break;
    case SEEK_CUR: npos = (off_t)v->pos + off; break;
    case SEEK_END: npos = (off_t)len + off; break;
    default: return -EINVAL;
    }
    if (npos < 0) return -EINVAL;
    v->pos = (size_t)npos;
    return npos;
}

static int v_close(int fd) {
    VFd *v = vfd_get(fd);
    if (v) { v->kind = VK_FREE; return 0; }
    return (fd >= 0 && fd <= 2) ? 0 : -EBADF;
}

// POSIX entry points (zlib gzopen/gzread on the fmt goes through these).
ssize_t read(int fd, void *buf, size_t n) {
    ssize_t r = v_read(fd, buf, n);
    if (r < 0) { errno = (int)-r; return -1; }
    return r;
}
ssize_t write(int fd, const void *buf, size_t n) {
    ssize_t r = v_write(fd, buf, n);
    if (r < 0) { errno = (int)-r; return -1; }
    return r;
}
off_t lseek(int fd, off_t off, int whence) {
    off_t r = v_seek(fd, off, whence);
    if (r < 0) { errno = (int)-r; return -1; }
    return r;
}
int close(int fd) {
    int r = v_close(fd);
    if (r < 0) { errno = -r; return -1; }
    return 0;
}

// ---------- musl FILE lower half (ports of emscripten musl stdio) ----------

size_t __stdio_read(FILE *f, unsigned char *buf, size_t len) {
    size_t primary = len - !!f->buf_size;
    ssize_t cnt = v_read(f->fd, buf, primary);
    if (cnt >= 0 && (size_t)cnt == primary && f->buf_size) {
        ssize_t c2 = v_read(f->fd, f->buf, f->buf_size);
        if (c2 > 0) {
            f->rpos = f->buf; f->rend = f->buf + c2;
            if (f->buf_size) buf[len - 1] = *f->rpos++;
            return len;
        }
    }
    if (cnt <= 0) {
        f->flags |= cnt ? F_ERR : F_EOF;
        return 0;
    }
    return (size_t)cnt;
}

size_t __stdio_write(FILE *f, const unsigned char *buf, size_t len) {
    size_t pend = (size_t)(f->wpos - f->wbase);
    if (pend) {
        ssize_t c = v_write(f->fd, f->wbase, pend);
        if (c != (ssize_t)pend) {
            f->wpos = f->wbase = f->wend = 0;
            f->flags |= F_ERR;
            return 0;
        }
    }
    ssize_t c = v_write(f->fd, buf, len);
    if (c != (ssize_t)len) {
        f->wpos = f->wbase = f->wend = 0;
        f->flags |= F_ERR;
        return pend ? 0 : (size_t)(c < 0 ? 0 : c);
    }
    f->wend = f->buf + f->buf_size;
    f->wpos = f->wbase = f->buf;
    return len;
}

off_t __stdio_seek(FILE *f, off_t off, int whence) {
    off_t r = v_seek(f->fd, off, whence);
    if (r < 0) { errno = (int)-r; return -1; }
    return r;
}

int __stdio_close(FILE *f) {
    return v_close(f->fd) < 0 ? -1 : 0;
}

// ---------- path syscalls ----------

static int v_stat(const char *path, struct stat *st) {
    const char *base = basename_of(path);
    memset(st, 0, sizeof *st);
    if (strcmp(base, "texin.tex") == 0) {
        st->st_mode = S_IFREG | 0444;
        st->st_size = (off_t)g_in_len;
        return 0;
    }
    RamFile *rf = ram_find(base);
    if (rf) { st->st_mode = S_IFREG | 0644; st->st_size = (off_t)rf->len; return 0; }
    int p = pack_find(base);
    if (p >= 0) { st->st_mode = S_IFREG | 0444; st->st_size = (off_t)pack_len(p); return 0; }
    if (strcmp(path, "/") == 0) { st->st_mode = S_IFDIR | 0555; return 0; }
    return -ENOENT;
}

int __syscall_stat64(intptr_t path, intptr_t buf) {
    return v_stat((const char *)path, (struct stat *)buf);
}
int __syscall_lstat64(intptr_t path, intptr_t buf) {
    return v_stat((const char *)path, (struct stat *)buf);
}
int __syscall_newfstatat(int dirfd, intptr_t path, intptr_t buf, int flags) {
    (void)dirfd; (void)flags;
    return v_stat((const char *)path, (struct stat *)buf);
}
int __syscall_fstat64(int fd, intptr_t buf) {
    struct stat *st = (struct stat *)buf;
    memset(st, 0, sizeof *st);
    if (fd >= 0 && fd <= 2) { st->st_mode = S_IFCHR | 0666; return 0; }
    VFd *v = vfd_get(fd);
    if (!v) return -EBADF;
    st->st_mode = S_IFREG | 0644;
    st->st_size = (off_t)(v->kind == VK_PACK ? pack_len(v->idx)
                        : v->kind == VK_IN   ? g_in_len
                        : g_ram[v->idx].len);
    return 0;
}
int __syscall_faccessat(int dirfd, intptr_t path, int amode, int flag) {
    (void)dirfd; (void)amode; (void)flag;
    struct stat st;
    return v_stat((const char *)path, &st);
}
int __syscall_getcwd(intptr_t buf, size_t size) {
    if (size < 2) return -ERANGE;
    strcpy((char *)buf, "/");
    return 2;
}
int __syscall_readlinkat(int dirfd, intptr_t path, intptr_t buf, size_t bufsize) {
    (void)dirfd; (void)path; (void)buf; (void)bufsize;
    return -EINVAL;
}
int __syscall_getdents64(int fd, intptr_t dirp, size_t count) {
    (void)fd; (void)dirp; (void)count;
    return -ENOTDIR;
}
int __syscall_mkdirat(int dirfd, intptr_t cpath, int mode) {
    (void)dirfd; (void)cpath; (void)mode;
    return -EROFS;
}
int __syscall_unlinkat(int dirfd, intptr_t cpath, int flags) {
    (void)dirfd; (void)flags;
    RamFile *rf = ram_find(basename_of((const char *)cpath));
    if (!rf) return -ENOENT;
    rf->len = 0;
    rf->name[0] = 0;
    return 0;
}
int __syscall_renameat(int olddirfd, intptr_t coldpath, int newdirfd, intptr_t cnewpath) {
    (void)olddirfd; (void)newdirfd;
    RamFile *rf = ram_find(basename_of((const char *)coldpath));
    if (!rf) return -ENOENT;
    strncpy(rf->name, basename_of((const char *)cnewpath), sizeof rf->name - 1);
    return 0;
}
int __syscall_rmdir(intptr_t cpath) { (void)cpath; return -ENOTDIR; }
int __syscall_fcntl64(int fd, int cmd, ...) {
    switch (cmd) {
    case F_GETFD: case F_SETFD: case F_SETFL: return 0;
    case F_GETFL: {
        if (fd == 0) return O_RDONLY;
        if (fd == 1 || fd == 2) return O_WRONLY;
        VFd *v = vfd_get(fd);
        if (!v) return -EBADF;
        return v->kind == VK_RAM_W ? O_WRONLY : O_RDONLY;
    }
    default: return -ENOSYS;
    }
}
int __syscall_ioctl(int fd, int op, ...) { (void)fd; (void)op; return -ENOTTY; }
int __syscall_pipe2(intptr_t fds, int flags) { (void)fds; (void)flags; return -ENOSYS; }
int __syscall_socket(int a, int b, int c, int d, int e, int f) {
    (void)a; (void)b; (void)c; (void)d; (void)e; (void)f; return -ENOSYS;
}
int __syscall_connect(int a, intptr_t b, size_t c, int d, int e, int f) {
    (void)a; (void)b; (void)c; (void)d; (void)e; (void)f; return -ENOSYS;
}

int isatty(int fd) { (void)fd; errno = ENOTTY; return 0; }

FILE *popen(const char *cmd, const char *mode) {
    // Write-mode pipes get a RAM sink: on the post-halt continuation of a
    // pathological formula a leaked \\shipout opens the xdvipdfmx driver
    // pipe; a NULL here sends TeX into the interactive "type another file
    // name" loop and eventually a trap. The reference never gets there (its
    // xelatex died at the halt); everything past the halt transcript only
    // needs to terminate silently.
    (void)cmd;
    if (mode && mode[0] == 'w') return fopen("popen.sink", "wb");
    errno = ENOSYS;
    return NULL;
}
// Strong fclose: NEVER frees the FILE object. The halt-on-error path runs
// close_files_and_terminate more than once (see uexit/__wrap_terminate...):
// musl's fclose would use-after-free on the second pass. Flush + close the
// virtual fd (idempotent: v_close on a dead fd is a plain -EBADF) and leave
// the object allocated - the fresh-process snapshot reclaims everything.
static size_t fclosed_write(FILE *f, const unsigned char *buf, size_t len) {
    (void)f; (void)buf;
    return len;                       // swallow silently, report success
}
static size_t fclosed_read(FILE *f, unsigned char *buf, size_t len) {
    (void)f; (void)buf; (void)len;
    return 0;                         // EOF
}
static int fclosed_close(FILE *f) {
    (void)f;                          // a re-fclose must NOT close the fd
    return 0;                         // again: it may have been recycled by a
}                                     // later fopen (the output driver pipe)
int fclose(FILE *f) {
    if (!f) return 0;
    fflush(f);
    if (f->close) f->close(f);
    // A closed FILE becomes a SINK that succeeds: the halt-on-error
    // continuation runs close_files_and_terminate again, and a failing
    // fwrite there (e.g. re-flushing the output driver pipe) is a
    // FATAL_PERROR -> exit loop with no progress, ending in the runaway
    // trap. Nothing observable lives past the halt transcript.
    f->write = fclosed_write;
    f->read = fclosed_read;
    f->close = fclosed_close;
    f->rpos = f->rend = NULL;
    f->wpos = f->wbase = f->wend = NULL;
    return 0;
}

int pclose(FILE *f) { (void)f; errno = ENOSYS; return -1; }
int system(const char *cmd) { (void)cmd; return -1; }

// ---------- entry point ----------

extern void __wasm_call_ctors(void);
extern int __main_argc_argv(int argc, char **argv);

static int g_in_measure;
static int g_exit_code;

// TeX's NORMAL end of run reaches uexit at the TAIL of mainbody (after
// maincontrol/finalcleanup/closefilesandterminate), so simply RETURNING from
// uexit hands control back through main() to tex_measure - no unwinding, no
// setjmp/longjmp (which would need wasm exception handling, refused by
// wasmi). ERROR paths go through jumpout (halt-on-error, fatal errors),
// wrapped below: the FIRST jumpout of a run is the reference's graceful halt
// (close_files_and_terminate has printed "No pages of output./Transcript
// written" - everything the CLI's dead xelatex ever said); the caller
// (error()) then continues, asks the terminal for advice, gets the protocol
// stream's EMPTY line, recovers and reaches \end{document} -> the tail. A
// SECOND jumpout in the same run means a genuinely fatal state (terminal
// EOF, overflow): trap loudly.
// close_files_and_terminate runs MORE than once on the error path (the halt
// block, then again at the tail); its font-manager teardown frees ICU
// converters and FreeType faces whose second close is a wild indirect call.
// The fresh-process snapshot makes any cleanup pointless: drop it entirely
// (-Wl,--wrap=terminatefontmanager; the symbol is extern "C", cross-TU).
void __wrap_terminatefontmanager(void) {}

// pplib (TeX Live libs/pplib, PDF reading for \XeTeXpdffile and PDF images)
// states no license upstream (Debian labels it GPL-2+), so it must not end up
// in a redistributable binary. Its only callers are pdfimage.cpp's two entry
// points: wrapping them (-Wl,--wrap=pdf_get_rect,--wrap=pdf_count_pages)
// leaves pdfimage.o, hence libpplib, unreferenced. PlantUML never includes a
// PDF and the pack holds none, so this path is unreachable in practice; if it
// is ever reached, say why instead of failing silently.
static void pplib_removed(const char *filename) {
    fprintf(stdout, "\n! PDF reading is not available in plantuml-wasm: pplib was removed"
                    "\n! for licensing reasons (no license stated upstream). File: %s\n",
            filename ? filename : "?");
}
int __wrap_pdf_get_rect(char *filename, int page_num, int pdf_box, void *box) {
    (void)page_num; (void)pdf_box; (void)box;
    pplib_removed(filename);
    return -1;
}
int __wrap_pdf_count_pages(char *filename) {
    pplib_removed(filename);
    return 0;
}

static int g_uexits;
// web2c global (xetexd.h "EXTERN boolean logopened"): close_files_and_terminate
// never resets it, and a SECOND pass (halt-on-error continuation) would then
// re-close the log and decrement `selector` below term_only - println would
// write through the uninitialized write_file[15]. Every do_final_end funnels
// through uexit: mark the log closed here, exactly when a close_files pass
// has just finished.
// weak: tex-bridge.o rides the global LDFLAGS, so the web2c conversion tools
// (tangleboot...) link it too and have no such global.
extern int logopened __attribute__((__weak__));
void uexit(int unix_code) {
    if (g_in_measure) {
        if (&logopened) logopened = 0;
        g_exit_code = unix_code;
        // Runaway guard. TeX's own error recovery always consumes tokens, so
        // any post-halt error cascade on real input terminates by itself (a
        // pathological formula can legitimately funnel DOZENS of errors
        // through do_final_end). The one genuinely infinite loop is the
        // terminal-EOF fatal cycle once even the synthetic input budget is
        // exhausted: only then, trap loudly after a few turns.
        if (g_syn_pos >= SYN_CAP && ++g_uexits > 8) { fflush(NULL); abort(); }
        return;
    }
    _Exit(unix_code);
}

// exit() (kpathsea fatal, web2c FATAL_PERROR - e.g. an fwrite failure on the
// popen sink during a post-halt leaked shipout) gets the uexit treatment in
// measure mode: record, return, let the run reach the tail. _Noreturn is
// neutralised by nosjlj.h so call sites carry no `unreachable`.
void exit(int status) {
    if (g_in_measure) {
        g_exit_code = status ? status : 1;
        if (g_syn_pos >= SYN_CAP && ++g_uexits > 8) { fflush(NULL); abort(); }
        return;
    }
    _Exit(status);
}

// Snapshot bookkeeping. Both statics sit INSIDE the restored region and are
// set BEFORE the snapshot is taken, so a restore reproduces them unchanged.
static size_t g_snap_end;    // sbrk(0) at snapshot time (0 = not taken yet)
static size_t g_snap_addr;   // copy of [0, g_snap_end) in the top reserve
static volatile uintptr_t g_zero;   // opaque 0: keeps clang from folding
                                    // memcpy/memset at address 0 into UB

static void fresh_process(void) {
    unsigned char *base = (unsigned char *)g_zero;
    if (!g_snap_end) {
        g_snap_end = (size_t)sbrk(0);
        g_snap_addr = (PACK_BASE - g_snap_end) & ~(size_t)0xFFFF;
        if (g_snap_addr < g_snap_end) abort();
        memcpy((void *)g_snap_addr, base, g_snap_end);
        return;
    }
    size_t dirty = (size_t)sbrk(0);
    if (dirty > g_snap_addr) abort();
    memcpy(base, (const void *)g_snap_addr, g_snap_end);
    memset(base + g_snap_end, 0, dirty - g_snap_end);
}

EMSCRIPTEN_KEEPALIVE int tex_measure(int in_len) {
    static int ctors_done;
    if (!ctors_done) { ctors_done = 1; __wasm_call_ctors(); }
    if (g_pack_count == 0) return 97;   // pack not loaded (tex_pack_load first)
    fresh_process();
    if (in_len < 0 || in_len > IN_CAP) return 98;
    g_in_len = (size_t)in_len;
    g_in_pos = 0;
    g_out_len = 0;
    g_in_measure = 1;
    g_exit_code = 0;
    g_uexits = 0;
    g_syn_pos = 0;
    // Terminal-fed, exactly like the reference LatexManager xelatex process:
    // no input file (jobname texput, <*> error contexts), errorstopmode (the
    // fmt restores it at \begin{document}), -halt-on-error. The protocol
    // stream arrives on stdin (v_read fd 0 <- tex_in).
    static char *argv[] = {
        "/xetex", "-fmt=plantuml", "-halt-on-error", NULL
    };
    int r = __main_argc_argv(3, argv);
    g_in_measure = 0;
    fflush(NULL);
    if ((size_t)sbrk(0) > g_snap_addr) abort();
    return r != 0 ? r : g_exit_code;
}
