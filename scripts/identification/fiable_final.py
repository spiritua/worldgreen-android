"""Mesure finale, réglages figés : « probable » = score >= 0,98, espèce non « peu sûre », filtre « pas une plante » < 0,5 ; liste = masse avant <= 0,91, 12 noms au plus.
usage : fiable_final.py <cal|final> fichiers fia_<lot>_{0,1}.npz, .json, _filtre.npy dans /tmp/ml"""
import os, sys
sys.argv = [sys.argv[0]] + ["x", os.environ["WG_MODELE"], os.environ["WG_GRILLE"]] + sys.argv[1:]
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "fiable_mesure.py")).read())
which = sys.argv[4]; R = "/tmp/ml/"; M = json.load(open(f"{R}fia_{which}.json")); N = np.load(f"{R}fia_{which}_filtre.npy"); lot = np.array([m["lot"] for m in M]); kn = np.array([bool(m["connu"]) for m in M]); v, c, s = lot == "venant", lot == "connu", lot == "sans"
import sqlite3
afz = {k for k, x in l2.items() if 20 <= x < 30}; nat = {n: set((a or "").split(",")) for n, a in sqlite3.connect(f"{W}/catalogue.db").execute("SELECT name, native FROM species")}
AFR = np.array([bool(n and nat.get(n, set()) & afz and not nat[n] - afz) for n in names]); by = np.array([m["by"] for m in M]); g = np.array([m["g"] for m in M]); np_ = 1 - N[:, 0]
def part(k, n): return f"{k}/{n} = {100 * k / max(n, 1):.2f} % (basse {100 * basse(int(k), int(n)):.2f})"
print("photos", {x: int((lot == x).sum()) for x in ("connu", "venant", "sans")}, "auteurs", len(set(by)))
print("filtre : animaux écartés", part((np_[g == "animaux"] >= .5).sum(), (g == "animaux").sum()), "| champignons", part((np_[g == "champignons"] >= .5).sum(), (g == "champignons").sum()), "| plantes écartées à tort", part((np_[~s] >= .5).sum(), (~s).sum()))
for geo in (0, 1):
    z = np.load(f"{R}fia_{which}_{geo}.npz"); T, top, r = z["T"], z["top"], z["rang"]; ok = (top[:, 0] == T) & (T >= 0); p = 1 / (1 + np.exp(-z["F"][:, 0].astype(float))); t1 = top[:, 0]; add = z["F"][:, 15] > 0
    prob = (p >= .98) & ~FEW[t1] & (np_ < .5); print("=== lieu", ["non pris en compte", "position"][geo])
    for n, q in (("espèces connues", c), ("  dont ajoutées à Iris", c & (T >= NO)), ("  dont propres à l'Afrique", c & AFR[np.maximum(T, 0)]), ("tout-venant", v), ("  tout-venant, espèces connues", v & kn), ("  tout-venant, Afrique", v & (g == "afrique")), ("  tout-venant, Europe", v & (g == "europe"))):
        a = q & prob; print(f"{n:32s} n={q.sum():5d} | 1re {100 * ok[q].mean():.1f} 5 premières {100 * (r[q] < 5).mean():.1f} | « probable » {100 * a.sum() / q.sum():.1f} % des photos, juste {part(ok[a].sum(), a.sum())}")
    a = s & prob; print("sans plante, dites « probable » :", a.sum(), "sur", s.sum(), "(avant filtre", int((s & (p >= .98)).sum()), ")")
    cum = np.cumsum(z["ptop"].astype(np.float64), 1); L = np.minimum((np.concatenate([np.zeros((len(p), 1)), cum[:, :-1]], 1) <= .91).sum(1), 12); h = r < L
    for n, q in (("connues, Iris", c & (T < NO)), ("connues, ajoutées", c & (T >= NO)), ("connues, propres à l'Afrique", c & AFR[np.maximum(T, 0)]), ("connues, toutes", c)): print(f"  liste {n:30s} contient la bonne {part(h[q].sum(), q.sum())}, longueur médiane {np.median(L[q]):.0f}, 90e centile {np.quantile(L[q], .9):.0f}")
    q = v & (p < .5); print("  score < 0,5 sur tout-venant : absentes de l'appli", part((~kn[q]).sum(), q.sum()), "; inconnues repérées", part((p[v & ~kn] < .5).sum(), (v & ~kn).sum()), "; connues alertées à tort", part((p[v & kn] < .5).sum(), (v & kn).sum()))
