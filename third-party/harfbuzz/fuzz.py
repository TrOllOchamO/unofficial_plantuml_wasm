import sys, subprocess, random, os
font, mf = sys.argv[1], sys.argv[2]
AT = 655360  # 10pt in sp
random.seed(8)

# Rich charset: alphanumeric + accents + tex-text triggers + punctuation
# (excluding protectText specials \{}$%&#^_~ which need the protect pipeline).
ALPHA = ("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
         "àâäéèêëîïôöùûüçñÀÉÈÇ"
         "-'`.,;:!?()/@+=*")
def gen():
    nwords = random.randint(1, 5)
    words = []
    for _ in range(nwords):
        wl = random.randint(1, 8)
        words.append("".join(random.choice(ALPHA) for _ in range(wl)))
    return " ".join(words)

N = 400
strings = [gen() for _ in range(N)]

# xelatex ground truth: \number gives raw sp integers.
doc = [r"\documentclass{standalone}\usepackage{fontspec}", r"\begin{document}"]
for i, s in enumerate(strings):
    doc.append(r"{\sbox0{%s}\typeout{X%d=\number\wd0,\number\ht0,\number\dp0}}" % (s, i))
doc.append(r"\end{document}")
open("/tmp/f.tex", "w", encoding="utf-8").write("\n".join(doc))
subprocess.run(["xelatex", "-interaction=nonstopmode", "/tmp/f.tex"],
               cwd="/tmp", capture_output=True)
log = open("/tmp/f.log", encoding="utf-8", errors="replace").read()
xe = {}
for line in log.splitlines():
    if line.startswith("X") and "=" in line:
        k, v = line.split("=", 1)
        try:
            idx = int(k[1:]); xe[idx] = tuple(int(x) for x in v.split(","))
        except: pass

# our measurement
out = subprocess.run([mf, font, str(AT)] + strings, capture_output=True, text=True).stdout
ours = [tuple(int(x) for x in l.split(",")) for l in out.strip().splitlines()]

diffs = 0
for i, s in enumerate(strings):
    if i not in xe:
        print(f"MISSING xelatex for [{s}]"); diffs += 1; continue
    o = ours[i]
    if o != xe[i]:
        diffs += 1
        if diffs <= 15:
            print(f"DIFF [{s}] ours={o} xelatex={xe[i]} dw={o[0]-xe[i][0]} dh={o[1]-xe[i][1]} dd={o[2]-xe[i][2]}")
print(f"=== {N-diffs}/{N} byte-identical (w,h,d in sp) ===")
