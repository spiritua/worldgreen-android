# Quantification de BioCLIP 2 : même tête, mêmes photos du banc, vecteurs recalculés par chaque variante (sorties de la tâche « quant »)
from heads import *
O = "/home/claude/wg-renfort/renfort_out"; Zq = np.load(f"{O}/quant_vec.npz"); Kq = J(f"{O}/quant_vec.json.gz"); info = json.load(open(f"{O}/quant.json")); print(json.dumps({k: v for k, v in info.items() if k not in ("ops", "ops_int8")}, indent=1, ensure_ascii=False))
W, b = tete(init="text", ep=12, ls=.1, ret="w"); np.savez("w/tete_prof.npz", W=W.astype(np.float16), b=b)
idx = {m["id"]: i for i, m in enumerate(M)}; ii = np.array([idx[k["id"]] for k in Kq]); t = T[ii]; aut = by[ii]; dead = ~np.isin(np.arange(K), used)
def pred(Zv, wz=4.):
    q = nz(Zv.astype(np.float32)); z = q @ W + b; z[:, dead] = -1e3; S = q @ tz[0].T; Z0_ = np.full((len(q), K), -9., np.float32)
    for j in np.where(rc >= 0)[0]: Z0_[:, rc[j]] = np.maximum(Z0_[:, rc[j]], S[:, j])
    return np.log(sm(z) + 1e-9) + wz * 30 * Z0_, Z0_
rng = np.random.default_rng(3); u, iv = np.unique(aut, return_inverse=True)
def ci(d): a_, n_ = np.bincount(iv, d), np.bincount(iv); bb = [(lambda j: a_[j].sum() / n_[j].sum())(rng.integers(0, len(u), len(u))) for _ in range(2000)]; return 100 * d.mean(), 100 * np.quantile(bb, .025), 100 * np.quantile(bb, .975)
print("photos", len(ii), "| cosinus avec les vecteurs d'origine de l'agent (fp32) : %.4f" % float((nz(Zq["fp32"].astype(np.float32)) * Q[ii]).sum(1).mean()))
ok0 = None
for k in ("fp32", "fp16", "int8_sim", "int8_ort", "int4_sim"):
    P, Z0_ = pred(Zq[k]); r = (P > P[np.arange(len(t)), t][:, None]).sum(1); rz = (Z0_ > Z0_[np.arange(len(t)), t][:, None]).sum(1); ok = (r == 0).astype(float)
    if ok0 is None: ok0 = ok; top0 = P.argmax(1)
    print(f"{k:9s} tête+noms 1re {100*ok.mean():.1f} / 5 premières {100*(r<5).mean():.1f} | noms seuls {100*(rz==0).mean():.1f} | écart / fp32 %+.2f [%+.2f ; %+.2f]" % ci(ok - ok0), f"| même 1re réponse que fp32 : {100*(P.argmax(1)==top0).mean():.1f} % | cosinus {info['cosinus_moyen'][k]}")
