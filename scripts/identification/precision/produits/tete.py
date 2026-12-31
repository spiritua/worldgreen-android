"""Tête « fruits, légumes et racines » du mode précision, sur les vecteurs de la tour embarquée.
  tete.py atypiques        photos des produits cibles les plus éloignées de leur classe (à regarder)
  tete.py regler           réglages par validation croisée par auteur, sur les photos à apprendre seulement
  tete.py final            apprend, mesure une fois sur les photos de contrôle (jamais apprises), écrit tete_produits.bin
  tete.py assembler <tête plantes> <tête du pack précédent> <sortie>
Dossiers : WG_VEC (pv_*.npz, produits_textes.npz), WG_R (t/, mo/), WG_PA (vecteurs du modèle embarqué), WG_P (sorties). ecartees.tsv : photos regardées puis écartées."""
import collections, glob, gzip, hashlib, json, os, struct, sys
import numpy as np, torch
import torch.nn.functional as Fn
ICI = os.path.dirname(os.path.abspath(__file__)); V, R, PA, P_ = (os.environ[x] for x in ("WG_VEC", "WG_R", "WG_PA", "WG_P")); torch.set_num_threads(os.cpu_count())
CIB = ["manioc", "igname", "safou", "banane-plantain", "taro", "gombo", "kola", "navet"]; NOUV = ["manioc", "safou", "taro", "kola", "navet"]
h = lambda x: int(hashlib.md5(str(x).encode()).hexdigest(), 16); nz = lambda x: x / np.linalg.norm(x, axis=-1, keepdims=True)
L = json.load(gzip.open(f"{ICI}/lecture.json.gz", "rt")); vec = {}
for f in glob.glob(f"{V}/pv_*.npz"): z = np.load(f); vec.update(zip(z["j"].tolist(), z["b"]))
EC = {tuple(l.rstrip("\n").split("\t")[:2]) for l in open(f"{ICI}/ecartees.tsv") if l.strip() and l[0] != "#"} if os.path.exists(f"{ICI}/ecartees.tsv") else set()
J_ = [j for j in sorted(vec) if (L[j]["k"], str(L[j]["id"])) not in EC]; X = nz(np.stack([vec[j] for j in J_]).astype(np.float32)); M = [L[j] for j in J_]; k = np.array([m["k"] for m in M]); app = np.array([m["split"] == "apprendre" for m in M]); tx = np.load(f"{V}/produits_textes.npz"); TX = {c: nz(z.astype(np.float32).mean(0)) for c, z in zip(tx["cles"].tolist(), tx["z"])}; TX["banane-plantain"] = TX["banane"]   # « plantain » désigne surtout l'herbe Plantago
base = [l.split("\t")[0] for l in open(os.path.join(ICI, "..", "..", "..", "..", "app/src/main/assets/identification/aliments.tsv")) if l.strip()]; CLES = base + NOUV; ci = {c: i for i, c in enumerate(CLES)}; ci["autre"] = len(CLES); K = len(CLES) + 1; y = np.array([ci[x] for x in k])
rg = np.random.default_rng(0); T_ = [np.load(f)["b"] for f in sorted(glob.glob(f"{R}/t/t_*.npz"))]; XP = nz(np.concatenate(T_).astype(np.float32)); XP = XP[rg.permutation(len(XP))[:3000]]   # plantes sur pied : « autre chose »
fam = lambda m: h("p" + (m["by"] or str(m["id"]))) % 5; pli = np.array([fam(m) for m in M]); W0 = np.stack([TX[c] for c in CLES] + [np.zeros(768, np.float32)])


