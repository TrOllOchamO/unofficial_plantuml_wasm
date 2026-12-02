# PROVENANCE: our own test tooling. Category: HARNESS (math x latex, wasm).
# TeX terminal output -> formula\tw,h,d tsv, in list order (same extraction
# as bench-emcc.sh). Usage: awk -v listfile=... -f extract-tsv.awk out.txt
BEGIN {
    n = 0
    while ((getline l < listfile) > 0) {
        if (l ~ /^[[:space:]]*$/ || l ~ /^#/) continue
        f[n++] = l
    }
}
# Terminal-fed engine: pending `*` prompts glue to the start of typeout lines.
/^\**G[0-9]+:/ {
    sub(/\r$/, "")
    sub(/^\*+/, "")
    i = substr($0, 2, index($0, ":") - 2) + 0
    v[i] = substr($0, index($0, ":") + 1)
}
END {
    for (j = 0; j < n; j++)
        if (j in v) printf "%s\t%s\n", f[j], v[j]
}
