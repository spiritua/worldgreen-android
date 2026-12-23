from heads import *
gz = np.load("w/geo.npz"); A3, A2 = gz["A3"], gz["A2"]
ref = np.load("w/ref.npy"); S = {}
def sel(tag, cands):   # cands: liste (params, P) ; choix sur réglage
    b = max(cands, key=lambda c: a15(c[1], R)); print(f"{tag:30s} réglage {a15(b[1], R)} choix {b[0]}", flush=True); return b
def mm(P):
    return sel("  mélange noms", [((wz, wp), melange(P, wz, wp)) for wz in (1, 2, 3, 4) for wp in (0, .5)])
# 1. têtes
H = {}
for tag, k in (("texte", dict(init="text")), ("texte ep12", dict(init="text", ep=12)), ("texte ls.1", dict(init="text", ls=.1)), ("texte bruit0", dict(init="text", noise=0.)), ("texte lr.05", dict(init="text", lr=.05)), ("texte ep12 ls.1", dict(init="text", ep=12, ls=.1))):
    H[tag] = tete(**k); print(tag, "tête seule réglage", a15(H[tag], R), flush=True); S[tag] = mm(H[tag])
bt = max(S, key=lambda t: a15(S[t][1], R)); print("meilleure tête :", bt); best = S[bt][1]; np.save("w/best.npy", best.astype(np.float32)); kb = dict([("texte", dict(init="text")), ("texte ep12", dict(init="text", ep=12)), ("texte ls.1", dict(init="text", ls=.1)), ("texte bruit0", dict(init="text", noise=0.)), ("texte lr.05", dict(init="text", lr=.05)), ("texte ep12 ls.1", dict(init="text", ep=12, ls=.1))])[bt]
# 2. moyenne de 3 graines
Hs = [H[bt]] + [tete(seed=s, **kb) for s in (1, 2)]; ens = np.mean(Hs, 0); print("3 graines, tête seule réglage", a15(ens, R)); E3 = mm(ens)[1]; np.save("w/ens.npy", E3.astype(np.float32))
# 3. voisins
ix, v = [], []
for q in np.array_split(Q, 40):
    s_ = q @ X.T; i = np.argpartition(-s_, 20, 1)[:, :20]; vv = np.take_along_axis(s_, i, 1); o = np.argsort(-vv, 1); ix.append(np.take_along_axis(i, o, 1)); v.append(np.take_along_axis(vv, o, 1)); del s_
ix, v = np.concatenate(ix), np.concatenate(v)
def knn(k, tau):
    P = np.full((len(Q), K), 1e-6, np.float32); w = np.exp((v[:, :k] - 1) / tau)
    for j in range(k): np.add.at(P, (np.arange(len(Q)), y[ix[:, j]]), w[:, j])
    return P / P.sum(1, keepdims=True)
KN = sel("voisins seuls", [((k, tau), knn(k, tau)) for k in (5, 10, 20) for tau in (.02, .05, .1)])
KM = sel("meilleure + voisins", [((KN[0], w), best + w * np.log(KN[1] + 1e-4)) for w in (0, .1, .25, .5, 1)])
# 4. géographie sur le professeur
def geop(L, d3, d2): W_ = np.where(A3 > 0, 1, np.where(A2 > 0, d2, d3)); return L + np.log(W_)
GE = sel("meilleure + géographie", [((d3, d2), geop(best, d3, d2)) for d3 in (1, .5, .3, .2, .1, .05, .02) for d2 in sorted({d3, min(1, 2 * d3), min(1, 4 * d3), 1.})])
# 5. mélange avec le modèle actuel (4 cadrages)
t4 = np.mean([mix(Fi[:, j]) for j in (0, 2, 3, 4)], 0)
EN = sel("meilleure + modèle actuel", [(w, best + w * np.log(t4 + 1e-4)) for w in (0, .05, .1, .2, .3, .5)])
ALL = sel("tout (géo + actuel)", [((GE[0], w), geop(best, *GE[0]) + w * np.log(t4 + 1e-4)) for w in (0, .05, .1, .2, .3)])
# 6. tête à une couche cachée
def mlp(hid=2048, ep=8, lr=1e-3, drop=.3, seed=0):
    torch.manual_seed(seed); net = torch.nn.Sequential(torch.nn.Linear(768, hid), torch.nn.GELU(), torch.nn.Dropout(drop), torch.nn.Linear(hid, K)); opt = torch.optim.AdamW(net.parameters(), lr, weight_decay=.05); n = len(Xt); st = ep * (n // 256 + 1); sch = torch.optim.lr_scheduler.OneCycleLR(opt, lr, total_steps=st)
    dead = torch.tensor(~np.isin(np.arange(K), used))
    for e in range(ep):
        for j in torch.randperm(n).split(256):
            z = net(Xt[j] + .5 * torch.randn(len(j), 768) / 28).masked_fill(dead, -1e3); l = F_.cross_entropy(z, yt[j], label_smoothing=.1); opt.zero_grad(); l.backward(); opt.step(); sch.step()
    net.eval()
    with torch.no_grad(): return F_.softmax(net(Qt).masked_fill(dead, -1e3), 1).numpy()
Pm = mlp(); print("couche cachée seule réglage", a15(Pm, R), flush=True); MM = mm(Pm); MB = sel("meilleure + couche cachée", [(w, best + w * np.log(Pm + 1e-9)) for w in (0, .25, .5, 1)])
# ---- lecture unique du banc pour les variantes retenues
print("\nBANC (lu une fois, réglages choisis sur réglage)")
line("A. recette de l'agent (12 lots)", ref)
for tag, P in (("B. tête init. par les noms", best), ("C. B, 3 graines", E3), ("D. B + voisins", KM[1]), ("E. B + couche cachée", MB[1]), ("F. B + géographie", GE[1]), ("G. B + modèle actuel 4 cadrages", EN[1]), ("H. B + géographie + actuel", ALL[1])):
    line(tag, P); gain(tag[:2] + " / A", P, ref, ("banc", "reglage"))
gain("F / B", GE[1], best, ("banc",)); gain("H / F", ALL[1], GE[1], ("banc",))
base = mix(Fi[:, 0]); gain("B / actuel 1 cadrage", best, base, ("banc",)); gain("H / actuel 1 cadrage", ALL[1], base, ("banc",))
np.save("w/final.npy", ALL[1].astype(np.float32)); np.save("w/geo_best.npy", GE[1].astype(np.float32)); json.dump(dict(tete=bt, geo=GE[0], tout=ALL[0], knn=KM[0], act=EN[0]), open("w/e3.json", "w"))
