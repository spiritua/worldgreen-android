import sys; sys.path.insert(0, "/home/claude/wg-renfort/scripts/identification")
from renfort_base import *
from v2 import PLANTS
nm = np.array([m["name"] for m in M]); A22 = np.isin(nm, list(PLANTS)) & (lot != "reglage"); S2 = collections.OrderedDict(banc=B, v2_recentes=lot == "v2", afr22=A22)
base = mix(Fi[:, 0]); t4 = np.mean([mix(Fi[:, j]) for j in (0, 2, 3, 4)], 0)
for tag, f in (("actuel 1 cadrage", base), ("actuel 4 cadrages", t4), ("A. prof. recette agent", np.load("w/ref.npy")), ("B. prof. tête init. noms", np.load("w/best.npy")), ("F. B + géographie", np.load("w/geo_best.npy")), ("H. F + actuel", np.load("w/final.npy"))):
    r = rank(f); print(f"{tag:26s}", " | ".join(f"{s} ({q.sum()}) 1re %.1f [%.1f ; %.1f] 5 prem. %.1f" % (ecart((r == 0).astype(float), q) + (100 * (r[q] < 5).mean(),)) for s, q in S2.items()))
# par nombre de photos de l'observation, cultivé, date
r = rank(np.load("w/geo_best.npy")); cap = np.array([bool(m.get("captive")) for m in M])
print("F sur le banc : sauvage %.1f (n=%d) | cultivé %.1f (n=%d)" % (100 * (r[B & ~cap] == 0).mean(), (B & ~cap).sum(), 100 * (r[B & cap] == 0).mean(), (B & cap).sum()))
sp = collections.defaultdict(list)
for i in np.where(B)[0]: sp[T[i]].append(r[i] == 0)
a = np.array([np.mean(v) for v in sp.values()]); print("F, par espèce du banc (%d espèces) : moyenne %.1f ; espèces >= 99 %% : %d ; >= 90 %% : %d ; < 70 %% : %d ; < 50 %% : %d" % (len(a), 100 * a.mean(), (a >= .99).sum(), (a >= .9).sum(), (a < .7).sum(), (a < .5).sum()))
