"""Nombre d'observations iNaturalist par espèce et par continent (comptages publics) : sert à savoir quelles espèces voisines, absentes du modèle, sont courantes où."""
import collections, gzip, json, os, sys, time
from common import Names, inat
from fiable import CONT
names = Names(); out = collections.defaultdict(dict); brut = collections.defaultdict(int)
for g, pl in list(CONT.items()) + [("monde", None)]:
    for pg in range(1, 21):
        kw = dict(taxon_id=47126, quality_grade="research", rank="species", per_page=500, page=pg)
        if pl: kw["place_id"] = pl
        try: r = inat("observations/species_counts", **kw)
        except Exception as e: print(g, pg, repr(e)[:80], flush=True); break
        for x in r["results"]:
            n = names.accepted(x["taxon"]["name"]) or x["taxon"]["name"]; out[n][g] = out[n].get(g, 0) + x["count"]
        time.sleep(2)
        if len(r["results"]) < 500: break
    print(g, len(out), flush=True)
json.dump(out, gzip.open(sys.argv[1], "wt")); print(len(out))
