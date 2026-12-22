"""Étape 2 : têtes linéaires sur le tronc gelé d'Iris 9.
- plantes : les 1 569 sorties d'origine restent gelées ; on n'apprend que les colonnes des espèces ajoutées et « pas une plante ».
- fruits et légumes : une tête à part, avec une classe « autre ».
Mesure sur des photos jamais vues (auteurs séparés, ou publiées depuis le 2026-10-01)."""
import gzip, json, os
import numpy as np, torch
from common import W, Names
import features
torch.manual_seed(1); np.random.seed(1)


def lot(n):
    return np.load(os.path.join(W, f"feat_{n}.npz"))["f"].astype(np.float32), json.load(gzip.open(os.path.join(W, f"meta_{n}.json.gz"), "rt"))


names = Names()
Fp, Mp = lot("plants"); Fo, Mo = lot("old"); Fr, Mr = lot("produce")
if os.path.exists(os.path.join(W, "feat_rare.npz")):  # espèces complétées par Wikimedia Commons
    Fx, Mx = lot("rare"); Fp = np.concatenate([Fp, Fx]); Mp = Mp + Mx
H = np.load(os.path.join(W, "iris_head.npz")); W0, b0 = H["w"], H["b"]
mj = json.load(open(os.path.join(W, "iris_model.json")))
labs = [mj["species"].get(l, l) for l in open(os.path.join(W, "iris_labels.txt")).read().split()]
acc = [names.accepted(l) for l in labs]
print("Iris sans correspondance WCVP :", [l for l, a in zip(labs, acc) if not a])
col = {}
for i, a in enumerate(acc):
    if a: col.setdefault(a, i)
new = sorted({m["name"] for m in Mp if m["split"] == "train"} - set(col))
for i, n in enumerate(new): col[n] = len(labs) + i
NONE = len(labs) + len(new); K = NONE + 1
print("espèces Iris rattachées", len(set(a for a in acc if a)), "ajoutées", len(new), "sorties", K)
mu, sd = Fp.mean(0), Fp.std(0) + 1e-3


def sel(F, M, split, f=lambda m: col.get(m["name"], -1)):
    y = np.array([f(m) if m["split"] in split else -1 for m in M]); ix = np.where(y >= 0)[0]
    return F[ix], y[ix], [M[i] for i in ix]


none = lambda m: NONE if m["name"] == "autre" else -1


