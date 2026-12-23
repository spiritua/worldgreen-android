"""Pack du mode précision : noms.bin (vecteurs réduits, zones, partage connues / autres) et tete.bin (WGP2, avec seuils), lus par domain/WideNames.kt et domain/Precision.kt.
  noms_bin.py construire <axes> <perte admise>   réglé sur le calage, validation croisée par auteur ; réglages figés dans reglages2.json
  noms_bin.py final                              lecture du banc neuf avec les fichiers produits
Mêmes calculs que l'appli, à partir des fichiers eux-mêmes. Dossiers : ceux de tete.py, plus WG_NOMS (noms_a_*.npz) ; WG_P contient la tête réglée (tete.bin, WGP1)."""
import os, sys
ARG = sys.argv[1:]; sys.argv = [sys.argv[0], "0", "a"]; exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "elargi.py")).read().split("\nif __name__ == ")[0])
from common import db
NF = 12; REG = {c: R2[i] for i, c in enumerate(cs)}; GENRE = lambda n: n.split(" ")[0]


def ecrire_noms(axes):
    con = db("catalogue", "catalogue"); ph = {a for a, in con.execute("SELECT DISTINCT species_id FROM photo WHERE src = 0")}; sp_ = [r for r in con.execute("SELECT id, name, native, introduced FROM species ORDER BY id") if r[0] in ph or r[1] in col]
    F_ = sorted(glob.glob(f"{os.environ['WG_NOMS']}/**/noms_a_*.npz", recursive=True)); d = [np.load(f) for f in F_]; k = np.concatenate([x["id"] for x in d]); X = np.concatenate([x["q"] for x in d]).astype(np.float32) * np.concatenate([x["s"] for x in d])[:, None]; o = {int(i): j for j, i in enumerate(k)}; X = X[[o[r[0]] for r in sp_]]
    mo = X.mean(0); w, U = np.linalg.eigh(np.cov((X[::5] - mo).T)); U = U[:, ::-1][:, :axes].astype(np.float32); Y = (X - mo) @ U; sc = np.abs(Y).max(1) / 127; q = np.clip(np.round(Y / sc[:, None]), -127, 127).astype(np.int8); print("noms", len(sp_), "cosinus moyen", float(((q * sc[:, None]) @ U.T + mo)[::20].astype(np.float32).ravel() @ X[::20].ravel() / len(X[::20])))
    ci = {c: i for i, c in enumerate(cs)}; Zl = [sorted({ci[c] for c in ((r[2] or "") + "," + (r[3] or "")).split(",") if c in ci}) for r in sp_]; za = np.r_[0, np.cumsum([len(z) for z in Zl])].astype("<i4"); nb = [r[1].encode() for r in sp_]; na = np.r_[0, np.cumsum([len(n) for n in nb])].astype("<i4")
    return dict(n=len(sp_), d=axes, mean=mo.astype("<f4"), axes=U.T.astype("<f4"), scale=sc.astype("<f4"), known=np.array([col.get(r[1], -1) for r in sp_], "<i2"), za=za, zi=np.array([x for z in Zl for x in z], "<i2"), na=na, nb=b"".join(nb), q=q, sharp=120., near=.05, far=.01, mu=np.zeros(NF), sd=np.ones(NF), coef=np.zeros(2 * NF), bias=0.)


def octets(W_):
    f = lambda a: np.asarray(a, "<f4").tobytes(); return b"WGN1" + struct.pack("<iiiiifff", W_["n"], W_["d"], len(W_["mean"]), len(cs), NF, W_["sharp"], W_["near"], W_["far"]) + "".join(cs).encode() + bytes(int(x) for x in R2) + f(W_["mean"]) + f(W_["axes"]) + f(W_["mu"]) + f(W_["sd"]) + f(W_["coef"]) + struct.pack("<f", W_["bias"]) + f(W_["scale"]) + W_["known"].tobytes() + W_["za"].tobytes() + W_["zi"].tobytes() + W_["na"].tobytes() + W_["nb"] + W_["q"].tobytes()


