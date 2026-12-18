#!/bin/sh
# PROVENANCE: our own build script. Category: GLUE (build).
# Cross-compile XeTeX (TeX Live pinned sources, same as build-native.sh) to
# a STANDALONE WASI wasm module with emscripten, then re-link it as the
# zero-WASI measurement bridge. Outputs:
#   third-party/xetex/xetex-emcc.wasm    stage-1 (real WASI: format dumps, bench)
#   third-party/xetex/xetex-bridge.wasm  stage-2 (tex-bridge.c + embedded pack)
# Run stage-1 with ./wasirun (native wasmtime WASI host, build-wasirun.sh).
#
# Recipe notes (hard-won; see README.md):
#  - REAL autotools cross build: web2c supports it natively via
#    KPSE_NATIVE_SUBDIRS (the web2c/ conversion tools are configured for the
#    BUILD system with CC=$BUILDCC) + natively-runnable TANGLE/CTANGLE/TIE/
#    OTANGLE (the container's texlive provides them in /usr/bin);
#    configure DEMANDS both --host and --build;
#  - in-tree libs (libpng, freetype2, graphite2, harfbuzz, teckit, pplib, icu)
#    built IN-SOURCE (web2c refers to ../../libs/<lib>/) with emconfigure;
#  - ICU cross build = TL's libs/icu wrapper (icu-native tools + icu-build),
#    but the wrapper configures icu-native with the emconfigure CC: it is
#    pre-configured HERE with the host cc; ICU's data library is replaced by
#    the stub (algorithmic UTF-8 converters + built-in props are all XeTeX
#    needs for the protocol; \XeTeXinputencoding/\XeTeXlinebreaklocale would
#    fail loudly);
#  - fontconfig = our stub (fcstub/): no font database, [file] lookups only;
#  - NO setjmp/longjmp at all (nosjlj.h force-included at make time of libpng
#    and web2c): wasmi (typst) refuses wasm exception-handling opcodes;
#    uexit(0) returns to the bridge, __noreturn__ neutralised;
#  - XeTeX cannot \dump native fonts: plantuml.fmt is dumped with
#    \define@newfont deferred (the LaTeX font STATE is dumped, the \font loads
#    happen at \begin{document} via \selectfont) - proven byte-identical to
#    the reference on the whole bench, natively AND under wasm;
#  - stage-1 runs with a fixed 512 MB memory; the bridge is growable up to
#    512 MB (tex_reserve); fonts/formats = a pack loaded by the host
#    (XetexPackDataGenerator, brotli data module, gate feature.format.latex).
set -e
cd "$(dirname "$0")"
HERE="$(pwd)"
ROOT="$(cd ../.. && pwd)"

EMSDK="${EMSDK:-/opt/emsdk}"
EMCC="${EMSDK}/upstream/emscripten/emcc"
EMCONFIGURE="${EMSDK}/upstream/emscripten/emconfigure"
EMMAKE="${EMSDK}/upstream/emscripten/emmake"
if [ ! -x "${EMCC}" ]; then
    echo "emsdk missing : run inside the toolchain image (make shell) or set EMSDK (tried ${EMSDK})" >&2
    exit 1
fi

SRC="$ROOT/.cache/build/xetex-emcc"
sh "$HERE/fetch-texlive-src.sh" "$SRC"
HOSTT=wasm32-unknown-none
BUILDT="$(sh "$SRC/build-aux/config.guess")"

# ---- wasm flags ----
WFLAGS="-O2 -sSUPPORT_LONGJMP=0"
NOSJLJ="-include $HERE/nosjlj.h"
WLDFLAGS="-O2 -sSUPPORT_LONGJMP=0 --profiling-funcs \
-sSTANDALONE_WASM=1 -sINITIAL_MEMORY=536870912 -sALLOW_MEMORY_GROWTH=0"
SJLJ="$SRC/sjlj-stubs.o"
"$EMCC" -O2 -c "$HERE/sjlj-stubs.c" -o "$SJLJ"
"$EMCC" -O2 -c "$HERE/wasi-compat.c" -o "$SRC/wasi-compat.o"
COMPAT="$SRC/wasi-compat.o $SJLJ"

BLD="$SRC/bld"
mkdir -p "$BLD/zlib" "$BLD/kpathsea" "$BLD/web2c" "$BLD/include/kpathsea" "$BLD/fcstub"

