#!/bin/sh
# PROVENANCE: our own fetch script (pinned upstream download). Category: GLUE (build).
# Fetch the OpenJDK charsetmapping GENERATOR TOOL and its mapping DATA
# (make/jdk/src/classes/build/tools/charsetmapping + make/data/charsetmapping)
# plus the two .java.template charset sources, from the SAME pinned tree as
# libjpeg/zlib (openjdk/jdk25u@jdk-25.0.2-ga).
#
# WHY: the stateful charsets (-charset ISO-2022-*, EBCDIC SI/SO, BOM
# sniffers) are ported VERBATIM from sun.nio.cs (see
# patches/upstream/openjdk-jdk25u-jdk-25.0.2-ga). Their double/single-byte
# mode tables are NOT source files in the JDK: they are generated at JDK
# build time from these .map/.c2b/.nr files by this tool. We run the same
# tool at our build (build-tools/CharsetPortGenerator.java) so the tables
# are the JDK's own, by construction.
#
# Integrity: PROVENANCE.sha256 (verified by the build's VendorCheck).

set -e
cd "$(dirname "$0")"
mkdir -p src/tool src/data src/ext

REF="jdk-25.0.2-ga"
BASE="https://raw.githubusercontent.com/openjdk/jdk25u/${REF}"

TOOL="Charset DBCS EUC_TW HKSCS Hasher JIS0213 Main SBCS SPI SRC Utils"
DATA="charsets DoubleByte-X.java.template SingleByte-X.java.template \
EUC_CN.map EUC_KR.map EUC_TW.map EUC_TW.nr \
IBM1364.c2b IBM1364.map IBM930.c2b IBM930.map IBM930.nr \
IBM933.c2b IBM933.map IBM935.c2b IBM935.map IBM935.nr \
IBM937.c2b IBM937.map IBM937.nr IBM939.c2b IBM939.map IBM939.nr \
JIS_X_0201.c2b JIS_X_0201.map JIS_X_0208.map \
JIS_X_0208_MS5022X.c2b JIS_X_0208_MS5022X.map \
JIS_X_0208_MS932.c2b JIS_X_0208_MS932.map JIS_X_0208_MS932.nr \
JIS_X_0212.map JIS_X_0212_MS5022X.map SJIS.c2b SJIS.map"
EXT="EUC_JP.java.template EUC_TW.java.template"

fetch() {
    # $1 = url, $2 = dest
    if [ ! -f "$2" ]; then
        echo "fetch $1"
        curl -sfL "$1" -o "$2" || { echo "FAILED: $1" >&2; exit 1; }
    fi
}

for f in ${TOOL}; do
    fetch "${BASE}/make/jdk/src/classes/build/tools/charsetmapping/${f}.java" "src/tool/${f}.java"
done
for f in ${DATA}; do
    fetch "${BASE}/make/data/charsetmapping/${f}" "src/data/${f}"
done
for f in ${EXT}; do
    fetch "${BASE}/src/jdk.charsets/share/classes/sun/nio/cs/ext/${f}" "src/ext/${f}"
done

echo "jdk-charsets sources fetched (${REF})"
