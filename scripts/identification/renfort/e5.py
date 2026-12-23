# Autres modèles : BioCAP (ViT-B/16) avec tête apprise ; BioCLIP 2.5 (ViT-H/14) sans apprentissage. Sorties des tâches « petit » et « grand ».
import sys; sys.path.insert(0, "/home/claude/wg-renfort/scripts/identification")
from renfort_base import *
import glob, torch, torch.nn.functional as F_
torch.set_num_threads(2); O = "/home/claude/wg-renfort/renfort_out"; idx = {m["id"]: i for i, m in enumerate(M)}; ref = np.load("w/ref.npy"); best = np.load("w/best.npy"); Z0 = zs(Q)
def charge(tag, lots):
    X_, I_ = [], []
    for f in sorted(sum((glob.glob(f"{O}/{tag}_{l}_*.npz") for l in lots), [])): X_.append(np.load(f)["b"].astype(np.float32)); I_ += J(f.replace(".npz", ".json.gz"))
    return nz(np.concatenate(X_)), I_
def zsn(q, z):
    S = q @ z.T; P = np.full((len(S), K), -9., np.float32)
    for j in np.where(rc >= 0)[0]: P[:, rc[j]] = np.maximum(P[:, rc[j]], S[:, j])
    return P
def rk(P, t): return (P > P[np.arange(len(t)), t][:, None]).sum(1)
def rapport(tag, P, ii, comp):
    t = T[ii]; r = rk(P, t); out = []
    for s in ("reglage", "banc"):
        q = SETS[s][ii]
        if not q.sum(): continue
        d = np.zeros(len(T)); sel = np.zeros(len(T), bool); sel[ii[q]] = True; txt = f"{s}: {100*(r[q]==0).mean():.1f}/{100*(r[q]<5).mean():.1f} (n={q.sum()})"
        for cn_, Pc in comp:
            d[ii] = (r == 0).astype(float) - (rank(Pc)[ii] == 0); txt += " | écart / %s %+.1f [%+.1f ; %+.1f]" % ((cn_,) + ecart(d, sel))
        out.append(txt)
    print(f"{tag:34s}", "  ".join(out), flush=True)
for tag, nom in (("b25", "BioCLIP 2.5 ViT-H/14"), ("biocap", "BioCAP ViT-B/16")):
    if not glob.glob(f"{O}/{tag}_banc_*.npz") or not os.path.exists(f"{O}/{tag}_textes.npz"): print(nom, ": sorties absentes"); continue
    q, I_ = charge(tag, ("banc", "reglage")); ii = np.array([idx[k["id"]] for k in I_]); z = np.load(f"{O}/{tag}_textes.npz")["z"].astype(np.float32); Zn = zsn(q, z)
    print(f"\n{nom} : {len(ii)} photos (banc {B[ii].sum()}, réglage {R[ii].sum()})")
    rapport("noms seuls", Zn, ii, (("BioCLIP 2 noms seuls", Z0), ("BioCLIP 2 + tête", best)))
    tr = glob.glob(f"{O}/{tag}_appris_*.npz")
    if not tr: continue
    X, It = charge(tag, ("appris",)); y = np.array([col.get(k["name"], -1) for k in It]); X, y = X[y >= 0], y[y >= 0]; cn = np.bincount(y, minlength=K); print("  photos apprises", len(X), "espèces", int((cn > 0).sum()), "médiane", int(np.median(cn[cn > 0])))
    TXp = np.zeros((K, z.shape[1]), np.float32)
    for j, (a, n, _) in enumerate(rows):
        if rc[j] >= 0 and a == n: TXp[rc[j]] = z[j]
    Xt, yt = torch.tensor(X), torch.tensor(y); dead = torch.tensor(~np.isin(np.arange(K), used)); dm = X.shape[1]
    def tete(ep=12, lr=.02, ls=.1, scale=30., seed=0):
        torch.manual_seed(seed); W = torch.nn.Parameter(torch.tensor(scale * TXp.T.copy())); b = torch.nn.Parameter(torch.zeros(K)); w = (1 / torch.bincount(yt, minlength=K).float().clamp_min(1) ** .5)[yt]; opt = torch.optim.Adam([W, b], lr=lr); n = len(Xt); sch = torch.optim.lr_scheduler.CosineAnnealingLR(opt, ep * (n // 256 + 1))
        for e in range(ep):
            for j in torch.randperm(n).split(256):
                zz = ((Xt[j] + .5 * torch.randn(len(j), dm) / 28) @ W + b).masked_fill(dead, -1e3); lp = F_.log_softmax(zz, 1); l = -(lp[torch.arange(len(j)), yt[j]]) * (1 - ls) - ls * lp[:, ~dead].mean(1); l = (l * w[j]).sum() / w[j].sum(); opt.zero_grad(); l.backward(); opt.step(); sch.step()
        with torch.no_grad(): return F_.log_softmax((torch.tensor(q) @ W + b).masked_fill(dead, -1e3), 1).numpy()
    L = tete(); rapport("tête seule", L, ii, ())
    bw = max((0, 1, 2, 3, 4, 6), key=lambda wz: (lambda P: (rk(P, T[ii])[R[ii]] == 0).mean())(L + wz * 30 * Zn)); print("  poids des noms choisi sur réglage :", bw)
    Pf = L + bw * 30 * Zn; rapport("tête + noms", Pf, ii, (("BioCLIP 2 + tête", best), ("actuel 1 cadrage", mix(Fi[:, 0]))))
    # même nombre de photos d'apprentissage pour BioCLIP 2 (comparaison équitable) : non refait ici, voir e7
    full = np.full((len(T), K), -1e9, np.float32); full[ii] = Pf; np.save(f"w/{tag}_P.npy", full); np.save(f"w/{tag}_ii.npy", ii)
