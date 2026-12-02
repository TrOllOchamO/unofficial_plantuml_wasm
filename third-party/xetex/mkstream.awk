# PROVENANCE: our own test tooling. Category: HARNESS (math x latex, wasm).
# Formula list -> TexMathGolden protocol stream for the plantuml.fmt format
# (preamble already IN the format: the stream starts at \begin{document}).
BEGIN {
    print "\\begin{document}"
    print "\\typeout{latex_query_start}"
    n = 0
}
/^[[:space:]]*$/ { next }
/^#/ { next }
{
    printf "{\\sbox0{$%s$}\\typeout{G%d:\\the\\wd0,\\the\\ht0,\\the\\dp0}}\n", $0, n
    n++
}
END { print "\\end{document}" }
