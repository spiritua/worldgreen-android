"""Étape 2 : têtes linéaires sur le tronc gelé d'Iris 9 (numpy seul, AdamW).
- plantes : les 1 569 sorties d'Iris restent gelées et normalisées (log-probabilités) ; on n'apprend que les colonnes des espèces
  ajoutées et « pas une plante », avec des photos de rappel des espèces d'Iris.
- fruits et légumes : une tête à part, avec une classe « autre ».
Mesures sur des photos jamais vues : auteurs séparés, ou publiées depuis le 2026-10-01 (« banc », jamais utilisé pour un réglage)."""
import gzip, json, os, re, struct, subprocess, sys, shutil
import numpy as np
from common import W, Names
import features

OUT = os.environ.get("WG_ML_OUT", os.path.join(W, "out")); os.makedirs(OUT, exist_ok=True)


def lot(n):
    f = os.path.join(W, f"feat_{n}.npz")
    if not os.path.exists(f): return np.zeros((0, 960), np.float32), []
    return np.load(f)["f"].astype(np.float32), json.load(gzip.open(os.path.join(W, f"meta_{n}.json.gz"), "rt"))


def join(*ns):
    P = [lot(n) for n in ns]; return np.concatenate([p[0] for p in P]), sum((p[1] for p in P), [])


names = Names()
Fp, Mp = join("plants", "rare"); Fo, Mo = join("old", "old2"); Fr, Mr = lot("produce")
# une photo présente dans les deux lots de rappel ne peut pas servir à la fois à apprendre et à mesurer
held = {m["id"] for m in Mo if m["split"] == "holdout"}
for m in Mo:
    if m["split"] == "train" and m["id"] in held: m["split"] = "x"
H = np.load(os.path.join(W, "iris_head.npz")); W0, b0 = H["w"], H["b"]
mj = json.load(open(os.path.join(W, "iris_model.json")))
labs = [mj["species"].get(l, l) for l in open(os.path.join(W, "iris_labels.txt")).read().split()]
acc = [names.accepted(l) for l in labs]; NO = len(labs); col = {}
for i, a in enumerate(acc):
    if a: col.setdefault(a, i)
new = sorted({m["name"] for m in Mp if m["split"] == "train"} - set(col))
for i, n in enumerate(new): col[n] = NO + i
K = NO + len(new) + 1; NONE = K - 1
mu, sd = Fp.mean(0), Fp.std(0) + 1e-3; S = lambda f: (f - mu) / sd


def lse(z): m = z.max(1, keepdims=True); return m + np.log(np.exp(z - m).sum(1, keepdims=True))
def old(f): z = f @ W0.T + b0; return z - lse(z)