def lire_noms(p):
    r = open(p, "rb").read(); assert r[:4] == b"WGN1"; n, d, D_, nz_, nf, sharp, near, far = struct.unpack_from("<iiiiifff", r, 4); p = 36 + 4 * nz_; o = {}
    assert r[36:36 + 3 * nz_].decode() == "".join(cs)
    for k, t, m in (("mean", "<f4", D_), ("axes", "<f4", d * D_), ("mu", "<f4", nf), ("sd", "<f4", nf), ("coef", "<f4", 2 * nf), ("bias", "<f4", 1), ("scale", "<f4", n), ("known", "<i2", n), ("za", "<i4", n + 1)): o[k] = np.frombuffer(r, t, m, p); p += o[k].nbytes
    for k, t, m in (("zi", "<i2", int(o["za"][-1])), ("na", "<i4", n + 1)): o[k] = np.frombuffer(r, t, m, p); p += o[k].nbytes
    nb = r[p:p + int(o["na"][-1])]; p += len(nb); o["q"] = np.frombuffer(r, np.int8, n * d, p).reshape(n, d); assert p + n * d == len(r); o["noms"] = [nb[a:b].decode() for a, b in zip(o["na"][:-1], o["na"][1:])]; o["axes"] = o["axes"].reshape(d, D_); o.update(sharp=sharp, near=near, far=far, bias=float(o["bias"][0])); return o


def balayer(W_, Z, M):
    """Par photo : cosinus des espèces connues, et candidats hors tête (indices, cosinus, groupe), sans puis avec lieu."""
    n = len(W_["noms"]); vk = np.where(W_["known"] >= 0)[0]; N = np.full((len(Z), K), -9., np.float32); hors = W_["known"] < 0; Zm = np.zeros((n, len(cs)), bool); Zm[np.repeat(np.arange(n), np.diff(W_["za"])), W_["zi"]] = 1; u2 = sorted(set(R2.tolist())); r2 = np.array([u2.index(x) for x in R2]); Z2 = np.stack([Zm[:, R2 == u].any(1) for u in u2], 1)
    V = W_["q"].astype(np.float32) * W_["scale"][:, None]; S = [[np.full((len(Z), 45), -1, np.int32), np.full((len(Z), 45), -9., np.float32)] for _ in (0, 1)]
    for a in range(0, len(Z), 256):
        P = (Z[a:a + 256] @ W_["axes"].T) @ V.T + (Z[a:a + 256] @ W_["mean"])[:, None]
        for j, p in enumerate(P):
            N[a + j, W_["known"][vk]] = p[vk]; z = zones(M[a + j])
            for geo in (0, 1):
                if geo and z: dd = Zm[:, z].any(1); vv = Z2[:, sorted(set(r2[z].tolist()))].any(1) & ~dd; gs = ((dd, 0, 25), (vv, 25, 10), (~dd & ~vv, 35, 10))
                else: gs = ((np.ones(n, bool), 0, 25),)
                for g, o, k in gs:
                    i = np.where(g & hors)[0]
                    if len(i) == 0: continue
                    t = i[np.argpartition(-p[i], min(k, len(i)) - 1)[:k]]; t = t[np.argsort(-p[t])]; S[geo][0][a + j, o:o + len(t)] = t; S[geo][1][a + j, o:o + len(t)] = p[t]
    return N, S


def partage(W_, P, Q4, N, ix, s, geo):
    u = W_["sharp"] * s + (np.log(np.array([1, W_["near"], W_["far"]]))[GR] if geo else 0); u[s < -1] = -1e4; p = sm(u); o = np.argsort(-p, 1); U_ = tuple(np.take_along_axis(x, o, 1) for x in (ix, p, s)); return U_, indices(P, Q4, N, U_)


def porte_fichier(W_, f): x = (f - W_["mu"]) / W_["sd"]; return np.concatenate([x, np.clip(x, -4, 4) ** 2], 1) @ W_["coef"] + W_["bias"]


