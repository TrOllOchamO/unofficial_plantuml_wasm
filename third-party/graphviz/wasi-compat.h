/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE. */
/*
 * wasi-compat.h - force-included stub header for symbols that wasi-libc
 * does not provide but Graphviz references.
 *
 * Strategy: make these function-like macros expand to no-ops so callers
 * compile cleanly. wasi is single-threaded so locking stdio streams is
 * trivially unnecessary.
 */
#ifndef WASI_COMPAT_H
#define WASI_COMPAT_H

#include <stdio.h>
#include <unistd.h>

/* POSIX thread-safe stdio locks - absent in single-threaded wasi-libc. */
#ifndef flockfile
#define flockfile(stream)   ((void)(stream))
#endif
#ifndef funlockfile
#define funlockfile(stream) ((void)(stream))
#endif
#ifndef ftrylockfile
#define ftrylockfile(stream) (0)
#endif

#endif /* WASI_COMPAT_H */
