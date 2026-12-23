"""Étapes A et C : mesures à partir des vecteurs de prof.py. Les réglages sont choisis sur le lot « reglage », puis lus une fois sur le banc.
usage : prof_mesure.py dossier_vecteurs dossier_modele level3.geojson"""
import collections, glob, gzip, itertools, json, os, struct, sys
import numpy as np
from common import db
D, MO, GEO = sys.argv[1:4]
J = lambda f: json.load(gzip.open(f, "rt"))
C = json.load(open(f"{MO}/classes.json")); acc, new = C["accepted"], C["new"]; NO = len(acc); K = NO + len(new) + 1; NONE = K - 1; col = {}
for i, a in enumerate(acc):
    if a: col.setdefault(a, i)
for i, n in enumerate(new): col[n] = NO + i
raw = open(f"{MO}/assets/tetes.bin", "rb").read(); pos = 12; lam, gam = struct.unpack_from("<ff", raw, 4); H = []
for _ in range(3):
    n, d = struct.unpack_from("<ii", raw, pos); pos += 8; sc = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n; b = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n
    H.append((np.frombuffer(raw, np.int8, n * d, pos).reshape(n, d) * sc[:, None], b)); pos += n * d
def sm(z): z = np.exp(z - z.max(1, keepdims=True)); return z / z.sum(1, keepdims=True)
def group(P):
    P = P.copy()
    for i, x in enumerate(acc):
        if x and col[x] != i: P[:, col[x]] += P[:, i]; P[:, i] = 0
    return P
def mix(f):
    f = f.astype(np.float32); A = sm(f @ H[0][0].T + H[0][1]); B = sm(f @ H[1][0].T + H[1][1]); a = lam * B[:, :NO].sum(1, keepdims=True) ** gam
    return group(a * np.pad(A, ((0, 0), (0, K - NO))) + (1 - a) * B)
fs = sorted(glob.glob(f"{D}/lu_*.npz")); Z = [np.load(f) for f in fs]; M = sum((J(f.replace(".npz", ".json.gz")) for f in fs), [])
Fb, Fi, Fa = (np.concatenate([z[k] for z in Z]).astype(np.float32) for k in "bia"); T = np.array([col.get(m["name"], -1) for m in M]); keep = T >= 0
lot = np.array([m["lot"] for m in M]); g = np.array([m["g"] for m in M]); SETS = collections.OrderedDict(
    reglage=lot == "reglage", banc=lot == "banc", banc_afrique=(lot == "banc") & (g == "afrique"), banc_courantes=(lot == "banc") & (g == "courantes"), banc_tirage=(lot == "banc") & (g == "tirage"), afr22=np.isin([m["name"] for m in M], []) , v2_recentes=(lot == "v2"))
from v2 import PLANTS
A22 = np.array([m["name"] in PLANTS and m["lot"] != "reglage" for m in M]); SETS["afr22"] = A22
def rank(P): p = P[np.arange(len(T)), np.maximum(T, 0)]; return np.where(keep, (P > p[:, None]).sum(1), 10 ** 6)
def line(tag, P, sel=None, sets=SETS):
    r = rank(P); out = {}
    for s, q in sets.items():
        q = q if sel is None else q & sel
        if q.sum(): out[s] = (round(100 * float((r[q] == 0).mean()), 1), round(100 * float((r[q] < 5).mean()), 1), int(q.sum()))
    print(f"{tag:34s}", " ".join(f"{s}:{a}/{b}({n})" for s, (a, b, n) in out.items()), flush=True); return r
print({k: int(v.sum()) for k, v in SETS.items()}, "hors modèle", int((~keep).sum()))
R, B = SETS["reglage"], SETS["banc"]; V = "centre miroir zoom76 zoom50 bord1 bord2 entiere".split()
base = mix(Fi[:, 0]); line("ACTUEL (essai, 1 cadrage)", base)

