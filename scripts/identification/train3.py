"""Version 3 : têtes réapprises avec les photos africaines (branche photos-afrique). Mêmes classes, même ordre, mêmes réglages que la version 2.
Apprend exactement les photos de attributions.tsv.gz (version 2), moins exclusions_deja_utilisees.tsv, moins les auteurs réservés au contrôle, plus usage = « apprendre ».
usage : train3.py dossier_modele_v2 dossier_photos_afrique sortie [plantes] [produits]
env : WG_ML_DIR (feat_*, meta_*), WG_V2_DIR (vec_*, vmeta_*), WG_SANS=0 pour écarter les photos sans licence libre."""
import collections, gzip, json, os, re, shutil, subprocess, sys
import numpy as np
from garde_usage import applique, verifie, ECARTEES
MO, AF, OUT = sys.argv[1:4]; PARTS = sys.argv[4:] or ["plantes", "produits"]; W, V2 = os.environ["WG_ML_DIR"], os.environ["WG_V2_DIR"]; os.makedirs(OUT, exist_ok=True); J = lambda f: json.load(gzip.open(f, "rt")); HERE = os.path.dirname(os.path.abspath(__file__))
C = json.load(open(f"{MO}/classes.json")); acc, new = C["accepted"], C["new"]; NO = len(acc); K = NO + len(new) + 1; NONE = K - 1; col = {}
for i, a in enumerate(acc):
    if a: col.setdefault(a, i)
for i, n in enumerate(new): col[n] = NO + i
ids = collections.defaultdict(set)
for l in gzip.open(f"{MO}/attributions.tsv.gz", "rt"): n, s, i, *_ = l.rstrip("\n").split("\t"); ids[n].add((s, i))
clean = lambda x: re.sub(r"\s+", " ", str(x))
excl = {(l.split("\t")[0], l.split("\t")[1], clean(l.split("\t")[2])) for l in open(f"{AF}/exclusions_deja_utilisees.tsv")} | ECARTEES
def afr(nom):
    f = f"{AF}/jeu/v{{}}_{nom}"; m = f"{AF}/jeu/vmeta_{nom}.json.gz"; return (np.load(f"{AF}/jeu/vec_{nom}.npz")["f"].astype(np.float32), J(m)) if os.path.exists(m) else (np.zeros((0, 4, 960), np.float32), [])
FA, MA = afr("afrique"); FS, MS = afr("afrique_sanslicence") if os.environ.get("WG_SANS", "1") == "1" else (np.zeros((0, 4, 960), np.float32), []); FP, MP = afr("afrique_produits"); [applique(M) for M in (MA, MS, MP)]
res = {(m["name"], m["by"]) for m in MA + MP if m["usage"] == "controle"}; stat = collections.Counter(); attr = []
def garde(m):
    k = (m["src"], clean(m["id"]))
    if k not in ids.get(m["name"], ()): return False
    if (m["name"],) + k in excl: stat["exclues"] += 1; return False
    if (m["name"], m["by"]) in res: stat["auteur réservé"] += 1; return False
    return True


