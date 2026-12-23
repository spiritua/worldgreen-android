from heads import *
gz = np.load("w/geo.npz"); A3, A2 = gz["A3"], gz["A2"]
ref = np.load("w/ref.npy"); best = np.load("w/best.npy")
def sel(tag, gen):   # gen : générateur (params, fonction) ; choix sur réglage, une seule matrice en mémoire
    b = None
    for p, f in gen:
        P = f(); a = a15(P, R)
        if b is None or a > b[2]: b = (p, P, a)
        del P
    print(f"{tag:30s} réglage {b[2]} choix {b[0]}", flush=True); return b
def geop(L, d3, d2): return L + np.log(np.where(A3 > 0, 1, np.where(A2 > 0, d2, d3)).astype(np.float32))
GE = sel("meilleure + géographie", (((d3, d2), (lambda d3=d3, d2=d2: geop(best, d3, d2))) for d3 in (1, .5, .3, .2, .1, .05, .02) for d2 in sorted({d3, min(1, 2 * d3), min(1, 4 * d3), 1.})))
t4 = np.log(np.mean([mix(Fi[:, j]) for j in (0, 2, 3, 4)], 0) + 1e-4).astype(np.float32); t1 = np.log(mix(Fi[:, 0]) + 1e-4).astype(np.float32)
EN = sel("meilleure + modèle actuel", ((w, (lambda w=w: best + w * t4)) for w in (0, .05, .1, .2, .3, .5)))
gb = GE[1]; ALL = sel("tout (géo + actuel)", ((w, (lambda w=w: gb + w * t4)) for w in (0, .05, .1, .2, .3)))
def mlp(hid=2048, ep=8, lr=1e-3, drop=.3, seed=0):
    torch.manual_seed(seed); net = torch.nn.Sequential(torch.nn.Linear(768, hid), torch.nn.GELU(), torch.nn.Dropout(drop), torch.nn.Linear(hid, K)); opt = torch.optim.AdamW(net.parameters(), lr, weight_decay=.05); n = len(Xt); st = ep * (n // 256 + 1); sch = torch.optim.lr_scheduler.OneCycleLR(opt, lr, total_steps=st)
    dead = torch.tensor(~np.isin(np.arange(K), used))
    for e in range(ep):
        for j in torch.randperm(n).split(256):
            z = net(Xt[j] + .5 * torch.randn(len(j), 768) / 28).masked_fill(dead, -1e3); l = F_.cross_entropy(z, yt[j], label_smoothing=.1); opt.zero_grad(); l.backward(); opt.step(); sch.step()
    net.eval()
    with torch.no_grad(): return F_.softmax(net(Qt).masked_fill(dead, -1e3), 1).numpy()
Pm = mlp(); print("couche cachée seule réglage", a15(Pm, R), flush=True); lm = np.log(Pm + 1e-9).astype(np.float32); del Pm
MB = sel("meilleure + couche cachée", ((w, (lambda w=w: best + w * lm)) for w in (0, .25, .5, 1)))
# regroupement des paires d'espèces du même genre les plus confondues : paires choisies sur réglage
rr = rank(best); pp = best.argmax(1); cf = collections.Counter(tuple(sorted((T[i], pp[i]))) for i in np.where(R & (rr > 0) & (gid[T] == gid[pp]))[0]); pairs = [p for p, c in cf.items() if c >= 3]; print("paires regroupées (réglage, >= 3 confusions) :", [(cname[a], cname[b]) for a, b in pairs])
grp = np.arange(K)
for a, b in pairs: grp[grp == grp[b]] = grp[a]
okp = (grp[pp] == grp[T])
print("\nBANC (lu une fois, réglages choisis sur réglage)")
line("A. recette de l'agent (12 lots)", ref)
OUT_ = (("B. tête init. par les noms", best), ("E. B + couche cachée", MB[1]), ("F. B + géographie", GE[1]), ("G. B + modèle actuel 4 cadrages", EN[1]), ("H. B + géographie + actuel", ALL[1]))
for tag, P in OUT_: line(tag, P); gain(tag[:2] + " / A", P, ref, ("banc", "reglage"))
gain("F / B", GE[1], best, ("banc",)); gain("H / F", ALL[1], GE[1], ("banc",))
base = mix(Fi[:, 0]); gain("B / actuel 1 cadrage", best, base, ("banc",)); gain("F / actuel 1 cadrage", GE[1], base, ("banc",))
d = okp.astype(float) - (rr == 0); print("regroupement de paires : banc %+.2f [%+.2f ; %+.2f]" % ecart(d, B), "| réglage (optimiste, paires choisies ici) %+.2f" % (100 * d[R].mean()))
for tag, P in (("B", best), ("F", GE[1])):
    r_ = rank(P); print(tag, "banc 1re place %.1f [%.1f ; %.1f]" % ecart((r_ == 0).astype(float), B), "| 5 premières %.1f [%.1f ; %.1f]" % ecart((r_ < 5).astype(float), B), "| 3 premières %.1f" % (100 * (r_[B] < 3).mean()))
hz = (A3[np.arange(len(T)), T] == 0) & (gz["zi"] >= 0); print("F, vraie espèce hors zone, banc : sans géo %.1f avec géo %.1f (n=%d)" % (100 * (rank(best)[B & hz] == 0).mean(), 100 * (rank(GE[1])[B & hz] == 0).mean(), (B & hz).sum()))
np.save("w/geo_best.npy", GE[1].astype(np.float32)); np.save("w/final.npy", ALL[1].astype(np.float32)); json.dump(dict(geo=GE[0], tout=ALL[0], act=EN[0], mlp=MB[0]), open("w/e3b.json", "w"))