# ---- 1. full zlib, static, wasm32 ----
if [ ! -f "$BLD/zlib/libz.a" ]; then
    (cd "$BLD/zlib" \
     && CC="$EMCC" CFLAGS="$WFLAGS" sh "$SRC/zlib-full/configure" --static \
     && make -j8 libz.a \
     && cp "$SRC/zlib-full/zlib.h" . \
     && { cp zconf.h . 2>/dev/null || cp "$SRC/zlib-full/zconf.h" .; })
fi
Z="$BLD/zlib"

# ---- 2. kpathsea (static, wasm32) + staging into the source tree ----
if [ ! -f "$BLD/kpathsea/.libs/libkpathsea.a" ]; then
    (cd "$BLD/kpathsea" \
     && "$EMCONFIGURE" "$SRC/texk/kpathsea/configure" \
            --host=$HOSTT --build="$BUILDT" --disable-shared \
            ac_cv_exeext=.wasm \
            CFLAGS="$WFLAGS" LDFLAGS="$WLDFLAGS" \
     && "$EMMAKE" make -j8)
fi
cp "$SRC"/texk/kpathsea/*.h "$BLD/include/kpathsea/" 2>/dev/null || true
cp "$BLD"/kpathsea/*.h "$BLD/include/kpathsea/" 2>/dev/null || true
cp "$BLD"/kpathsea/*.h "$SRC/texk/kpathsea/"
cp "$BLD/kpathsea/libkpathsea.la" "$SRC/texk/kpathsea/"
rm -rf "$SRC/texk/kpathsea/.libs"
cp -r "$BLD/kpathsea/.libs" "$SRC/texk/kpathsea/"

# ---- 3. fontconfig stub (wasm32) ----
if [ ! -f "$BLD/fcstub/libfontconfig.a" ] \
   || [ "$HERE/fcstub/fcstub.c" -nt "$BLD/fcstub/libfontconfig.a" ] \
   || [ "$HERE/fcstub/fontconfig/fontconfig.h" -nt "$BLD/fcstub/libfontconfig.a" ]; then
    (cd "$BLD/fcstub" && "$EMCC" $WFLAGS -I"$HERE/fcstub" -c "$HERE/fcstub/fcstub.c" -o fcstub.o \
     && "${EMSDK}/upstream/emscripten/emar" rcs libfontconfig.a fcstub.o)
fi

# ---- 4. in-tree libs, in-source, wasm32 ----
lib() {  # dir product [configure-args...]
    # LIBCFLAGS: configure-time CFLAGS (default $WFLAGS), also exported in the
    # environment of make. MKCFLAGS: make COMMAND-LINE CFLAGS (overrides the
    # wrapper's own; never for wrappers that spawn a nested configure/make:
    # command-line variables ride MAKEFLAGS into sub-makes and would clobber
    # the nested project's CFLAGS - FreeType then compiles EMPTY modules,
    # -DFT2_BUILD_LIBRARY lost).
    d="$SRC/libs/$1"; p="$2"; shift 2
    if [ ! -f "$d/$p" ]; then
        echo "[build-emcc] === libs/$(basename "$d") (wasm32) ==="
        (cd "$d" && "$EMCONFIGURE" ./configure --host=$HOSTT --build="$BUILDT" \
                --disable-shared ac_cv_exeext=.wasm "$@" \
                CPPFLAGS="-I$Z" CFLAGS="${LIBCFLAGS:-$WFLAGS}" CXXFLAGS="$WFLAGS" LDFLAGS="$WLDFLAGS -L$Z" \
         && export CFLAGS="${LIBCFLAGS:-$WFLAGS}" \
         && if [ -n "$MKCFLAGS" ]; then "$EMMAKE" make -j8 "CFLAGS=$MKCFLAGS"; \
            else "$EMMAKE" make -j8; fi)
    fi
}
MKCFLAGS="$WFLAGS $NOSJLJ" lib libpng libpng.a --with-system-zlib
# freetype2: the TL wrapper runs FreeType's OWN configure at make time and
# only hands it CC; CFLAGS reach that nested configure through the
# ENVIRONMENT (ft_setjmp in ftgrays/sfnt must see nosjlj.h +
# SUPPORT_LONGJMP=0, else emscripten emits env::invoke_* imports).
LIBCFLAGS="$WFLAGS $NOSJLJ" lib freetype2 libfreetype.a
MKCFLAGS= lib graphite2 libgraphite2.a
MKCFLAGS= lib harfbuzz  libharfbuzz.a
MKCFLAGS= lib teckit    libTECkit.a --with-system-zlib
MKCFLAGS= lib pplib     libpplib.a  --with-system-zlib

# ICU: pre-configure icu-native with the HOST compiler (the TL wrapper would
# inherit emconfigure's CC=emcc for it), then let the wrapper drive both.
ICU="$SRC/libs/icu"
if [ ! -f "$ICU/icu-build/lib/libicuuc.a" ] || [ ! -f "$ICU/include/unicode/utypes.h" ]; then
    echo "[build-emcc] === libs/icu (native tools + wasm32) ==="
    if [ ! -f "$ICU/icu-native/Makefile" ]; then
        mkdir -p "$ICU/icu-native"
        (cd "$ICU/icu-native" \
         && CC=cc CXX=c++ CFLAGS=-O2 CXXFLAGS=-O2 CPPFLAGS= LDFLAGS= \
            sh "$ICU/icu-src/source/configure" --enable-static --disable-shared \
               --disable-extras --disable-samples --disable-tests \
               --disable-dyload --disable-layout --disable-icuio \
               --build="$BUILDT" --host="$BUILDT")
    fi
    # ICU's configure has no platform file for wasm32: its own readme says
    # "try copying config/mh-linux to mh-unknown" (build artefact only).
    # (the shipped mh-unknown IS the stub printing that error: overwrite it)
    cmp -s "$ICU/icu-src/source/config/mh-linux" "$ICU/icu-src/source/config/mh-unknown" \
     || cp "$ICU/icu-src/source/config/mh-linux" "$ICU/icu-src/source/config/mh-unknown"
    # --with-data-packaging=archive: the cross build must not compile the
    # 21 MB data set into an (ELF-checked) object; the stub data library is
    # what gets linked anyway.
    (cd "$ICU" && "$EMCONFIGURE" ./configure --host=$HOSTT --build="$BUILDT" \
            --disable-shared ac_cv_exeext=.wasm \
            CFLAGS="$WFLAGS" CXXFLAGS="$WFLAGS" LDFLAGS="$WLDFLAGS" \
     && ARGS="$(sed -n 's/^icu_build_args = //p' Makefile)" \
     && { "$EMMAKE" make -j8 icu_build_args="$ARGS --with-data-packaging=archive" \
          || [ -f icu-build/lib/libicuuc.a ]; } \
     && cp icu-build/stubdata/libicudata.a icu-build/lib/libicudata.a \
     && "$EMMAKE" make -j8 icu_build_args="$ARGS --with-data-packaging=archive")
fi
# ICU data = a MINI package linked statically: XeTeX's font manager opens the
# "macintosh" converter (Mac Roman font-name tables, XeTeXFontMgr_FC.cpp
# initialize()) which is table-driven, so the pure stub is not enough; the
# full 21 MB set is out of the question. Built with ICU's own tools from the
# full archive the cross build produced: the alias table + that converter
# (icupkg), turned into a C array with the icudt<major>_dat entry point
# (genccode), compiled by emcc into the libicudata.a slot. Everything else
# XeTeX touches (UTF-8/UTF-16 converters, bidi props) is algorithmic/built-in;
# \XeTeXinputencoding / \XeTeXlinebreaklocale would fail loudly.
ICUDAT="$(ls "$ICU"/icu-build/data/out/icudt*.dat | head -n 1)"
ICUMAJ="$(basename "$ICUDAT" | sed 's/^icudt\([0-9]*\).*/\1/')"
MINI="$ICU/mini-data"
if [ ! -f "$MINI/libicudata.a" ] || [ "$ICUDAT" -nt "$MINI/libicudata.a" ]; then
    rm -rf "$MINI"; mkdir -p "$MINI/items"
    ICUBIN="$ICU/icu-native/bin"
    export LD_LIBRARY_PATH="$ICU/icu-native/lib:$ICU/icu-native/stubdata"
    printf 'cnvalias.icu\nmacos-0_2-10.2.cnv\n' > "$MINI/list.txt"
    "$ICUBIN/icupkg" -x "$MINI/list.txt" -d "$MINI/items" "$ICUDAT"
    "$ICUBIN/icupkg" -tl -a "$MINI/list.txt" -s "$MINI/items" new "$MINI/icudt${ICUMAJ}l.dat"
    "$ICUBIN/genccode" -d "$MINI" -e "icudt${ICUMAJ}" "$MINI/icudt${ICUMAJ}l.dat"
    unset LD_LIBRARY_PATH
    "$EMCC" -O1 -I"$ICU/include" -c "$MINI/icudt${ICUMAJ}l_dat.c" -o "$MINI/icudata.o"
    "${EMSDK}/upstream/emscripten/emar" rcs "$MINI/libicudata.a" "$MINI/icudata.o"
    ls -la "$MINI/icudt${ICUMAJ}l.dat"
