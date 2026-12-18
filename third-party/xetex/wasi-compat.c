// PROVENANCE: our own code. Category: GLUE (wasm port).
//
// Real-filesystem syscalls for emscripten STANDALONE_WASM, over raw
// wasi_snapshot_preview1. Emscripten's system/lib/standalone/standalone.c
// only supports the std streams: every path syscall is a WEAK stub returning
// -EPERM/-ENOSYS (and some, like __syscall_getcwd, are not provided at all
// and would become JS `env` imports). XeTeX + kpathsea need open/stat/
// readdir/unlink/mkdir/rename on the host texmf tree, so this TU provides
// STRONG definitions lowering to the WASI preview1 imports, wasi-libc style:
// preopens are discovered via fd_prestat_get from fd 3 up, the guest cwd is
// "/", paths are normalized textually and resolved against the longest
// matching preopen. Emscripten's errno values ARE the WASI ones (see
// bits/errno.h), so WASI error codes pass through unchanged.
//
// Also pins process-spawning entry points (popen/system) to plain failure so
// kpathsea's mktex machinery degrades to "not found" instead of dragging in
// JS imports.
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <string.h>
#include <stdlib.h>
#include <stdio.h>
#include <stdint.h>
#include <sys/stat.h>
#include <dirent.h>
#include <unistd.h>
#include <wasi/api.h>

// ---------- preopen table ----------

#define MAX_PREOPENS 32
static struct { __wasi_fd_t fd; char *path; size_t len; } g_pre[MAX_PREOPENS];
static int g_npre = -1;

static void init_preopens(void) {
    if (g_npre >= 0) return;
    g_npre = 0;
    for (__wasi_fd_t fd = 3; fd < 3 + 128 && g_npre < MAX_PREOPENS; fd++) {
        __wasi_prestat_t ps;
        __wasi_errno_t r = __wasi_fd_prestat_get(fd, &ps);
        if (r == __WASI_ERRNO_BADF) break;
        if (r != 0 || ps.pr_type != __WASI_PREOPENTYPE_DIR) continue;
        size_t n = ps.u.dir.pr_name_len;
        char *buf = malloc(n + 2);
        if (!buf || __wasi_fd_prestat_dir_name(fd, (uint8_t *)buf, n) != 0) {
            free(buf); continue;
        }
        buf[n] = 0;
        // normalize guest name: "." -> "/", strip trailing '/'
        if (strcmp(buf, ".") == 0) strcpy(buf, "/");
        n = strlen(buf);
        while (n > 1 && buf[n - 1] == '/') buf[--n] = 0;
        g_pre[g_npre].fd = fd;
        g_pre[g_npre].path = buf;
        g_pre[g_npre].len = n;
        g_npre++;
    }
}

// Textually normalize `in` to an absolute path (guest cwd is "/"):
// collapses "//", ".", "..". Returns length, result in out (PATH_MAX-ish).
static size_t normalize(const char *in, char *out, size_t outsz) {
    size_t o = 0;
    out[o++] = '/';
    const char *p = in;
    while (*p) {
        while (*p == '/') p++;
        if (!*p) break;
        const char *seg = p;
        while (*p && *p != '/') p++;
        size_t sl = (size_t)(p - seg);
        if (sl == 1 && seg[0] == '.') continue;
        if (sl == 2 && seg[0] == '.' && seg[1] == '.') {
            while (o > 1 && out[o - 1] != '/') o--;
            if (o > 1) o--;              // drop the slash of the parent
            continue;
        }
        if (o > 1) { if (o + 1 >= outsz) return 0; out[o++] = '/'; }
        if (o + sl >= outsz) return 0;
        memcpy(out + o, seg, sl); o += sl;
    }
    out[o] = 0;
    return o;
}

// Resolve absolute normalized path against the preopens. Returns the preopen
// fd, sets *rel to the path relative to it ("." for the preopen itself).
// Returns -1 if no preopen matches.
static int resolve(const char *path, char *norm, size_t normsz, const char **rel) {
    init_preopens();
    if (!normalize(path, norm, normsz)) return -1;
    int best = -1; size_t bestlen = 0;
    for (int i = 0; i < g_npre; i++) {
        size_t l = g_pre[i].len;
        if (l == 1 && g_pre[i].path[0] == '/') {          // root preopen
            if (best < 0) { best = i; bestlen = 1; }
            continue;
        }
        if (strncmp(norm, g_pre[i].path, l) == 0 &&
                (norm[l] == '/' || norm[l] == 0) && l >= bestlen) {
            best = i; bestlen = l;
        }
    }
    if (best < 0) return -1;
    const char *r = norm + (bestlen == 1 ? 1 : bestlen);
    while (*r == '/') r++;
    *rel = *r ? r : ".";
    return (int)g_pre[best].fd;
}