# ---------------- A. BioCLIP 2 sans apprentissage, limité à notre liste
rows = json.load(open(f"{D}/textes.json")); z = np.load(f"{D}/textes.npz")["z"].astype(np.float32); rc = np.array([col.get(a, -1) for a, _, _ in rows]); ok = rc >= 0
first = np.array([a == n for a, n, _ in rows])
def zs(z, only_acc=False):
    S = Fb @ z.T; P = np.full((len(S), K), -9., np.float32)
    for j in np.where(ok & (first if only_acc else True))[0]: P[:, rc[j]] = np.maximum(P[:, rc[j]], S[:, j])
    return P
nz = lambda x: x / np.linalg.norm(x, axis=-1, keepdims=True); ZS = {}
for t, nm in enumerate(("a photo of X", "X", "famille X")): ZS[nm] = zs(z[t]); line("BioCLIP2 noms, " + nm, ZS[nm])
ZS["moyenne"] = zs(nz(z.mean(0))); line("BioCLIP2 noms, moyenne", ZS["moyenne"]); line("BioCLIP2 nom accepté seul", zs(nz(z.mean(0)), True))
if "geo" not in sys.argv[4:] and os.environ.get("SEUL_A"): sys.exit()

# ---------------- C1. cadrages : choix sur « reglage »
p = [mix(Fi[:, j]) for j in range(7)]
for j in range(7): line("cadrage " + V[j], p[j])
res = []
for r in range(2, 6):
    for c in itertools.combinations(range(7), r):
        if 0 not in c: continue
        q = rank(np.mean([p[j][R] for j in c], 0)) if False else None
        P = np.mean([p[j] for j in c], 0)[R]; t = T[R]; pt = P[np.arange(len(t)), np.maximum(t, 0)]; rk = np.where(t >= 0, (P > pt[:, None]).sum(1), 10 ** 6); res.append((round(100 * float((rk == 0).mean()), 2), round(100 * float((rk < 5).mean()), 2), c))
for x in sorted(res, key=lambda x: -x[0])[:6]: print("  réglage", x[:2], [V[j] for j in x[2]])
best = {r: max((x for x in res if len(x[2]) == r), key=lambda x: x[0])[2] for r in (2, 3, 4)}
for r, c in best.items(): line(f"cadrages {'+'.join(V[j] for j in c)}", np.mean([p[j] for j in c], 0))

# ---------------- C2. plusieurs photos de la même observation (mêmes observations comparées)
na = np.array([m["n_autres"] for m in M]); pa = [mix(Fa[:, j]) for j in range(3)]
for n in (1, 2, 3):
    s = na >= n; line(f"obs. à {n+1}+ photos : 1 photo", base, s); line(f"obs. à {n+1}+ photos : {n+1} photos", (base + sum(pa[:n])) / (n + 1), s)

# ---------------- C3. a priori géographique (zones WGSRPD niveau 3, indigène + introduit)
import shapely, shapely.geometry as sg
G = json.load(open(GEO))["features"]; geo = [sg.shape(f["geometry"]).buffer(0) for f in G]; code = [f["properties"]["LEVEL3_COD"] for f in G]; tree = shapely.STRtree(geo)
zone = []
for m in M:
    if m["lat"] is None: zone.append(None); continue
    pt = sg.Point(m["lon"], m["lat"]); h = tree.query(pt, predicate="within"); zone.append(code[int(h[0]) if len(h) else int(tree.nearest(pt))])
con = db("catalogue", "catalogue"); l2 = {c: a for c, a in con.execute("SELECT code, l2 FROM region")}; codes = sorted(l2); ci = {c: i for i, c in enumerate(codes)}
D3 = np.ones((K, len(codes)), np.float32); D2 = D3.copy(); nat = D3.copy(); sans = 0
for n, k in col.items():
    r = con.execute("SELECT native, introduced FROM species WHERE name = ?", (n,)).fetchone(); a = [set((x or "").split(",")) - {""} for x in (r or ("", ""))]
    if not (a[0] | a[1]): sans += 1; continue
    s = a[0] | a[1]; s2 = {l2.get(x) for x in s}
    D3[k] = [c in s for c in codes]; D2[k] = [l2[c] in s2 for c in codes]