fi
cmp -s "$MINI/libicudata.a" "$ICU/icu-build/lib/libicudata.a" \
 || { cp "$MINI/libicudata.a" "$ICU/icu-build/lib/libicudata.a"; rm -f "$BLD/web2c/xetex-stage1.wasm"; }

# ---- 5. xetex (cross; native tangle/ctangle/tie/otangle from the image) ----
if [ -f "$BLD/web2c/xetex.wasm" ] && [ ! -f "$BLD/web2c/xetex-stage1.wasm" ]; then
    mv "$BLD/web2c/xetex.wasm" "$BLD/web2c/xetex-stage1.wasm"
fi
if [ ! -f "$BLD/web2c/xetex-stage1.wasm" ]; then
    # BUILDCC injection: CC='cc' ac_cv_exeext='' for the
    # native web2c/ conversion tools subdir.
    (cd "$BLD/web2c" \
     && BUILDCC="cc' ac_cv_exeext='" BUILDCFLAGS="-O2" BUILDCPPFLAGS= BUILDLDFLAGS= \
        "$EMCONFIGURE" "$SRC/texk/web2c/configure" \
            --host=$HOSTT --build="$BUILDT" \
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
            ac_cv_exeext=.wasm \
            TANGLE=/usr/bin/tangle TANGLEBOOT=/usr/bin/tangle \
            CTANGLE=/usr/bin/ctangle CTANGLEBOOT=/usr/bin/ctangle \
            TIE=/usr/bin/tie OTANGLE=/usr/bin/otangle \
            CPPFLAGS="-I$Z" CFLAGS="$WFLAGS" CXXFLAGS="$WFLAGS" \
            LDFLAGS="$WLDFLAGS -L$Z $COMPAT" \
     && "$EMMAKE" make web2c/stamp-web2c web2c/stamp-fixwrites \
                       web2c/stamp-splitup web2c/stamp-makecpool \
     && "$EMMAKE" make -j8 xetex.wasm CFLAGS="$WFLAGS $NOSJLJ" CXXFLAGS="$WFLAGS $NOSJLJ")
    if [ ! -f "$BLD/web2c/xetex.wasm" ]; then
        echo "error: $BLD/web2c/xetex.wasm not produced" >&2
        exit 1
    fi
    mv "$BLD/web2c/xetex.wasm" "$BLD/web2c/xetex-stage1.wasm"