// All valid preview1 rights bits; (__wasi_rights_t)-1 is REJECTED by
// wasmtime (strict conversion of unknown bits).
#define ALL_RIGHTS ( \
    __WASI_RIGHTS_FD_DATASYNC | __WASI_RIGHTS_FD_READ | \
    __WASI_RIGHTS_FD_SEEK | __WASI_RIGHTS_FD_FDSTAT_SET_FLAGS | \
    __WASI_RIGHTS_FD_SYNC | __WASI_RIGHTS_FD_TELL | __WASI_RIGHTS_FD_WRITE | \
    __WASI_RIGHTS_FD_ADVISE | __WASI_RIGHTS_FD_ALLOCATE | \
    __WASI_RIGHTS_PATH_CREATE_DIRECTORY | __WASI_RIGHTS_PATH_CREATE_FILE | \
    __WASI_RIGHTS_PATH_LINK_SOURCE | __WASI_RIGHTS_PATH_LINK_TARGET | \
    __WASI_RIGHTS_PATH_OPEN | __WASI_RIGHTS_FD_READDIR | \
    __WASI_RIGHTS_PATH_READLINK | __WASI_RIGHTS_PATH_RENAME_SOURCE | \
    __WASI_RIGHTS_PATH_RENAME_TARGET | __WASI_RIGHTS_PATH_FILESTAT_GET | \
    __WASI_RIGHTS_PATH_FILESTAT_SET_SIZE | \
    __WASI_RIGHTS_PATH_FILESTAT_SET_TIMES | __WASI_RIGHTS_FD_FILESTAT_GET | \
    __WASI_RIGHTS_FD_FILESTAT_SET_SIZE | __WASI_RIGHTS_FD_FILESTAT_SET_TIMES | \
    __WASI_RIGHTS_PATH_SYMLINK | __WASI_RIGHTS_PATH_REMOVE_DIRECTORY | \
    __WASI_RIGHTS_PATH_UNLINK_FILE | __WASI_RIGHTS_POLL_FD_READWRITE | \
    __WASI_RIGHTS_SOCK_SHUTDOWN)

// ---------- per-fd readdir cookies ----------

#define MAX_FD_TRACK 1024
static __wasi_dircookie_t g_cookie[MAX_FD_TRACK];

// ---------- open ----------

