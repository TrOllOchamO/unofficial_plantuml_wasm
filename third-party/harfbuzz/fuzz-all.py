import sys, subprocess, random
font, mf = sys.argv[1], sys.argv[2]
seed = int(sys.argv[3]) if len(sys.argv) > 3 else 1
random.seed(seed)

# FULL charset incl protectText specials and tex-text triggers.
ALPHA = ("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
         "àâäéèêëîïôöùûüçñÀÉÈÇ"
         "-'`.,;:!?()/@+=*"
         "_{}#$%&^~\\«»")

def gen():
    nwords = random.randint(1, 5)
    return " ".join("".join(random.choice(ALPHA) for _ in range(random.randint(1, 8)))
                    for _ in range(nwords))

# protectText (net.sourceforge.plantuml.LatexManager) for the xelatex side.
def protect(s):
    PH = "￿"
    s = s.replace("\\", PH)
    s = s.replace("#", r"\#").replace("$", r"\$").replace("%", r"\%")
    s = s.replace("&", r"\&").replace("_", r"\_").replace("{", r"\{").replace("}", r"\}")
    s = s.replace("^", r"\^{}").replace("~", r"\~{}")
    s = s.replace("«", r"\guillemotleft{}").replace("»", r"\guillemotright{}")
    s = s.replace(PH, r"\textbackslash{}")
    return s.strip()

N = 400
strings = [gen() for _ in range(N)]
doc = [r"\documentclass{standalone}\usepackage{fontspec}", r"\begin{document}"]
for i, s in enumerate(strings):
    doc.append(r"{\sbox0{%s}\typeout{X%d=\number\wd0,\number\ht0,\number\dp0}}" % (protect(s), i))
doc.append(r"\end{document}")
open("/tmp/fa.tex", "w", encoding="utf-8").write("\n".join(doc))
subprocess.run(["xelatex", "-interaction=nonstopmode", "/tmp/fa.tex"], cwd="/tmp", capture_output=True)
log = open("/tmp/fa.log", encoding="utf-8", errors="replace").read()
xe = {}
for l in log.splitlines():
    if l.startswith("X") and "=" in l:
        k, v = l.split("=", 1)
        try: xe[int(k[1:])] = tuple(int(x) for x in v.split(","))
        except: pass
# our side measures the RAW string (trimmed like protectText).
out = subprocess.run([mf, font, "655360"] + [s.strip() for s in strings], capture_output=True, text=True).stdout
ours = [tuple(int(x) for x in l.split(",")) for l in out.strip().splitlines()]
diffs = 0
for i, s in enumerate(strings):
    if i not in xe or ours[i] != xe[i]:
        diffs += 1
        if diffs <= 12: print(f"DIFF [{s}] ours={ours[i]} xelatex={xe.get(i)}")
print(f"seed {seed}: {N-diffs}/{N} byte-identical")
