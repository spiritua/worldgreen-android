"""BioCLIP 2 a-t-il vu les photos de test ? TreeOfLife-200M : instantané GBIF du 1er mai 2024 (DOI 10.15468/dl.bfv433), EOL août 2024. Calage seulement.
1. résultat complet par semestre de mise en ligne (toutes les photos sont postérieures) ; 2. noms seuls, 2 436 espèces : photos d'apprentissage anciennes (peut-être vues) contre récentes, à espèces égales."""
import os, sys
E, SO = sys.argv[1:3]; sys.argv = [sys.argv[0], E, SO]; exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "elargi.py")).read().split('\nif __name__ == ')[0])
rng = np.random.default_rng(1)
def ic(d, q, grp):
    u, iv = np.unique(grp[q], return_inverse=True); a, n = np.bincount(iv, d[q]), np.bincount(iv); b = [(lambda j: a[j].sum() / n[j].sum())(rng.integers(0, len(u), len(u))) for _ in range(1000)]; return "%.1f [%.1f ; %.1f]" % (100 * d[q].mean(), 100 * np.quantile(b, .025), 100 * np.quantile(b, .975))
B = lire_bin(f"{P_}/tete.bin"); M, Q4, Z, sp, s, TI = donnees(True, f"{os.environ['WG_VEC']}/voc_cal_{E}_{SO}.npz"); lot = np.array([m["lot"] for m in M]); T = cibles(M); by = np.array([m["by"] for m in M]); d = np.array([m["date"] for m in M]); c, vk, vu = lot == "connu", (lot == "venant") & (T >= 0), (lot == "venant") & (T < 0); pl = c | vk | vu; N = Z @ textes().T; pli = np.array([F.h("cv" + b) % 5 for b in by]); G = facteurs(M)
print("mise en ligne la plus ancienne :", min(d.tolist()))
for geo in (0, 1):
    P = reponse(B, Z, Q4, G if geo else None); u = inconnues(sp, s, 120, .05, .01, geo); f = indices(P, Q4, N, u); y = (T >= 0).astype(int); w = np.where(c, 1800 / c.sum(), np.where(vk, .516, 1.484)); g = np.zeros(len(M))
    for k in range(5): q = pl & (pli != k); g[pli == k] = porte(f[q], y[q], w[q])[3](f[pli == k])
    I_, S_ = melange(P, u, g + 3); ok = (I_[:, 0] == TI).astype(float); print("===", "position" if geo else "sans lieu")
    for n, a, b in (("janv.-mai 2025 (avant la sortie de BioCLIP 2)", "2025-01-01", "2025-05-31"), ("juin 2025 - sept. 2026", "2025-06-01", "2026-09-30"), ("oct.-déc. 2026", "2026-10-01", "2026-12-31")):
        q = (d >= a) & (d <= b); print(f"  {n:46s} | connues n={(q & c).sum()} {ic(ok, q & c, by)} | tout-venant connu n={(q & vk).sum()} {ic(ok, q & vk, by)} | tout-venant hors tête n={(q & vu).sum()} {ic(ok, q & vu, by)}")
# 2. mémoire du modèle : noms seuls, espèces connues
Tt = sorted(glob.glob(f"{D}/t/t_*.npz")); X = nz(np.concatenate([np.load(x)["b"] for x in Tt]).astype(np.float32)); Mt = sum((J_(x.replace(".npz", ".json.gz")) for x in Tt), []); y = np.array([col.get(m["name"], -1) for m in Mt]); inat_ = np.array([m["src"] == "inat" for m in Mt]); pid = np.array([int(m["id"]) if m["src"] == "inat" else 0 for m in Mt]); TX = textes()
deb = [int(m["id"]) for m in M if m["date"][:7] == "2025-01"]; print("identifiants de photo : janvier 2025, minimum", min(deb), "| apprentissage : quantiles", np.quantile(pid[inat_], [.05, .5, .95]).astype(int))
vieux = inat_ & (y >= 0) & (pid < 340_000_000); rec = c; mt = np.where(mort, -9, 0); o1 = np.concatenate([((X[i] @ TX.T + mt).argmax(1) == y[i]) for i in np.array_split(np.arange(len(X)), 40)]).astype(float); o2 = ((N + mt).argmax(1) == T).astype(float)
es = np.intersect1d(np.unique(y[vieux]), np.unique(T[rec])); a = np.array([o1[vieux & (y == e)].mean() for e in es]); b = np.array([o2[rec & (T == e)].mean() for e in es]); i = rng.integers(0, len(es), (2000, len(es))); df = (a - b)[i].mean(1)
print(f"noms seuls, {len(es)} espèces communes, moyenne par espèce : anciennes ({vieux.sum()} photos, avant mai 2024) {100 * a.mean():.1f} | récentes ({rec.sum()}) {100 * b.mean():.1f} | écart {100 * (a - b).mean():+.1f} [{100 * np.quantile(df, .025):+.1f} ; {100 * np.quantile(df, .975):+.1f}]")
