"""Fiabilité : décider quand dire « probable », quelle liste montrer, et reconnaître l'inconnu.
Tout est choisi sur le lot de calage (auteurs hachés pairs) ; le lot final (impairs) n'est lu que par --final.
usage : fiable_mesure.py dossier_fiable dossier_modele dossier_grille [--final]"""
import collections, glob, gzip, json, os, struct, sys
import numpy as np
import features as F
from common import W
from v2 import PLANTS
D, MO = sys.argv[1:3]; FINAL = "--final" in sys.argv; J = lambda f: json.load(gzip.open(f, "rt")); A = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app/src/main/assets/identification")
A = os.environ.get("WG_ID_ASSETS", A)
C = json.load(open(f"{MO}/classes.json")); acc, new = C["accepted"], C["new"]; NO = len(acc); K = NO + len(new) + 1; NONE = K - 1; col = {}
for i, a in enumerate(acc):
    if a: col.setdefault(a, i)
for i, n in enumerate(new): col[n] = NO + i
raw = open(f"{MO}/assets/tetes.bin", "rb").read(); pos = 12; lam, gam = struct.unpack_from("<ff", raw, 4); H = []
for _ in range(3):
    n, d = struct.unpack_from("<ii", raw, pos); pos += 8; sc = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n; b = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n
    H.append((np.frombuffer(raw, np.int8, n * d, pos).reshape(n, d).astype(np.float32) * sc[:, None], b)); pos += n * d
dup = [(i, col[x]) for i, x in enumerate(acc) if x and col[x] != i]
def sm(z): z = np.exp(z - z.max(1, keepdims=True)); return z / z.sum(1, keepdims=True)
def group(P):
    for i, j in dup: P[:, j] += P[:, i]; P[:, i] = 0
    return P
def lse(z): m = z.max(1); return m + np.log(np.exp(z - m[:, None]).sum(1))
def heads(f):
    a, b = f @ H[0][0].T + H[0][1], f @ H[1][0].T + H[1][1]; I, Jp = sm(a), sm(b); w = lam * Jp[:, :NO].sum(1, keepdims=True) ** gam
    return group(w * np.pad(I, ((0, 0), (0, K - NO))) + (1 - w) * Jp), group(np.pad(I, ((0, 0), (0, K - NO)))), group(Jp.copy()), lse(a), lse(b[:, :NONE])
# lieu
Z_ = {l.split("\t")[0]: l.rstrip("\n").split("\t")[1:] for l in open(f"{A}/zones.tsv")}; l2 = {l.split()[0]: int(l.split()[1]) for l in open(f"{A}/regions.tsv")}; cs = sorted(l2)
g3 = np.load(sys.argv[3]); names = [None] * K
for n, i in col.items(): names[i] = n
cu = np.array([n in Z_ and Z_[n][0] == "c" for n in names]); IN = np.ones((K, len(cs)), bool); R2 = np.array([l2[c] for c in cs]); NE = IN.copy()
for i, n in enumerate(names):
    if n in Z_: s = set(Z_[n][1].split()); IN[i] = [c in s for c in cs]; NE[i] = np.isin(R2, list({l2[c] for c in s}))
def zones(m):
    if m.get("lat") is None: return []
    y = min(int((90 - m["lat"]) * 4), 719); x = int((m["lon"] + 180) * 4) % 1440; q = {int(g3[a, (x + b) % 1440]) for a in range(max(0, y - 1), min(720, y + 2)) for b in (-1, 0, 1)} - {0}; return [k - 1 for k in q]
few = {l.split("\t")[0] for l in open(f"{A}/plantes.tsv") if l.rstrip("\n").endswith("\t?")}; FEW = np.array([n in few for n in names])
ntr = collections.Counter(l.split("\t")[0] for l in gzip.open(f"{MO}/attributions.tsv.gz", "rt")); NT = np.log1p(np.array([ntr[n] if n else 0 for n in names]))
NAMES = "lp1 marge entropie rien accord pmin iris tete ener_i ener_j ecart hors voisin cult ntrain ajoutee dedans".split()


