"""Avant / après par plante africaine et contrôle de non-régression. Réglages : aucun ici. Quatre lectures approchées (centre, miroir, plan serré, plan serré miroir : seules vues du lot africain) ;
le lot de calage est lu avec les quatre cadrages de l'appli. usage : v3_mesure.py dossier_calage modele_avant grille.npy modele_apres photos_afrique frequences.json.gz [cal]"""
import os, sys
_a = list(sys.argv); H0 = os.path.dirname(os.path.abspath(__file__)); code = open(os.path.join(H0, "fiable_mesure.py")).read()
def charger(mo): sys.argv = [_a[0], _a[1], mo, _a[3]]; g = {"__name__": "m", "__file__": os.path.join(H0, "fiable_mesure.py")}; exec(code, g); return g
A, B = charger(_a[2]), charger(_a[4]); AF = _a[5]; import collections, gzip, json, numpy as np
from niveaux import Espace, basse
E = Espace(_a[2], _a[6]); col, NONE, NO, FEW = A["col"], A["NONE"], A["NO"], A["FEW"]; J = A["J"]; f = lambda k, n: f"{k}/{n} ({100 * basse(int(k), int(n)):.0f})"
def lire(g, F): return np.mean([np.concatenate([g["heads"](F[a:a + 300, j].astype(np.float32))[0] for a in range(0, len(F), 300)]) for j in range(F.shape[1])], 0)
def rang(P, t): return (P[:, :NONE] > P[np.arange(len(t)), t][:, None]).sum(1)
from garde_usage import applique; F, M = np.load(f"{AF}/jeu/vec_afrique.npz")["f"], J(f"{AF}/jeu/vmeta_afrique.json.gz"); u0 = [m["usage"] for m in M]; applique(M)
for m, u in zip(M, u0):
    if m["usage"] == "controle" and u == "apprendre": m["usage"] = "auteurs mis de côté"     # comptés à part : le contrôle d'origine reste le même
app = collections.Counter(m["name"] for m in M if m["usage"] == "apprendre")
for us in ("controle", "mesure", "auteurs mis de côté"):
    ix = [i for i, m in enumerate(M) if m["usage"] == us and m["name"] in col]; t = np.array([col[M[i]["name"]] for i in ix]); n = np.array([M[i]["name"] for i in ix]); ra, rb = (rang(lire(g, F[ix]), t) for g in (A, B)); print(f"== {us} : plante | photos ajoutées | avant 1re, 5 premières | après 1re, 5 premières (borne basse)")
    for s in sorted(set(n)) + [None]: q = n == s if s else n == n; k = int(q.sum()); print(f"{s or 'TOUTES':28s} {app[s] if s else sum(app.values()):4d} | {f((ra[q] < 1).sum(), k)} {f((ra[q] < 5).sum(), k)} | {f((rb[q] < 1).sum(), k)} {f((rb[q] < 5).sum(), k)}")
if "cal" in _a:
    for g in (A, B): g["FEW"] = FEW
    X, M, cal = A["charge"](); X, M = X[cal], [m for m, c in zip(M, cal) if c]; lot = np.array([m["lot"] for m in M]); T = np.array([col.get(m["name"], -1) if m["connu"] else -1 for m in M]); GI = {x: i for i, x in enumerate(E.genres)}; tg = np.array([GI.get((m["name"] or "").split(" ")[0], -2) if m["lot"] != "sans" else -3 for m in M]); pl = np.load("/tmp/ml/fia_cal_filtre.npy")[:, 0] > .5; afn = {m["name"] for m in J(f"{AF}/jeu/vmeta_afrique.json.gz")}; isa = np.array([m["name"] in afn for m in M]); aft = {col[x] for x in afn if x in col}
    for geo in (False, True):
        for nm, g in (("avant", A), ("après", B)):
            P, _ = g["analyse"](X, M, geo, 4); p, sp = P[:, :NONE].max(1).astype(float), P[:, :NONE].argmax(1); G = E.genre(P); G[:, GI["?"]] = 0; gn, gm = G.argmax(1), G.max(1); r = np.where(T >= 0, rang(P, np.maximum(T, 0)), 999); del P
            S = (p >= .98) & (E.risque[sp, 0] <= .5) & ~FEW[sp] & pl; Gr = ~S & (gm >= .95) & (E.gid[sp] == gn) & pl; ok, okg = (sp == T) & (T >= 0), gn == tg
            for z, q in (("connues", lot == "connu"), ("africaines du lot", (lot == "connu") & isa), ("tout-venant", lot == "venant")): x, y = S & q, Gr & q; print("position" if geo else "sans lieu", nm, f"{z:18s} n={q.sum()} 1re {100 * ok[q].mean():.2f} 5 premières {100 * (r[q] < 5).mean():.2f} | affirmé {100 * (x.sum() + y.sum()) / q.sum():.1f} % juste {f(ok[x].sum() + okg[y].sum(), x.sum() + y.sum())} = {100 * (ok[x].sum() + okg[y].sum()) / max(1, x.sum() + y.sum()):.2f}", flush=True)
            print("    réponses fausses qui proposent une plante africaine du lot :", int((np.isin(sp, list(aft)) & ~ok & (lot != "sans")).sum()), "dont score >= 0,5 :", int((np.isin(sp, list(aft)) & ~ok & (p >= .5)).sum()))
