"""Vecteurs lus -> jeu propre : dédoublonnage par empreinte, tri automatique, rejets de la relecture, partage apprentissage / contrôle par auteur.
  finaliser.py <dossier des branches camera-ml-*>
Sorties (dossier jeu/) : photos.tsv.gz (une ligne par photo : lot, usage, source, adresse, auteur, licence, preuve), vec_afrique.npz + vmeta_afrique.json.gz (espèces, licences libres et NC),
vec_afrique_produits.*, vec_afrique_sanslicence.* (exception de fouille de données, à part), a_confirmer.tsv (étiquettes données par une seule personne, NON utilisées), resume.json."""
import collections as C, csv, glob, gzip, hashlib, io, json, os, sys
import numpy as np
H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H); from cibles import SP, PROD
P = sys.argv[1]; OUT = os.path.join(H, "jeu"); os.makedirs(OUT, exist_ok=True); nz = lambda a: a / np.linalg.norm(a, axis=-1, keepdims=True); h = lambda s: int(hashlib.md5(str(s).encode()).hexdigest()[:8], 16)
FREE = {"cc0", "cc-by", "cc-by-sa"}; NC = {"cc-by-nc", "cc-by-nc-sa"}
SURS = {"careljongkind", "paullatham36", "bartwursten", "marcoschmidtffm", "ndangalasi"}   # botanistes de terrain reconnus pour l'Afrique
ABONDANTES = {"Prunus africana", "Milicia excelsa", "Combretum micranthum", "Cola acuminata", "Cola nitida", "Xylopia aethiopica", "Pachylobus edulis"}
M, X, B = [], [], []
for f in sorted(glob.glob(H + "/vecteurs/lu_lecture_*_?.npz")):
    d = np.load(f); M += json.load(gzip.open(f.replace(".npz", ".json.gz"), "rt")); X.append(d["iris"]); B.append(d["bio"].astype(np.float32))
X, B = np.concatenate(X), nz(np.concatenate(B)); ESP = {**{s: s for s in SP}, **{p: v[0] for p, v in PROD.items()}, "ndole": "Gymnanthemum amygdalinum"}
rows = json.load(open(f"{P}/b_prof/textes.json")); Z = np.load(f"{P}/b_prof/textes.npz")["z"].astype(np.float32); sp = sorted({r[0] for r in rows}); ix = {s: i for i, s in enumerate(sp)}
S = sum(B @ nz(Z[t]).T for t in range(3)); T = np.full((len(B), len(sp)), -9, np.float32)
for j, r in enumerate(rows): i = ix[r[0]]; T[:, i] = np.maximum(T[:, i], S[:, j])
REJ = {r["cle"]: r["motif"] for r in csv.DictReader(open(H + "/relecture.tsv"), delimiter="\t") if r["decision"] == "rejet"}
TITRE = {r["cle"] for r in csv.DictReader(open(H + "/relecture.tsv"), delimiter="\t") if r["decision"] in ("bon", "titre")}   # troisième lecture (produits) : liste fermée, titre et type d'image contrôlés un par un
L3 = {x["k"] for x in json.load(gzip.open(H + "/listes/lecture_3.json.gz", "rt"))}
VU = {r["cle"] for r in csv.DictReader(open(H + "/relecture.tsv"), delimiter="\t") if r["decision"] == "bon"}
OBSVU = {(k.split("/")[0], m.get("obs")) for m in M for k in [m["k"]] if k in VU and m["src"] == "inat"}
D = np.array([[int(m["dh"], 16), int(m["ph"], 16)] for m in M], np.uint64); bit = lambda a: np.unpackbits(a.view(np.uint8).reshape(len(a), 8), axis=1).sum(1)
MAUV = {8, 9, 10, 11, 12, 13, 16, 18, 19, 20, 21, 22}; ex = C.defaultdict(list); motif = C.Counter(); K = []; conf = []
for i, m in enumerate(M):
    e = ESP[m["name"]]; m["rang"] = int((T[i] > T[i, ix[e]]).sum()) if e in ix else -1; m["mauvais"] = sum(p for t, p in m["types"].items() if int(t) in MAUV)
    if m["lot"] == "deja": ex[m["name"]].append(i)
par, ob = C.Counter(), C.Counter(); tri = lambda i: (M[i]["src"] == "floraoftheworld", M[i]["q"] != "research", M[i]["k"] not in VU, h(M[i]["k"]))
for i in sorted((i for i, m in enumerate(M) if m["lot"] == "nouveau"), key=tri):
    m = M[i]; n = m["name"]; r = None; tdm = m["lic"] == "sans-licence-libre"
    if m["k"] in REJ: r = "relecture"
    elif m["k"] in L3 and m["k"] not in TITRE: r = "produit : titre ou type d'image"
    elif m["mauvais"] > .6: r = "tri automatique"
    elif tdm and m["visages"]: r = "visage (lot sans licence libre)"
    elif m["src"] == "inat" and n in ABONDANTES and m["q"] != "research" and not m.get("confirme") and m["by"] not in SURS and m["k"] not in VU and not 0 <= m["rang"] < 5: r = "étiquette d'une seule personne"; conf.append(m)
    else:
        q = np.array(ex[n], int)
        if len(q):
            a, b = bit(D[q, 0] ^ D[i, 0]), bit(D[q, 1] ^ D[i, 1]); c = B[q] @ B[i]
            if (((a <= 6) & (b <= 12) & (c > .85)) | (c > .965)).any(): r = "doublon"
        lim, co = (15, 3) if n in ABONDANTES | {"ndole"} else (20, 4)
        if not r and (par[n, m["by"]] >= lim or ob[n, m.get("obs", m["id"])] >= (12 if m["src"] == "floraoftheworld" else co)): r = "plafond par auteur ou observation"
    if r: motif[n, r] += 1; continue
    par[n, m["by"]] += 1; ob[n, m.get("obs", m["id"])] += 1; ex[n].append(i); K.append(i)
    m["jeu"] = "sans licence libre" if tdm else "libre" if m["lic"] in FREE else "non commercial"; m["usage"] = "controle" if h(m["by"]) % 4 == 0 and not tdm else "apprendre"   # même règle que train2.py
    m["relu"] = "oui" if m["k"] in VU else "observation" if (n, m.get("obs")) in OBSVU and m["src"] == "inat" else "non"