fi
cmp -s "$BLD/web2c/xetex-stage1.wasm" "$HERE/xetex-emcc.wasm" 2>/dev/null \
 || cp "$BLD/web2c/xetex-stage1.wasm" "$HERE/xetex-emcc.wasm"
ls -la "$HERE/xetex-emcc.wasm"

# ---- 6. formats dumped by the stage-1 module itself (wasm32 memory words) ----
sh "$HERE/build-wasirun.sh"
RUN="$SRC/run"
mkdir -p "$RUN"
touch "$RUN/xetex"
TEXMF=/usr/share/texlive/texmf-dist
DIRS="--dir .::/ --dir /usr/share/texlive::/usr/share/texlive --dir /usr/share/texmf::/usr/share/texmf --dir /var/lib/texmf::/var/lib/texmf"
# TEXINPUTS: the trees of the CLI's xelatex (TEXINPUTS.xelatex of texmf.cnf),
# not all of tex//. The ls-R of texmf-dist is a symlink out of the preopened
# directories, which WASI does not follow, so these trees are searched on disk
# in the host's directory order; with all of tex//, latex-dev/ or latex/ came
# first depending on the machine, and so did the format.
TEXENV="--env TEXMFCNF=$TEXMF/web2c --env TEXMFROOT=/usr/share/texlive --env TEXMFDIST=$TEXMF \
 --env TEXINPUTS=:$TEXMF/tex/{xelatex,latex,xetex,generic}// \
 --env TEXFONTS=:$TEXMF/fonts//:/usr/share/texmf/fonts// \
 --env OPENTYPEFONTS=:/usr/share/texmf/fonts/opentype//:$TEXMF/fonts/opentype// \
 --env MISCFONTS=:$TEXMF/fonts/misc// \
 --env SOURCE_DATE_EPOCH=0 --env FORCE_SOURCE_DATE=1"
