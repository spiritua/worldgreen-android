import sys, time; sys.path.insert(0, "/home/claude/wg-renfort/scripts/identification")
from renfort_base import *
import torch, torch.nn.functional as F_
torch.set_num_threads(2)
X, y, tby, Mt = appris(); cn = np.bincount(y, minlength=K)
P0 = np.zeros((K, 768), np.float32); np.add.at(P0, y, X); proto = nz(P0 + 1e-9); proto[cn == 0] = 0
TX = txt_proto(0); Z0 = zs(Q)
Xt, yt, Qt = torch.tensor(X), torch.tensor(y), torch.tensor(Q)
gt, ft = torch.tensor(gid), torch.tensor(fid); NG, NF = int(gid.max()) + 1, int(fid.max()) + 1
def tete(init="proto", scale=30., lr=.02, cw=.5, ep=6, noise=.5, la=0., ls=0., wd=0., hier=0., mixup=0., seed=0, bias=True, Xs=Xt, ys=yt, ret="p", evalq=Qt):
    torch.manual_seed(seed); n = len(Xs); cnl = torch.bincount(ys, minlength=K).float()
    W0 = {"proto": proto, "text": TX, "both": nz(proto + TX + 1e-9), "zero": np.zeros_like(proto)}[init]
    W = torch.nn.Parameter(torch.tensor(scale * W0.T.copy())); b = torch.nn.Parameter(torch.zeros(K)); dead = torch.tensor(~np.isin(np.arange(K), used))
    w = (1 / cnl.clamp_min(1) ** cw)[ys]; prior = torch.log((cnl + 1e-3) / cnl.sum())
    opt = torch.optim.Adam([W, b], lr=lr, weight_decay=0); steps = ep * (n // 256 + 1); sch = torch.optim.lr_scheduler.OneCycleLR(opt, lr, total_steps=steps, pct_start=0.01, anneal_strategy="cos") if False else torch.optim.lr_scheduler.CosineAnnealingLR(opt, steps)
    Gm = F_.one_hot(gt, NG).float(); Fm = F_.one_hot(ft, NF).float()
    for e in range(ep):
        for j in torch.randperm(n).split(256):
            x = Xs[j] + noise * torch.randn(len(j), 768) / 28; t = ys[j]; z = x @ W + (b if bias else 0); z = z.masked_fill(dead, -1e3)
            if la: z = z + la * prior
            lp = F_.log_softmax(z, 1); l = -(lp[torch.arange(len(j)), t]) * (1 - ls) - ls * lp[:, ~dead].mean(1)
            if hier:
                p = lp.exp(); lg = -torch.log((p @ Gm)[torch.arange(len(j)), gt[t]] + 1e-9); lf = -torch.log((p @ Fm)[torch.arange(len(j)), ft[t]] + 1e-9); l = l + hier * (lg + lf)
            l = (l * w[j]).sum() / w[j].sum()
            if wd: l = l + wd * ((W - torch.tensor(scale * W0.T)) ** 2).mean()
            opt.zero_grad(); l.backward(); opt.step(); sch.step()
    with torch.no_grad():
        z = evalq @ W + (b if bias else 0); z = z.masked_fill(dead, -1e3)
        return F_.softmax(z, 1).numpy() if ret == "p" else (W.detach().numpy(), b.detach().numpy())
pr = Q @ proto.T; pr[:, cn == 0] = -9
def melange(Pt, wz=1., wp=0.): return np.log(Pt + 1e-9) + wz * 30 * Z0 + wp * 10 * np.where(pr > -5, pr, -1)