def fit(X, y, k, base=None, epochs=10, lr=1e-3, wd=1., noise=0., w=None, B=256):
    r = np.random.default_rng(0); n = len(X); P = [np.zeros((X.shape[1], k), np.float32), np.zeros(k, np.float32)]
    m = [np.zeros_like(p) for p in P]; v = [np.zeros_like(p) for p in P]; t = 0; no = 0 if base is None else base.shape[1]; T = epochs * (n // B + 1)
    for _ in range(epochs):
        for j in np.array_split(r.permutation(n), n // B + 1):
            x = X[j] + noise * r.standard_normal((len(j), X.shape[1]), np.float32) if noise else X[j]
            z = x @ P[0] + P[1]
            if no: z = np.concatenate([base[j], z], 1)
            z = z - z.max(1, keepdims=True); g = np.exp(z); g /= g.sum(1, keepdims=True); g[np.arange(len(j)), y[j]] -= 1
            g = (g * (w[j] / w[j].sum())[:, None])[:, no:]; t += 1; l = lr * .5 * (1 + np.cos(np.pi * t / T))
            for q, G in enumerate((x.T @ g, g.sum(0))):
                m[q] = .9 * m[q] + .1 * G; v[q] = .999 * v[q] + .001 * G * G
                P[q] -= l * (m[q] / (1 - .9 ** t) / (np.sqrt(v[q] / (1 - .999 ** t)) + 1e-8) + (wd * P[q] if q == 0 else 0))
    ww = (P[0] / sd[:, None]).T; return ww.astype(np.float32), (P[1] - ww @ mu).astype(np.float32)   # s'applique aux vecteurs bruts


def merged(Z):
    """Score par espèce acceptée (les synonymes d'Iris s'additionnent)."""
    P = np.exp(Z - Z.max(1, keepdims=True)); P /= P.sum(1, keepdims=True)
    for i, a in enumerate(acc):
        if a and col[a] != i: P[:, col[a]] += P[:, i]; P[:, i] = 0
    return P


def topk(P, y, k): return float((np.argpartition(-P, k, 1)[:, :k] == y[:, None]).any(1).mean()) if len(y) else float("nan")
def ys(M, s, f=lambda m: col.get(m["name"], -1)): return np.array([f(m) if m["split"] == s else -1 for m in M], int)


rep = {"plantes": {}, "fruits": {}}


def report(tag, P, t, dest):
    c = P.max(1); hit = P.argmax(1) == t
    dest[tag] = dict(n=len(t), classes=len(set(t.tolist())), top1=round(100 * topk(P, t, 1), 1), top5=round(100 * topk(P, t, 5), 1),
                     seuils={str(s): [round(100 * float((c >= s).mean()), 1), round(100 * float(hit[c >= s].mean()), 1) if (c >= s).any() else None] for s in (.1, .2, .3, .4, .45, .5, .6, .7, .8, .9)})
    print(tag, dest[tag], flush=True)


# ------------------------------------------------ plantes
none = lambda m: NONE if m["name"] == "autre" else -1
ty, oy, cy = ys(Mp, "train"), ys(Mo, "train"), ys(Mr, "train", none); a, b_, c = (np.where(q >= 0)[0] for q in (ty, oy, cy))
print("espèces Iris rattachées", len({x for x in acc if x}), "ajoutées", len(new), "| photos : ajoutées", len(a), "rappel", len(b_), "autre", len(c))
X = np.concatenate([S(Fp[a]), S(Fo[b_]), S(Fr[c])]).astype(np.float32); y = np.concatenate([ty[a], oy[b_], cy[c]])
base = np.concatenate([old(F_) for F_ in (Fp[a], Fo[b_], Fr[c])]).astype(np.float32)
hy, ho, hn = ys(Mp, "holdout"), ys(Mo, "holdout"), ys(Mr, "test", none)
V = [(Fp[hy >= 0], hy[hy >= 0]), (Fo[ho >= 0], ho[ho >= 0])]
best = None
for rw in ((10,) if len(b_) < 20000 else (2,)):
    w = np.r_[np.ones(len(a)), np.full(len(b_), rw), np.ones(len(c))].astype(np.float32)
    wn, bn = fit(X, y, K - NO, base, w=w)
    for bias in (-6, -5, -4, -3, -2, -1, 0):
        s = [topk(merged(np.concatenate([old(f), f @ wn.T + bn + bias], 1)), t, k) for f, t in V for k in (1, 5)]
        g = s[0] ** (1 / 3) * s[2] ** (2 / 3); print("rappel x", rw, "biais", bias, "ajoutées %.3f/%.3f Iris %.3f/%.3f" % tuple(s), flush=True)   # les espèces d'Iris (3/4 du modèle) comptent double
        if best is None or g > best[0]: best = (g, rw, bias, wn, bn + bias)
_, rw, bias, wn, bn = best; print("retenu", rw, bias)
Z = [(np.concatenate([old(f), f @ wn.T + bn], 1), t) for f, t in V]
TP = float(min(np.arange(.6, 2.5, .1), key=lambda T: -np.mean([np.log(merged(z / T)[np.arange(len(t)), t] + 1e-9).mean() for z, t in Z]))); print("température plantes", TP)

# ------------------------------------------------ fruits et légumes
BAD = re.compile(r"bark|tree|leaf|leaves|feuil|plant(?!ain)|flower|fleur|wood|timber|powder|pulvis|soup|stew|dish|curry|bread|cake|toast|farm|field|champ|festival|f[eê]te|statue|sculpture|museum|sellers?|vend|market|woman|man |girl|boy|people|caterpillar|chenille|seedling|garden|jardin|road|station|train|gare|monument|street|house|map|logo|cook|cuisin|fried|frit|plate|foutou|fufu|pounded|pil[eé]|chips|flour|farine|juice|jus|jam|orchard|plantation|palm|specimen|herbar|drawing|illustration|\b1[89]\d\d\b|grove|chopped|peel|harvest|r[eé]colt|foliage|blossom|bud|stem|disease|virus|mosaic|pest|insect|beetle|weevil", re.I)
FEW = set("safou kola igname manioc taro gombo datte banane-plantain corossol goyave cacao aubergine-africaine mangoustan tamarin fruit-a-pain anacarde".split())
# Écartés après mesure : trop peu de photos de contrôle, ou moins d'une bonne réponse sur deux parmi les 5 premières.
DROP = set("safou kola taro haricot-sec navet pistache betterave".split())
keys = [r[0] for r in features.table()]
good = [m["name"] not in DROP and not (m["src"] == "commons" and m["name"] in FEW and BAD.search(m["id"])) for m in Mr]
cnt = {k: sum(g and m["name"] == k and m["split"] == "train" for g, m in zip(good, Mr)) for k in keys}
ku = [k for k in keys if cnt[k] >= 20]; print("sans tête :", [k for k in keys if k not in ku]); kc = {k: i for i, k in enumerate(ku)}; kc["autre"] = len(ku)
f2 = lambda s: np.array([kc.get(m["name"], -1) if g and m["split"] == s else -1 for g, m in zip(good, Mr)], int)
tr, te = f2("train"), f2("test"); I, J = np.where(tr >= 0)[0], np.where(te >= 0)[0]
r = np.random.default_rng(0).permutation(b_)[:2500]     # feuillages et fleurs : « autre » aussi
X2 = np.concatenate([S(Fr[I]), S(Fo[r])]).astype(np.float32); y2 = np.r_[tr[I], np.full(len(r), len(ku))]; n2 = np.bincount(y2)
w2 = (1 / np.sqrt(n2))[y2] * np.where(y2 == len(ku), 4, 1)
wf, bf = fit(X2, y2, len(ku) + 1, w=w2.astype(np.float32), wd=5., noise=.3, epochs=25)
half = np.array([features.h(Mr[j]["id"]) % 2 == 0 for j in J]); sm = lambda z: np.exp(z - lse(z)); Zf, tf = Fr[J] @ wf.T + bf, te[J]
TF = float(min(np.arange(.5, 2.5, .1), key=lambda T: -np.log(sm(Zf[half] / T)[np.arange(half.sum()), tf[half]] + 1e-9).mean())); print("température fruits", TF)

# ------------------------------------------------ export, puis mesure des têtes telles que l'appli les lit (8 bits)
np.savez(os.path.join(OUT, "heads.npz"), wp=np.concatenate([W0, wn]), bp=np.concatenate([b0, bn]), wf=wf, bf=bf, tp=TP, tf=TF, no=NO)
json.dump(dict(iris=labs, accepted=acc, new=new, produce=ku, version="1"), open(os.path.join(OUT, "classes.json"), "w"), ensure_ascii=False)
shutil.copy(os.path.join(W, "backbone.tflite"), OUT); sys.stdout.flush()
subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "export.py"), OUT, os.path.join(OUT, "assets")], check=True)
raw = open(os.path.join(OUT, "assets", "tetes.bin"), "rb").read(); pos = 0


