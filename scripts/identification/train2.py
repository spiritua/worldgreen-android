"""Version 2 : même code et mêmes mesures pour deux modèles.
  train2.py libre   photos CC0 / CC BY / CC BY-SA seulement
  train2.py essai   en plus, photos CC BY-NC et CC BY-NC-SA (version d'essai : à remplacer ou à valider avant le Play Store)
  ajouter « banc » pour la mesure finale : lue une seule fois, réglages figés ci-dessous.
Réponse = a x Iris d'origine + (1 - a) x tête réapprise, avec a = LAMBDA x (part que la tête réapprise donne aux espèces d'Iris) ^ GAMMA :
Iris n'a pas voix au chapitre quand la photo semble montrer une espèce qu'il ne connaît pas."""
import collections, csv, gzip, json, os, re, shutil, struct, subprocess, sys
import numpy as np
from common import W, Names
import features
from v2 import PLANTS, PRODUCE, FREE, NC
from garde_usage import applique, lot_africain, verifie

KIND = sys.argv[1]; FINAL = "banc" in sys.argv[2:]; OK = FREE | (NC if KIND == "essai" else set())
LAMBDA, GAMMA, LR, EPOCHS, NOISE, CW = .6, .3, 1e-3, 14, .3, .75        # figés le 23 déc. 2026, avant toute lecture du banc final
MIN_PHOTOS, MIN_AUTHORS, SURE = 8, 3, 25                      # moins de SURE photos d'apprentissage : espèce « peu sûre »
V2 = os.environ.get("WG_V2_DIR", os.path.join(W, "v2")); AFRIQUE = lot_africain(os.environ["WG_AFRIQUE"]) if os.environ.get("WG_AFRIQUE") else []   # dossier photos_afrique : obligatoire dès qu'un lot porte une colonne usage
OUT = os.path.join(os.environ.get("WG_ML_OUT", W), KIND); os.makedirs(OUT, exist_ok=True)


def lot(n):
    return np.load(os.path.join(W, f"feat_{n}.npz"))["f"].astype(np.float32), json.load(gzip.open(os.path.join(W, f"meta_{n}.json.gz"), "rt"))


def lot2(n):
    f = os.path.join(V2, f"vec_{n}.npz")
    if not os.path.exists(f): print("lot absent", n); return np.zeros((0, 4, 960), np.float32), []
    M = json.load(gzip.open(os.path.join(V2, f"vmeta_{n}.json.gz"), "rt")); u = [m for m in M if "usage" in m]
    if u: assert AFRIQUE, "lot avec colonne usage : indiquer WG_AFRIQUE"; applique(u)
    return np.load(f)["f"].astype(np.float32), M


names = Names()
Fp, Mp = lot("plants"); (Fo, Mo), (Fq, Mq) = lot("old"), lot("old2"); Fo = np.concatenate([Fo, Fq]); Mo = Mo + Mq; Fr, Mr = lot("produce")
held = {m["id"] for m in Mo if m["split"] == "holdout"}
for m in Mo:
    if m["split"] == "train" and m["id"] in held: m["split"] = "x"
H = np.load(os.path.join(W, "iris_head.npz")); W0, b0 = H["w"], H["b"]
mj = json.load(open(os.path.join(W, "iris_model.json"))); labs = [mj["species"].get(l, l) for l in open(os.path.join(W, "iris_labels.txt")).read().split()]
acc = [names.accepted(l) for l in labs]; NO = len(labs); col = {}
for i, a in enumerate(acc):
    if a: col.setdefault(a, i)
v1 = {m["name"] for m in Mp if m["split"] == "train"} - set(col)

# ------------------------------------------------ lots v2 : espèces
X4, M4, seen = [], [], set()
for n in ("inat", "gbif", "commons", "flickr"):
    f, m = lot2(n)
    for v, x in zip(f, m):
        if x["name"] in PRODUCE or x["name"] in col or x["name"] in v1 or x["id"] in seen: continue
        seen.add(x["id"]); X4.append(v); M4.append(x)
