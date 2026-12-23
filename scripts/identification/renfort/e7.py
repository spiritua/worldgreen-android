# Courbe d'apprentissage : tête du professeur selon le nombre de photos d'apprentissage par espèce (recette fixée : init. par les noms, 12 passes, noms x4)
from heads import *
rng = np.random.default_rng(0); o = rng.permutation(len(y)); k = np.zeros(K, int); pos = np.zeros(len(y), int)
for i in o: pos[i] = k[y[i]]; k[y[i]] += 1
line("0 photo (noms seuls)", Z0, {"reglage": R, "banc": B})
for cap in (3, 5, 10, 20, 40):
    s = pos < cap; P = tete(init="text", ep=12, ls=.1, Xs=Xt[torch.tensor(s)], ys=yt[torch.tensor(s)]); line(f"au plus {cap} photos/espèce ({int(s.sum())})", melange(P, 4, 0), {"reglage": R, "banc": B})