# Étanchéité : ce qui est (ou dont l'auteur est, pour la même plante) dans les bancs et calages de l'agent caméra ne sert jamais à apprendre ;
# un auteur déjà appris pour la même plante ne peut pas être « contrôle ».
REL = lambda m: "Gymnanthemum amygdalinum" if m["name"] == "ndole" else m["name"]
J = lambda f: json.load(gzip.open(f, "rt")); BI, BO, BA, APP = set(), set(), set(), set()
for f in glob.glob(P + "/b_camera-ml-*/fl_*.json.gz") + [P + "/b_prof/liste.json.gz", P + "/b_banc/liste_banc.json.gz"]:
    for x in J(f):
        BI |= {str(x["id"])} | {str(a["id"]) for a in x.get("autres") or []}; BO.add(str(x.get("obs"))); BA.add((x["name"], x["by"]))
for l in gzip.open(P + "/b_modele-essai/attributions.tsv.gz", "rt"): n, _, _, _, by = l.rstrip("\n").split("\t"); APP.add((n, by[:60]))
bouge = C.Counter()
for i in K:
    m = M[i]; a = (REL(m), m["by"])
    if m["src"] == "inat" and (str(m["id"]) in BI or str(m["obs"]) in BO or a in BA): bouge[m["usage"], "mesure"] += 1; m["usage"] = "mesure"
    elif m["usage"] == "controle" and (a[0], a[1][:60]) in APP: bouge["controle", "apprendre"] += 1; m["usage"] = "apprendre"
print("étanchéité", dict(bouge))
cols = ["plante", "jeu", "usage", "source", "id", "url", "page", "auteur", "licence", "licence_brute", "date_photo", "consulte_le", "relu", "rang_bioclip", "etiquette", "preuve_non_opposition"]
with gzip.open(OUT + "/photos.tsv.gz", "wt", newline="") as f:
    w = csv.writer(f, delimiter="\t"); w.writerow(cols)
    for i in sorted(K, key=lambda i: (M[i]["name"], M[i]["jeu"], M[i]["k"])):
        m = M[i]; w.writerow([" ".join(str(v or "").split()) for v in (REL(m), m["jeu"], m["usage"], m["src"], m["id"], m["url"], m.get("page"), m["by"], m["lic"], m.get("lic_brut"), m.get("date"), m.get("pris"), m["relu"], m["rang"], f'{m.get("q", "")} confirmée par {m["confirme"]}' if m["src"] == "inat" else m.get("desc", "")[:120], m.get("preuve"))])
with open(OUT + "/a_confirmer.tsv", "w") as f:
    f.write("plante\turl\tpage\tauteur\tlicence\n" + "".join(f'{m["name"]}\t{m["url"]}\t{m["page"]}\t{m["by"]}\t{m["lic"]}\n' for m in conf))
for nom, test in (("afrique", lambda m: m["jeu"] != "sans licence libre" and (m["name"] in SP or m["name"] == "ndole")), ("afrique_produits", lambda m: m["jeu"] != "sans licence libre" and m["name"] in PROD and m["name"] != "ndole"), ("afrique_sanslicence", lambda m: m["jeu"] == "sans licence libre")):
    k = [i for i in K if test(M[i])]
    if not k: continue
    np.savez_compressed(f"{OUT}/vec_{nom}.npz", f=X[k], bio=B[k].astype(np.float16))
    with gzip.open(f"{OUT}/vmeta_{nom}.json.gz", "wt") as f: json.dump([dict({c: M[i].get(c) for c in ("url", "page", "src", "id", "lic", "by", "obs", "date", "q", "jeu", "usage", "relu")}, name=REL(M[i])) for i in k], f, ensure_ascii=False)
R = {}
for n in list(SP) + list(PROD):
    k = [M[i] for i in K if M[i]["name"] == n]
    R[n] = dict(deja=len([1 for m in M if m["lot"] == "deja" and m["name"] == n]), nouvelles=len(k), jeux=dict(C.Counter(m["jeu"] for m in k)), sources=dict(C.Counter(m["src"].split("/")[0] for m in k)), usage=dict(C.Counter(m["usage"] for m in k)), auteurs=len({m["by"] for m in k}), relues=dict(C.Counter(m["relu"] for m in k)), ecartees={r: v for (a, r), v in motif.items() if a == n})
    print(f"{n:26}", R[n])
json.dump(R, open(OUT + "/resume.json", "w"), ensure_ascii=False, indent=1); print("total", len(K), C.Counter(M[i]["jeu"] for i in K), C.Counter(M[i]["usage"] for i in K))