print("sans répartition", sans, "zone inconnue", sum(x not in ci for x in zone)); zi = np.array([ci.get(x, -1) for x in zone]); A3 = np.where(zi[:, None] >= 0, D3[:, zi].T, 1); A2 = np.where(zi[:, None] >= 0, D2[:, zi].T, 1)
t = np.maximum(T, 0); 
for s, q in SETS.items(): q = q & keep; print("  bonne espèce connue de la zone", s, round(100 * float(A3[q, t[q]].mean()), 1), "| zone ou région voisine", round(100 * float(A2[q, t[q]].mean()), 1))
def geop(P, d3, d2): W_ = np.where(A3 > 0, 1, np.where(A2 > 0, d2, d3)); W_[:, NONE] = 1; Q = P * W_; return Q / Q.sum(1, keepdims=True)
res = []
for d3 in (.5, .3, .2, .1, .05, .02):
    for d2 in sorted({d3, min(1, d3 * 2), min(1, d3 * 4), 1.}):
        r = rank(geop(base, d3, d2))[R]; res.append((round(100 * float((r == 0).mean()), 2), round(100 * float((r < 5).mean()), 2), d3, d2))
for x in sorted(res, reverse=True)[:6]: print("  réglage", x)
d3, d2 = max(res)[2:]; Gp = geop(base, d3, d2); line(f"géographie {d3}/{d2}", Gp)
bad = keep & (A3[np.arange(len(T)), t] == 0) & (zi >= 0); line("  bonne espèce hors zone : sans géo", base, bad); line("  bonne espèce hors zone : avec géo", Gp, bad)
c = best[3]; tta = np.mean([p[j] for j in c], 0); line("cadrages + géographie", geop(tta, d3, d2))
def seuils(tag, P, s=.8):
    c = P[:, :NONE].max(1); h = P.argmax(1) == T
    print(tag, {k: (f">={s}", round(100 * float((c[q] >= s).mean()), 1), round(100 * float(h[q & (c >= s)].mean()), 1)) for k, q in SETS.items() if q.any()})
for tag, P in (("actuel", base), ("cadrages", tta), ("géo", Gp), ("cadrages+géo", geop(tta, d3, d2))): seuils(tag, P); seuils(tag, P, .5)

# ---------------- variantes retenues pour l'appli : a priori plus doux, mauvaise position, quatre cadrages
c4 = best[4]; t4 = np.mean([p[j] for j in c4], 0)
for d3, d2 in ((.3, 1.), (.2, .8), (.1, .4), (.05, .2)):
    Gp = geop(base, d3, d2); line(f"géographie {d3}/{d2}", Gp); line("  bonne espèce hors zone", Gp, bad); G4 = geop(t4, d3, d2); line("  avec 4 cadrages", G4); seuils("  avec 4 cadrages", G4)
    s3, s2 = A3, A2; r = np.random.default_rng(5).permutation(len(T)); A3, A2 = s3[r], s2[r]; line("  position fausse (tirée au sort)", geop(base, d3, d2)); A3, A2 = s3, s2
s = na >= 1; m2 = [mix(Fa[:, j]) for j in range(1)]; line("2 photos + géographie 0.1/0.4", geop((base + m2[0]) / 2, .1, .4), s)
rng = np.random.default_rng(1)
def ecart(tag, P, Q, q):   # intervalle à 95 % sur la différence de 1re place (tirage par auteur)
    by = np.array([m["by"] for m in M])[q]; d = (rank(P)[q] == 0).astype(float) - (rank(Q)[q] == 0); u, iv = np.unique(by, return_inverse=True); sd_, n_ = np.bincount(iv, d), np.bincount(iv); b = [(lambda j: sd_[j].sum() / n_[j].sum())(rng.integers(0, len(u), len(u))) for _ in range(1000)]
    print(f"écart {tag}: {100*d.mean():+.1f} [{100*np.quantile(b,.025):+.1f} ; {100*np.quantile(b,.975):+.1f}]")
for s, q in SETS.items():
    ecart("4 cadrages / actuel, " + s, t4, base, q); ecart("géo 0.1/0.4 / actuel, " + s, geop(base, .1, .4), base, q); ecart("4 cadrages + géo / actuel, " + s, geop(t4, .1, .4), base, q); ecart("BioCLIP2 noms / actuel, " + s, ZS["a photo of X"], base, q)