def fit(X, y, k, base=None, wd=1e-4, epochs=40, lr=2e-3, noise=.15, ls=.05):
    """Softmax linéaire équilibré par classe ; base = scores gelés placés avant les colonnes apprises."""
    X = torch.tensor((X - mu) / sd); Y = torch.tensor(y); cnt = torch.bincount(Y, minlength=(0 if base is None else base.shape[1]) + k).float()
    w = (1 / cnt.clamp(min=1).sqrt())[Y]
    L = torch.nn.Linear(X.shape[1], k); torch.nn.init.zeros_(L.weight); torch.nn.init.zeros_(L.bias)
    opt = torch.optim.AdamW(L.parameters(), lr=lr, weight_decay=wd); B = 256; n = len(X)
    sch = torch.optim.lr_scheduler.OneCycleLR(opt, lr, total_steps=epochs * (n // B + 1))
    bt = None if base is None else torch.tensor(base)
    for e in range(epochs):
        for j in torch.randperm(n).split(B):
            x = X[j] + noise * torch.randn(len(j), X.shape[1])
            z = L(x) if bt is None else torch.cat([bt[j], L(x)], 1)
            loss = (torch.nn.functional.cross_entropy(z, Y[j], reduction="none", label_smoothing=ls) * w[j]).sum() / w[j].sum()
            opt.zero_grad(); loss.backward(); opt.step(); sch.step()
    w1 = L.weight.detach().numpy() / sd; return w1, L.bias.detach().numpy() - w1 @ mu


def merged(Z):
    """Score par espèce acceptée (les synonymes d'Iris s'additionnent)."""
    P = np.exp(Z - Z.max(1, keepdims=True)); P /= P.sum(1, keepdims=True)
    R = np.zeros_like(P)
    for i in range(K): R[:, col.get(acc[i], i) if i < len(acc) and acc[i] else i] += P[:, i]
    return R


def topk(R, y, k): return float(np.mean([(np.argsort(-r)[:k] == t).any() for r, t in zip(R, y)])) if len(y) else float("nan")


# ------------------------------------------------ plantes
Xa, ya, _ = sel(Fp, Mp, ("train",)); Xb, yb, _ = sel(Fo, Mo, ("train",)); Xc, yc, _ = sel(Fr, Mr, ("train",), none)
X = np.concatenate([Xa, Xb, Xc]); y = np.concatenate([ya, yb, yc]); print("apprentissage", len(ya), len(yb), len(yc))
va = [sel(Fp, Mp, ("holdout",)), sel(Fo, Mo, ("holdout",)), sel(Fr, Mr, ("test",), none)]
best = None
for wd in (1e-3, 1e-2, 1e-1):
    w, b = fit(X, y, K - len(labs), base=X @ W0.T + b0, wd=wd)
    for bias in (-3, -2, -1, 0, 1):
        s = []
        for f, t, _ in va:
            Z = np.concatenate([f @ W0.T + b0, f @ w.T + b + bias], 1); s.append((topk(merged(Z), t, 1), topk(merged(Z), t, 5)))
        g = (s[0][0] + s[1][0]) / 2
        print("wd", wd, "biais", bias, "ajoutées %.3f/%.3f  Iris %.3f/%.3f  pas-une-plante %.3f/%.3f" % sum(s, ()))
        if best is None or g > best[0]: best = (g, wd, bias, w, b + bias)
_, wd, bias, w, b = best; print("retenu", wd, bias)
WP, bP = np.concatenate([W0, w]), np.concatenate([b0, b])
# température : maximise la vraisemblance sur les photos de mise au point
Zv = np.concatenate([f @ WP.T + bP for f, _, _ in va[:2]]); yv = np.concatenate([t for _, t, _ in va[:2]])
nll = lambda T: -np.mean(np.log(merged(Zv / T)[np.arange(len(yv)), yv] + 1e-9)); T = min(np.arange(.6, 3, .1), key=nll); print("température plantes", T)
rep = {"plantes": {}, "fruits": {}}


def report(tag, R, t, dest):
    c = R.max(1); hit = R.argmax(1) == t
    d = dict(n=len(t), classes=len(set(t.tolist())), top1=round(100 * topk(R, t, 1), 1), top5=round(100 * topk(R, t, 5), 1),
             seuils={str(s): [round(100 * float((c >= s).mean()), 1), round(100 * float(hit[c >= s].mean()), 1) if (c >= s).any() else None] for s in (.2, .3, .4, .5, .6, .7, .8, .9)})
    dest[tag] = d; print(tag, d)


PR = lambda f: merged((f @ WP.T + bP) / T)
base0 = lambda f: merged(np.concatenate([f @ W0.T + b0, np.full((len(f), K - len(labs)), -99.)], 1))
allb = [(i, m) for i, m in enumerate(Mp) if m["split"] == "bench"]
for g in ("afrique", "courantes", "tout"):
    ix = [i for i, m in allb if g in (m["group"], "tout")]; t = np.array([col.get(Mp[i]["name"], 10 ** 6) for i in ix])
    print("banc", g, "hors catalogue :", sorted({Mp[i]["name"] for i in ix if Mp[i]["name"] not in col}))
    report("banc_" + g, PR(Fp[ix]), t, rep["plantes"]); report("banc_iris_seul_" + g, base0(Fp[ix]), t, rep["plantes"])
for tag, (F, M, s) in dict(ajoutees_depuis_octobre=(Fp, Mp, ("test",)), ajoutees_autres_auteurs=(Fp, Mp, ("holdout",)), iris_mise_au_point=(Fo, Mo, ("holdout",))).items():
    f, t, _ = sel(F, M, s); report(tag, PR(f), t, rep["plantes"])
f, t, _ = va[2]; R = PR(f); rep["plantes"]["pas_une_plante"] = dict(n=len(t), reconnu=round(100 * topk(R, t, 1), 1)); print(rep["plantes"]["pas_une_plante"])
from evaluate import AFRICA
f, t, M = sel(Fp, Mp, ("holdout", "test")); R = PR(f); A = {names.accepted(x.strip()) for x in AFRICA.split(";")}
pa = {}
for r, tt, m in zip(R, t, M):
    if m["name"] in A: q = pa.setdefault(m["name"], [0, 0, 0]); o = np.argsort(-r); q[0] += 1; q[1] += int(o[0] == tt); q[2] += int(tt in o[:5])
rep["plantes"]["par_espece_africaine"] = pa; print(pa); print("africaines absentes :", sorted(a for a in A if a and a not in col))

# ------------------------------------------------ fruits et légumes
keys = [r[0] for r in features.table()]; kc = {k: i for i, k in enumerate(keys)}; kc["autre"] = len(keys)
fk = lambda m: kc[m["name"]]
Xt, yt, _ = sel(Fr, Mr, ("train",), fk); Xe, ye, Me = sel(Fr, Mr, ("test",), fk)
# feuillages et fleurs : « autre » aussi
Xo, yo, _ = sel(Fo, Mo, ("train",)); r = np.random.permutation(len(Xo))[:2500]; Xt = np.concatenate([Xt, Xo[r]]); yt = np.concatenate([yt, np.full(len(r), len(keys))])
cnt = np.bincount(yt, minlength=len(keys) + 1); print("photos par produit", {k: int(cnt[i]) for k, i in kc.items()})
keep = [i for i in range(len(keys)) if cnt[i] >= 25]; print("écartés (trop peu de photos)", [keys[i] for i in range(len(keys)) if i not in keep])
rm = {o: n for n, o in enumerate(keep + [len(keys)])}; ku = [keys[i] for i in keep]
z = np.array([v in rm for v in yt]); Xt, yt = Xt[z], np.array([rm[v] for v in yt[z]]); z = np.array([v in rm for v in ye]); Xe, ye = Xe[z], np.array([rm[v] for v in ye[z]]); Me = [m for m, q in zip(Me, z) if q]
half = np.array([features.h(m["id"]) % 2 == 0 for m in Me]); sm = lambda Z: np.exp(Z - Z.max(1, keepdims=True)) / np.exp(Z - Z.max(1, keepdims=True)).sum(1, keepdims=True)
bb = None
for wd in (1e-2, 1e-1, .3):
    w2, b2 = fit(Xt, yt, len(ku) + 1, wd=wd, noise=.3); s = topk(sm(Xe[half] @ w2.T + b2), ye[half], 1); print("fruits wd", wd, round(s, 3))
    if bb is None or s > bb[0]: bb = (s, wd, w2, b2)
_, _, WF, bF = bb; Zh = Xe[half] @ WF.T + bF
T2 = min(np.arange(.5, 3, .1), key=lambda T: -np.mean(np.log(sm(Zh / T)[np.arange(half.sum()), ye[half]] + 1e-9))); print("température fruits", T2)
o = ~half; R = sm((Xe @ WF.T + bF) / T2); isa = ye == len(ku); com = np.array([m["src"] == "commons" for m in Me])
report("tout", R[o & ~isa], ye[o & ~isa], rep["fruits"]); report("openimages", R[o & ~isa & ~com], ye[o & ~isa & ~com], rep["fruits"]); report("commons", R[o & ~isa & com], ye[o & ~isa & com], rep["fruits"])
rep["fruits"]["autre_rejete"] = dict(n=int((o & isa).sum()), reconnu=round(100 * topk(R[o & isa], ye[o & isa], 1), 1))
pc = {}
for r, t in zip(R[o], ye[o]):
    q = pc.setdefault((ku + ["autre"])[t], [0, 0, 0]); s = np.argsort(-r); q[0] += 1; q[1] += int(s[0] == t); q[2] += int(t in s[:5])
rep["fruits"]["par_produit"] = pc; print(pc)

# ------------------------------------------------ export
out = os.environ.get("WG_ML_OUT", W)
np.savez(os.path.join(out, "heads.npz"), wp=WP.astype(np.float32), bp=bP.astype(np.float32), wf=WF.astype(np.float32), bf=bF.astype(np.float32), tp=T, tf=T2)
json.dump(dict(iris=labs, accepted=acc, new=new, produce=ku), open(os.path.join(out, "classes.json"), "w"), ensure_ascii=False)
json.dump(rep, open(os.path.join(out, "report.json"), "w"), ensure_ascii=False, indent=1)
# attributions des photos d'apprentissage (une ligne par photo)
with gzip.open(os.path.join(out, "attributions.tsv.gz"), "wt") as g:
    for M in (Mp, Mo, Mr):
        for m in M: g.write("\t".join(str(m.get(k, "")).replace("\t", " ").replace("\n", " ") for k in ("name", "src", "id", "lic", "by", "split")) + "\n")
# Têtes sur 8 bits telles que l'appli les lit : la mesure doit être la même.
import subprocess, sys, struct
sys.stdout.flush()
json.dump(dict(iris=labs, accepted=acc, new=new, produce=ku, version=os.environ.get("GITHUB_SHA", "local")[:7]), open(os.path.join(out, "classes.json"), "w"), ensure_ascii=False)
import shutil; shutil.copy(os.path.join(W, "backbone.tflite"), out)
subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "export.py"), out, os.path.join(out, "assets")], check=True)
raw = open(os.path.join(out, "assets", "tetes.bin"), "rb").read(); pos = 0


