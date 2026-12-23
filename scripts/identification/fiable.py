"""Fiabilité : lots « calage » (réglages) et « final » (lu une seule fois), séparés par auteur, d'auteurs absents de toutes les listes précédentes.
  fiable.py liste <partie> <n>   connu : toutes les espèces du modèle ; tout-venant : plantes tirées au hasard par continent, espèces inconnues comprises ; sans plante : animaux, champignons
  fiable.py lire <i> <n>         tronc du modèle embarqué, 5 cadrages (centre, zoom 76, zoom 50, bord, miroir) ; aucune photo gardée
Ces photos ne servent jamais à apprendre une espèce."""
import collections, gzip, json, os, sys, time
from concurrent.futures import ThreadPoolExecutor
import numpy as np
import common, features as F
from common import W, Names, inat, pre_iris
from prof import J, D, M, OKL, obs_info, get, carre, zoom
T = os.environ.get("WG_TOUR", ""); SINCE = "2025-01-01"; LIC = "cc0,cc-by,cc-by-sa,cc-by-nc,cc-by-nc-sa"
CONT = {"afrique": 97392, "europe": 97391, "asie": 97395, "amerique-sud": 97389, "amerique-nord": 97394, "oceanie": 97393}


def deja_vus():
    by, ids = set(), set()
    for l in gzip.open(f"{M}/attributions.tsv.gz", "rt"):
        _, s, i, _, b = l.rstrip("\n").split("\t")
        if s == "inat": by.add(b); ids.add(i)
    for f in [f"{W}/meta_{x}.json.gz" for x in ("plants", "old", "old2")] + ["/tmp/v2/liste_inat.json.gz", "/tmp/v2/liste_banc.json.gz", f"{D}/liste.json.gz"]:
        for m in J(f):
            if m["src"] == "inat": by.add(m["by"]); ids.add(str(m["id"]))
    for m in json.load(open(f"{W}/test.json")): by.add(m["by"]); ids.add(str(m["pid"]))
    return by, ids


def liste(part, n):
    names = Names(); C = json.load(open(f"{M}/classes.json")); vus, ids = deja_vus(); acc = {}
    for l, a in zip(C["iris"], C["accepted"]):
        if a: acc.setdefault(a, l)
    for a in C["new"]: acc.setdefault(a, a)
    L, k = [], collections.Counter(); print("auteurs exclus", len(vus), "espèces", len(acc), flush=True)
    def add(o, lot, g, cap, known=None):
        who = o["user"].get("login") or "?"; ph = (o.get("photos") or [{}])[0]
        if who in vus or not ph.get("id") or str(ph["id"]) in ids or ph.get("license_code") not in OKL or k[g, who] >= cap: return False
        t = o.get("taxon") or {}; sp = names.accepted(" ".join(t.get("name", "").split()[:2])) if lot != "sans" else None
        if lot == "connu" and sp != known: return False
        k[g, who] += 1; ids.add(str(ph["id"])); L.append(dict(name=sp or t.get("name"), connu=sp in acc, lot=lot, g=g, taxon=t.get("name"), rang=t.get("rank"), url=common.inat_url(ph["id"], ph["url"].rsplit(".", 1)[-1].split("?")[0]), src="inat", id=ph["id"], lic=ph["license_code"], by=who, obs=o["id"], date=o["created_at"][:10], **obs_info(o))); return True
    if part < n - 1:      # espèces du modèle
        for i, sp in enumerate(sorted(acc)):
            if i % (n - 1) != part: continue
            try: R = inat("observations", taxon_name=acc[sp], photo_license=LIC, photos="true", quality_grade="research", identifications="most_agree", per_page=100, created_d1=SINCE, order_by="random")["results"]
            except Exception as e: print(sp, repr(e)[:70], flush=True); continue
            c = 0
            for o in R:
                if c < 12: c += add(o, "connu", sp, 2, sp)
            if i % 200 < n: print(i, len(L), flush=True)
    else:
        mois = [(f"{y}-{m:02d}-01", f"{y}-{m:02d}-28") for y in (2025, 2026) for m in range(1, 13)][:24]   # « random » rend toujours la même page : une page par mois
        def page(**kw):
            try: return inat("observations", photo_license=LIC, photos="true", quality_grade="research", per_page=200, order_by="random", **kw)["results"]
            except Exception as e: print(kw, repr(e)[:70]); return []
        for g, pl in CONT.items():      # tirage au hasard, comme un promeneur : espèces connues ou non
            for d1, d2 in mois:
                for o in page(taxon_id=47126, place_id=pl, created_d1=d1, created_d2=d2):
                    if (o.get("taxon") or {}).get("rank") in ("species", "subspecies", "variety", "hybrid"): add(o, "venant", g, 3)
            print(g, len(L), flush=True)
        for g, tx in (("animaux", 1), ("champignons", 47170)):
            for d1, d2 in mois[::2]:
                for o in page(taxon_id=tx, created_d1=d1, created_d2=d2): add(o, "sans", g, 2)
    json.dump(L, gzip.open(f"{D}/fl_{part}.json.gz", "wt")); print(len(L), collections.Counter((m["lot"], m["connu"]) for m in L), collections.Counter(m["g"] for m in L if m["lot"] != "connu"))


def lire(i, n):
    import glob
    from ai_edge_litert.interpreter import Interpreter
    seen, L = {m["id"] for f in glob.glob("/tmp/vieux/fv_*.json.gz") for m in J(f)}, []   # déjà lues à un tour précédent
    for f in sorted(glob.glob(f"{D}/fl_*.json.gz")):
        for m in J(f):
            if m["id"] not in seen: seen.add(m["id"]); L.append(m)
    L = [m for m in L if F.h(m["id"]) % n == i]; it = Interpreter(model_path=f"{W}/backbone.tflite", num_threads=4); it.allocate_tensors(); a, b = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
    def iris(x): it.set_tensor(a, x); it.invoke(); return it.get_tensor(b)[0].astype(np.float16)
    X, K = [], []; t0 = time.time()
    with ThreadPoolExecutor(8) as ex:
        for s in range(0, len(L), 48):
            for m, im in zip(L[s:s + 48], ex.map(lambda m: get(m["url"]), L[s:s + 48])):
                if im is None: continue
                X.append(np.stack([iris(pre_iris(v)) for v in (im, zoom(im, .76), zoom(im, .5), carre(im, 0), im.transpose(0))])); m["taille"] = im.size; K.append(m)
            if s % 480 == 0: print(s, len(L), round(time.time() - t0), "s", flush=True)
    np.savez_compressed(f"{D}/fv_{T}{i}.npz", f=np.stack(X)); json.dump(K, gzip.open(f"{D}/fv_{T}{i}.json.gz", "wt")); print("lues", len(K), "sur", len(L))


if __name__ == "__main__": {"liste": liste, "lire": lire}[sys.argv[1]](*(int(x) for x in sys.argv[2:]))
