#!/bin/sh
# PROVENANCE: our own test script. Category: HARNESS (math x latex, wasm).
# Acceptance bench for xetex-bridge.wasm (stage-2, zero runtime WASI):
# replays the TexMathGolden protocol through the tex_in/tex_measure/tex_out
# ABI and diffs against the container xelatex goldens (TexMathGolden). Criterion: diff EMPTY for both
# lists. `wasirun --bridge` binds EVERY import (wasi included) to a trapping
# stub, so success also PROVES the bridge path reaches no import at all
# (zero tolerance: one preview1 call = trap = bench failure).
#
# The stream is the protocol body only (the preamble lives in plantuml.fmt,
# embedded in the module): \begin{document}, one
# {\sbox0{$f$}\typeout{Gi:...}} per formula, \end{document}.
# Each list runs 3 TIMES in ONE instance (fresh-process snapshot proof:
# wasirun refuses differing outputs); the timing
# printed is the full instantiate+measure wall time of each batch.
set -e
cd "$(dirname "$0")"
HERE="$(pwd)"
ROOT="$(cd ../.. && pwd)"
RUN="$ROOT/.cache/build/xetex-emcc/run"

[ -f "$HERE/xetex-bridge.wasm" ] || { echo "xetex-bridge.wasm missing: run build-emcc.sh" >&2; exit 1; }
sh "$HERE/build-wasirun.sh"
mkdir -p "$RUN"

fail=0
golden() {  # list gold : (re)build the xelatex truth if missing/stale
    [ -f "$2" ] && [ ! "$1" -nt "$2" ] || (cd "$ROOT" && java tests/TexMathGolden.java "$1" xelatex "$2")
}

bench() {  # list gold out
    list=$1; gold=$2; out=$3
    awk -f "$HERE/mkstream.awk" "$list" > "$RUN/bridge-in.tex"
    t0=$(date +%s%N)
    "$HERE/wasirun" "$HERE/xetex-bridge.wasm" --bridge "$RUN/bridge-in.tex" 3 "$RUN/xetex.pack" \
        > "$RUN/bridge-out.txt" 2> "$RUN/bridge-err.txt" \
     || { echo "[bench-bridge] tex_measure failed:" >&2; \
          tail -n 20 "$RUN/bridge-err.txt" "$RUN/bridge-out.txt" >&2; exit 1; }
    t1=$(date +%s%N)
    awk -v listfile="$list" -f "$HERE/extract-tsv.awk" "$RUN/bridge-out.txt" > "$out"
    if diff "$gold" "$out"; then
        echo "[bench-bridge] OK byte-identical vs $(basename "$gold") ($(wc -l < "$out") formulas, $(( (t1 - t0) / 1000000 )) ms instantiate+measure)"
    else
        echo "[bench-bridge] DIVERGENT vs $(basename "$gold")" >&2
        fail=1
    fi
}

# Error path: a bad formula must NOT trap; the module survives (3 runs, fresh
# process proven) and its transcript up to "Transcript written" is
# byte-identical to what a dying `xelatex -halt-on-error` (the reference
# LatexManager process) says for the same query.
printf '{\\sbox0{$\\frac{a}$}\\typeout{\\the\\wd0,\\the\\ht0,\\the\\dp0}}\n' > "$RUN/badquery.tex"
{ printf '\\documentclass[tikz]{standalone}\n\\usepackage{amsmath}\n\\begin{document}\n\\typeout{latex_query_start}\n'; cat "$RUN/badquery.tex"; } > "$RUN/bad-up.in"
( cd "$RUN" && xelatex -halt-on-error < bad-up.in > bad-up.out 2>&1 ) || true
{ printf '\\begin{document}\n\\typeout{latex_query_start}\n'; cat "$RUN/badquery.tex"; printf '\n\\end{document}\n'; } > "$RUN/bad.stream"
badrc=0
"$HERE/wasirun" "$HERE/xetex-bridge.wasm" --bridge "$RUN/bad.stream" 3 "$RUN/xetex.pack" \
    > "$RUN/bad.out" 2> "$RUN/bad.err" || badrc=$?
[ "$badrc" = 1 ] || { echo "[bench-bridge] BAD-FORMULA run rc=$badrc (trap?)" >&2; cat "$RUN/bad.err" >&2; fail=1; }
for f in bad-up.out bad.out; do
    sed -n '/^\*latex_query_start/,$p' "$RUN/$f" | sed 1d | sed '/^Transcript written on /q' > "$RUN/$f.tail"
done
if diff "$RUN/bad-up.out.tail" "$RUN/bad.out.tail" >/dev/null; then
    echo "[bench-bridge] OK bad formula: rc=1, no trap, halt transcript byte-identical to xelatex"
else
    echo "[bench-bridge] DIVERGENT bad-formula transcript:" >&2
    diff "$RUN/bad-up.out.tail" "$RUN/bad.out.tail" >&2 || true
    fail=1
fi

for l in "" -macros -text -names; do
    golden "$ROOT/tests/texmath-formulas$l.txt" "$ROOT/target/texmath-golden$l.tsv"
    bench  "$ROOT/tests/texmath-formulas$l.txt" "$ROOT/target/texmath-golden$l.tsv" "$RUN/bridge-xetex$l.tsv"
done

[ $fail -eq 0 ] && echo "[bench-bridge] zero-WASI proof: all imports were trap-stubs, none reached"
exit $fail