def reponses(W_, P, U_, g):
    """Dix-huit premières réponses : noms, scores, vient de la tête ? ; genre dominant et sa somme."""
    p = 1 / (1 + np.exp(-g)); ko = np.argsort(-P[:, :NONE], 1)[:, :12]; R_ = []
    ge = np.array([GENRE(n) if n else "" for n in names]); ug, gi = np.unique(ge, return_inverse=True); Gs = np.zeros((len(P), len(ug)), np.float32); np.add.at(Gs.T, gi, P.T); Gs[:, ug == ""] = 0
    for i in range(len(P)):
        L_ = [(p[i] * P[i, k], names[k], True) for k in ko[i]] + [((1 - p[i]) * U_[1][i, k], W_["noms"][U_[0][i, k]], False) for k in range(12) if U_[0][i, k] >= 0]; L_.sort(key=lambda x: -x[0]); h = collections.Counter({ug[k]: p[i] * Gs[i, k] for k in np.argsort(-Gs[i])[:8]})
        for sc, n, a in L_:
            if not a: h[GENRE(n)] += sc
        b, bs = h.most_common(1)[0]; R_.append((L_, b, float(bs)))
    return R_


def bilan(R_, M, lot, connue, seuils, np_, titre):
    v = np.array([m["name"] for m in M]); r1 = np.array([x[0][0][1] == n for x, n in zip(R_, v)]); r5 = np.array([n in [y[1] for y in x[0][:5]] for x, n in zip(R_, v)]); t = np.array([x[0][0][0] for x in R_]); tete = np.array([x[0][0][2] for x in R_]); peu = np.array([x[0][0][1] in few for x in R_]); gs = np.array([x[2] for x in R_]); gok = np.array([x[1] == GENRE(n) for x, n in zip(R_, v)]); meme = np.array([x[1] == GENRE(x[0][0][1]) for x in R_]); pl = np_ < .5
    E = pl & tete & ~peu & (t >= seuils[0]); Ge = pl & ~E & meme & (gs >= seuils[1]); return dict(r1=r1, r5=r5, t=t, tete=tete, peu=peu, gs=gs, gok=gok, meme=meme, pl=pl, E=E, G=Ge)


def part(a, n): return f"{int(a)}/{int(n)} = {100 * a / max(n, 1):.2f} % (basse {100 * basse(int(a), int(n)):.2f})"


def construire(axes, perte):
    W_ = ecrire_noms(int(axes)); open(f"{P_}/noms.bin", "wb").write(octets(W_)); W_ = lire_noms(f"{P_}/noms.bin"); B = lire_bin(f"{P_}/tete.bin"); M, Q4, Z = lots(True); Z = nz(Z); T = cibles(M); lot = np.array([m["lot"] for m in M]); c, vk, vu = lot == "connu", (lot == "venant") & (T >= 0), (lot == "venant") & (T < 0); pl = c | vk | vu; pli = np.array([F.h("cv" + m["by"]) % 5 for m in M]); G = facteurs(M); KU = .742
    N, S = balayer(W_, Z, M); w = np.where(c, 1800 / c.sum(), np.where(vk, .516, 1.484)); Fx, Y_, Wt, PL, UU, PP = [], [], [], [], [], []
    for geo in (0, 1):
        P = reponse(B, Z, Q4, G if geo else None); U_, f = partage(W_, P, Q4, N, *S[geo], geo); PP.append(P); UU.append(U_); Fx.append(f)
    X2 = np.concatenate(Fx); y2 = np.tile((T >= 0).astype(int), 2); w2 = np.tile(w, 2); p2 = np.tile(pli, 2); q2 = np.tile(pl, 2); g = np.zeros(len(X2))
    for k in range(5): q = q2 & (p2 != k); g[p2 == k] = porte(X2[q], y2[q], w2[q])[3](X2[p2 == k])
    g = g.reshape(2, -1); ref = [100 * (rangs(P, T)[c] == 0).mean() for P in PP]
    for dec in np.arange(0, 6, .25):
        R_ = [reponses(W_, PP[i], UU[i], g[i] + dec) for i in (0, 1)]; A = [bilan(r, M, lot, T >= 0, (9, 9), np.zeros(len(M)), "") for r in R_]; ps = np.mean([ref[i] - 100 * A[i]["r1"][c].mean() for i in (0, 1)])
        if ps <= float(perte): break
    m, mu, sd, _ = porte(X2[q2], y2[q2], w2[q2]); W_.update(mu=mu.astype(np.float32), sd=sd.astype(np.float32), coef=m.coef_[0].astype(np.float32), bias=float(m.intercept_[0] + dec)); print("décalage", dec, "perte moyenne sur les connues", round(ps, 2))
    e = Z @ B["filtre"][:, :-1].T + B["filtre"][:, -1]; np_ = 1 - sm(e)[:, 0]; ve = vk | vu; wv = np.where(vk, (1 - KU) / vk.sum(), np.where(vu, KU / vu.sum(), 0)); se = [0, 0]
    def bas(ok, q, lo): k = q & lo; return basse(int(ok[k].sum()), int(k.sum())) if k.sum() else 1
    for i in (0, 1):   # seuils : connues, borne basse >= 99 % (espèce et genre) ; plantes au hasard, >= 98 % de justes à la proportion réelle connues / inconnues
        for quoi in (0, 1):
            for x in np.r_[np.arange(.5, .99, .01), np.arange(.99, .9996, .0005)]:
                D_ = bilan(R_[i], M, lot, None, (x, 9) if quoi == 0 else (se[0] or 9, x), np_, ""); a, ok = (D_["E"], D_["r1"]) if quoi == 0 else (D_["G"], D_["gok"]); juste = (wv * ok)[a & ve].sum() / max(wv[a & ve].sum(), 1e-9)
                if bas(ok, a, c) >= .99 and juste >= .98: break
            se[quoi] = max(se[quoi], float(x))
    se = [float(np.ceil(x * 1e4) / 1e4) for x in se]; open(f"{P_}/noms.bin", "wb").write(octets(dict(W_, n=len(W_["noms"]), d=W_["q"].shape[1], nb="".join(W_["noms"]).encode())))
    r = open(f"{P_}/tete.bin", "rb").read(); open(f"{P_}/tete2.bin", "wb").write(b"WGP2" + r[4:20] + struct.pack("<fff", *se, 1.) + r[24:]); json.dump(dict(axes=int(axes), noms=len(W_["noms"]), decalage=float(dec), seuils=se, octets_noms=os.path.getsize(f"{P_}/noms.bin")), open(f"{P_}/reglages2.json", "w"), indent=1); print(open(f"{P_}/reglages2.json").read())
    mesurer(True)


