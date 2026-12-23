"""Tête du mode précision : apprise sur les vecteurs de BioCLIP 2, réglée sur le lot de calage (vecteurs du fichier embarqué),
mesurée une fois sur le banc neuf de la branche camera-ml. Écrit tete.bin (lu par domain/Precision.kt).
  tete.py apprendre              tête linéaire (photos d'apprentissage de la version 2), initialisée par les vecteurs des noms
  tete.py regler                 poids des noms, part du modèle embarqué, température, seuil « probable », filtre ; écrit tete.bin et reglages.json
  tete.py final                  lecture du banc neuf avec tete.bin, réglages figés
Dossiers : WG_R (prof/, t/, mo/), WG_FIA (listes et vecteurs de camera-ml-fiable), WG_VEC (branche precision-vec), WG_GRILLE, WG_ID_ASSETS, WG_P (sorties)."""
import collections, glob, gzip, json, os, struct, sys
import numpy as np
P_ = os.environ["WG_P"]; D = os.environ["WG_R"]; quoi = sys.argv[1]
nz = lambda x: x / np.linalg.norm(x, axis=-1, keepdims=True)
sys.argv = [sys.argv[0], os.environ["WG_FIA"], f"{D}/mo", os.environ["WG_GRILLE"]]
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "fiable_mesure.py")).read(); exec(src); D = os.environ["WG_R"]
used = np.array(sorted(set(col.values()))); mort = ~np.isin(np.arange(K), used); mort_t = mort.copy(); J_ = lambda f: json.load(gzip.open(f, "rt"))


def textes():
    rows = json.load(open(f"{D}/prof/textes.json")); tz = np.load(f"{D}/prof/textes.npz")["z"][0].astype(np.float32); W = np.zeros((K, tz.shape[1]), np.float32)
    for j, (a, n, _) in enumerate(rows):
        if a == n and a in col: W[col[a]] = tz[j]
    return W


