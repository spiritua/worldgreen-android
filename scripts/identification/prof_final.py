"""Tête finale du professeur (BioCLIP 2) : recette du renfort (init. par les noms, 12 passes, lissage 0,1, noms x 4), sur les 12 lots d'apprentissage.
Score = softmax(log P_tete + 4 x 30 x cosinus au meilleur nom). Écrit prof_tete.npz (w, b, noms : vecteurs et classe de chaque nom).
usage : prof_final.py dossier_textes dossier_modele dossier_lots sortie.npz [photos_afrique]   (avec photos_afrique : exclusions retirées, photos « apprendre » ajoutées)"""
import collections, glob, gzip, json, os, re, sys
import numpy as np, torch
import torch.nn.functional as F_
from garde_usage import applique, verifie, ECARTEES
D, MO, LOTS, OUT = sys.argv[1:5]; AF = sys.argv[5] if len(sys.argv) > 5 else None; J = lambda f: json.load(gzip.open(f, "rt")); torch.set_num_threads(2); torch.manual_seed(0)
C = json.load(open(f"{MO}/classes.json")); acc, new = C["accepted"], C["new"]; NO = len(acc); K = NO + len(new) + 1; col = {}
for i, a in enumerate(acc):
    if a: col.setdefault(a, i)
for i, n in enumerate(new): col[n] = NO + i
used = np.zeros(K, bool); used[list(col.values())] = True; nz = lambda x: x / np.linalg.norm(x, axis=-1, keepdims=True)
rows = json.load(open(f"{D}/textes.json")); z = nz(np.load(f"{D}/textes.npz")["z"][0].astype(np.float32)); rc = np.array([col.get(a, -1) for a, _, _ in rows]); z, rc = z[rc >= 0], rc[rc >= 0]; T0 = np.zeros((K, 768), np.float32); np.add.at(T0, rc, z); T0[used] = nz(T0[used])
F = sorted(glob.glob(f"{LOTS}/t_*.npz")); X = [np.load(f)["b"].astype(np.float32) for f in F]; Mt = [m for f in F for m in J(f.replace(".npz", ".json.gz"))]
if AF:
    c = lambda x: re.sub(r"\s+", " ", str(x)); ex = {(p[0], p[1], c(p[2])) for p in (l.rstrip("\n").split("\t") for l in open(f"{AF}/exclusions_deja_utilisees.tsv"))} | ECARTEES; L = []
    for n in ("afrique",) + (("afrique_sanslicence",) if os.environ.get("WG_SANS", "1") == "1" else ()): L.append((np.load(f"{AF}/jeu/vec_{n}.npz")["bio"].astype(np.float32), applique(J(f"{AF}/jeu/vmeta_{n}.json.gz"))))
    res = {(m["name"], m["by"]) for _, M in L for m in M if m["usage"] == "controle"}; k = np.array([(m["name"], m["src"], c(m["id"])) not in ex and (m["name"], m["by"]) not in res for m in Mt]); print("retirées", int((~k).sum())); X = [np.concatenate(X)[k]]; Mt = [m for m, q in zip(Mt, k) if q]
    for f_, M in L: q = np.array([m["usage"] == "apprendre" for m in M]); X.append(f_[q]); Mt += [m for m, z_ in zip(M, q) if z_]
if AF: verifie(Mt, [m for _, M in L for m in M], "professeur")
X = nz(np.concatenate(X)); y = np.array([col.get(m["name"], -1) for m in Mt]); X, y = X[y >= 0], y[y >= 0]; print(len(X), len(set(y)))
Xs, ys = torch.tensor(X), torch.tensor(y); cn = torch.bincount(ys, minlength=K).float(); W = torch.nn.Parameter(torch.tensor(30 * T0.T)); b = torch.nn.Parameter(torch.zeros(K)); dead = torch.tensor(~used); w = (1 / cn.clamp_min(1) ** .5)[ys]; n = len(Xs); ep = 12; opt = torch.optim.Adam([W, b], lr=.02); sch = torch.optim.lr_scheduler.CosineAnnealingLR(opt, ep * (n // 256 + 1))
for e in range(ep):
    for j in torch.randperm(n).split(256):
        t = ys[j]; lp = F_.log_softmax(((Xs[j] + .5 * torch.randn(len(j), 768) / 28) @ W + b).masked_fill(dead, -1e3), 1); l = -.9 * lp[torch.arange(len(j)), t] - .1 * lp[:, ~dead].mean(1); l = (l * w[j]).sum() / w[j].sum(); opt.zero_grad(); l.backward(); opt.step(); sch.step()
    print(e, round(float(l), 3), flush=True)
np.savez(OUT, w=W.detach().numpy().astype(np.float32), b=b.detach().numpy().astype(np.float32), used=used, z=z.astype(np.float16), rc=rc)