X4 = np.stack(X4); by = collections.defaultdict(list)
for i, x in enumerate(M4): by[x["name"]].append(i)
rare, few = [], set()
for sp, ix in sorted(by.items()):
    usage = lambda i: M4[i].get("usage"); libre = [i for i in ix if usage(i) in (None, "apprendre")]      # la colonne usage l'emporte sur le partage par auteur
    tr = [i for i in libre if usage(i) == "apprendre" or features.h(M4[i]["by"]) % 4]; te = [i for i in ix if i not in set(tr) and usage(i) != "ecartee"]
    allowed = [i for i in ix if M4[i]["lic"] in OK]
    if len(allowed) < 14: tr, te = libre, [i for i in ix if usage(i) in ("controle", "mesure")]                      # trop peu de photos : tout sert à apprendre, espèce « non mesurée »
    tr = [i for i in tr if M4[i]["lic"] in OK]
    if len(tr) < MIN_PHOTOS or len({M4[i]["by"] for i in tr}) < MIN_AUTHORS: continue
    rare.append(sp)
    if len(tr) < SURE: few.add(sp)
    for i in tr: M4[i]["split"] = "train"
    for i in te: M4[i]["split"] = "final"
new = sorted(v1) + rare
for i, n in enumerate(new): col[n] = NO + i
K = NO + len(new) + 1; NONE = K - 1; cn_v1 = collections.Counter(m["name"] for m in Mp if m["split"] == "train")
few |= {s for s in v1 if cn_v1[s] < SURE}
mu, sd = Fp.mean(0), Fp.std(0) + 1e-3; S = lambda f: ((f - mu) / sd).astype(np.float32)
none = lambda m: NONE if m["name"] == "autre" else -1
def ys(M, s, f=lambda m: col.get(m["name"], -1)): return np.array([f(m) if m.get("split") == s else -1 for m in M], int)
def lse(z): m = z.max(1, keepdims=True); return m + np.log(np.exp(z - m).sum(1, keepdims=True))
def sm(z): return np.exp(z - lse(z))


