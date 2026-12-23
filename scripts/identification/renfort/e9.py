# BioCLIP 2.5 (ViT-H/14, noms seuls) : avec géographie, et mélangé au professeur BioCLIP 2 + tête. Réglages sur la moitié « réglage », lecture du banc (moitié relue : 1 768 photos).
import sys; sys.path.insert(0, "/home/claude/wg-renfort/scripts/identification")
from renfort_base import *
import glob
O = "/home/claude/wg-renfort/renfort_out"; idx = {m["id"]: i for i, m in enumerate(M)}; gz = np.load("w/geo.npz"); best = np.load("w/best.npy"); fin = np.load("w/final.npy"); geo_b = np.load("w/geo_best.npy")
X_, I_ = [], []
for l in ("banc", "reglage"): X_.append(np.load(f"{O}/b25_{l}_0.npz")["b"].astype(np.float32)); I_ += J(f"{O}/b25_{l}_0.json.gz")
q = nz(np.concatenate(X_)); ii = np.array([idx[k["id"]] for k in I_]); z = np.load(f"{O}/b25_textes.npz")["z"].astype(np.float32); S = q @ z.T; Zn = np.full((len(q), K), -9., np.float32)
for j in np.where(rc >= 0)[0]: Zn[:, rc[j]] = np.maximum(Zn[:, rc[j]], S[:, j])
t = T[ii]; r_ = R[ii]; b_ = B[ii]; A3, A2 = gz["A3"][ii], gz["A2"][ii]; aut = by[ii]
def rk(P): return (P > P[np.arange(len(t)), t][:, None]).sum(1)
def acc(P, s): r = rk(P); return round(100 * float((r[s] == 0).mean()), 2), round(100 * float((r[s] < 5).mean()), 2)
def geop(L, d3, d2): return L + np.log(np.where(A3 > 0, 1, np.where(A2 > 0, d2, d3)).astype(np.float32))
rng = np.random.default_rng(5)
def ci(d, s): u, iv = np.unique(aut[s], return_inverse=True); a_, n_ = np.bincount(iv, d[s]), np.bincount(iv); bb = [(lambda j: a_[j].sum() / n_[j].sum())(rng.integers(0, len(u), len(u))) for _ in range(2000)]; return 100 * d[s].mean(), 100 * np.quantile(bb, .025), 100 * np.quantile(bb, .975)
g = max(((acc(geop(s * Zn, d3, d2), r_), s, d3, d2) for s in (50, 100, 150) for d3 in (1, .3, .1, .05, .02) for d2 in sorted({d3, min(1, 2 * d3), 1.}))); print("ViT-H + géo, réglage", g); PG = geop(g[1] * Zn, g[2], g[3])
e = max(((acc(geo_b[ii] + w * 30 * Zn, r_), w) for w in (0, 1, 2, 4, 6, 8))); print("BioCLIP 2 (tête+noms+géo) + ViT-H noms, réglage", e); PE = geo_b[ii] + e[1] * 30 * Zn
e2 = max(((acc(fin[ii] + w * 30 * Zn, r_), w) for w in (0, 1, 2, 4, 6, 8))); print("idem + modèle actuel, réglage", e2); PE2 = fin[ii] + e2[1] * 30 * Zn
print("\nBANC (moitié, n=%d)" % b_.sum())
ok = lambda P: (rk(P) == 0).astype(float)
for tag, P in (("BioCLIP 2 noms seuls", zs(Q)[ii]), ("BioCLIP 2 tête+noms (B)", best[ii]), ("B + géo (F)", geo_b[ii]), ("F + actuel (H)", fin[ii]), ("ViT-H noms seuls", Zn), ("ViT-H noms + géo", PG), ("F + ViT-H noms", PE), ("H + ViT-H noms", PE2)):
    print(f"{tag:26s} {acc(P, b_)}  1re place %.1f [%.1f ; %.1f]" % ci(ok(P), b_), "| écart / F %+.1f [%+.1f ; %+.1f]" % ci(ok(P) - ok(geo_b[ii]), b_))
r = rk(PE2); Pp = sm(PE2 - PE2.max(1, keepdims=True)); print("H + ViT-H : 3 premières %.1f" % (100 * (r[b_] < 3).mean()))