int __syscall_openat(int dirfd, intptr_t cpath, int flags, ...) {
    const char *path = (const char *)cpath;
    char norm[4096]; const char *rel;
    __wasi_fd_t base;
    if (dirfd == AT_FDCWD || path[0] == '/') {
        int b = resolve(path, norm, sizeof norm, &rel);
        if (b < 0) return -ENOENT;
        base = (__wasi_fd_t)b;
    } else {
        base = (__wasi_fd_t)dirfd;
        rel = path;
    }

    int acc = flags & O_ACCMODE;
    __wasi_oflags_t oflags = 0;
    if (flags & O_CREAT)     oflags |= __WASI_OFLAGS_CREAT;
    if (flags & O_EXCL)      oflags |= __WASI_OFLAGS_EXCL;
    if (flags & O_TRUNC)     oflags |= __WASI_OFLAGS_TRUNC;
    if (flags & O_DIRECTORY) oflags |= __WASI_OFLAGS_DIRECTORY;
    __wasi_fdflags_t fdflags = 0;
    if (flags & O_APPEND)    fdflags |= __WASI_FDFLAGS_APPEND;
    if (flags & O_NONBLOCK)  fdflags |= __WASI_FDFLAGS_NONBLOCK;
    __wasi_lookupflags_t lookup =
        (flags & O_NOFOLLOW) ? 0 : __WASI_LOOKUPFLAGS_SYMLINK_FOLLOW;

    __wasi_rights_t rights = __WASI_RIGHTS_FD_SEEK | __WASI_RIGHTS_FD_TELL |
        __WASI_RIGHTS_FD_FDSTAT_SET_FLAGS | __WASI_RIGHTS_FD_SYNC |
        __WASI_RIGHTS_FD_ADVISE | __WASI_RIGHTS_FD_FILESTAT_GET |
        __WASI_RIGHTS_POLL_FD_READWRITE;
    if (acc == O_RDONLY || acc == O_RDWR)
        rights |= __WASI_RIGHTS_FD_READ | __WASI_RIGHTS_FD_READDIR;
    if (acc == O_WRONLY || acc == O_RDWR)
        rights |= __WASI_RIGHTS_FD_WRITE | __WASI_RIGHTS_FD_DATASYNC |
                  __WASI_RIGHTS_FD_ALLOCATE | __WASI_RIGHTS_FD_FILESTAT_SET_SIZE;
    if (flags & O_DIRECTORY)
        rights |= __WASI_RIGHTS_PATH_OPEN | __WASI_RIGHTS_PATH_FILESTAT_GET |
                  __WASI_RIGHTS_FD_READDIR;
    __wasi_rights_t inheriting = ALL_RIGHTS;

    __wasi_fd_t newfd;
    __wasi_errno_t r = __wasi_path_open(base, lookup, rel, strlen(rel),
                                        oflags, rights, inheriting, fdflags,
                                        &newfd);
    if (r != 0) return -(int)r;
    if (newfd < MAX_FD_TRACK) g_cookie[newfd] = 0;
    return (int)newfd;
}

// ---------- stat family ----------

static void fill_stat(struct stat *st, const __wasi_filestat_t *fs) {
    memset(st, 0, sizeof *st);
    st->st_dev = (dev_t)fs->dev;
    st->st_ino = (ino_t)fs->ino;
    st->st_nlink = (nlink_t)fs->nlink;
    st->st_size = (off_t)fs->size;
    mode_t type;
    switch (fs->filetype) {
    case __WASI_FILETYPE_DIRECTORY:        type = S_IFDIR; break;
    case __WASI_FILETYPE_REGULAR_FILE:     type = S_IFREG; break;
    case __WASI_FILETYPE_SYMBOLIC_LINK:    type = S_IFLNK; break;
    case __WASI_FILETYPE_BLOCK_DEVICE:     type = S_IFBLK; break;
    case __WASI_FILETYPE_CHARACTER_DEVICE: type = S_IFCHR; break;
    default:                               type = S_IFREG; break;
    }
    st->st_mode = type | 0666 | ((type == S_IFDIR) ? 0111 : 0);
    st->st_atim.tv_sec = (time_t)(fs->atim / 1000000000ull);
    st->st_atim.tv_nsec = (long)(fs->atim % 1000000000ull);
    st->st_mtim.tv_sec = (time_t)(fs->mtim / 1000000000ull);
    st->st_mtim.tv_nsec = (long)(fs->mtim % 1000000000ull);
    st->st_ctim.tv_sec = (time_t)(fs->ctim / 1000000000ull);
    st->st_ctim.tv_nsec = (long)(fs->ctim % 1000000000ull);
}

static int stat_path(int dirfd, const char *path, struct stat *st,
                     __wasi_lookupflags_t lookup) {
    char norm[4096]; const char *rel;
    __wasi_fd_t base;
    if (dirfd == AT_FDCWD || path[0] == '/') {
        int b = resolve(path, norm, sizeof norm, &rel);
        if (b < 0) return -ENOENT;
        base = (__wasi_fd_t)b;
    } else {
        base = (__wasi_fd_t)dirfd;
        rel = path;
    }
    __wasi_filestat_t fs;
    __wasi_errno_t r = __wasi_path_filestat_get(base, lookup, rel, strlen(rel), &fs);
    if (r != 0) return -(int)r;
    fill_stat(st, &fs);
    return 0;
}

int __syscall_stat64(intptr_t path, intptr_t buf) {
    return stat_path(AT_FDCWD, (const char *)path, (struct stat *)buf,
                     __WASI_LOOKUPFLAGS_SYMLINK_FOLLOW);
}

int __syscall_lstat64(intptr_t path, intptr_t buf) {
    return stat_path(AT_FDCWD, (const char *)path, (struct stat *)buf, 0);
}