def adam(X, y, w, P, epochs, lr, noise, wd=0., B=256, seed=0):
    r = np.random.default_rng(seed); n = len(X); m = [np.zeros_like(p) for p in P]; v = [np.zeros_like(p) for p in P]; t = 0; T = epochs * (n // B + 1)
    for _ in range(epochs):
        for j in np.array_split(r.permutation(n), n // B + 1):
            x = X[j] + noise * r.standard_normal((len(j), X.shape[1]), np.float32)
            z = x @ P[0] + P[1]; z -= z.max(1, keepdims=True); g = np.exp(z); g /= g.sum(1, keepdims=True)
            g[np.arange(len(j)), y[j]] -= 1; g *= (w[j] / w[j].sum())[:, None]; t += 1; l = lr * .5 * (1 + np.cos(np.pi * t / T))
            for q, G in enumerate((x.T @ g, g.sum(0))):
                m[q] = .9 * m[q] + .1 * G; v[q] = .999 * v[q] + .001 * G * G
                P[q] -= l * (m[q] / (1 - .9 ** t) / (np.sqrt(v[q] / (1 - .999 ** t)) + 1e-8) + (wd * P[q] if q == 0 else 0))
    ww = (P[0] / sd[:, None]).T; return ww.astype(np.float32), (P[1] - ww @ mu).astype(np.float32)


# ------------------------------------------------ plantes
ty, oy, cy, ry = ys(Mp, "train"), ys(Mo, "train"), ys(Mr, "train", none), ys(M4, "train")
a, b_, c, d = (np.where(q >= 0)[0] for q in (ty, oy, cy, ry))
verifie([m for M in (Mp, Mo, M4) for m in M if m.get("split") == "train"], AFRIQUE, "plantes")
X = np.concatenate([S(Fp[a]), S(Fo[b_]), S(Fr[c]), S(X4[d].reshape(-1, 960))]); y = np.concatenate([ty[a], oy[b_], cy[c], np.repeat(ry[d], 4)])
print(KIND, "| espèces Iris", len({x for x in acc if x}), "v1", len(v1), "v2", len(rare), "peu sûres", len(few), "| photos", len(a), len(b_), len(c), len(d), flush=True)
P = [np.zeros((960, K), np.float32), np.full(K, -3, np.float32)]; P[0][:, :NO] = (W0 * sd).T; P[1][:NO] = b0 + W0 @ mu
P[1][:NO] -= float(np.median((S(Fo[b_[:4000]]) @ P[0][:, :NO] + P[1][:NO]).max(1)))
cn = np.bincount(y, minlength=K).astype(np.float32); done = os.path.join(OUT, "tete_plantes.npz")   # déjà apprise avec ces réglages : reprise
if os.path.exists(done): z = np.load(done, allow_pickle=True); assert list(z["new"]) == new and int(z["n"]) == len(X); wj, bj = z["w"], z["b"]
else: wj, bj = adam(X, y, (1 / np.maximum(cn, 1) ** CW)[y], P, EPOCHS, LR, NOISE); np.savez_compressed(done, w=wj, b=bj, new=np.array(new), n=len(X))
del X

# ------------------------------------------------ fruits et légumes
from produce_filter import BAD, FEW
keys = [r[0] for r in features.table()]; Y4, N4 = [], []; seen = {m["id"] for m in Mr}
for n in ("produits", "flickr", "oiflickr"):
    f, m = lot2(n)
    for v, x in zip(f, m):
        if x["name"] not in keys or x["id"] in seen or x["lic"] not in OK or (x["src"] != "openimages" and BAD.search(str(x["id"]) if x["src"] == "commons" else "")): continue
        seen.add(x["id"]); Y4.append(v); N4.append(dict(x, split={"apprendre": "train", "controle": "final", "mesure": "final", "ecartee": "x"}.get(x.get("usage")) or ("final" if features.h(x["by"]) % 4 == 0 else "train")))
good = [not (m["src"] == "commons" and (m["name"] in FEW or m["name"] in PRODUCE) and BAD.search(str(m["id"]))) for m in Mr]
Y4 = np.stack(Y4); cnt = collections.Counter(m["name"] for g, m in zip(good, Mr) if g and m["split"] == "train") + collections.Counter(m["name"] for m in N4 if m["split"] == "train")


def produce(drop=()):
    ku = [k for k in keys if cnt[k] >= 15 and k not in drop]; kc = {k: i for i, k in enumerate(ku)}; kc["autre"] = len(ku)
    t1 = np.array([kc.get(m["name"], -1) if g and m["split"] == "train" else -1 for g, m in zip(good, Mr)]); t2 = np.array([kc.get(m["name"], -1) if m["split"] == "train" else -1 for m in N4])
    i1, i2 = np.where(t1 >= 0)[0], np.where(t2 >= 0)[0]; r = np.random.default_rng(0).permutation(b_)[:2500]
    X = np.concatenate([S(Fr[i1]), S(Fo[r]), S(Y4[i2].reshape(-1, 960))]); y = np.r_[t1[i1], np.full(len(r), len(ku)), np.repeat(t2[i2], 4)]
    c = np.bincount(y); w = (1 / np.sqrt(c))[y] * np.where(y == len(ku), 4, 1)
    wf, bf = adam(X, y, w.astype(np.float32), [np.zeros((960, len(ku) + 1), np.float32), np.zeros(len(ku) + 1, np.float32)], 25, 1e-3, .3, wd=5.); return ku, kc, wf, bf


verifie([m for g, m in zip(good, Mr) if g and m["split"] == "train"] + [m for m in N4 if m["split"] == "train"], AFRIQUE, "produits")
ku, kc, wf, bf = produce()
# règle fixée d'avance : un produit ajouté en v2 n'est gardé que s'il a au moins 5 photos de contrôle et une bonne réponse sur deux parmi les 5 premières
te = [(i, m) for i, m in enumerate(N4) if m["split"] == "final"]
if FINAL:
    Z = S(Y4[[i for i, _ in te], 0]); Z = Y4[[i for i, _ in te], 0] @ wf.T + bf; drop = []
    for k in PRODUCE:
        q = [j for j, (_, m) in enumerate(te) if m["name"] == k]
        if k in kc and (len(q) < 5 or np.mean([kc[k] in np.argsort(-Z[j])[:5] for j in q]) < .5): drop.append(k)
    print("produits écartés", drop, "| absents", [k for k in keys if k not in ku])
    if drop: ku, kc, wf, bf = produce(drop)

# ------------------------------------------------ export
np.savez(os.path.join(OUT, "heads2.npz"), w0=W0, b0=b0, wj=wj, bj=bj, wf=wf, bf=bf, lam=LAMBDA, gam=GAMMA)
json.dump(dict(iris=labs, accepted=acc, new=new, few=sorted(few), produce=ku, kind=KIND), open(os.path.join(OUT, "classes.json"), "w"), ensure_ascii=False)
shutil.copy(os.path.join(W, "backbone.tflite"), OUT); sys.stdout.flush()
subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "export2.py"), OUT, os.path.join(OUT, "assets")], check=True)
with gzip.open(os.path.join(OUT, "attributions.tsv.gz"), "wt") as g:
    g.write("nom\tsource\tidentifiant\tlicence\tauteur\n")
    for M in (Mp, Mo, [m for q, m in zip(good, Mr) if q], [m for m in M4], N4):
        for m in M:
            if m.get("split") == "train": g.write("\t".join(re.sub(r"\s+", " ", str(m.get(k, ""))) for k in ("name", "src", "id", "lic", "by")) + "\n")

