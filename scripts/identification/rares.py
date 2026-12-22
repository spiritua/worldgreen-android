"""Espèces pour lesquelles iNaturalist et GBIF n'ont pas assez de photos libres : on y ajoute Wikimedia Commons (CC0, CC BY, CC BY-SA)."""
import collections, gzip, json, os, re, sys, urllib.parse, multiprocessing as mp
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import common, features as F
from common import W, Names, fetch, db
common._last[0] = 0
F.GAP = 1.1
SKIP = re.compile(r"herbar|holotype|isotype|specimen|illustration|drawing|köhler|kohler|blanco|plate|map|distribution|diagram|stamp|wood|timber|powder|oil|butter|soap|\bpdf\b|flora of|microscop|pollen|seed bank|logo", re.I)


def commons(q, key, n_max=120):
    out, cont = [], {}
    for _ in range(5):
        p = dict(action="query", format="json", generator="search", gsrsearch=q, gsrnamespace=6, gsrlimit=50, prop="imageinfo",
                 iiprop="url|extmetadata|mime", iiextmetadatafilter="LicenseShortName|Artist", iiurlwidth=500, **cont)
        try: d = json.loads(fetch("https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode(p)))
        except Exception as e: print("commons", q, repr(e)[:80]); break
        for pg in ((d.get("query") or {}).get("pages") or {}).values():
            if not pg.get("imageinfo") or SKIP.search(pg["title"]): continue
            ii = pg["imageinfo"][0]; md = ii.get("extmetadata") or {}
            lic = (md.get("LicenseShortName", {}).get("value") or "").lower()
            ok = "cc0" if "cc0" in lic else "cc-by-sa" if lic.startswith("cc by-sa") else "cc-by" if lic.startswith("cc by") else None
            if ok and "nc" not in lic and "nd" not in lic and ii.get("mime") == "image/jpeg":
                by = re.sub("<[^>]+>", "", md.get("Artist", {}).get("value") or "?").strip()[:60]
                out.append(dict(name=key, url=ii.get("thumburl") or ii["url"], src="commons", id=pg["title"], lic=ok, by=by, date=""))
        cont = d.get("continue")
        if not cont or len(out) >= n_max: break
    return out[:n_max]


def listing(names):
    c = db("catalogue", "catalogue"); out = []; kept = 0
    for i, sp in enumerate(l.strip() for l in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "especes_rares.txt"))):
        ph = []
        try: ph += F.inat_photos(sp, names, sp, 80, created_d2="2026-09-30")
        except Exception: pass
        try: ph += F.gbif_photos(sp, sp, 80 - len(ph))
        except Exception: pass
        syn = (c.execute("SELECT synonyms FROM species WHERE name = ?", (sp,)).fetchone() or [""])[0] or ""
        for n in [sp] + [s for s in syn.split("|") if s]:
            if len(ph) >= 90: break
            have = {p["id"] for p in ph}
            ph += [p for p in commons(f'deepcat:"{n}" filetype:bitmap', sp) if p["id"] not in have]
        by = collections.Counter(); sel = []
        for p in ph:  # au plus 15 photos par auteur
            if by[p["by"]] < 15: by[p["by"]] += 1; sel.append(p)
        if len(sel) < 20 or len(by) < 3: continue
        kept += 1
        for p in sel: p["split"] = "holdout" if F.h(p["by"]) % 5 == 0 else "train"
        if sum(p["split"] == "train" for p in sel) < 14:
            for p in sel: p["split"] = "train"
        out += sel; print(sp, len(sel), len(by), flush=True)
    print("espèces gagnées", kept, "photos", len(out)); return out


if __name__ == "__main__":
    from backbone import cut
    cut(); L = listing(Names()); X = list(enumerate(L))
    with mp.Pool(4) as p: R = p.map(F.work, [(X[k::4], k) for k in range(4)])
    idx = [j for ok, _ in R for j in ok]
    np.savez_compressed(os.path.join(W, "feat_rare.npz"), f=np.stack([f for _, fs in R for f in fs]))
    json.dump([L[j] for j in idx], gzip.open(os.path.join(W, "meta_rare.json.gz"), "wt")); print("lus", len(idx))