def mesurer(cal):
    from v2 import PLANTS
    W_ = lire_noms(f"{P_}/noms.bin"); r = open(f"{P_}/tete2.bin", "rb").read(); se = struct.unpack_from("<fff", r, 20); open("/tmp/t1.bin", "wb").write(b"WGP1" + r[4:20] + struct.pack("<f", 0) + r[32:]); B = lire_bin("/tmp/t1.bin"); M, Q4, Z = lots(cal); Z = nz(Z); T = cibles(M); lot = np.array([m["lot"] for m in M]); c, v, s_ = lot == "connu", lot == "venant", lot == "sans"; kn = T >= 0; by = np.array([m["by"] for m in M]); g_ = np.array([m["g"] for m in M]); G = facteurs(M)
    con = db("catalogue", "catalogue"); afz = {k for k, x in l2.items() if 20 <= x < 30}; nat = {n: set((a or "").split(",")) for n, a in con.execute("SELECT name, native FROM species")}; nm = [m["name"] or "" for m in M]; AFR = np.array([bool(nat.get(n, set()) & afz and not nat[n] - afz) for n in nm]); A22 = np.array([n in PLANTS for n in nm]); wt = np.where(v & ~kn, .742 / max((v & ~kn).sum(), 1), np.where(v, .258 / max((v & kn).sum(), 1), 1.)) if cal else np.ones(len(M))
    np_ = 1 - sm(Z @ B["filtre"][:, :-1].T + B["filtre"][:, -1])[:, 0]; print("LOT", "calage (réglages choisis ici)" if cal else "FINAL", dict(collections.Counter(lot.tolist())), "auteurs", len(set(by.tolist())), "| seuils", [round(x, 4) for x in se]); print("filtre : animaux écartés", part((np_[g_ == "animaux"] >= .5).sum(), (g_ == "animaux").sum()), "| champignons", part((np_[g_ == "champignons"] >= .5).sum(), (g_ == "champignons").sum()), "| plantes à tort", part((np_[~s_] >= .5).sum(), (~s_).sum()))
    rng = np.random.default_rng(1); N, S = balayer(W_, Z, M)
    def ic(d, q):
        if q.sum() == 0: return "-"
        u, iv = np.unique(by[q], return_inverse=True); a, n = np.bincount(iv, (d * wt)[q]), np.bincount(iv, wt[q]); b = [(lambda j: a[j].sum() / n[j].sum())(rng.integers(0, len(u), len(u))) for _ in range(1000)]; return "%.1f [%.1f ; %.1f]" % (100 * a.sum() / n.sum(), 100 * np.quantile(b, .025), 100 * np.quantile(b, .975))
    for geo in (0, 1):
        P = reponse(B, Z, Q4, G if geo else None); U_, f = partage(W_, P, Q4, N, *S[geo], geo); R_ = reponses(W_, P, U_, porte_fichier(W_, f)); D_ = bilan(R_, M, lot, None, se, np_, ""); Pq = Q4 * G / (Q4 * G).sum(1, keepdims=True) if geo else Q4; rq = rangs(Pq, T); q1 = (rq == 0) & kn; q5 = (rq < 5) & kn; print("===", "position" if geo else "sans lieu")
        for n, q in (("espèces connues", c), ("  propres à l'Afrique", c & AFR), ("  22 plantes africaines", c & A22), ("plantes au hasard", v), ("  connues", v & kn), ("  hors des 2 436", v & ~kn), ("  Afrique", v & (g_ == "afrique")), ("  Europe", v & (g_ == "europe"))): print(f"{n:24s} n={q.sum():5d} | embarqué {ic(q1, q)} / {ic(q5, q).split()[0]} | précision {ic(D_['r1'], q)} / {ic(D_['r5'], q)} | bon genre {ic(D_['gok'], q).split()[0]}")
        for n, q in (("connues", c), ("plantes au hasard", v), ("sans plante", s_)): E, Ge = q & D_["E"], q & D_["G"]; print(f"  affirmé, {n:18s} espèce {100 * E.sum() / q.sum():.1f} % juste {part((D_['r1'] & E).sum(), E.sum())} | genre {100 * Ge.sum() / q.sum():.1f} % juste {part((D_['gok'] & Ge).sum(), Ge.sum())}")