# The formats record the date and time of their dump: pinned to the epoch
# (TeX Live's SOURCE_DATE_EPOCH/FORCE_SOURCE_DATE, texmfmp.c), like the
# clock the embedded engine sees at render time (tex-bridge.c time() = 0),
# so a build at another moment produces the same bytes.

if [ ! -f "$RUN/xelatex.fmt" ] || [ "$HERE/xetex-emcc.wasm" -nt "$RUN/xelatex.fmt" ] \
   || [ "$HERE/build-emcc.sh" -nt "$RUN/xelatex.fmt" ]; then
    echo "[build-emcc] dumping xelatex.fmt (wasm -ini; fmtutil.cnf: xetex language.dat -etex xelatex.ini)"
    (cd "$RUN" && rm -f xelatex.fmt \
     && "$HERE/wasirun" "$HERE/xetex-emcc.wasm" $DIRS $TEXENV \
          -- /xetex -ini -etex -jobname=xelatex -interaction=nonstopmode '*xelatex.ini' \
          > ini.log 2>&1) \
     || { tail -n 30 "$RUN/ini.log" >&2; exit 1; }
    [ -f "$RUN/xelatex.fmt" ] || { echo "no xelatex.fmt dumped" >&2; exit 1; }
fi

if [ ! -f "$RUN/plantuml.fmt" ] || [ "$RUN/xelatex.fmt" -nt "$RUN/plantuml.fmt" ] \
   || [ "$HERE/preamble-doc.tex" -nt "$RUN/plantuml.fmt" ]; then
    echo "[build-emcc] dumping plantuml.fmt (wasm -ini, mylatexformat, deferred native fonts)"
    printf '%%&xelatex\n\\input mylatexformat.ltx\n' > "$RUN/fmtdriver.tex"
    cp "$HERE/preamble-doc.tex" "$RUN/preamble-doc.tex"
    (cd "$RUN" && rm -f plantuml.fmt \
     && "$HERE/wasirun" "$HERE/xetex-emcc.wasm" $DIRS $TEXENV --env TEXFORMATS=/ \
          -- /xetex -ini -parse-first-line -interaction=nonstopmode \
             -jobname=plantuml fmtdriver.tex preamble-doc.tex \
          > plantuml-ini.log 2>&1) \
     || { tail -n 30 "$RUN/plantuml-ini.log" >&2; exit 1; }
    [ -f "$RUN/plantuml.fmt" ] || { echo "no plantuml.fmt dumped" >&2; exit 1; }
    if grep -q "Can't .dump a format with native fonts" "$RUN/plantuml-ini.log"; then
        echo "error: a native font was loaded during the dump (fmt corrupt)" >&2; exit 1
    fi
    # acceptance: the bench's x formula AND a text-in-formula space (native font)
    printf '\\begin{document}\n{\\sbox0{$x$}\\typeout{G0:\\the\\wd0,\\the\\ht0,\\the\\dp0}}\n{\\sbox0{$x\\ y$}\\typeout{G1:\\the\\wd0,\\the\\ht0,\\the\\dp0}}\n\\end{document}\n' \
        > "$RUN/texin.tex"
    (cd "$RUN" && "$HERE/wasirun" "$HERE/xetex-emcc.wasm" $DIRS $TEXENV --env TEXFORMATS=/ \
          -- /xetex -fmt=plantuml -interaction=nonstopmode -halt-on-error texin.tex \
          > fmtcheck.out 2>&1) \
     || { tail -n 20 "$RUN/fmtcheck.out" >&2; exit 1; }
    grep -q '^G0:5\.71527pt,4\.30554pt,0\.0pt$' "$RUN/fmtcheck.out" \
     && grep -q '^G1:14\.30687pt,4\.30554pt,1\.94444pt$' "$RUN/fmtcheck.out" \
     || { echo "error: plantuml.fmt failed the acceptance measures:" >&2; \
          grep '^G[01]:' "$RUN/fmtcheck.out" >&2; exit 1; }
    echo "[build-emcc] plantuml.fmt OK (x = 5.71527pt ; x\\ y = 14.30687pt)"
