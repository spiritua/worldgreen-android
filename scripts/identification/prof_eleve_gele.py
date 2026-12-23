"""Essai bon marché avant l'étape B : le tronc actuel (Iris, gelé) garde-t-il assez d'information pour imiter le professeur ?
Petit réseau 960 -> 1536 -> 768 appris à reproduire le vecteur de BioCLIP 2, puis mêmes noms / moyennes que le professeur.
usage : prof_eleve_gele.py dossier_vecteurs dossier_modele x dossier_lots"""
import os, sys
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "prof_tete.py")).read().split("P0 = np.zeros")[0]
exec(src)
from common import W
ids = {}; FE = []; n0 = 0; V2D = os.environ["WG_V2_DIR"]; need = {str(m["id"]) for m, a in zip(Mt, s) if a}
for f, g_ in [(f"{W}/feat_{k}.npz", f"{W}/meta_{k}.json.gz") for k in ("plants", "old", "old2")] + [(f"{V2D}/vec_{k}.npz", f"{V2D}/vmeta_{k}.json.gz") for k in ("inat", "gbif", "commons")]:
    A = np.load(f)["f"]; mm = J(g_); ix = [i for i, m in enumerate(mm) if str(m["id"]) in need and str(m["id"]) not in ids]
    for i in ix: ids[str(mm[i]["id"])] = n0; n0 += 1
    FE.append((A[ix, 0] if A.ndim == 3 else A[ix]).astype(np.float32)); del A
FE = np.concatenate(FE); idt = [str(m["id"]) for m, a in zip(Mt, s) if a]; q = np.array([ids.get(i, -1) for i in idt]); print("retrouvées", (q >= 0).mean()); X, y = X[q >= 0], y[q >= 0]; FE = FE[q[q >= 0]]
mu, sd = FE.mean(0), FE.std(0) + 1e-3; U = (FE - mu) / sd; UQ = (Fi[:, 0] - mu) / sd
tx = np.zeros((K, 768), np.float32); zz = z[0]; P0 = np.zeros((K, 768), np.float32); np.add.at(P0, y, X); proto = nz(P0 + 1e-9)
def ev(tag, E):
    E = nz(E); a = E @ zz.T; Pz = np.full((len(E), K), -1., np.float32)
    for j in np.where(ok)[0]: Pz[:, rc[j]] = np.maximum(Pz[:, rc[j]], a[:, j])
    line(tag + ", noms", Pz); line(tag + ", moyennes", E @ proto.T); return Pz
r = np.random.default_rng(0); H1 = 1536; W1 = (r.standard_normal((960, H1)) * np.sqrt(2 / 960)).astype(np.float32); b1 = np.zeros(H1, np.float32); W2 = (r.standard_normal((H1, 768)) / np.sqrt(H1)).astype(np.float32); b2 = X.mean(0); PP = [W1, b1, W2, b2]; m_ = [np.zeros_like(p) for p in PP]; v_ = [np.zeros_like(p) for p in PP]; t_ = 0; EP = 12; TT = EP * (len(X) // 256 + 1)
for e in range(EP):
    L = []
    for j in np.array_split(r.permutation(len(X)), len(X) // 256 + 1):
        x = U[j] + .3 * r.standard_normal((len(j), 960), np.float32); h = x @ W1 + b1; a = np.maximum(h, 0); d = r.random(a.shape) > .2; a = a * d / .8; o = a @ W2 + b2; no = np.linalg.norm(o, axis=1, keepdims=True); u = o / no; c = (u * X[j]).sum(1, keepdims=True); L.append(1 - c.mean())
        g = -(X[j] - c * u) / no / len(j); ga = (g @ W2.T) * d / .8 * (h > 0); t_ += 1; l = 1e-3 * .5 * (1 + np.cos(np.pi * t_ / TT))
        for i, G in enumerate((x.T @ ga, ga.sum(0), a.T @ g, g.sum(0))): m_[i] = .9 * m_[i] + .1 * G; v_[i] = .999 * v_[i] + .001 * G * G; PP[i] -= (l * m_[i] / (1 - .9 ** t_) / (np.sqrt(v_[i] / (1 - .999 ** t_)) + 1e-8)).astype(np.float32)
    print(e, "perte", round(float(np.mean(L)), 4), flush=True)
E_ = np.maximum(UQ @ W1 + b1, 0) @ W2 + b2; print("cosinus élève/professeur", round(float((nz(E_) * Q).sum(1).mean()), 3)); Pz = ev("élève gelé", E_); base = mix(Fi[:, 0]); line("(rappel) actuel", base); be = None
for w in (3, 10, 20, 40):
    P = np.log(base + 1e-6) + w * Pz; a = rg(P); be = (a, w, P) if be is None or a > be[0] else be
print("mélange", be[:2]); line("actuel + élève gelé", be[2])