def head():
    global pos
    n, d, frozen, t = struct.unpack_from("<iiif", raw, pos); pos += 16
    sc = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n
    bi = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n
    q = np.frombuffer(raw, np.int8, n * d, pos).reshape(n, d); pos += n * d
    M = q.astype(np.float32) * sc[:, None]
    def run(f):
        z = f @ M.T + bi
        if frozen: z[:, :frozen] -= lse(z[:, :frozen])
        return z / t
    return run


hp, hf = head(), head(); PR = lambda f: merged(hp(f)); only = lambda f: merged(np.concatenate([old(f), np.full((len(f), K - NO), -99.)], 1)); PL = rep["plantes"]
for g in ("afrique", "courantes", "tout"):
    ix = [i for i, m in enumerate(Mp) if m["split"] == "bench" and g in (m["group"], "tout")]; t = np.array([col.get(Mp[i]["name"], 10 ** 6) for i in ix])
    report("banc_" + g, PR(Fp[ix]), t, PL); report("banc_iris_seul_" + g, only(Fp[ix]), t, PL)
    print("  hors catalogue :", sorted({Mp[i]["name"] for i, q in zip(ix, t) if q == 10 ** 6}))
q = ys(Mp, "test"); report("ajoutees_depuis_octobre", PR(Fp[q >= 0]), q[q >= 0], PL); report("ajoutees_autres_auteurs", PR(V[0][0]), V[0][1], PL); report("iris_controle", PR(V[1][0]), V[1][1], PL)
P = PR(Fr[hn >= 0]); PL["pas_une_plante"] = dict(n=int((hn >= 0).sum()), rejete=round(100 * float((P.argmax(1) == NONE).mean()), 1), affirme_a_tort=round(100 * float((P[:, :NONE].max(1) >= .8).mean()), 1)); print(PL["pas_une_plante"])
from evaluate import AFRICA
A = {names.accepted(x.strip()) for x in AFRICA.split(";")}; print("africaines absentes du modèle :", sorted(x for x in A if x and x not in col)); pa = {}
for s in ("holdout", "test"):
    q = ys(Mp, s); k = [i for i in np.where(q >= 0)[0] if Mp[i]["name"] in A]; P = PR(Fp[k])
    for p, i in zip(P, k): z = pa.setdefault(Mp[i]["name"], [0, 0, 0]); o = np.argsort(-p)[:5]; z[0] += 1; z[1] += int(o[0] == q[i]); z[2] += int(q[i] in o)