int __syscall_newfstatat(int dirfd, intptr_t path, intptr_t buf, int flags) {
    return stat_path(dirfd, (const char *)path, (struct stat *)buf,
                     (flags & AT_SYMLINK_NOFOLLOW) ? 0
                         : __WASI_LOOKUPFLAGS_SYMLINK_FOLLOW);
}

int __syscall_fstat64(int fd, intptr_t buf) {
    __wasi_filestat_t fs;
    __wasi_errno_t r = __wasi_fd_filestat_get((__wasi_fd_t)fd, &fs);
    if (r != 0) return -(int)r;
    fill_stat((struct stat *)buf, &fs);
    return 0;
}

// ---------- access / getcwd / readlink ----------

int __syscall_faccessat(int dirfd, intptr_t path, int amode, int flag) {
    (void)amode; (void)flag;
    struct stat st;
    return stat_path(dirfd, (const char *)path, &st,
                     __WASI_LOOKUPFLAGS_SYMLINK_FOLLOW);
}

int __syscall_getcwd(intptr_t buf, size_t size) {
    if (size < 2) return -ERANGE;
    strcpy((char *)buf, "/");
    return 2;   // bytes used, NUL included (linux getcwd convention)
}

int __syscall_readlinkat(int dirfd, intptr_t path, intptr_t buf, size_t bufsize) {
    (void)dirfd; (void)path; (void)buf; (void)bufsize;
    return -EINVAL;   // "not a symlink" : callers fall back gracefully
}

// ---------- readdir ----------

int __syscall_getdents64(int fd, intptr_t dirp, size_t count) {
    if (fd < 0 || fd >= MAX_FD_TRACK) return -EBADF;
    uint8_t wbuf[4096];
    __wasi_size_t used = 0;
    __wasi_errno_t r = __wasi_fd_readdir((__wasi_fd_t)fd, wbuf, sizeof wbuf,
                                         g_cookie[fd], &used);
    if (r != 0) return -(int)r;
    int exhausted = used < sizeof wbuf;

    uint8_t *out = (uint8_t *)dirp;
    size_t o = 0, i = 0;
    while (i + 24 <= used) {
        __wasi_dirent_t de;
        memcpy(&de, wbuf + i, sizeof de);
        if (i + 24 + de.d_namlen > used) break;      // truncated entry
        const char *name = (const char *)(wbuf + i + 24);
        size_t base = offsetof(struct dirent, d_name);
        size_t reclen = (base + de.d_namlen + 1 + 7) & ~(size_t)7;
        if (o + reclen > count) break;               // out buffer full
        struct dirent *d = (struct dirent *)(out + o);
        memset(d, 0, base);
        d->d_ino = (ino_t)de.d_ino;
        d->d_off = (off_t)de.d_next;
        d->d_reclen = (unsigned short)reclen;
        switch (de.d_type) {
        case __WASI_FILETYPE_DIRECTORY:        d->d_type = DT_DIR; break;
        case __WASI_FILETYPE_REGULAR_FILE:     d->d_type = DT_REG; break;
        case __WASI_FILETYPE_SYMBOLIC_LINK:    d->d_type = DT_LNK; break;
        case __WASI_FILETYPE_BLOCK_DEVICE:     d->d_type = DT_BLK; break;
        case __WASI_FILETYPE_CHARACTER_DEVICE: d->d_type = DT_CHR; break;
        default:                               d->d_type = DT_UNKNOWN; break;
        }
        memcpy(d->d_name, name, de.d_namlen);
        d->d_name[de.d_namlen] = 0;
        o += reclen;
        i += 24 + de.d_namlen;
        g_cookie[fd] = de.d_next;
    }
    if (o == 0 && !exhausted && used > 0)
        return -EINVAL;   // single entry larger than our buffers
    return (int)o;
}

// ---------- mkdir / unlink / rename ----------

int __syscall_mkdirat(int dirfd, intptr_t cpath, int mode) {
    (void)mode;
    const char *path = (const char *)cpath;
    char norm[4096]; const char *rel;
    __wasi_fd_t base;
    if (dirfd == AT_FDCWD || path[0] == '/') {
        int b = resolve(path, norm, sizeof norm, &rel);
        if (b < 0) return -ENOENT;
        base = (__wasi_fd_t)b;
    } else { base = (__wasi_fd_t)dirfd; rel = path; }
    __wasi_errno_t r = __wasi_path_create_directory(base, rel, strlen(rel));
    return r ? -(int)r : 0;
}