# ------------------------------------------------ mesures sur les fichiers que l'appli lit
raw = open(os.path.join(OUT, "assets", "tetes.bin"), "rb").read(); pos = 12; lam, gam = struct.unpack_from("<ff", raw, 4); heads = []
for _ in range(3):
    n, dim = struct.unpack_from("<ii", raw, pos); pos += 8
    sc = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n; bi = np.frombuffer(raw, "<f4", n, pos); pos += 4 * n
    heads.append((np.frombuffer(raw, np.int8, n * dim, pos).reshape(n, dim).astype(np.float32) * sc[:, None], bi)); pos += n * dim


def group(P, accs):
    P = P.copy()
    for i, x in enumerate(accs):
        if x and col.get(x, i) != i: P[:, col[x]] += P[:, i]; P[:, i] = 0
    return P


iris = lambda f: group(np.pad(sm(f @ heads[0][0].T + heads[0][1]), ((0, 0), (0, K - NO))), acc)


def mix(f):
    J = sm(f @ heads[1][0].T + heads[1][1]); a = lam * J[:, :NO].sum(1, keepdims=True) ** gam
    return a * iris(f) + (1 - a) * group(J, acc)


O = np.load(os.path.join(W, "v1", "heads.npz")); CO = json.load(open(os.path.join(W, "v1", "classes.json")))   # version actuelle de l'appli


def current(f):
    z = f @ O["wp"].T + O["bp"]; z[:, :NO] -= lse(z[:, :NO]); p = sm(z / float(O["tp"])); q = np.zeros((len(f), K), np.float32); q[:, :NO] = p[:, :NO]
    for i, n in enumerate(CO["new"]): q[:, col[n]] = p[:, NO + i]
    q[:, NONE] = p[:, -1]; return group(q, acc)


def topk(P, t, k): return round(100 * float((np.argpartition(-P, k, 1)[:, :k] == t[:, None]).any(1).mean()), 1)
rep = {"reglages": dict(LAMBDA=LAMBDA, GAMMA=GAMMA, LR=LR, EPOCHS=EPOCHS, NOISE=NOISE, CW=CW), "especes": len({x for x in acc if x}) + len(new), "ajoutees_v2": len(rare), "peu_sures": len(few), "aliments": len(ku), "mesures": {}, "par_espece": {}, "produits": {}}


def show(tag, F, t, models=(("nouveau", mix), ("actuel", current), ("iris_seul", iris))):
    rep["mesures"][tag] = r = dict(n=len(t), especes=len(set(t.tolist())))
    for nm, f in models:
        p = f(F); c = p[:, :NONE].max(1); hit = p.argmax(1) == t
        r[nm] = dict(top1=topk(p, t, 1), top5=topk(p, t, 5), seuils={str(s): [round(100 * float((c >= s).mean()), 1), round(100 * float(hit[c >= s].mean()), 1) if (c >= s).any() else None] for s in (.4, .5, .6, .7, .8, .9)})
    print(tag, {k: (v if not isinstance(v, dict) else (v["top1"], v["top5"])) for k, v in r.items()}, "seuils", r["nouveau"]["seuils"], flush=True)