PL["par_espece_africaine"] = pa; print(pa)
Pf = sm(hf(Fr[J])); fr = tf < len(ku); com = np.array([Mr[j]["src"] == "commons" for j in J]); FR = rep["fruits"]
report("tout", Pf[~half & fr], tf[~half & fr], FR); report("openimages", Pf[~half & fr & ~com], tf[~half & fr & ~com], FR); report("commons", Pf[~half & fr & com], tf[~half & fr & com], FR)
z = Pf[~fr]; FR["autre"] = dict(n=len(z), rejete=round(100 * float((z.argmax(1) == len(ku)).mean()), 1), affirme_a_tort=round(100 * float((z[:, :-1].max(1) >= .8).mean()), 1)); print(FR["autre"])
FR["par_produit"] = {k: [int((tf == i).sum()), round(100 * topk(Pf[tf == i], tf[tf == i], 1)), round(100 * topk(Pf[tf == i], tf[tf == i], 5))] for k, i in kc.items() if (tf == i).any()}; print(FR["par_produit"])
json.dump(rep, open(os.path.join(OUT, "report.json"), "w"), ensure_ascii=False, indent=1)
with gzip.open(os.path.join(OUT, "attributions.tsv.gz"), "wt") as g:   # une ligne par photo d'apprentissage : espèce ou produit, source, identifiant, licence, auteur
    for M in (Mp, Mo, Mr):
        for m in M:
            if m["split"] == "train": g.write("\t".join(re.sub(r"\s+", " ", str(m.get(k, ""))) for k in ("name", "src", "id", "lic", "by")) + "\n")