def analyse(X, M, geo, views):
    """Par photo : probabilités moyennes (cadrages, puis lieu) et indices de confiance."""
    out, feat = [], []
    for s in range(0, len(X), 200):
        x = X[s:s + 200].astype(np.float32); n = len(x); V = [heads(x[:, j]) for j in range(5)]; carr = np.array([min(m["taille"]) > .95 * max(m["taille"]) for m in M[s:s + 200]])
        def moy(k):
            last = np.where(carr[:, None] if V[0][k].ndim == 2 else carr, V[4][k], V[3][k]); return [V[0][k], V[1][k], V[2][k], last][:views]
        Pv = moy(0); P = np.mean(Pv, 0); I, Jp = np.mean(moy(1), 0), np.mean(moy(2), 0); ei, ej = np.mean(moy(3), 0), np.mean(moy(4), 0); fit = np.zeros((n, 2)); inn = np.zeros(n)
        if geo:
            for i, m in enumerate(M[s:s + 200]):
                z = zones(m)
                if z: a, b = IN[:, z].any(1), NE[:, z].any(1); w = np.where(a, 1, np.where(b, np.where(cu, .8, .4), np.where(cu, .3, .1))); w[NONE] = 1; q = P[i] * w; P[i] = q / q.sum(); t = q[:NONE].argmax(); fit[i] = (not a[t] and not b[t], not a[t] and b[t]); inn[i] = a[t]
        o = np.sort(P[:, :NONE], 1)[:, ::-1]; t = P[:, :NONE].argmax(1); r = np.arange(n); pv = np.stack([p[r, t] for p in Pv], 1); at = np.stack([p[:, :NONE].argmax(1) == t for p in Pv], 1).mean(1); L = lambda p: np.log(np.clip(p, 1e-6, 1)); PI = I[r, t]
        feat.append(np.stack([L(o[:, 0]) - L(1 - o[:, 0]), L(o[:, 0]) - L(o[:, 1]), -(P * L(P)).sum(1), L(P[:, NONE]), at, L(pv.min(1)), np.where(t < NO, L(PI), 0), L(Jp[r, t]), ei, ej, np.abs(L(np.where(t < NO, PI, Jp[r, t])) - L(Jp[r, t])), fit[:, 0], fit[:, 1], cu[t], NT[t], t >= NO, inn], 1).astype(np.float32)); out.append(P.astype(np.float16))
    return np.concatenate(out), np.concatenate(feat)


from math import comb
def basse(k, n, conf=.95):
    """Borne basse (Clopper-Pearson, unilatérale 97,5 % = intervalle à 95 %)."""
    if n == 0: return 0.
    from scipy.stats import beta
    return float(beta.ppf((1 - conf) / 2, k, n - k + 1)) if k else 0.


def charge():
    X, M = [], []
    for f in sorted(glob.glob(f"{D}/fv_*.json.gz")): m = J(f); X.append(np.load(f.replace(".json.gz", ".npz"))["f"]); M += m
    X = np.concatenate(X); pair = np.array([F.h("cal" + m["by"]) % 2 == 0 for m in M]); return X, M, pair


def modele(Xf, y, l2=1e-3, it=400):
    """Régression logistique (indices centrés-réduits, plus leurs carrés) : probabilité que la première réponse soit juste."""
    mu, sd = Xf.mean(0), Xf.std(0) + 1e-6; g = lambda f: (lambda z: np.concatenate([z, z * z, np.ones((len(z), 1))], 1))(np.clip((f - mu) / sd, -6, 6)); Z = g(Xf); w = np.zeros(Z.shape[1])
    for _ in range(40):
        p = 1 / (1 + np.exp(-Z @ w)); r = l2 * len(Z) * np.ones(len(w)); r[-1] = 0; G = Z.T @ (p - y) + r * w; Hs = (Z * (p * (1 - p))[:, None]).T @ Z + np.diag(r + 1e-9); s = np.linalg.solve(Hs, G); w -= s
        if np.abs(s).max() < 1e-6: break
    return dict(mu=mu, sd=sd, w=w), lambda f: 1 / (1 + np.exp(-g(f) @ w))


def seuil(score, ok, cible=.99, mini=150):
    """Plus grande part de photos dont la borne basse à 95 % dépasse la cible."""
    o = np.argsort(-score, kind="stable"); c = np.cumsum(ok[o]); n = np.arange(1, len(o) + 1); best = (np.inf, 0, 0, 0)
    for k in range(mini - 1, len(o), 10):
        if c[k] / n[k] >= cible and basse(int(c[k]), int(n[k])) >= cible: best = (float(score[o[k]]), int(n[k]), int(c[k]), n[k] / len(o))
    return best