def apprendre(ep=12, ls=.1, scale=30., lr=.02, noise=.5, seed=0):
    import torch, torch.nn.functional as Fn
    F_ = sorted(glob.glob(f"{D}/t/t_*.npz")); X = np.concatenate([np.load(f)["b"] for f in F_]).astype(np.float32); Mt = sum((J_(f.replace(".npz", ".json.gz")) for f in F_), []); y = np.array([col.get(m["name"], -1) for m in Mt]); s = y >= 0; X, y = nz(X[s]), y[s]
    torch.manual_seed(seed); torch.set_num_threads(os.cpu_count()); X, y = torch.tensor(X), torch.tensor(y); n = len(X); W = torch.nn.Parameter(torch.tensor(scale * textes().T.copy())); b = torch.nn.Parameter(torch.zeros(K)); d = torch.tensor(mort)
    w = (1 / torch.bincount(y, minlength=K).float().clamp_min(1) ** .5)[y]; opt = torch.optim.Adam([W, b], lr=lr); sch = torch.optim.lr_scheduler.CosineAnnealingLR(opt, ep * (n // 256 + 1))
    for e in range(ep):
        for j in torch.randperm(n).split(256):
            lp = Fn.log_softmax(((X[j] + noise * torch.randn(len(j), 768) / 28) @ W + b).masked_fill(d, -1e3), 1); l = -(1 - ls) * lp[torch.arange(len(j)), y[j]] - ls * lp[:, ~d].mean(1); l = (l * w[j]).sum() / w[j].sum(); opt.zero_grad(); l.backward(); opt.step(); sch.step()
    np.savez(f"{P_}/tete.npz", W=W.detach().numpy().T, b=b.detach().numpy()); print("photos", n, "espèces", len(set(y.tolist())))


def lots(cal):
    """Photos du calage ou du banc neuf : vecteurs du grand modèle, réponse du modèle embarqué (4 cadrages), métadonnées."""
    V = {}
    for f in sorted(glob.glob(f"{os.environ['WG_VEC']}/v_*.npz")): z = np.load(f); V.update(zip(z["id"].tolist(), z["b"]))
    M, Q4, Z = [], [], []
    for f in sorted(glob.glob(f"{D_FIA}/fv_*.json.gz")):
        m = J_(f); X = np.load(f.replace(".json.gz", ".npz"))["f"]; i = [k for k, a in enumerate(m) if (F.h("cal" + a["by"]) % 2 == 0) == cal and a["id"] in V]
        for s in range(0, len(i), 200):
            k = i[s:s + 200]; x = X[k].astype(np.float32); c = np.array([min(m[a]["taille"]) > .95 * max(m[a]["taille"]) for a in k])[:, None]; h = [heads(x[:, j])[0] for j in range(5)]; Q4.append(((h[0] + h[1] + h[2] + np.where(c, h[4], h[3])) / 4).astype(np.float32))
        M += [m[a] for a in i]; Z += [V[m[a]["id"]] for a in i]
    return M, np.concatenate(Q4), np.stack(Z).astype(np.float32)
D_FIA = os.environ["WG_FIA"]


def facteurs(M):
    G = np.ones((len(M), K), np.float32)
    for i, m in enumerate(M):
        z = zones(m)
        if z: a, b = IN[:, z].any(1), NE[:, z].any(1); G[i] = np.where(a, 1, np.where(b, np.where(cu, .8, .4), np.where(cu, .3, .1))); G[i, NONE] = 1
    return G


def lire_bin(f):
    r = open(f, "rb").read(); assert r[:4] == b"WGP1"; n, d, share, t, lik = struct.unpack_from("<iifff", r, 4); p = 24; sc = np.frombuffer(r, "<f4", n, p); p += 4 * n; b = np.frombuffer(r, "<f4", n, p); p += 4 * n
    w = np.frombuffer(r, np.int8, n * d, p).reshape(n, d); p += n * d; fl = np.frombuffer(r, "<f4", 3 * (d + 1), p).reshape(3, d + 1); assert p + 12 * (d + 1) == len(r)
    return dict(W=w.astype(np.float32) * sc[:, None], b=b, share=share, T=t, likely=lik, filtre=fl)


def reponse(B, Z, Q4, G=None):
    P = sm((Z @ B["W"].T + B["b"] + B["share"] * np.log(Q4 + 1e-4)) / B["T"])
    if G is not None: P = P * G; P /= P.sum(1, keepdims=True)
    return P


def rangs(P, T): return (P > P[np.arange(len(T)), np.maximum(T, 0)][:, None]).sum(1)
def cibles(M): return np.array([col.get(m["name"], -1) if m["connu"] else -1 for m in M])


def regler():
    from sklearn.linear_model import LogisticRegression
    M, Q4, Z = lots(True); T = cibles(M); lot = np.array([m["lot"] for m in M]); c = lot == "connu"; k = T >= 0; print("calage", collections.Counter(lot), "| modèle embarqué seul, 1re place", round(100 * (rangs(Q4, T)[c] == 0).mean(), 2)); G = facteurs(M); t = np.load(f"{P_}/tete.npz"); TX = textes(); A = Z @ t["W"].T + t["b"]; N = Z @ TX.T; L4 = np.log(Q4 + 1e-4); A[:, mort] = -1e3
    best = None
    for w in (0, 30, 45, 60, 75, 90, 120):
        for s in (0, .15, .3, .5, .8, 1.2):
            S = A + w * N + s * L4; S -= S.max(1, keepdims=True)
            for tt in (1, 1.5, 2, 2.5, 3, 4, 5):   # température : vraisemblance ; lieu appliqué après, comme dans l'appli
                P = sm(S[k] / tt); Pg = P * G[k]; Pg /= Pg.sum(1, keepdims=True); i = np.arange(k.sum()); nll = -np.log(np.clip(P[i, T[k]], 1e-7, 1)).mean() - np.log(np.clip(Pg[i, T[k]], 1e-7, 1)).mean(); a, g = 100 * (rangs(P, T[k]) == 0).mean(), 100 * (rangs(Pg, T[k]) == 0).mean()
                if tt == 1: base = a
                r = (round((a + g) / 2, 3), w, s, tt, round(float(nll) / 2, 4), round(a, 2), round(g, 2)); cand = cands.setdefault((w, s), []); cand.append(r)
            print(w, s, "sans lieu", round(base, 2), "| températures", [(x[3], x[4], x[6]) for x in cands[w, s]], flush=True)
    def cle(ws): m = min(cands[ws], key=lambda x: x[4]); return m
    ch = max((cle(ws) for ws in cands), key=lambda r: r[0]); print("choix (1re place moyenne avec et sans lieu, à la température la plus vraisemblable) :", ch); _, w, s, tt = ch[:4]
    fin = min(np.arange(max(.5, tt - 1), tt + 1.01, .1), key=lambda x: float(-np.log(np.clip(sm((A[k] + w * N[k] + s * L4[k]) / x)[np.arange(k.sum()), T[k]], 1e-7, 1)).mean())); print("température", round(float(fin), 2))
    W = t["W"] + w * TX; b = t["b"].copy(); W[mort] = 0; b[mort] = -1e3; sc = np.abs(W).max(1) / 127; sc[mort] = 1; q = np.clip(np.round(W / sc[:, None]), -127, 127).astype(np.int8)
    # filtre plante / animal ou autre / champignon, validé par auteur
    y = np.array([2 if m["g"] == "champignons" else 1 if m["lot"] == "sans" else 0 for m in M]); pli = np.array([F.h("cv" + m["by"]) % 5 for m in M]); mieux = None
    for C_ in (.3, 1, 3, 10, 30):
        p = np.zeros((len(y), 3))
        for j in range(5): p[pli == j] = LogisticRegression(C=C_, max_iter=2000).fit(Z[pli != j], y[pli != j]).predict_proba(Z[pli == j])
        ll = -np.log(np.clip(p[np.arange(len(y)), y], 1e-7, 1)).mean(); print("filtre C", C_, "perte", round(ll, 4), "| animaux écartés", round(100 * (1 - p[y == 1, 0] >= .5).mean(), 1), "champignons", round(100 * (1 - p[y == 2, 0] >= .5).mean(), 1), "plantes à tort", round(100 * (1 - p[y == 0, 0] >= .5).mean(), 2))
        if mieux is None or ll < mieux[0]: mieux = (ll, C_, p)
    fl = LogisticRegression(C=mieux[1], max_iter=2000).fit(Z, y); FL = np.concatenate([fl.coef_, fl.intercept_[:, None]], 1).astype("<f4"); np_ = 1 - mieux[2][:, 0]
    def ecrire(lik): open(f"{P_}/tete.bin", "wb").write(b"WGP1" + struct.pack("<iifff", K, Z.shape[1], s, float(fin), lik) + sc.astype("<f4").tobytes() + b.astype("<f4").tobytes() + q.tobytes() + FL.tobytes())
    ecrire(.98); B = lire_bin(f"{P_}/tete.bin"); lik = 0
    for nom, g in (("sans lieu", None), ("position", G)):
        P = reponse(B, Z, Q4, g); o = np.sort(P[:, :NONE], 1); t1 = P[:, :NONE].argmax(1); ok = (t1 == T) & k; q_ = c & ~FEW[t1] & (np_ < .5) & (o[:, -1] - o[:, -2] >= .25); x = seuil(o[q_, -1], ok[q_]); lik = max(lik, x[0]); print(nom, "1re place", round(100 * ok[c].mean(), 2), "| seuil « probable » 99 %", x)
        for v in (.5, .8, .9, .95): a = c & (o[:, -1] >= v); print("   score >=", v, round(100 * a[c].mean(), 1), "% des photos, juste", round(100 * ok[a].mean(), 2))
    lik = float(min(.999, np.ceil(lik * 1000) / 1000)); ecrire(lik); json.dump(dict(noms=w, part=s, temperature=float(fin), probable=lik, filtre_C=mieux[1], octets=os.path.getsize(f"{P_}/tete.bin")), open(f"{P_}/reglages.json", "w"), indent=1); print(open(f"{P_}/reglages.json").read())
cands = {}


def final():
    from v2 import PLANTS
    import sqlite3
    B = lire_bin(f"{P_}/tete.bin"); M, Q4, Z = lots(False); T = cibles(M); lot = np.array([m["lot"] for m in M]); kn = T >= 0; c, v, s = lot == "connu", lot == "venant", lot == "sans"; by = np.array([m["by"] for m in M]); g = np.array([m["g"] for m in M]); G = facteurs(M)
    afz = {k for k, x in l2.items() if 20 <= x < 30}; nat = {n: set((a or "").split(",")) for n, a in sqlite3.connect(f"{W}/catalogue.db").execute("SELECT name, native FROM species")}; AFR = np.array([bool(n and nat.get(n, set()) & afz and not nat[n] - afz) for n in names]); A22 = np.array([n in PLANTS for n in names]); cap = np.array([bool(m.get("captive")) for m in M])
    e = Z @ B["filtre"][:, :-1].T + B["filtre"][:, -1]; f = sm(e); np_ = 1 - f[:, 0]; print("photos", dict(collections.Counter(lot.tolist())), "auteurs", len(set(by.tolist())), "| tête", {x: round(float(B[x]), 3) for x in ("share", "T", "likely")})
    rng = np.random.default_rng(1)
    def ic(d, q): u, iv = np.unique(by[q], return_inverse=True); a_, n_ = np.bincount(iv, d[q]), np.bincount(iv); bb = [(lambda j: a_[j].sum() / n_[j].sum())(rng.integers(0, len(u), len(u))) for _ in range(1000)]; return "%.1f [%.1f ; %.1f]" % (100 * d[q].mean(), 100 * np.quantile(bb, .025), 100 * np.quantile(bb, .975))
    part = lambda a, n: f"{a}/{n} = {100 * a / max(n, 1):.2f} % (basse {100 * basse(int(a), int(n)):.2f})"
    print("filtre : animaux écartés", part((np_[g == "animaux"] >= .5).sum(), (g == "animaux").sum()), "| champignons", part((np_[g == "champignons"] >= .5).sum(), (g == "champignons").sum()), "| plantes écartées à tort", part((np_[~s] >= .5).sum(), (~s).sum()))
    ENS = (("espèces connues", c), ("  propres à l'Afrique", c & AFR[np.maximum(T, 0)]), ("  22 plantes africaines", c & A22[np.maximum(T, 0)]), ("  dont Iris", c & (T < NO)), ("  dont ajoutées", c & (T >= NO)), ("  cultivées", c & cap), ("tout-venant, connues", v & kn))
    for nom, geo in (("sans lieu", None), ("position", G)):
        P0 = Q4 if geo is None else Q4 * geo / (Q4 * geo).sum(1, keepdims=True); P = reponse(B, Z, Q4, geo); r0, r = rangs(P0, T), rangs(P, T); print("===", nom)
        for n, q in ENS: print(f"{n:26s} n={q.sum():5d} | embarqué {ic((r0 == 0).astype(float), q)} / {100 * (r0[q] < 5).mean():.1f} | précision {ic((r == 0).astype(float), q)} / {100 * (r[q] < 5).mean():.1f} | gain {ic((r == 0).astype(float) - (r0 == 0), q)}")
        ok = np.array([a / b for a, b in zip(np.bincount(T[c], r[c] == 0, K), np.maximum(np.bincount(T[c], minlength=K), 1))])[np.unique(T[c])]; print("  moyenne par espèce %.1f (%d espèces)" % (100 * ok.mean(), len(ok)))
        o = np.sort(P[:, :NONE], 1); t1 = P[:, :NONE].argmax(1); pr = (o[:, -1] >= B["likely"]) & (o[:, -1] - o[:, -2] >= .25) & ~FEW[t1] & (np_ < .5); j = (t1 == T) & kn
        for n, q in (("connues", c), ("tout-venant", v), ("tout-venant connues", v & kn), ("sans plante", s)): a = q & pr; print(f"  « probable » {n:20s} {100 * a.sum() / q.sum():.1f} % des photos, juste {part(int(j[a].sum()), int(a.sum()))}")
        a = c & (o[:, -1] >= .5) & ~pr; print("  « possible » connues : %.1f %% des photos, juste %.1f %%" % (100 * a.sum() / c.sum(), 100 * j[a].mean()))


if __name__ == "__main__": {"apprendre": apprendre, "regler": regler, "final": final}[quoi]()