def seuils():
    """Calage seulement : justesse des réponses « genre » selon le seuil (« espèce » au seuil figé)."""
    W_ = lire_noms(f"{P_}/noms.bin"); r = open(f"{P_}/tete2.bin", "rb").read(); se = struct.unpack_from("<fff", r, 20); open("/tmp/t1.bin", "wb").write(b"WGP1" + r[4:20] + struct.pack("<f", 0) + r[32:]); B = lire_bin("/tmp/t1.bin"); M, Q4, Z = lots(True); Z = nz(Z); T = cibles(M); lot = np.array([m["lot"] for m in M]); c, vk, vu = lot == "connu", (lot == "venant") & (T >= 0), (lot == "venant") & (T < 0); G = facteurs(M); np_ = 1 - sm(Z @ B["filtre"][:, :-1].T + B["filtre"][:, -1])[:, 0]; N, S = balayer(W_, Z, M); wv = np.where(vk, .258 / vk.sum(), np.where(vu, .742 / vu.sum(), 0)); ve = vk | vu
    for geo in (0, 1):
        P = reponse(B, Z, Q4, G if geo else None); U_, f = partage(W_, P, Q4, N, *S[geo], geo); R_ = reponses(W_, P, U_, porte_fichier(W_, f)); print("===", "position" if geo else "sans lieu")
        for x in (se[1], .98, .985, .99, .9925, .995, .9965, .998, .999, .9995): D_ = bilan(R_, M, lot, None, (se[0], x), np_, ""); a = D_["G"]; print(f"  genre >= {x:.4f} | au hasard {100 * wv[a].sum():.1f} % des photos, juste (pondéré) {100 * (wv * D_['gok'])[a].sum() / wv[a].sum():.2f} ; brut {part((D_['gok'] & a & ve).sum(), (a & ve).sum())} | connues {100 * (a & c).sum() / c.sum():.1f} %, juste {100 * D_['gok'][a & c].mean():.2f}")


if __name__ == "__main__": seuils() if ARG[0] == "seuils" else construire(*ARG[1:]) if ARG[0] == "construire" else mesurer(False)
