"""Renfort : chargement commun des vecteurs (BioCLIP 2, tronc Iris) et outils de mesure. Essais seulement.
Dossier de données (WG_R) : prof/ (branche camera-ml-prof), t/ (camera-ml-prof-t*), mo/ (camera-ml-v2-modele-essai)."""
import collections, glob, gzip, json, os, struct
import numpy as np
D = os.environ.get("WG_R", "/home/claude/wg-essai/data"); CACHE = os.environ.get("WG_RC", "/home/claude/wg-essai/w")
J = lambda f: json.load(gzip.open(f, "rt"))
nz = lambda x: x / np.linalg.norm(x, axis=-1, keepdims=True)
def sm(z): z = np.exp(z - z.max(1, keepdims=True)); return z / z.sum(1, keepdims=True)
C = json.load(open(f"{D}/mo/classes.json")); acc, new = C["accepted"], C["new"]; NO = len(acc); K = NO + len(new) + 1; NONE = K - 1; col = {}
for i, a in enumerate(acc):
    if a: col.setdefault(a, i)
for i, n in enumerate(new): col[n] = NO + i
used = np.array(sorted(set(col.values()))); cname = {k: n for n, k in col.items()}
# modèle actuel (têtes sur le tronc Iris)
raw = open(f"{D}/mo/assets/tetes.bin", "rb").read(); pos = 12; lam, gam = struct.unpack_from("<ff", raw, 4); H = []
for _ in range(3):
    n, d = struct.unpack_from("<ii", raw, pos); pos += 8; sc = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n; b = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n
    H.append((np.frombuffer(raw, np.int8, n * d, pos).reshape(n, d) * sc[:, None], b)); pos += n * d
def group(P):
    P = P.copy()
    for i, x in enumerate(acc):
        if x and col[x] != i: P[:, col[x]] += P[:, i]; P[:, i] = 0
    return P
def mix(f):
    f = f.astype(np.float32); A = sm(f @ H[0][0].T + H[0][1]); B = sm(f @ H[1][0].T + H[1][1]); a = lam * B[:, :NO].sum(1, keepdims=True) ** gam
    return group(a * np.pad(A, ((0, 0), (0, K - NO))) + (1 - a) * B)
# lots mesurés
fs = sorted(glob.glob(f"{D}/prof/lu_*.npz")); Z = [np.load(f) for f in fs]; M = sum((J(f.replace(".npz", ".json.gz")) for f in fs), [])
Fb, Fi, Fa = (np.concatenate([z[k] for z in Z]).astype(np.float32) for k in "bia"); Q = nz(Fb); T = np.array([col.get(m["name"], -1) for m in M]); assert (T >= 0).all()
lot = np.array([m["lot"] for m in M]); g = np.array([m["g"] for m in M]); by = np.array([m["by"] for m in M]); R, B = lot == "reglage", lot == "banc"
SETS = collections.OrderedDict(reglage=R, banc=B, banc_afrique=B & (g == "afrique"), banc_courantes=B & (g == "courantes"), banc_tirage=B & (g == "tirage"), v2=lot == "v2")
# noms, genres, familles
rows = json.load(open(f"{D}/prof/textes.json")); tz = np.load(f"{D}/prof/textes.npz")["z"].astype(np.float32); rc = np.array([col.get(a, -1) for a, _, _ in rows])
fam_of = {a: f for a, _, f in rows}; gen = np.array([cname.get(k, f"?{k}").split()[0].replace("×", "") for k in range(K)]); fam = np.array([fam_of.get(cname.get(k, ""), f"?{k}") for k in range(K)])
gid = np.unique(gen, return_inverse=True)[1]; fid = np.unique(fam, return_inverse=True)[1]
def zs(q, t=0):
    S = q @ tz[t].T; P = np.full((len(S), K), -9., np.float32)
    for j in np.where(rc >= 0)[0]: P[:, rc[j]] = np.maximum(P[:, rc[j]], S[:, j])
    return P
def txt_proto(t=0):   # un vecteur de nom par classe (nom accepté)
    W = np.zeros((K, tz.shape[2]), np.float32)
    for j, (a, n, _) in enumerate(rows):
        if rc[j] >= 0 and a == n: W[rc[j]] = tz[t, j]
    return W
# photos d'apprentissage (vecteurs du professeur)
def appris():
    Tt = sorted(glob.glob(f"{D}/t/t_*.npz")); X = np.concatenate([np.load(f)["b"] for f in Tt]).astype(np.float32); Mt = sum((J(f.replace(".npz", ".json.gz")) for f in Tt), [])
    y = np.array([col.get(m["name"], -1) for m in Mt]); s = y >= 0; return nz(X[s]), y[s], np.array([m["by"] or "?" for m in Mt])[s], [m for m, k in zip(Mt, s) if k]
def rank(P, t=None): t = T if t is None else t; p = P[np.arange(len(t)), t]; return (P > p[:, None]).sum(1)
def a15(P, q): r = rank(P[q], T[q]); return round(100 * float((r == 0).mean()), 2), round(100 * float((r < 5).mean()), 2)
def line(tag, P, sets=SETS):
    r = rank(P); print(f"{tag:38s}", " ".join(f"{s}:{100*(r[q]==0).mean():.1f}/{100*(r[q]<5).mean():.1f}" for s, q in sets.items()), flush=True); return r
_rng = np.random.default_rng(1)
def ecart(d, q, n=2000):
    """Moyenne de d sur q et intervalle à 95 % (tirage par auteur)."""
    u, iv = np.unique(by[q], return_inverse=True); a_, n_ = np.bincount(iv, d[q]), np.bincount(iv); b = [(lambda j: a_[j].sum() / n_[j].sum())(_rng.integers(0, len(u), len(u))) for _ in range(n)]
    return 100 * d[q].mean(), 100 * np.quantile(b, .025), 100 * np.quantile(b, .975)
def gain(tag, P, P0, sets=("banc",)):
    d = (rank(P) == 0).astype(float) - (rank(P0) == 0)
    for s in sets: m, lo, hi = ecart(d, SETS[s]); print(f"   écart {tag} [{s}] : {m:+.2f} [{lo:+.2f} ; {hi:+.2f}]", flush=True)
