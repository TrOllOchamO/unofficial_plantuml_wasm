import sys, subprocess, random
# Fuzz the REAL styleText pipeline: \textit{\textbf{protectText(text)}} per
# face, vs our measure with the matching face OTF + italic flag.
fontdir, mfbin, seed = sys.argv[1], sys.argv[2], int(sys.argv[3])
random.seed(seed)

ALPHA = ("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
         "àâäéèêëîïôöùûüçñÀÉÈÇ-'`.,;:!?()/@+=*_{}#$%&^~\\«»<>\"|")
def gen():
    words=["".join(random.choice(ALPHA) for _ in range(random.randint(1,8)))
           for _ in range(random.randint(1,5))]
    out=words[0]
    for w in words[1:]: out += " "*random.randint(1,3) + w
    return out

def protect(s):
    PH="￿"
    s=s.replace("\\",PH).replace("#",r"\#").replace("$",r"\$").replace("%",r"\%")
    s=s.replace("&",r"\&").replace("_",r"\_").replace("{",r"\{").replace("}",r"\}")
    s=s.replace("^",r"\^{}").replace("~",r"\~{}")
    s=s.replace("«",r"\guillemotleft{}").replace("»",r"\guillemotright{}")
    s=s.replace(PH,r"\textbackslash{}")
    return s.strip()

def style(s, italic, bold):
    body = protect(s)
    if bold: body = r"\textbf{" + body + "}"
    if italic: body = r"\textit{" + body + "}"
    return body

FACES = [("regular",0,0),("bold",0,1),("italic",1,0),("bolditalic",1,1)]
N = 200
strings = [gen() for _ in range(N)]

grand_ok = grand_tot = 0
for face,ital,bold in FACES:
    otf = f"{fontdir}/lmroman10-{face}.otf"
    doc=[r"\documentclass{standalone}\usepackage{fontspec}", r"\begin{document}"]
    for i,s in enumerate(strings):
        doc.append(r"{\sbox0{%s}\typeout{X%d=\number\wd0,\number\ht0,\number\dp0}}"%(style(s,ital,bold),i))
    doc.append(r"\end{document}")
    open("/tmp/st.tex","w",encoding="utf-8").write("\n".join(doc))
    subprocess.run(["xelatex","-interaction=nonstopmode","/tmp/st.tex"],cwd="/tmp",capture_output=True)
    log=open("/tmp/st.log",encoding="utf-8",errors="replace").read()
    xe={}
    for l in log.splitlines():
        if l.startswith("X") and "=" in l:
            k,v=l.split("=",1)
            try: xe[int(k[1:])]=tuple(int(x) for x in v.split(","))
            except: pass
    out=subprocess.run([mfbin,otf,"655360",str(1 if (ital or bold) else 0)]+[s.strip() for s in strings],capture_output=True,text=True).stdout
    ours=[tuple(int(x) for x in l.split(",")) for l in out.strip().splitlines()]
    d=0
    for i,s in enumerate(strings):
        if i not in xe or ours[i]!=xe[i]:
            d+=1
            if d<=6: print(f"  DIFF[{face}] [{s}] ours={ours[i]} xe={xe.get(i)}")
    print(f"  {face}: {N-d}/{N}")
    grand_ok += N-d; grand_tot += N
print(f"seed {seed}: {grand_ok}/{grand_tot}")
