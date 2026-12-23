# Analyse des erreurs sur le banc (analyse, aucun réglage) : professeur (tête + noms) et modèle actuel
import sys; sys.path.insert(0, "/home/claude/wg-renfort/scripts/identification")
from renfort_base import *
ref = np.load("w/ref.npy"); gz = np.load("w/geo.npz"); A3, A2, zi = gz["A3"], gz["A2"], gz["zi"]
from heads import cn   # photos apprises par espèce (vecteurs du professeur, au plus ~30)
att = collections.Counter(l.split("\t")[0] for l in gzip.open(f"{D}/mo/attributions.tsv.gz", "rt")); ntr = np.array([att.get(cname.get(k, ""), 0) for k in range(K)])
base = mix(Fi[:, 0]); t4 = np.mean([mix(Fi[:, j]) for j in (0, 2, 3, 4)], 0)
def gsum(P, ids): n = ids.max() + 1; O = np.zeros((len(P), n), np.float32); np.add.at(O.T, ids, P.T); return O
def analyse(tag, P, prob):
    Pp = P if prob else sm(P); r = rank(P); pred = P.argmax(1); e = B & (r > 0); n = B.sum(); ne = e.sum(); print(f"\n=== {tag} : banc {n}, erreurs {ne} ({100*ne/n:.1f} %)")
    sg_, sf = gid[T] == gid[pred], fid[T] == fid[pred]
    cat = np.where(sg_, "même genre", np.where(sf, "même famille, autre genre", "autre famille"))
    for c in ("même genre", "même famille, autre genre", "autre famille"): print(f"  {c:28s} {100*(e & (cat==c)).sum()/ne:5.1f} % des erreurs ({(e & (cat==c)).sum()})")
    print(f"  bonne réponse dans les 5 premières : {100*(e & (r<5)).sum()/ne:.1f} % des erreurs ; au-delà de 5 : {(e & (r>=5)).sum()}")
    hz = (A3[np.arange(len(T)), T] == 0) & (zi >= 0); print(f"  vraie espèce inconnue de la zone (WGSRPD 3) : {100*(e&hz).sum()/ne:.1f} % des erreurs ; part dans tout le banc {100*(B&hz).sum()/n:.1f} % ; taux d'erreur hors zone {100*(e&hz).sum()/max((B&hz).sum(),1):.1f} % contre {100*(e&~hz).sum()/(B&~hz).sum():.1f} %")
    for lo, hi in ((0, 10), (10, 30), (30, 100), (100, 10**6)):
        q = B & (ntr[T] >= lo) & (ntr[T] < hi); print(f"  espèces à {lo}-{hi} photos d'apprentissage : {q.sum()} photos, erreur {100*(e&q).sum()/max(q.sum(),1):.1f} %")
    cap = np.array([bool(m.get("captive")) for m in M]); print(f"  plantes cultivées (captive) : {100*(B&cap).sum()/n:.1f} % du banc, erreur {100*(e&cap).sum()/max((B&cap).sum(),1):.1f} % contre {100*(e&~cap).sum()/(B&~cap).sum():.1f} %")
    # genre et famille
    Gp, Fp = gsum(Pp, gid), gsum(Pp, fid); okg = Gp.argmax(1) == gid[T]; okf = Fp.argmax(1) == fid[T]
    d = okg.astype(float); m_, lo_, hi_ = ecart(d, B); print(f"  bon genre (somme des probabilités) : {m_:.1f} [{lo_:.1f} ; {hi_:.1f}] ; bonne famille : {100*okf[B].mean():.1f}")
    # espèces du banc dont le genre n'a qu'une espèce au catalogue
    ng = np.bincount(gid[used], minlength=gid.max() + 1); mono = ng[gid[T]] == 1; print(f"  photos dont le genre n'a qu'une espèce dans notre liste : {100*(B&mono).sum()/n:.1f} %, erreur {100*(e&mono).sum()/max((B&mono).sum(),1):.1f} % ; genre à 2+ espèces : erreur {100*(e&~mono).sum()/(B&~mono).sum():.1f} %")
    # confusions les plus fréquentes
    cf = collections.Counter((cname[T[i]], cname.get(pred[i], "(aucune)")) for i in np.where(e)[0]); print("  confusions fréquentes :", "; ".join(f"{a} -> {b} ×{c}" for (a, b), c in cf.most_common(12)))
    # erreurs concentrées sur quelles espèces
    es = collections.Counter(cname[T[i]] for i in np.where(e)[0]); tot = collections.Counter(cname[T[i]] for i in np.where(B)[0]); top = es.most_common(20); print(f"  20 espèces = {100*sum(c for _, c in top)/ne:.0f} % des erreurs :", "; ".join(f"{a} {c}/{tot[a]}" for a, c in top))
    return Pp, r, pred, Gp
Pp, r, pred, Gp = analyse("PROFESSEUR BioCLIP 2 + tête + noms", ref, False)
analyse("ACTUEL 1 cadrage", base, True); analyse("ACTUEL 4 cadrages", t4, True)
# erreurs communes
ra, rb = rank(t4), rank(ref); print("\nbanc : prof faux et actuel(4c) faux", int((B&(ra>0)&(rb>0)).sum()), "| prof faux seul", int((B&(ra==0)&(rb>0)).sum()), "| actuel faux seul", int((B&(ra>0)&(rb==0)).sum()), "| au moins un juste (oracle)", round(100*float((B&((ra==0)|(rb==0))).sum()/B.sum()),1))
# réponse espèce ou genre : seuil choisi sur « réglage », lu sur le banc
conf = Pp.max(1); okS = r == 0; gconf = Gp.max(1); okG = Gp.argmax(1) == gid[T]
print("\nPolitique espèce si confiance >= s, sinon genre (s choisi sur réglage pour une précision visée)")
for cible in (.95, .97, .98, .99):
    best = None
    for s in np.linspace(.3, .999, 200):
        q = R & (conf >= s)
        if q.sum() and okS[q].mean() >= cible: best = s; break
    if best is None: print("  cible", cible, "inatteignable sur réglage"); continue
    q = B & (conf >= best); cov = q.sum() / B.sum(); print(f"  cible {cible:.2f} : seuil {best:.3f} ; banc : espèce donnée pour {100*cov:.1f} % des photos, juste {100*okS[q].mean():.1f} % ; sinon genre, juste {100*okG[B & ~q].mean():.1f} % ; réponse juste (espèce ou genre) au total {100*(okS[q].sum()+okG[B&~q].sum())/B.sum():.1f} %")
# trois niveaux : espèce / genre / « je ne sais pas »
for sg2 in (.8, .9, .95):
    q = B & (conf < .9) ; qg = q & (gconf >= sg2); print(f"  (espèce si conf>=0.9) genre si conf genre >= {sg2} : {100*qg.sum()/B.sum():.1f} % des photos, juste {100*okG[qg].mean():.1f} % ; abstention {100*(q & ~qg).sum()/B.sum():.1f} %")
np.savez("w/prof_pred.npz", r=r, pred=pred, conf=conf)
