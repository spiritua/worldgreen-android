"""Filtre « plante / animal ou autre / champignon » : tête linéaire sur le tronc, apprise sur le lot de calage (auteurs hachés pairs).
Vecteurs : moyenne des cadrages. Seuils choisis par validation croisée par auteur. Écrit filtre.bin (3 x (poids 960 + biais), réels de 32 bits).
usage : filtre.py dossier_fiable dossier_modele grille.npy sortie.bin"""
import os, struct, sys
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "fiable_mesure.py")).read())
from sklearn.linear_model import LogisticRegression
def vues(X, M): carr = np.array([min(m["taille"]) > .95 * max(m["taille"]) for m in M]); d = np.where(carr[:, None], X[:, 4].astype(np.float32), X[:, 3].astype(np.float32)); return (X[:, 0].astype(np.float32) + X[:, 1] + X[:, 2] + d) / 4
def cls(M): return np.array([2 if m["g"] == "champignons" else 1 if m["lot"] == "sans" else 0 for m in M])
if __name__ == "__main__":
    X, M, cal = charge(); X, M = X[cal], [m for m, c in zip(M, cal) if c]; V = vues(X, M); C0 = X[:, 0].astype(np.float32); y = cls(M); fold = np.array([F.h("cv" + m["by"]) % 5 for m in M]); mu, sd = C0.mean(0), C0.std(0) + 1e-3; del X
    fit = lambda tr, c: LogisticRegression(C=c, max_iter=400).fit(np.concatenate([(C0[tr] - mu) / sd, (V[tr] - mu) / sd]), np.r_[y[tr], y[tr]])
    for c in (3e-4, 3e-3):
        P = np.zeros((len(y), 3))
        for k in range(5): P[fold == k] = fit(fold != k, c).predict_proba((V[fold == k] - mu) / sd)
        for t in (.3, .5, .7, .9): q = 1 - P[:, 0] >= t; print(c, t, "non-plante détectée", round(100 * q[y == 1].mean(), 1), "champignon", round(100 * q[y == 2].mean(), 1), "plantes écartées à tort", round(100 * q[y == 0].mean(), 2), "| dit champignon, juste", round(100 * (P[q].argmax(1) == y[q]).mean(), 1), flush=True)
    m = fit(np.ones(len(y), bool), float(os.environ.get("WG_C", "3e-3"))); w = (m.coef_ / sd).astype("<f4"); b = (m.intercept_ - (m.coef_ / sd) @ mu).astype("<f4"); open(sys.argv[4], "wb").write(b"".join(w[i].tobytes() + b[i:i + 1].tobytes() for i in range(3))); print("écrit", os.path.getsize(sys.argv[4]))
