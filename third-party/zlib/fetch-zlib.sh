#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch the EXACT zlib sources bundled by Temurin OpenJDK 25.0.5 into
# third-party/zlib/src/current/, for the PNG jalon 8 deflate module (build-emcc.sh).
#
# WHY this exact version : the CLI -tpng IDAT is deflated by
# java.util.zip.Deflater, which under OpenJDK 25.0.5 is the BUNDLED NATIVE zlib.
# `strings $JAVA_HOME/lib/libzip.so` → "deflate 1.3.2 Copyright 1995-2026" and
# OpenJDK 25 source src/java.base/share/native/libzip/zlib/zlib.h has
# ZLIB_VERSION "1.3.2". The deflate STREAM is version+params-dependent, so we
# compile THIS version (not the system / emscripten default zlib).
#
# OpenJDK's deflate.c / trees.c bodies are byte-identical to upstream
# madler/zlib v1.3.2 (only the Oracle license header differs - verified by
# diff). adler32.c / crc32.c are renamed zadler32.c / zcrc32.c on the OpenJDK
# side but define the standard adler32 / crc32 symbols.

set -e
cd "$(dirname "$0")"
mkdir -p src/current
cd src/current

REF="jdk-25.0.5-ga"
BASE="https://raw.githubusercontent.com/openjdk/jdk25u/${REF}/src/java.base/share/native/libzip/zlib"

# Files needed to build deflate() with the zlib wrapper. The gz*/inflate TUs
# are NOT fetched : we compile with -DZ_SOLO (no file/gzip layer) and call
# deflate directly. compress.c / uncompress.c also excluded (Z_SOLO).
for f in deflate.c deflate.h trees.c trees.h zadler32.c zcrc32.c crc32.h \
         zutil.c zutil.h zlib.h zconf.h README ChangeLog; do
    echo "fetch $f"
    curl -fsSL "${BASE}/${f}" -o "$f"
done

# Integrity: per-file pinned sha256 (the -ga ref is a tag, not a frozen commit).
for pair in fd7f90e3bd310eb2:deflate.c 6ec7f7dd404ed777:deflate.h \
            a3583f7b900dc1dd:trees.c d8dac88b5a40460b:trees.h \
            62180b9e1e013887:zadler32.c 2e8c129d17672f02:zcrc32.c \
            8e3dcf86995bf9b1:crc32.h bb0e1b3a858567c2:zutil.c \
            6d2984cf0f7f018d:zutil.h fdda45a28eb56c59:zlib.h \
            5ae23ca9ff7483aa:zconf.h 4026d921213bb2e3:README \
            c6f42df0f27486db:ChangeLog; do
    f="${pair#*:}"
    want="${pair%%:*}"
    got=$(sha256sum "$f" | cut -c1-16)
    if [ "$got" != "$want" ]; then
        echo "error: sha256 of $f = $got, expected $want (did upstream move?)" >&2
        exit 1
    fi
done

echo "--- verify version ---"
grep -E '#define ZLIB_VERSION' zlib.h
