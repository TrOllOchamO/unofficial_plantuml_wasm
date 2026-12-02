#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (test).
# Native (host gcc + host JDK) run of the JPEG trap-freedom proof:
# vectors-main.c compiles the REAL shim + vendored IJG tree with error_exit
# rerouted to longjmp, then runs the directed vector suite (one input per
# rejected condition of the prevalidate.h spec audit) plus a mutation belt.
# Usage: ./vectors-native.sh [belt-iterations]   (default 20000)

set -e
cd "$(dirname "$0")"
ITERS="${1:-20000}"
OUT="../../target/jpeg-vectors"
mkdir -p "${OUT}/seeds"

if [ ! -f src/jdk/jpeglib.h ]; then
    ./fetch-jdk-jpeg.sh
fi

java MakeJpegSeeds.java "${OUT}/seeds"

JPEG_SRCS="
    src/jdk/jcomapi.c src/jdk/jdapimin.c src/jdk/jdapistd.c
    src/jdk/jdcoefct.c src/jdk/jdcolor.c src/jdk/jddctmgr.c
    src/jdk/jdhuff.c src/jdk/jdinput.c src/jdk/jdmainct.c
    src/jdk/jdmarker.c src/jdk/jdmaster.c src/jdk/jdmerge.c
    src/jdk/jdphuff.c src/jdk/jdpostct.c src/jdk/jdsample.c
    src/jdk/jerror.c src/jdk/jidctflt.c src/jdk/jidctfst.c
    src/jdk/jidctint.c src/jdk/jidctred.c src/jdk/jmemmgr.c
    src/jdk/jmemnobs.c src/jdk/jquant1.c src/jdk/jquant2.c
    src/jdk/jutils.c
"

gcc -O2 -Wall -Isrc/jdk -o "${OUT}/vectors" vectors-main.c ${JPEG_SRCS}

cd "${OUT}" && exec ./vectors seeds "${ITERS}"
