"""Mesure finale des trois niveaux du modèle embarqué sur le troisième lot (« banc3 »), réglages figés : espèce si score >= 0,98, risque <= 0,5, espèce non « peu sûre » ;
sinon genre si somme du genre >= 0,95 ; rien si le filtre écarte la photo. À lire une fois.
usage : niveaux_final.py dossier_banc3 dossier_modele grille.npy dossier_calage frequences.json.gz filtre.bin [tout-venant seulement si « v »]"""
import os, sys
H0 = os.path.dirname(os.path.abspath(__file__)); exec(open(os.path.join(H0, "fiable_mesure.py")).read())
from niveaux import Espace, L1
E = Espace(MO, sys.argv[5]); GI = {x: i for i, x in enumerate(E.genres)}; vus = {m["by"] for f in glob.glob(f"{sys.argv[4]}/fl_[0-3].json.gz") for m in J(f)}
X, M, _ = charge(); k = np.array([m["by"] not in vus or m["lot"] == "afr22" for m in M]); X, M = X[k], [m for m, q in zip(M, k) if q]; print("photos", len(M), "écartées (auteurs déjà vus)", int((~k).sum()), collections.Counter((m["lot"], m["connu"]) for m in M), "espèces connues", len({m["name"] for m in M if m["connu"]}))
lot = np.array([m["lot"] for m in M]); kn = np.array([bool(m["connu"]) for m in M]); g = np.array([m["g"] for m in M]); T = np.array([col.get(m["name"], -1) if m["connu"] else -1 for m in M]); tg = np.array([GI.get((m["name"] or "").split(" ")[0], -2) if m["lot"] != "sans" else -3 for m in M])
carr = np.array([min(m["taille"]) > .95 * max(m["taille"]) for m in M]); V = (X[:, 0].astype(np.float32) + X[:, 1] + X[:, 2] + np.where(carr[:, None], X[:, 4], X[:, 3])) / 4; w = np.frombuffer(open(sys.argv[6], "rb").read(), "<f4").reshape(3, 961); pl = sm(V @ w[:, :960].T + w[:, 960])[:, 0] > .5; del V
def f(k, n): return f"{k}/{n} = {100 * k / max(n, 1):.2f} % (basse {100 * basse(int(k), int(n)):.1f})"
for geo in (0, 1):
    P, _ = analyse(X, M, bool(geo), 4); p, sp = P[:, :NONE].max(1).astype(float), P[:, :NONE].argmax(1); G = E.genre(P); G[:, GI["?"]] = 0; gn, gm = G.argmax(1), G.max(1); ter = np.zeros(len(M), int); pt = np.where(T >= 0, P[np.arange(len(T)), np.maximum(T, 0)], 9); r5 = (P[:, :NONE] > pt[:, None]).sum(1) < 5; del P
    if geo:
        for i, m in enumerate(M):
            z = [E.cont.index(L1.get(l2[cs[q]] // 10, "monde")) for q in zones(m)]
            if z: ter[i] = max(set(z), key=z.count)
    ok, okg = (sp == T) & (T >= 0), gn == tg; S = (p >= .98) & (E.risque[sp, ter] <= .5) & ~FEW[sp] & pl; Gr = ~S & (gm >= .95) & (E.gid[sp] == gn) & pl; print("=== lieu", ["non pris en compte", "position"][geo])
    for n, q in (("espèces connues", lot == "connu"), ("22 plantes africaines", lot == "afr22"), ("tout-venant", lot == "venant"), ("  tout-venant, connues", (lot == "venant") & kn), ("  tout-venant, Afrique", (lot == "venant") & (g == "afrique"))):
        a, b = S & q, Gr & q; ko, t = ok[a].sum() + okg[b].sum(), a.sum() + b.sum(); print(f"{n:24s} n={q.sum()} | 1re {100 * ok[q].mean():.1f} 5 premières {100 * (r5 & (T >= 0))[q].mean():.1f} genre {100 * okg[q].mean():.1f} | espèce affirmée {100 * a.sum() / q.sum():.1f} % : {f(ok[a].sum(), a.sum())} | genre {100 * b.sum() / q.sum():.1f} % : {f(okg[b].sum(), b.sum())} | en tout {100 * t / q.sum():.1f} % : {f(ko, t)}")
    s = lot == "sans"; print("sans plante : affirmées", int(((S | Gr) & s).sum()), "sur", int(s.sum()), "; écartées par le filtre", f((~pl & s).sum(), s.sum()), "; plantes écartées à tort", f((~pl & ~s).sum(), (~s).sum()))
