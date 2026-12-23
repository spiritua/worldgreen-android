import sys, time; sys.path.insert(0, "/home/claude/wg-renfort/scripts/identification")
from renfort_base import *
X, y, tby, Mt = appris(); cn = np.bincount(y, minlength=K)
print("appris", X.shape, "espèces", (cn > 0).sum(), "médiane", np.median(cn[cn > 0]), "classes utilisées", len(used), "sans photo", int((cn[used] == 0).sum()))
print("lots", {k: int(v.sum()) for k, v in SETS.items()})
ty = T[B]; print("banc: espèces", len(set(ty)), "auteurs", len(set(by[B])))
base = mix(Fi[:, 0]); line("actuel 1 cadrage", base)
Z0 = zs(Q); line("BioCLIP2 noms", Z0)
import collections
print("sources appris", collections.Counter(m["src"] for m in Mt), "auteurs communs appris/banc", len(set(tby) & set(by[B])), "appris/reglage", len(set(tby) & set(by[R])))
