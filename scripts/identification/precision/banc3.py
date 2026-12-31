"""Lot neuf « banc3 » (photos d'auteurs jamais vus à l'apprentissage ni au calage) : têtes comparées sur les mêmes photos, en nombres bruts. À lire une fois.
  banc3.py <dossier fb_ / fv_> <dossier pack A> <dossier pack B>   chaque dossier contient noms.bin et tete2.bin ; vecteurs : tour d'origine (fp32)"""
import os, sys
ARG3 = sys.argv[1:]; p_ = os.path.join(os.path.dirname(os.path.abspath(__file__)), "noms_bin.py"); __file__ = p_; sys.argv = [p_, "x"]; exec(open(p_).read().split("\nif __name__ == ")[0])
D3, PK = ARG3[0], ARG3[1:]; SG = (.9701, .9925)
vus = {m["by"] for i in range(4) for m in J_(f"{D_FIA}/fl_{i}.json.gz")} | {m["by"] for f in glob.glob(f"{os.environ['WG_R']}/t/t_*.json.gz") for m in J_(f)} | {m["by"] for m in J_(f"{os.environ['WG_R']}/prof/liste.json.gz")} | {m["by"] for f in glob.glob(f"{os.path.dirname(D3.rstrip('/'))}/af/jeu/vmeta_*.json.gz") for m in J_(f)}
packs = []
for d in PK:
    r = open(f"{d}/tete2.bin", "rb").read(); open("/tmp/t3.bin", "wb").write(b"WGP1" + r[4:20] + struct.pack("<f", 0) + r[32:]); packs.append((lire_bin("/tmp/t3.bin"), struct.unpack_from("<fff", r, 20)))
W_ = lire_noms(f"{PK[0]}/noms.bin"); T_ = collections.Counter(); par = collections.defaultdict(list)
for f in sorted(glob.glob(f"{D3}/fv_*.json.gz")):
    m, X = J_(f), np.load(f.replace(".json.gz", ".npz"))["f"]; g = f.replace("fv_", "fb_"); V = dict(zip([x["id"] for x in J_(g)], np.load(g.replace(".json.gz", ".npz"))["b"])); i = [k for k, a in enumerate(m) if a["by"] not in vus and a["id"] in V]
    for s in range(0, len(i), 1024):
        k = i[s:s + 1024]; M = [m[a] for a in k]; x = X[k].astype(np.float32); c = np.array([min(a["taille"]) > .95 * max(a["taille"]) for a in M])[:, None]; h_ = [heads(x[:, j])[0] for j in range(5)]; Q4 = ((h_[0] + h_[1] + h_[2] + np.where(c, h_[4], h_[3])) / 4).astype(np.float32); Z = nz(np.stack([V[a["id"]] for a in M]).astype(np.float32)); T = cibles(M); lot = np.array([a["lot"] for a in M]); G = facteurs(M); N, S = balayer(W_, Z, M); gr = {"connues": np.isin(lot, ("connu", "afr22")), "au hasard": lot == "venant", "au hasard, Afrique": (lot == "venant") & np.array([a["g"] == "afrique" for a in M]), "sans plante": lot == "sans"}
        for geo in (0, 1):
            Pq = Q4 * G / (Q4 * G).sum(1, keepdims=True) if geo else Q4; rq = rangs(Pq, T)
            for n, q in gr.items(): T_[geo, n, "emb", "1re"] += int((q & (rq == 0) & (T >= 0)).sum()); T_[geo, n, "emb", "5"] += int((q & (rq < 5) & (T >= 0)).sum())
            for j, (B, se) in enumerate(packs):
                np_ = 1 - sm(Z @ B["filtre"][:, :-1].T + B["filtre"][:, -1])[:, 0]; P = reponse(B, Z, Q4, G if geo else None); U_, fe = partage(W_, P, Q4, N, *S[geo], geo); R_ = reponses(W_, P, U_, porte_fichier(W_, fe)); D = [bilan(R_, M, lot, None, (se[0], x), np_, "") for x in SG]; par[geo, j].append(D[0]["r1"])
                for n, q in gr.items():
                    T_[geo, n, "n"] += int(q.sum()) if j == 0 else 0; a = {"1re": D[0]["r1"], "5": D[0]["r5"], "esp": D[0]["E"], "esp ok": D[0]["E"] & D[0]["r1"]}
                    for x, d in zip(SG, D): a |= {f"g{x}": d["G"], f"g{x} ok": d["G"] & d["gok"]}
                    for z, v in a.items(): T_[geo, n, j, z] += int((q & v).sum())
    print(f, len(i), flush=True)
for geo in (0, 1):
    print("===", "position" if geo else "sans lieu"); d = [np.concatenate(par[geo, j]) for j in range(len(packs))]
    if len(d) > 1: print("première réponse juste avec A seulement", int((d[0] & ~d[1]).sum()), "| avec B seulement", int((~d[0] & d[1]).sum()))
    for n in ("connues", "au hasard", "au hasard, Afrique", "sans plante"):
        t = lambda j, z: T_[geo, n, j, z]; print(f"{n} n={T_[geo, n, 'n']} | embarqué {t('emb', '1re')} / {t('emb', '5')}")
        for j in range(len(packs)): print(f"   {'AB'[j]} : 1re {t(j, '1re')} ; 5 prem. {t(j, '5')} | espèce affirmée {part(t(j, 'esp ok'), t(j, 'esp'))} | " + " | ".join(f"genre >= {x} {part(t(j, f'g{x} ok'), t(j, f'g{x}'))}" for x in SG))
