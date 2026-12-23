"""Étape A (2) : tête linéaire, moyennes et plus proches voisins sur les vecteurs de BioCLIP 2 ; réglages choisis sur « reglage », banc lu ensuite.
usage : prof_tete.py dossier_vecteurs dossier_modele level3.geojson dossier_lots [libre]"""
import os, sys
os.environ["SEUL_A"] = "1"
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "prof_mesure.py")).read().split("# ---------------- C1.")[0].replace('if "geo" not in sys.argv[4:] and os.environ.get("SEUL_A"): sys.exit()', "")
exec(src)
import glob
from v2 import FREE
Tt = sorted(glob.glob(f"{sys.argv[4]}/t_*.npz")); X = np.concatenate([np.load(f)["b"] for f in Tt]).astype(np.float32); Mt = sum((J(f.replace(".npz", ".json.gz")) for f in Tt), [])
y = np.array([col.get(m["name"], -1) for m in Mt]); s = y >= 0
if "libre" in sys.argv[5:]: s &= np.array([m["lic"] in FREE for m in Mt])
X, y = nz(X[s]), y[s]; Q = nz(Fb); cn = np.bincount(y, minlength=K); print("photos apprises", len(X), "espèces", int((cn > 0).sum()), "médiane par espèce", int(np.median(cn[cn > 0])))
rg = lambda P: (lambda r: (round(100 * float((r[R] == 0).mean()), 2), round(100 * float((r[R] < 5).mean()), 2)))(rank(P))
P0 = np.zeros((K, 768), np.float32); np.add.at(P0, y, X); proto = nz(P0 + 1e-9); proto[cn == 0] = 0; pr = Q @ proto.T; pr[:, cn == 0] = -9; line("BioCLIP2 moyenne par espèce", pr)
ix20, v20 = [], []
for q in np.array_split(Q, 30):
    S = q @ X.T; i = np.argpartition(-S, 20, 1)[:, :20]; v = np.take_along_axis(S, i, 1); o = np.argsort(-v, 1); ix20.append(np.take_along_axis(i, o, 1)); v20.append(np.take_along_axis(v, o, 1)); del S
ix20, v20 = np.concatenate(ix20), np.concatenate(v20); best_k = None
for k in (5, 10, 20):
    for tau in (.02, .05, .1):
        P = 1e-6 * pr; w = np.exp((v20[:, :k] - 1) / tau)
        for j in range(k): P[np.arange(len(Q)), y[ix20[:, j]]] += w[:, j]
        a = rg(P)
        if best_k is None or a > best_k[0]: best_k = (a, k, tau, P)
print("voisins réglage", best_k[:3]); line("BioCLIP2 plus proches voisins", best_k[3])
tx = ZS["a photo of X"]
def tete(lr, cw, ep, scale, noise=.0, seed=0):
    r = np.random.default_rng(seed); n = len(X); W = scale * proto.T.copy(); b = np.zeros(K, np.float32); w = (1 / np.maximum(cn, 1) ** cw)[y].astype(np.float32); m = [np.zeros_like(W), np.zeros_like(b)]; v = [np.zeros_like(W), np.zeros_like(b)]; t = 0; TT = ep * (n // 256 + 1)
    b[cn == 0] = -1e3
    for _ in range(ep):
        for j in np.array_split(r.permutation(n), n // 256 + 1):
            x = X[j] + noise * r.standard_normal((len(j), 768), np.float32) / 28; g = sm(x @ W + b); g[np.arange(len(j)), y[j]] -= 1; g *= (w[j] / w[j].sum())[:, None]; t += 1; l = lr * .5 * (1 + np.cos(np.pi * t / TT))
            for q, (G, P) in enumerate(((x.T @ g, W), (g.sum(0), b))):
                m[q] = .9 * m[q] + .1 * G; v[q] = .999 * v[q] + .001 * G * G; P -= l * m[q] / (1 - .9 ** t) / (np.sqrt(v[q] / (1 - .999 ** t)) + 1e-8)
    return W, b
bt = None
for lr, cw, ep, sc, no in ((.02, .5, 6, 30, .5), (.05, .5, 6, 30, .5), (.02, .75, 6, 30, .5)):
    W, b = tete(lr, cw, ep, sc, no); Pt = sm(Q @ W + b); a = rg(Pt); print("  tête réglage", (lr, cw, ep, sc, no), a, flush=True)
    if bt is None or a > bt[0]: bt = (a, (lr, cw, ep, sc, no), Pt)
line("BioCLIP2 + tête", bt[2])
be = None
for wz in (0, .25, .5, 1):
    for wp in (0, .5, 1):
        P = np.log(bt[2] + 1e-9) + wz * 100 * tx * .3 + wp * 10 * np.where(pr > -5, pr, -1); a = rg(P)
        if be is None or a > be[0]: be = (a, wz, wp, P)
print("mélange réglage", be[:3]); line("BioCLIP2 tête + noms + moyennes", be[3])
line("(rappel) ACTUEL essai", mix(Fi[:, 0]))
nm = np.array([m["name"] for m in M]); ra, rb, rz = rank(mix(Fi[:, 0])), rank(be[3]), rank(ZS["a photo of X"])
for sp in PLANTS:
    q = (nm == sp) & A22; n = int(q.sum()); print(f"{sp:26s} n={n:3d}", *(f"{t} {100*(r[q]==0).mean():.0f}/{100*(r[q]<5).mean():.0f}" for t, r in (("actuel", ra), ("noms", rz), ("professeur", rb))) if n else "")
rng = np.random.default_rng(1); by = np.array([m["by"] for m in M])
for s_, q in SETS.items():
    d = (rb[q] == 0).astype(float) - (ra[q] == 0); u, iv = np.unique(by[q], return_inverse=True); a_, n_ = np.bincount(iv, d), np.bincount(iv); b_ = [(lambda j: a_[j].sum() / n_[j].sum())(rng.integers(0, len(u), len(u))) for _ in range(1000)]
    print(f"écart professeur / actuel, {s_}: {100*d.mean():+.1f} [{100*np.quantile(b_,.025):+.1f} ; {100*np.quantile(b_,.975):+.1f}]")