fi

# ---- 7. stage-2: xetex-bridge.wasm (zero runtime WASI) ----
# The file pack is NOT compiled in: build-tools/XetexPackDataGenerator.java
# builds it (brotli data module for plantuml.wasm, gate feature.format.latex)
# and the host loads it into the module's arena. The raw pack below only
# feeds wasirun --bridge (bench-bridge.sh).
if [ ! -f "$RUN/xetex.pack" ] || [ "$RUN/plantuml.fmt" -nt "$RUN/xetex.pack" ] \
   || [ "$ROOT/build-tools/XetexPackDataGenerator.java" -nt "$RUN/xetex.pack" ]; then
    (cd "$ROOT" && java build-tools/XetexPackDataGenerator.java --raw "$RUN/xetex.pack" "$RUN")
fi
MUSL="${EMSDK}/upstream/emscripten/system/lib/libc/musl"
if [ ! -f "$SRC/tex-bridge.o" ] || [ "$HERE/tex-bridge.c" -nt "$SRC/tex-bridge.o" ]; then
    "$EMCC" $WFLAGS -c "$HERE/tex-bridge.c" -o "$SRC/tex-bridge.o" \
        -I"$MUSL/src/internal" -I"$MUSL/src/include" -I"$MUSL/arch/emscripten"
fi
if [ ! -f "$BLD/web2c/xetex-bridge.wasm" ] \
   || [ "$BLD/web2c/xetex-stage1.wasm" -nt "$BLD/web2c/xetex-bridge.wasm" ] \
   || [ "$SRC/tex-bridge.o" -nt "$BLD/web2c/xetex-bridge.wasm" ] \
   || [ "$BLD/fcstub/libfontconfig.a" -nt "$BLD/web2c/xetex-bridge.wasm" ] \
   || [ "$HERE/build-emcc.sh" -nt "$BLD/web2c/xetex-bridge.wasm" ]; then
    echo "[build-emcc] linking xetex-bridge.wasm (stage-2)"
    (cd "$BLD/web2c" && rm -f xetex.wasm \
     && "$EMMAKE" make xetex.wasm CFLAGS="$WFLAGS $NOSJLJ" CXXFLAGS="$WFLAGS $NOSJLJ" \
          LDFLAGS="$WLDFLAGS -sINITIAL_MEMORY=16MB -sMAXIMUM_MEMORY=512MB -sALLOW_MEMORY_GROWTH=1 -L$Z $SRC/tex-bridge.o $SJLJ -Wl,--wrap=terminatefontmanager -Wl,--wrap=pdf_get_rect -Wl,--wrap=pdf_count_pages \
-sEXPORTED_FUNCTIONS=_tex_measure,_tex_in_buf,_tex_in_capacity,_tex_out_buf,_tex_out_len,_tex_pack_buf,_tex_pack_capacity,_tex_pack_load,_tex_reserve" \
     && mv xetex.wasm xetex-bridge.wasm)
fi
# pplib must not be linked (license, see tex-bridge.c pplib_removed): the
# --profiling-funcs name section lets us prove it.
if "${EMSDK}/upstream/bin/wasm-dis" "$BLD/web2c/xetex-bridge.wasm" \
     | grep -qE '^ \(func \$(ppdoc_|ppdict_|ppstream_|ppxref_|pdf_get_rect|pdf_count_pages)'; then
    echo "error: pplib (or pdfimage.cpp) is linked into xetex-bridge.wasm" >&2; exit 1
fi
cmp -s "$BLD/web2c/xetex-bridge.wasm" "$HERE/xetex-bridge.wasm" 2>/dev/null \
 || cp "$BLD/web2c/xetex-bridge.wasm" "$HERE/xetex-bridge.wasm"
ls -la "$HERE/xetex-bridge.wasm"
echo "--- stage-2 imports (declared only; all stubbed/dead at runtime in bridge mode) ---"
"${EMSDK}/upstream/bin/wasm-dis" "$HERE/xetex-bridge.wasm" | grep '(import' | sed 's/(func.*//' || true
echo "[build-emcc] OK: third-party/xetex/xetex-emcc.wasm + xetex-bridge.wasm"