tgt = lambda M: np.array([col.get(m["name"], 10 ** 6) for m in M])
h1, h2 = ys(Mp, "holdout"), ys(Mo, "holdout"); show("controle_ajoutees_v1", Fp[h1 >= 0], h1[h1 >= 0]); show("controle_iris", Fo[h2 >= 0], h2[h2 >= 0])
hn = ys(Mr, "test", none); p = mix(Fr[hn >= 0]); rep["pas_une_plante"] = dict(n=int((hn >= 0).sum()), rejete=round(100 * float((p.argmax(1) == NONE).mean()), 1), affirme=round(100 * float((p[:, :NONE].max(1) >= .8).mean()), 1)); print(rep["pas_une_plante"])
if FINAL:
    Fb, Mb = lot2("banc"); Fb = Fb[:, 0]; tb = tgt(Mb); g = np.array([m["q"] for m in Mb])
    for k in ("afrique", "courantes", "tirage"): show("banc_" + k, Fb[g == k], tb[g == k])
    show("banc_afrique_courantes", Fb[g != "tirage"], tb[g != "tirage"]); show("banc_tout", Fb, tb)
    q = ys(M4, "final"); ix = np.where(q >= 0)[0]; show("especes_v2_auteurs_reserves", X4[ix, 0], q[ix])
    F2 = np.concatenate([X4[ix, 0], Fb]); T2 = np.r_[q[ix], tb]; N2 = [M4[i]["name"] for i in ix] + [m["name"] for m in Mb]; pn, pc = mix(F2), current(F2)
    from evaluate import AFRICA
    AF = {names.accepted(x.strip()) for x in AFRICA.split(";")}
    for sp in sorted(set(rare) | AF - {None}):
        j = [i for i, n in enumerate(N2) if n == sp]; e = dict(photos_controle=len(j), apprentissage=int(sum(m["name"] == sp and m.get("split") == "train" for M in (Mp, Mo, M4) for m in M)), africaine_visee=sp in PLANTS, peu_sure=sp in few, au_modele=sp in col)
        if len(j) >= 5 and sp in col: t = T2[j]; e.update(top1=topk(pn[j], t, 1), top5=topk(pn[j], t, 5), avant=[topk(pc[j], t, 1), topk(pc[j], t, 5)])
        else: e["mesure"] = "non mesurée"
        rep["par_espece"][sp] = e
    for sp in PLANTS: print(sp, rep["par_espece"].get(sp))
    # produits
    fz = lambda f: sm(f @ heads[2][0].T + heads[2][1]); te = [(i, m) for i, m in enumerate(N4) if m["split"] == "final" and m["name"] in kc]
    Fz = Y4[[i for i, _ in te], 0]; t = np.array([kc[m["name"]] for _, m in te]); p = fz(Fz); of = CO["produce"]; po = sm((Fz @ O["wf"].T + O["bf"]) / float(O["tf"])); to = np.array([of.index(m["name"]) if m["name"] in of else 10 ** 6 for _, m in te])
    rep["mesures"]["produits"] = r = dict(n=len(t), nouveau=[topk(p, t, 1), topk(p, t, 5)], actuel=[topk(po, to, 1), topk(po, to, 5)]); c = p[:, :-1].max(1); hit = p.argmax(1) == t
    r["seuils"] = {str(s): [round(100 * float((c >= s).mean()), 1), round(100 * float(hit[c >= s].mean()), 1)] for s in (.4, .5, .6, .7, .8, .9)}; k = to < 10 ** 6; r["produits_deja_connus"] = dict(n=int(k.sum()), nouveau=[topk(p[k], t[k], 1), topk(p[k], t[k], 5)], actuel=[topk(po[k], to[k], 1), topk(po[k], to[k], 5)]); print("produits", r)
    for n in ku:
        j = t == kc[n]; rep["produits"][n] = dict(photos_controle=int(j.sum()), apprentissage=cnt[n], **(dict(top1=topk(p[j], t[j], 1), top5=topk(p[j], t[j], 5)) if j.sum() >= 5 else dict(mesure="non mesuré")))
    print({k: rep["produits"].get(k) for k in PRODUCE})
rep["licences"] = dict(collections.Counter(m["lic"] for M in (Mp, Mo, M4, N4) for m in M if m.get("split") == "train")); print(rep["licences"])
json.dump(rep, open(os.path.join(OUT, "mesures.json" if FINAL else "controle.json"), "w"), ensure_ascii=False, indent=1)
