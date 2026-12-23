"""Réponse à trois niveaux : espèce / genre / pas sûre. Indices par photo pour un modèle donné, puis choix des seuils sur le calage.
Indices (tous calculables dans l'appli) : score p de l'espèce ; g = somme des scores du genre ; r = part, dans le genre et sur le continent (ou le monde),
des observations qui viennent d'espèces voisines absentes du modèle (frequences.json.gz)."""
import collections, glob, gzip, json, os, sys
import numpy as np
from common import W
J = lambda f: json.load(gzip.open(f, "rt"))


class Espace:
    def __init__(s, modele, freq):
        C = json.load(open(f"{modele}/classes.json")); acc, new = C["accepted"], C["new"]; s.NO = len(acc); s.K = s.NO + len(new) + 1; s.col = {}
        for i, a in enumerate(acc):
            if a: s.col.setdefault(a, i)
        for i, n in enumerate(new): s.col[n] = s.NO + i
        s.names = [None] * s.K
        for n, i in s.col.items(): s.names[i] = n
        g = [(n or C["iris"][i] if i < s.NO else n or "?").split(" ")[0] if i < s.K - 1 else "?" for i, n in enumerate(s.names)]; s.genres = sorted(set(g)); gi = {x: i for i, x in enumerate(s.genres)}; s.gid = np.array([gi[x] for x in g]); s.freq = J(freq)
        s.cont = ["monde", "afrique", "europe", "asie", "amerique-sud", "amerique-nord", "oceanie"]
        ab, pr = np.zeros((len(s.genres), 7)), np.zeros((s.K, 7))
        for n, v in s.freq.items():
            x = np.array([v.get(c, 0) for c in s.cont], float)
            if n in s.col: pr[s.col[n]] = x
            elif n.split(" ")[0] in gi: ab[gi[n.split(" ")[0]]] += x
        s.absents, s.presents = ab, pr
        s.risque = np.stack([ab[s.gid[i]] / (ab[s.gid[i]] + pr[i] + 1) for i in range(s.K)])     # par espèce proposée, sur 7 territoires

    def genre(s, P):
        G = np.zeros((len(P), len(s.genres)), np.float32); np.add.at(G.T, s.gid, P.T.astype(np.float32)); return G


L1 = {1: "europe", 2: "afrique", 3: "asie", 4: "asie", 5: "oceanie", 6: "oceanie", 7: "amerique-nord", 8: "amerique-sud"}


def basse(k, n):
    from scipy.stats import beta
    return float(beta.ppf(.025, k, n - k + 1)) if k else 0.