def adam(X, y, w, P, epochs, lr, noise, wd=0., B=256, seed=0):
    r = np.random.default_rng(seed); n = len(X); m = [np.zeros_like(p) for p in P]; v = [np.zeros_like(p) for p in P]; t = 0; T = epochs * (n // B + 1)
    for _ in range(epochs):
        for j in np.array_split(r.permutation(n), n // B + 1):
            x = X[j] + noise * r.standard_normal((len(j), X.shape[1]), np.float32); z = x @ P[0] + P[1]; z -= z.max(1, keepdims=True); g = np.exp(z); g /= g.sum(1, keepdims=True)
            g[np.arange(len(j)), y[j]] -= 1; g *= (w[j] / w[j].sum())[:, None]; t += 1; l = lr * .5 * (1 + np.cos(np.pi * t / T))
            for q, G in enumerate((x.T @ g, g.sum(0))):
                m[q] = .9 * m[q] + .1 * G; v[q] = .999 * v[q] + .001 * G * G; P[q] -= l * (m[q] / (1 - .9 ** t) / (np.sqrt(v[q] / (1 - .999 ** t)) + 1e-8) + (wd * P[q] if q == 0 else 0))
    ww = (P[0] / sd[:, None]).T; return ww.astype(np.float32), (P[1] - ww @ mu).astype(np.float32)


old = np.load(f"{MO}/heads2.npz"); out = {k: old[k] for k in old.files}; Fp, Mp = np.load(f"{W}/feat_plants.npz")["f"].astype(np.float32), J(f"{W}/meta_plants.json.gz"); mu, sd = Fp.mean(0), Fp.std(0) + 1e-3; S = lambda f: ((f - mu) / sd).astype(np.float32); Fr, Mr = np.load(f"{W}/feat_produce.npz")["f"], J(f"{W}/meta_produce.json.gz"); produits = set(C["produce"]); neuf = collections.Counter()
if "plantes" in PARTS:
    X, y = [], []
    def lot(F, M, ok, rep=False):
        ix = [i for i, m in enumerate(M) if ok(m)]; f = np.asarray(F[ix], np.float32)
        X.append(S(f.reshape(-1, 960))); y.append(np.repeat([col[M[i]["name"]] for i in ix], f.shape[1] if f.ndim == 3 else 1)); attr.extend(M[i] for i in ix); return len(ix)
    ok = lambda m: m["name"] in col and m.get("split", "train") == "train" and garde(m)
    n = [lot(Fp, Mp, ok)]; del Fp
    for k in ("old", "old2"): F = np.load(f"{W}/feat_{k}.npz")["f"]; n.append(lot(F, J(f"{W}/meta_{k}.json.gz"), ok))
    ix = [i for i, m in enumerate(Mr) if m["name"] == "autre" and m["split"] == "train"]; X.append(S(Fr[ix].astype(np.float32))); y.append(np.full(len(ix), NONE)); n.append(len(ix)); attr += [Mr[i] for i in ix]; vu = set()
    for k in ("inat", "gbif", "commons"):
        def ok2(m):
            q = m["id"] not in vu and m["name"] in col and garde(m)
            if q: vu.add(m["id"])
            return q
        n.append(lot(np.load(f"{V2}/vec_{k}.npz")["f"], J(f"{V2}/vmeta_{k}.json.gz"), ok2))
    for F, M in ((FA, MA), (FS, MS)): n.append(lot(F, M, lambda m: m["usage"] == "apprendre" and m["name"] in col)); neuf.update(m["name"] for m in M if m["usage"] == "apprendre" and m["name"] in col)
    verifie(attr, MA + MS, "plantes")
    X, y = np.concatenate(X), np.concatenate(y); print("lots", n, "exemples", len(X), dict(stat), "ajoutées", dict(neuf), flush=True); cn = np.bincount(y, minlength=K).astype(np.float32)
    P = [np.zeros((960, K), np.float32), np.full(K, -3, np.float32)]; P[0][:, :NO] = (old["w0"] * sd).T; P[1][:NO] = old["b0"] + old["w0"] @ mu; Fo = np.load(f"{W}/feat_old.npz")["f"][:4000].astype(np.float32); P[1][:NO] -= float(np.median((S(Fo) @ P[0][:, :NO] + P[1][:NO]).max(1)))
    out["wj"], out["bj"] = adam(X, y, (1 / np.maximum(cn, 1) ** .75)[y].astype(np.float32), P, 14, 1e-3, .3); del X
if "produits" in PARTS:
    from produce_filter import BAD, FEW
    from v2 import PRODUCE
    keys = [l.split("\t")[0] for l in open(f"{HERE}/produce.tsv") if l.strip() and l[0] != "#"]; X, y, F4, M4 = [], [], [], []; seen = {m["id"] for m in Mr}; import features as FE
    gd = lambda m: (m["name"], m["src"], clean(m["id"])) not in excl and (m["name"], m["by"]) not in res
    tr = [(Fr[i][None], m) for i, m in enumerate(Mr) if m["split"] == "train" and m["name"] in keys and gd(m) and not (m["src"] == "commons" and (m["name"] in FEW or m["name"] in PRODUCE) and BAD.search(str(m["id"])))]; te = []
    for k in ("produits", "oiflickr"):
        for v, m in zip(np.load(f"{V2}/vec_{k}.npz")["f"], J(f"{V2}/vmeta_{k}.json.gz")):
            if m["name"] not in keys or m["id"] in seen or (m["src"] != "openimages" and BAD.search(str(m["id"]) if m["src"] == "commons" else "")) or not gd(m): continue
            seen.add(m["id"]); (te if FE.h(m["by"]) % 4 == 0 else tr).append((v, m))
    aj = [(v, m) for v, m in zip(FP, MP) if m["name"] in keys]; tr += [q for q in aj if q[1]["usage"] == "apprendre"]; te += [q for q in aj if q[1]["usage"] == "controle"]; verifie([m for _, m in tr], MP, "produits"); cnt = collections.Counter(m["name"] for _, m in tr); F0 = np.load(f"{W}/feat_old.npz")["f"]; r = np.random.default_rng(0).permutation(len(F0))[:2500]
    Ra = [i for i, m in enumerate(Mr) if m["name"] == "autre" and m["split"] == "train"]
    def tete(drop):
        ku = [k for k in keys if cnt[k] >= 15 and k not in drop]; kc = {k: i for i, k in enumerate(ku)}; a = [(v, m) for v, m in tr if m["name"] in kc]; X = np.concatenate([S(v.astype(np.float32)) for v, _ in a] + [S(Fr[Ra].astype(np.float32)), S(F0[r].astype(np.float32))]); y = np.r_[np.concatenate([np.full(len(v), kc[m["name"]]) for v, m in a]), np.full(len(Ra) + len(r), len(ku))].astype(int); c = np.bincount(y); w = (1 / np.sqrt(c))[y] * np.where(y == len(ku), 4, 1)
        return ku, kc, *adam(X, y, w.astype(np.float32), [np.zeros((960, len(ku) + 1), np.float32), np.zeros(len(ku) + 1, np.float32)], 25, 1e-3, .3, wd=5.)
    ku, kc, wf, bf = tete(()); rg = lambda k: [int((-(z := (v[0].astype(np.float32) @ wf.T + bf))).argsort().tolist().index(kc[k])) for v, m in te if m["name"] == k]
    drop = [k for k in ku if k not in produits and ((q := rg(k)) is not None) and (len(q) < 5 or np.mean([x < 5 for x in q]) < .5)]; print("produits nouveaux", {k: (cnt[k], rg(k)) for k in ku if k not in produits}, "écartés", drop, flush=True)
    if drop: ku, kc, wf, bf = tete(drop)
    out["wf"], out["bf"] = wf, bf; C["produce"] = ku; attr += [m for _, m in tr if m["name"] in kc]
    np.savez(f"{OUT}/produits_controle.npz", f=np.stack([v[0] for v, _ in te])); json.dump([m for _, m in te], open(f"{OUT}/produits_controle.json", "w"))
np.savez(f"{OUT}/heads2.npz", **out); json.dump(C, open(f"{OUT}/classes.json", "w"), ensure_ascii=False); shutil.copy(f"{MO}/backbone.tflite", OUT)
subprocess.run([sys.executable, f"{HERE}/export2.py", OUT, f"{OUT}/assets"], check=True)
with gzip.open(f"{OUT}/attributions.tsv.gz", "wt") as g:
    g.write("nom\tsource\tidentifiant\tlicence\tauteur\n")
    for m in attr: g.write("\t".join(clean(m.get(k, "")) for k in ("name", "src", "id", "lic", "by")) + "\n")
print("écrit", len(attr), collections.Counter(m["lic"] for m in attr))