def head():
    global pos
    n, d, t = struct.unpack_from("<iif", raw, pos); pos += 12
    sc = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n
    bi = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n
    q = np.frombuffer(raw, np.int8, n * d, pos).reshape(n, d); pos += n * d
    return q.astype(np.float32) * sc[:, None], bi, t


qw, qb, qt = head(); fw, fb, ft = head()
Q = lambda f: merged((f @ qw.T + qb) / qt)
ix = [i for i, _ in allb]; t = np.array([col.get(Mp[i]["name"], 10 ** 6) for i in ix])
report("appli_banc_tout", Q(Fp[ix]), t, rep["plantes"])
for g in ("afrique", "courantes"):
    k = [j for j, i in enumerate(ix) if Mp[i]["group"] == g]; report("appli_banc_" + g, Q(Fp[[ix[j] for j in k]]), t[k], rep["plantes"])
inside = t < 10 ** 6; report("appli_banc_au_catalogue", Q(Fp[ix])[inside], t[inside], rep["plantes"])
c = Q(Fp[ix])[~inside].max(1); rep["plantes"]["hors_catalogue"] = dict(n=int((~inside).sum()), au_dessus_de_0_8=round(100 * float((c >= .8).mean()), 1) if len(c) else None)
report("appli_ajoutees_autres_auteurs", Q(sel(Fp, Mp, ("holdout",))[0]), sel(Fp, Mp, ("holdout",))[1], rep["plantes"])
report("appli_tout", sm((Xe[o & ~isa] @ fw.T + fb) / ft), ye[o & ~isa], rep["fruits"])
json.dump(rep, open(os.path.join(out, "report.json"), "w"), ensure_ascii=False, indent=1)
# petit échantillon pour vérifier l'appli : vecteurs et résultats
ix = [i for i, _ in allb][::20]; np.savez(os.path.join(out, "check.npz"), f=Fp[ix]); json.dump([Mp[i] for i in ix], open(os.path.join(out, "check.json"), "w"))
