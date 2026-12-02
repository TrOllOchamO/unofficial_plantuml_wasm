#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch the EXACT libjpeg sources bundled by Temurin OpenJDK 25.0.2 (the IJG
# jpeg-6b tree with Sun patches, src/java.desktop/share/native/libjavajpeg)
# into third-party/libjpeg/src/jdk/, for the JPEG decode module.
#
# WHY this exact tree: the CLI decodes <img:*.jpg> (and the in-class rip
# JPEG) through javax.imageio, whose JPEG plugin is backed by THIS bundled
# libjpeg. JPEG decoding is deterministic for a given decoder implementation
# (integer islow IDCT, upsampling, YCbCr->RGB tables), but IMPLEMENTATIONS
# differ by a few levels per channel: stb_image, for
# instance, diverges from ImageIO on every photo. Compiling the JDK's own tree with
# ImageIO's settings makes the decode BIT-IDENTICAL, the same play as
# third-party/zlib (deflate 1.3.1 from the OpenJDK tree).
#
# Decode-only: the jc*.c (compression) TUs are not fetched; imageioJPEG.c and
# jpegdecoder.c (JNI glue) are replaced by our shim-emcc.c.

set -e
cd "$(dirname "$0")"
mkdir -p src/jdk
cd src/jdk

REF="jdk-25.0.2-ga"
BASE="https://raw.githubusercontent.com/openjdk/jdk25u/${REF}/src/java.desktop/share/native/libjavajpeg"

FILES="jcomapi.c jdapimin.c jdapistd.c jdcoefct.c jdcolor.c jdct.h jddctmgr.c \
jdhuff.c jdhuff.h jdinput.c jdmainct.c jdmarker.c jdmaster.c jdmerge.c \
jdphuff.c jdpostct.c jdsample.c jerror.c jerror.h jidctflt.c jidctfst.c \
jidctint.c jidctred.c jinclude.h jmemmgr.c jmemnobs.c jmemsys.h jmorecfg.h \
jpegint.h jpeglib.h jquant1.c jquant2.c jutils.c jversion.h jconfig.h README"

for f in $FILES; do
    if [ ! -f "$f" ]; then
        echo "fetch $f"
        curl -fsSL "${BASE}/${f}" -o "$f"
    fi
done

# Integrity: per-file pinned sha256 (16 hex) (the -ga ref is a tag).
for pair in dd840495a548bcfc:jcomapi.c b685616c73f02db3:jdapimin.c \
            e47e2d65635eabe0:jdapistd.c 2b00fa9a04040722:jdcoefct.c \
            3e071142842a2f97:jdcolor.c 37e73cab9c77e6a3:jdct.h \
            5a6795c397622e72:jddctmgr.c ced406b7d1d02e8f:jdhuff.c \
            af801a8989e23300:jdhuff.h 0f27f8b70892b236:jdinput.c \
            1b353cec39fbdc96:jdmainct.c 47878ef37e4af17c:jdmarker.c \
            f951f761647205c4:jdmaster.c 978542774595bae0:jdmerge.c \
            53949f88944893e4:jdphuff.c 3fdfd68b6173ad8d:jdpostct.c \
            13fcb130a9e8f880:jdsample.c 9c1ad8ad79925c55:jerror.c \
            e73dc8840491d7b8:jerror.h af4fd25acd60566c:jidctflt.c \
            5327726c401e900e:jidctfst.c 99926bfc35f59195:jidctint.c \
            be0da6f86784e3b4:jidctred.c fb53b94a3877205c:jinclude.h \
            fbcce50dcd447478:jmemmgr.c cb16512ed2df808b:jmemnobs.c \
            28607e6afee1310b:jmemsys.h 8690a770fdb5aa5a:jmorecfg.h \
            5dfacd0cc739184b:jpegint.h d47202ebd362a770:jpeglib.h \
            2aa2596c65cc8742:jquant1.c 8d64eca03aaa8bb4:jquant2.c \
            abafb18659bae985:jutils.c 7a9392ebbe343574:jversion.h \
            6cdf0a535b6e2a09:jconfig.h 4cf9c190f184019b:README; do
    want="${pair%%:*}"
    f="${pair#*:}"
    got=$(sha256sum "$f" | cut -c1-16)
    if [ "$want" != "$got" ]; then
        echo "sha256 mismatch $f (want $want, got $got)" >&2
        exit 1
    fi
done
echo "jdk libjpeg sources OK (36 files, OpenJDK ${REF})"
