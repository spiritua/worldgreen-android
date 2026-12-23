"""Vocabulaire élargi : mélange de la tête apprise (espèces connues) et des noms (toutes les autres), réglé et mesuré sur le CALAGE, par validation croisée par auteur.
  elargi.py <étage> <sorte>"""
import os, sys
et, so = sys.argv[1], sys.argv[2]; sys.argv = [sys.argv[0], "rien"]; exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "tete.py")).read().split('if __name__ == "__main__"')[0])
import sqlite3
from sklearn.linear_model import LogisticRegression
CAT = {i: n for i, n in sqlite3.connect(f"{W}/catalogue.db").execute("SELECT id, name FROM species")}; KNOWN = {i for i, n in CAT.items() if n in col}; NID = {n: i for i, n in CAT.items()}


def donnees(cal, fichier):
    M, Q4, Z = lots(cal); v = np.load(fichier); pos = {k: i for i, k in enumerate(v["id"].tolist())}; o = np.array([pos[m["id"]] for m in M]); sp, s = v["sp"][o], v["s"][o].astype(np.float32); s[np.isin(sp, list(KNOWN))] = -9
    return M, Q4, Z, sp, s, np.array([NID.get(m["name"], -1) for m in M])
GR = np.r_[np.zeros(25, int), np.ones(10, int), np.full(10, 2)]


def inconnues(sp, s, sens, d2, d3, geo):
    """Probabilités parmi les espèces hors tête : température des noms, puis lieu."""
    u = sens * s + (np.log(np.array([1, d2, d3]))[GR] if geo else 0); u[s < -1] = -1e4; P = sm(u); o = np.argsort(-P, 1); return np.take_along_axis(sp, o, 1), np.take_along_axis(P, o, 1), np.take_along_axis(s, o, 1)


def indices(P, Q4, N, u):
    a, b = np.sort(P[:, :NONE], 1)[:, :-3:-1].T, np.sort(np.where(mort, -9, N), 1)[:, ::-1]; t = P[:, :NONE].argmax(1); r = np.arange(len(P)); L = lambda x: np.log(np.clip(x, 1e-6, 1))
    su = u[2].max(1); pu = u[2][:, 0]; f = np.stack([b[:, 0], N[r, t], su, pu, b[:, 0] - pu, N[r, t] - pu, L(a[0]), L(1 - a[0]), L(Q4[r, t]), L(Q4.max(1)), L(u[1][:, 0]), b[:, 0] - b[:, 5]], 1); return f


def porte(f, y, w, C=1.):
    mu, sd = f.mean(0), f.std(0) + 1e-6; g = lambda x: (lambda z: np.concatenate([z, np.clip(z, -4, 4) ** 2], 1))((x - mu) / sd); m = LogisticRegression(C=C, max_iter=3000).fit(g(f), y, sample_weight=w); return m, mu, sd, lambda x: m.decision_function(g(x))


def melange(P, u, g):
    """Réponses triées : identifiants du catalogue et scores (15 premiers) ; g = logit « espèce connue »."""
    p = 1 / (1 + np.exp(-g))[:, None]; kid = np.array([NID.get(n, -2) if n else -2 for n in names]); ko = np.argsort(-P[:, :NONE], 1)[:, :12]; I_ = np.concatenate([kid[ko], u[0][:, :12]], 1); S_ = np.concatenate([p * np.take_along_axis(P, ko, 1), (1 - p) * u[1][:, :12]], 1); o = np.argsort(-S_, 1); return np.take_along_axis(I_, o, 1), np.take_along_axis(S_, o, 1)


if __name__ == "__main__":
    B = lire_bin(f"{P_}/tete.bin"); M, Q4, Z, sp, s, TI = donnees(True, f"{os.environ['WG_VEC']}/voc_cal_{et}_{so}.npz"); lot = np.array([m["lot"] for m in M]); T = cibles(M); c, vk, vu = lot == "connu", (lot == "venant") & (T >= 0), (lot == "venant") & (T < 0); pl = c | vk | vu; G = facteurs(M); N = Z @ textes().T; pli = np.array([F.h("cv" + m["by"]) % 5 for m in M]); KU = .742
    print(f"étage {et}, sorte {so} | connu {c.sum()}, tout-venant connu {vk.sum()}, inconnu {vu.sum()} ; vraie espèce parmi les candidats retenus : %.1f" % (100 * (sp[vu] == TI[vu][:, None]).any(1).mean()))
    for geo in (0, 1):
        P = reponse(B, Z, Q4, G if geo else None); mieux = None
        for sens in (50, 80, 120):
            for d2, d3 in ((1, 1),) if not geo else ((.3, .1), (.1, .03), (.05, .01), (.02, .002)):
                u = inconnues(sp, s, sens, d2, d3, geo); a = (u[0][vu][:, 0] == TI[vu]).mean(); mieux = max(mieux or (0,), (a, sens, d2, d3))
        _, sens, d2, d3 = mieux; u = inconnues(sp, s, sens, d2, d3, geo); f = indices(P, Q4, N, u); r = rangs(P, T); base = [100 * (r[q] == 0).mean() for q in (c, vk)]
        print(f"{'position' if geo else 'sans lieu'} : espèces hors tête, entre elles : 1re {100 * mieux[0]:.1f} 5 prem. {100 * (u[0][vu][:, :5] == TI[vu][:, None]).any(1).mean():.1f} (réglage {mieux[1:]}) | tête seule : connu {base[0]:.1f}, tout-venant {100 * (1 - KU) * (r[vk] == 0).mean():.1f}")
        y = (T >= 0).astype(int); w = np.where(c, .5 * 3600 / c.sum(), np.where(vk, (1 - KU) * 2, KU * 2)); g = np.zeros(len(M))
        for k in range(5): q = pl & (pli != k); g[pli == k] = porte(f[q], y[q], w[q])[3](f[pli == k])
        for dec in (-1, 0, 1, 2, 3, 4, 5):
            I_, S_ = melange(P, u, g + dec); ok = I_ == TI[:, None]; a1 = lambda q: 100 * ok[q][:, 0].mean(); a5 = lambda q: 100 * ok[q][:, :5].any(1).mean(); v = lambda h: (1 - KU) * h(vk) + KU * h(vu); print(f"   décalage {dec:2d} | connu {a1(c):.1f}/{a5(c):.1f} | tout-venant {v(a1):.1f}/{v(a5):.1f} (connues {a1(vk):.1f}, inconnues {a1(vu):.1f}/{a5(vu):.1f})")