def apprendre(X_, y_, ep=14, scale=30., lr=.02, noise=.5, ls=.1, seed=0):
    torch.manual_seed(seed); a, b_ = torch.tensor(np.concatenate([X_, XP])), torch.tensor(np.r_[y_, np.full(len(XP), K - 1)]); n = len(a); W = torch.nn.Parameter(torch.tensor(scale * W0.T.copy())); b = torch.nn.Parameter(torch.zeros(K)); w = (1 / torch.bincount(b_, minlength=K).float().clamp_min(1) ** .5)[b_]; w[b_ == K - 1] *= 3
    opt = torch.optim.Adam([W, b], lr=lr); sch = torch.optim.lr_scheduler.CosineAnnealingLR(opt, ep * (n // 256 + 1))
    for e in range(ep):
        for j in torch.randperm(n).split(256): l = Fn.cross_entropy((a[j] + noise * torch.randn(len(j), 768) / 28) @ W + b, b_[j], reduction="none", label_smoothing=ls); l = (l * w[j]).sum() / w[j].sum(); opt.zero_grad(); l.backward(); opt.step(); sch.step()
    return W.detach().numpy().T, b.detach().numpy()


def croise(**r):
    Z = np.zeros((len(M), K), np.float32)
    for p in range(5): q = app & (pli != p); W, b = apprendre(X[q], y[q], **r); Z[pli == p] = X[pli == p] @ W.T + b
    return Z
def sm(z): z = np.exp(z - z.max(1, keepdims=True)); return z / z.sum(1, keepdims=True)
W1 = np.stack([TX[c] for c in CLES] + [np.mean([TX[c] for c in CLES], 0)])   # « autre chose » reçoit le nom moyen : sinon la part des noms l'efface
N = lambda: X @ W1.T
def rg_(P, t): return (P > P[np.arange(len(t)), t][:, None]).sum(1)
def bilan(P, q, titre):
    r = rg_(P, y); cs = [c for c in dict.fromkeys(k) if c != "autre"]; print(f"{titre} : 1re {int((r[q] == 0).sum())}/{q.sum()} ; 5 prem. {int((r[q] < 5).sum())} ; moyenne par classe {100 * np.mean([(r[q & (k == c)] == 0).mean() for c in cs if (q & (k == c)).any()]):.1f} | " + " ".join(f"{c} {int((r[q & (k == c)] == 0).sum())}/{int((q & (k == c)).sum())}" for c in CIB)); return r


def regler():
    q = app & (k != "autre"); mieux = None
    for ep, scale in ((14, 15.), (25, 15.), (25, 30.)):
        Z = croise(ep=ep, scale=scale)
        for w in (0, 10, 20, 30):
            S = Z + w * N(); t = min(np.arange(.4, 3, .1), key=lambda t: -np.log(np.clip(sm(S[app] / t)[np.arange(app.sum()), y[app]], 1e-7, 1)).mean()); P = sm(S / t); r = bilan(P, q, f"passes {ep} échelle {scale} noms {w} T {t:.1f}"); au = app & (k == "autre"); print(f"      autre chose reconnu {int((P[au].argmax(1) == K - 1).sum())}/{au.sum()} ; produits pris pour autre chose {int((P[q].argmax(1) == K - 1).sum())}/{q.sum()}"); cs = [c for c in dict.fromkeys(k) if c != "autre"]; s = np.mean([(r[q & (k == c)] == 0).mean() for c in cs]); mieux = max(mieux or (0,), (s, ep, scale, w, float(t)))
    print("choix", mieux); json.dump(dict(zip(("score", "ep", "scale", "noms", "T"), map(float, mieux))), open(f"{P_}/produits_reglages.json", "w"))


def atypiques():
    P = sm(croise() / 1.2); r = rg_(P, y)
    for c in CIB:
        q = np.where((k == c) & (r > 0))[0]; print("==", c, len(q), "sur", (k == c).sum())
        for i in sorted(q, key=lambda i: P[i, y[i]])[:14]: print(f"  {P[i, y[i]]:.3f} {'autre' if P[i].argmax() == K - 1 else CLES[P[i].argmax()]:16s} {P[i].max():.2f} {M[i]['split'][:4]} {M[i]['lot'][:4]} {M[i]['src'][:4]} {M[i]['id']}")


def embarque():
    """Modèle embarqué (centre de la photo) sur les mêmes photos."""
    raw = open(f"{R}/mo/assets/tetes.bin", "rb").read(); pos = 12; F_ = {}
    for _ in range(3): n, d = struct.unpack_from("<ii", raw, pos); pos += 8; sc = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n; b = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n; W = np.frombuffer(raw, np.int8, n * d, pos).reshape(n, d) * sc[:, None]; pos += n * d
    for a, me, ke in (("vec_afrique_produits.npz", "vmeta_afrique_produits.json.gz", "f"), ("vec_produits.npz", "vmeta_produits.json.gz", None), ("feat_produce.npz", "meta_produce.json.gz", None)):
        z = np.load(f"{PA}/{a}"); f = z[ke or list(z)[0]]; m = json.load(gzip.open(f"{PA}/{me}", "rt")); f = f[:, 0] if f.ndim == 3 else f; F_.update({(x["name"], str(x["id"])): i for x, i in zip(m, f)})
    P = np.zeros((len(M), K), np.float32); ok = np.zeros(len(M), bool)
    for i, m in enumerate(M):
        v = F_.get((m["k"], str(m["id"])))
        if v is not None: p = sm((W @ v.astype(np.float32) + b)[None])[0]; P[i, :len(base)] = p[:-1]; P[i, -1] = p[-1]; P[i, len(base):-1] = -1; ok[i] = True
    return P, ok


def assembler(plantes, ancien, sortie):
    """tete-<version>.bin (WGP3) : tête des plantes réglée (WGP1), seuils du pack précédent (WGP2), puis tête des produits."""
    r, o = open(plantes, "rb").read(), open(ancien, "rb").read(); assert r[:4] == b"WGP1" and o[:4] == b"WGP2" and r[4:12] == o[4:12]
    z = b"WGP3" + r[4:20] + o[20:32] + r[24:] + open(f"{P_}/tete_produits.bin", "rb").read(); open(sortie, "wb").write(z); print(os.path.basename(sortie), len(z), hashlib.sha256(z).hexdigest())


def final():
    r = json.load(open(f"{P_}/produits_reglages.json")); W, b = apprendre(X[app], y[app], ep=int(r["ep"]), scale=r["scale"]); W = W + r["noms"] * W1; sc = np.abs(W).max(1) / 127; q8 = np.clip(np.round(W / sc[:, None]), -127, 127).astype(np.int8); cl = "\n".join(CLES).encode(); W = q8 * sc[:, None]
    open(f"{P_}/tete_produits.bin", "wb").write(struct.pack("<ifi", K, r["T"], len(cl)) + cl + sc.astype("<f4").tobytes() + b.astype("<f4").tobytes() + q8.tobytes()); P = sm((X @ W.T + b) / r["T"]); E, ok = embarque(); q = ~app & (k != "autre") & ok; print("contrôle, photos communes", q.sum(), "| sans vecteur embarqué", int((~app & ~ok).sum()))
    connus = np.isin(k, base); a, c = bilan(E, q, "embarqué (centre)"), bilan(P, q, "précision"); print("produits déjà connus :", int((a[q & connus] == 0).sum()), "->", int((c[q & connus] == 0).sum()), "sur", int((q & connus).sum())); print("5 premières, cibles :", " ".join(f"{x} {int((a[q & (k == x)] < 5).sum())}->{int((c[q & (k == x)] < 5).sum())}/{int((q & (k == x)).sum())}" for x in CIB))
    af = q & np.array([m["lot"] == "afrique" for m in M]); bilan(E, af, "lot africain seul, embarqué"); bilan(P, af, "lot africain seul, précision"); au = ~app & (k == "autre"); print("autre chose reconnu :", int((P[au].argmax(1) == K - 1).sum()), "/", au.sum(), "(embarqué", int((E[au].argmax(1) == K - 1).sum()), ") ; produits pris pour autre chose", int((P[q].argmax(1) == K - 1).sum()), "(embarqué", int((E[q].argmax(1) == K - 1).sum()), ") /", q.sum()); bas = [(x, int((a[q & (k == x)] == 0).sum()), int((c[q & (k == x)] == 0).sum()), int((q & (k == x)).sum())) for x in base]; print("classes en baisse :", [z for z in bas if z[2] < z[1]])
    m = P[:, :-1].max(1); [print(f"  score >= {s} : {int((m[q] >= s).sum())} photos, juste {100 * (c[q & (m >= s)] == 0).mean():.1f} %") for s in (.5, .8, .95)]


if __name__ == "__main__": {"regler": regler, "atypiques": atypiques, "final": final, "assembler": assembler}[sys.argv[1]](*sys.argv[2:])
