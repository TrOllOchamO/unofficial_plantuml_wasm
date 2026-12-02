#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Native XeTeX from the pinned TeX Live sources (proof-of-recipe + reference
# for the emcc pass). Produces $BLD/web2c/xetex + xelatex.fmt.
# Standard TL out-of-tree build (dirs named kpathsea/web2c, kpathsea
# staged into the source tree, --without-x, full madler zlib, in-tree libs
# built IN-SOURCE because web2c refers to ../../libs/<lib>/), plus the XeTeX
# libraries in-tree: freetype2, graphite2, harfbuzz, icu, teckit, pplib, and
# our fontconfig stub (fcstub/: no system font database in the engine).
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SRC="$ROOT/.cache/build/xetex-native"
sh "$HERE/fetch-texlive-src.sh" "$SRC"
BLD="$SRC/bld"
mkdir -p "$BLD/zlib-native" "$BLD/kpathsea" "$BLD/web2c" "$BLD/include/kpathsea" "$BLD/fcstub"

# 1. full zlib, static
if [ ! -f "$BLD/zlib-native/libz.a" ]; then
    (cd "$BLD/zlib-native" \
     && CFLAGS="-O2 -fPIC" sh "$SRC/zlib-full/configure" --static \
     && make -j8 libz.a \
     && cp "$SRC/zlib-full/zlib.h" . && { cp zconf.h . 2>/dev/null || cp "$SRC/zlib-full/zconf.h" .; })
fi
Z="$BLD/zlib-native"

# 2. kpathsea (static) + header/lib staging into the source tree
if [ ! -f "$BLD/kpathsea/.libs/libkpathsea.a" ]; then
    (cd "$BLD/kpathsea" && "$SRC/texk/kpathsea/configure" --disable-shared && make -j8)
fi
cp "$SRC"/texk/kpathsea/*.h "$BLD/include/kpathsea/" 2>/dev/null || true
cp "$BLD"/kpathsea/*.h "$BLD/include/kpathsea/" 2>/dev/null || true
# web2c resolves kpathsea IN-TREE (-I$SRC/texk): stage ALL generated headers
cp "$BLD"/kpathsea/*.h "$SRC/texk/kpathsea/"
cp "$BLD/kpathsea/libkpathsea.la" "$SRC/texk/kpathsea/"
cp -r "$BLD/kpathsea/.libs" "$SRC/texk/kpathsea/"

# 3. fontconfig stub
if [ ! -f "$BLD/fcstub/libfontconfig.a" ]; then
    (cd "$BLD/fcstub" && cc -O2 -I"$HERE/fcstub" -c "$HERE/fcstub/fcstub.c" -o fcstub.o \
     && ar rcs libfontconfig.a fcstub.o)
fi

# 4. in-tree libs, in-source (../../libs/<lib>/ is where web2c looks)
lib() {  # dir product configure-args...
    d="$SRC/libs/$1"; p="$2"; shift 2
    if [ ! -f "$d/$p" ]; then
        echo "[build-native] === libs/$(basename "$d") ==="
        (cd "$d" && CPPFLAGS="-I$Z" LDFLAGS="-L$Z" ./configure --disable-shared "$@" && make -j8)
    fi
}
lib libpng    libpng.a        --with-system-zlib
lib freetype2 libfreetype.a
lib graphite2 libgraphite2.a
lib harfbuzz  libharfbuzz.a
lib teckit    libTECkit.a     --with-system-zlib
lib pplib     libpplib.a      --with-system-zlib
lib icu       icu-build/lib/libicuuc.a

# 5. xetex
if [ ! -x "$BLD/web2c/xetex" ]; then
    (cd "$BLD/web2c" \
     && CPPFLAGS="-I$Z" LDFLAGS="-L$Z" "$SRC/texk/web2c/configure" \
            --disable-shared --without-x --with-system-zlib \
            --with-kpathsea-includes="$BLD/include" \
            --with-kpathsea-libdir="$BLD/kpathsea/.libs" \
            --with-fontconfig-includes="$HERE/fcstub" \
            --with-fontconfig-libdir="$BLD/fcstub" \
            --enable-xetex --disable-pdftex \
            --disable-luatex --disable-luajittex --disable-luahbtex --disable-luajithbtex \
            --disable-mf --disable-mf-nowin --disable-mflua --disable-mfluajit \
            --disable-mp --disable-pmp --disable-upmp --disable-web-progs --disable-synctex \
            --disable-etex --disable-tex --disable-ptex --disable-eptex --disable-uptex \
            --disable-euptex --disable-aleph --disable-hitex \
            TANGLE=/usr/bin/tangle TANGLEBOOT=/usr/bin/tangle \
            CTANGLE=/usr/bin/ctangle CTANGLEBOOT=/usr/bin/ctangle \
            TIE=/usr/bin/tie OTANGLE=/usr/bin/otangle \
     && make -j8 xetex)
fi

# 6. xelatex.fmt (container texmf; fmtutil.cnf: xelatex xetex language.dat -etex xelatex.ini)
if [ ! -f "$BLD/web2c/xelatex.fmt" ]; then
    (cd "$BLD/web2c" \
     && TEXMFCNF=/usr/share/texlive/texmf-dist/web2c \
        TEXMFROOT=/usr/share/texlive TEXMFDIST=/usr/share/texlive/texmf-dist \
        TEXINPUTS=":/usr/share/texlive/texmf-dist//" \
        TEXFONTS=":/usr/share/texlive/texmf-dist/fonts//:/usr/share/texmf/fonts//" \
        ./xetex -ini -etex -jobname=xelatex -interaction=nonstopmode '*xelatex.ini' > ini.log 2>&1 \
     && ls -la xelatex.fmt)
fi
echo "[build-native] OK: $BLD/web2c/xetex + xelatex.fmt"