int __syscall_unlinkat(int dirfd, intptr_t cpath, int flags) {
    const char *path = (const char *)cpath;
    char norm[4096]; const char *rel;
    __wasi_fd_t base;
    if (dirfd == AT_FDCWD || path[0] == '/') {
        int b = resolve(path, norm, sizeof norm, &rel);
        if (b < 0) return -ENOENT;
        base = (__wasi_fd_t)b;
    } else { base = (__wasi_fd_t)dirfd; rel = path; }
    __wasi_errno_t r = (flags & AT_REMOVEDIR)
        ? __wasi_path_remove_directory(base, rel, strlen(rel))
        : __wasi_path_unlink_file(base, rel, strlen(rel));
    return r ? -(int)r : 0;
}

int __syscall_renameat(int olddirfd, intptr_t coldpath, int newdirfd,
                       intptr_t cnewpath) {
    const char *oldpath = (const char *)coldpath, *newpath = (const char *)cnewpath;
    char onorm[4096], nnorm[4096]; const char *orel, *nrel;
    __wasi_fd_t obase, nbase;
    if (olddirfd == AT_FDCWD || oldpath[0] == '/') {
        int b = resolve(oldpath, onorm, sizeof onorm, &orel);
        if (b < 0) return -ENOENT;
        obase = (__wasi_fd_t)b;
    } else { obase = (__wasi_fd_t)olddirfd; orel = oldpath; }
    if (newdirfd == AT_FDCWD || newpath[0] == '/') {
        int b = resolve(newpath, nnorm, sizeof nnorm, &nrel);
        if (b < 0) return -ENOENT;
        nbase = (__wasi_fd_t)b;
    } else { nbase = (__wasi_fd_t)newdirfd; nrel = newpath; }
    __wasi_errno_t r = __wasi_path_rename(obase, orel, strlen(orel),
                                          nbase, nrel, strlen(nrel));
    return r ? -(int)r : 0;
}

// ---------- misc fd syscalls ----------

int __syscall_fcntl64(int fd, int cmd, ...) {
    switch (cmd) {
    case F_GETFD: return 0;
    case F_SETFD: return 0;
    case F_SETFL: return 0;
    case F_GETFL: {
        __wasi_fdstat_t fs;
        if (__wasi_fd_fdstat_get((__wasi_fd_t)fd, &fs) != 0) return -EBADF;
        int fl = 0;
        int rd = (fs.fs_rights_base & __WASI_RIGHTS_FD_READ) != 0;
        int wr = (fs.fs_rights_base & __WASI_RIGHTS_FD_WRITE) != 0;
        fl |= (rd && wr) ? O_RDWR : wr ? O_WRONLY : O_RDONLY;
        if (fs.fs_flags & __WASI_FDFLAGS_APPEND) fl |= O_APPEND;
        return fl;
    }
    default: return -ENOSYS;
    }
}

int __syscall_ioctl(int fd, int op, ...) {
    (void)fd; (void)op;
    return -ENOTTY;
}

int __syscall_rmdir(intptr_t cpath) {
    return __syscall_unlinkat(AT_FDCWD, cpath, AT_REMOVEDIR);
}

// ---------- no processes / sockets under WASI ----------

int __syscall_pipe2(intptr_t fds, int flags) {
    (void)fds; (void)flags;
    return -ENOSYS;
}

int __syscall_socket(int dom, int type, int prot, int a, int b, int c) {
    (void)dom; (void)type; (void)prot; (void)a; (void)b; (void)c;
    return -ENOSYS;
}

int __syscall_connect(int fd, intptr_t addr, int len, int a, int b, int c) {
    (void)fd; (void)addr; (void)len; (void)a; (void)b; (void)c;
    return -ENOSYS;
}


FILE *popen(const char *cmd, const char *mode) {
    (void)cmd; (void)mode;
    errno = ENOSYS;
    return NULL;
}

int pclose(FILE *f) {
    (void)f;
    errno = ENOSYS;
    return -1;
}

int system(const char *cmd) {
    (void)cmd;
    return -1;
}
