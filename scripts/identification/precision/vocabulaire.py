"""Vocabulaire élargi : pour chaque photo, meilleurs noms du catalogue selon BioCLIP 2, rangés par rapport au lieu (dans la zone, région voisine, ailleurs).
  vocabulaire.py <cal|final> <étages> <sortes>     étages : 20000,100000,166000,0 (0 = tout) ; sortes : a,c,m (m = moyenne des deux)
Entrées : WG_VEC (vecteurs de photos), WG_NOMS (noms_*.npz), WG_FIA, WG_R (mo/), WG_GRILLE. Sortie : WG_OUT/voc_<lot>_<étage>_<sorte>.npz (identifiants du catalogue, scores)."""
import glob, os, sys, time
import numpy as np
lotv, etages, sortes = sys.argv[1], [int(x) for x in sys.argv[2].split(",")], sys.argv[3].split(","); O = os.environ["WG_OUT"]; os.makedirs(O, exist_ok=True)
sys.argv = [sys.argv[0], os.environ["WG_FIA"], os.environ["WG_R"] + "/mo", os.environ["WG_GRILLE"]]; exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "fiable_mesure.py")).read())
import torch
from common import db
torch.set_num_threads(os.cpu_count()); KD, KV, KA = 25, 10, 10
con = db("catalogue", "catalogue"); sp = con.execute("SELECT id, name, native, introduced FROM species ORDER BY id").fetchall(); ids = np.array([r[0] for r in sp], np.int32); ci = {c: i for i, c in enumerate(cs)}
Z3 = np.zeros((len(sp), len(cs)), bool)
for i, r in enumerate(sp):
    for c in ((r[2] or "") + "," + (r[3] or "")).split(","):
        if c in ci: Z3[i, ci[c]] = 1
u2 = sorted(set(R2.tolist())); Z2 = np.stack([Z3[:, R2 == u].any(1) for u in u2], 1); r2i = np.array([u2.index(x) for x in R2])
photo = {a for a, in con.execute("SELECT DISTINCT species_id FROM photo WHERE src = 0")}; ph = np.array([i in photo for i in ids]); connu = np.array([r[1] in col for r in sp]); nz_ = Z3.sum(1); print("espèces", len(sp), "avec photo iNaturalist", ph.sum(), "connues", connu.sum(), "sans zone", (nz_ == 0).sum(), flush=True)
ordre = np.lexsort((ids, -nz_, ~ph, ~connu))      # connues, puis avec photo de terrain, puis les plus répandues
V = {}
for s in ("a", "c"):
    if not any(x[0] in (s, "m") for x in sortes): continue
    F_ = sorted(glob.glob(f"{os.environ['WG_NOMS']}/**/noms_{s}_*.npz", recursive=True)); d = [np.load(f) for f in F_]; k = np.concatenate([x["id"] for x in d]); o = np.argsort(k); assert (k[o] == ids).all(); V[s] = (np.concatenate([x["q"] for x in d]).astype(np.float32) * np.concatenate([x["s"] for x in d])[:, None])[o]; print(s, V[s].shape, flush=True)
if any(x[0] == "m" for x in sortes): V["m"] = V["a"] + V["c"]; V["m"] /= np.linalg.norm(V["m"], axis=1, keepdims=True)
# Variantes compressées : « a:p256 » = 256 axes principaux sur 8 bits ; « a:b4 » = 768 valeurs sur 4 bits ; « a:p384b4 » = les deux.
def compresse(X, code):
    import re
    X = X - 0; mo = X[ph].mean(0); d = re.search(r"p(\d+)", code); b = 4 if "b4" in code else 8; q = 2 ** (b - 1) - 1; Y = X
    if d: C_ = np.cov((X[ph][::5] - mo).T); w, U = np.linalg.eigh(C_); U = U[:, ::-1][:, :int(d[1])]; Y = (X - mo) @ U
    m_ = np.abs(Y).max(1, keepdims=True) if b == 8 else np.quantile(np.abs(Y), .99, 1, keepdims=True); Y = np.clip(np.round(Y / m_ * q), -q, q) * m_ / q
    return ((Y @ U.T + mo) if d else Y).astype(np.float32)
for s in sortes:
    if ":" in s: V[s] = compresse(V[s.split(":")[0]], s.split(":")[1]); print(s, "cosinus moyen", float((V[s] * V[s.split(":")[0]]).sum(1)[ph].mean()), flush=True)
vec = {}
for f in glob.glob(f"{os.environ['WG_VEC']}/v_*.npz"): z = np.load(f); vec.update(zip(z["id"].tolist(), z["b"]))
M = [m for f in sorted(glob.glob(f"{os.environ['WG_FIA']}/fv_*.json.gz")) for m in J(f) if (F.h("cal" + m["by"]) % 2 == 0) == (lotv == "cal") and m["id"] in vec]; Q = np.stack([vec[m["id"]] for m in M]).astype(np.float32); print("photos", len(M), flush=True)
for e in etages:
    ix = np.sort(ordre[:e]) if e else np.arange(len(sp)); z3, z2 = torch.tensor(Z3[ix]), torch.tensor(Z2[ix])
    for s in sortes:
        W_ = torch.tensor(V[s][ix].T); I_, S_ = np.zeros((len(M), KD + KV + KA), np.int32), np.full((len(M), KD + KV + KA), -9, np.float16); t0 = time.time()
        for a in range(0, len(M), 64):
            P = torch.tensor(Q[a:a + 64]) @ W_
            for j in range(len(P)):
                p = P[j]; z = zones(M[a + j])
                if z: d = z3[:, z].any(1); v = z2[:, sorted(set(r2i[z].tolist()))].any(1) & ~d; groupes = ((d, 0, KD), (v, KD, KV), (~d & ~v, KD + KV, KA))
                else: groupes = ((torch.ones(len(ix), dtype=bool), 0, KD),)
                for g, o, k in groupes: t = torch.where(g, p, -9.).topk(k); I_[a + j, o:o + k] = ids[ix[t.indices.numpy()]]; S_[a + j, o:o + k] = t.values.numpy()
        np.savez_compressed(f"{O}/voc_{lotv}_{e}_{s.replace(":", "")}.npz", id=np.array([m["id"] for m in M]), sp=I_, s=S_); print(e, s, len(ix), "noms", round(time.time() - t0), "s", flush=True)
