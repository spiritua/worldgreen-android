"""Étape 1 : liste des photos libres (CC0 / CC BY / CC BY-SA) puis vecteurs de 960 valeurs du tronc d'Iris 9 (CC BY 4.0).
usage : features.py plants|old|produce   ->  $WG_ML_DIR/feat_<lot>.npz + meta_<lot>.json.gz (id, licence, auteur : attributions)"""
import collections, gzip, hashlib, json, os, random, re, sys, urllib.parse, urllib.request
import multiprocessing as mp
import numpy as np
import common
from common import *

SINCE = "2026-10-01"           # tout ce qui est publié ensuite est réservé à la mesure
OK = ("cc0", "cc-by", "cc-by-sa")
GAP = float(os.environ.get("INAT_GAP", "2.0"))  # deux lots en parallèle : 1 requête/s au total
random.seed(7)


def h(s):
    return int(hashlib.md5(str(s).encode()).hexdigest()[:8], 16)


def inat_photos(name, names, target, n_max, **kw):
    common._last[0] += GAP - 1.05
    r = inat("observations", taxon_name=name, photo_license=",".join(OK), photos="true", quality_grade="research,casual",
             identifications="most_agree", per_page=200, order_by="random", **kw)
    out, seen = [], collections.Counter()
    for o in r["results"]:
        t = o.get("taxon") or {}
        if names.accepted(" ".join(t.get("name", "").split()[:3 if "×" in t.get("name", "") else 2])) != target:
            continue
        who = o["user"].get("login") or "?"
        for ph in o.get("photos", [])[:1]:
            if ph.get("license_code") in OK and seen[who] < 4:
                seen[who] += 1
                ext = ph["url"].rsplit(".", 1)[-1].split("?")[0]
                out.append(dict(name=target, url=inat_url(ph["id"], ext, "medium"), src="inat", id=ph["id"], lic=ph["license_code"], by=who, date=o["created_at"][:10]))
    return out[:n_max]


def gbif_photos(name, target, n_max):
    q = urllib.parse.urlencode([("scientificName", name), ("mediaType", "StillImage"), ("basisOfRecord", "HUMAN_OBSERVATION"),
                                ("license", "CC0_1_0"), ("license", "CC_BY_4_0"), ("limit", 300)])
    out, seen = [], collections.Counter()
    for o in json.loads(fetch("https://api.gbif.org/v1/occurrence/search?" + q))["results"]:
        if o.get("datasetKey") == "50c9509d-22c7-4a22-a47d-8c48425ef4a7":  # iNaturalist : déjà pris
            continue
        for m in o.get("media", [])[:1]:
            l = (m.get("license") or "").lower()
            lic = "cc0" if ("zero" in l or "publicdomain" in l) else "cc-by-sa" if "by-sa" in l else "cc-by" if re.search(r"licenses/by/|cc[ -]by[ -]?4", l) else None
            who = m.get("creator") or m.get("rightsHolder") or o.get("recordedBy")
            if lic and who and m.get("identifier") and seen[who] < 6:
                seen[who] += 1
                out.append(dict(name=target, url=m["identifier"], src="gbif", id=o["key"], lic=lic, by=who, date=(o.get("dateIdentified") or "")[:10]))
    return out[:n_max]


def commons_photos(cat, key, n_max=160):
    out = []
    p = dict(action="query", format="json", generator="categorymembers", gcmtitle="Category:" + cat, gcmtype="file", gcmlimit=200,
             prop="imageinfo", iiprop="url|extmetadata|mime", iiurlwidth=640)
    try:
        d = json.loads(fetch("https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode(p)))
    except Exception as e:
        print("commons", cat, repr(e)[:80]); return out
    for pg in (d.get("query", {}).get("pages") or {}).values():
        ii = pg["imageinfo"][0]; md = ii.get("extmetadata", {})
        lic = (md.get("LicenseShortName", {}).get("value") or "").lower()
        ok = "cc0" if "cc0" in lic or "public domain" in lic else "cc-by-sa" if lic.startswith("cc by-sa") else "cc-by" if lic.startswith("cc by") else None
        if ok and "nc" not in lic and "nd" not in lic and ii.get("mime") == "image/jpeg":
            by = re.sub("<[^>]+>", "", md.get("Artist", {}).get("value") or "?").strip()[:60]
            out.append(dict(name=key, url=ii.get("thumburl") or ii["url"], src="commons", id=pg["title"], lic=ok, by=by, date=""))
    return out[:n_max]


def list_plants(names):
    iris = {names.accepted(v) for v in json.load(open(os.path.join(W, "iris_model.json")))["species"].values()}
    from evaluate import AFRICA, COMMON
    want = [x.strip() for x in (AFRICA + ";" + COMMON).split(";")]
    want += [r[0] for r in db("nutrition", "nutrition").execute("SELECT DISTINCT sp FROM link ORDER BY sp")]
    want += [r[0] for r in db("medecine", "medecine").execute(
        "SELECT s.name, COUNT(*) n FROM usage u JOIN species s ON s.id = u.species_id WHERE u.region LIKE 'AF%' GROUP BY s.id ORDER BY n DESC")]
    prio = []
    for n in want:
        a = names.accepted(n)
        if a and a not in iris and a not in prio: prio.append(a)
    print("espèces candidates hors Iris :", len(prio), flush=True)
    out, kept = [], 0
    for i, sp in enumerate(prio):
        try:
            ph = inat_photos(sp, names, sp, 80, created_d2="2026-09-30")
            if len(ph) < 60:
                try: ph += gbif_photos(sp, sp, 80 - len(ph))
                except Exception as e: print("gbif", sp, repr(e)[:80])
        except Exception as e:
            print(sp, repr(e)[:100]); continue
        if len(ph) < 24:
            print("trop peu de photos :", sp, len(ph)); continue
        kept += 1
        for p in ph:  # 20 % des auteurs réservés à la mesure
            p["split"] = "holdout" if h(p["by"]) % 5 == 0 else "train"
        try: new = inat_photos(sp, names, sp, 12, created_d1=SINCE)
        except Exception: new = []
        for p in new: p["split"] = "test"
        out += ph + new
        if i % 50 == 0: print(i, kept, len(out), flush=True)
    print("espèces ajoutées :", kept, "photos", len(out))
    # Banc d'essai de evaluate.py (photos publiées depuis le 2026-10-01), relu avec le tronc définitif.
    for t in json.load(open(os.path.join(W, "test.json"))):
        out.append(dict(name=names.accepted(t["name"]) or t["name"], url=inat_url(t["pid"], t["ext"], "large"), src="inat", id=t["pid"], lic=t["lic"],
                        by=t["by"], date=t["date"], split="bench", group=t["group"]))
    return out


def list_old(names):
    out = []
    for i, n in enumerate(json.load(open(os.path.join(W, "iris_model.json")))["species"].values()):
        a = names.accepted(n)
        if not a: continue
        try: ph = inat_photos(n, names, a, 7, created_d2="2026-09-30")
        except Exception as e: print(n, repr(e)[:80]); continue
        for j, p in enumerate(ph): p["split"] = "holdout" if j == 6 else "train"
        out += ph
        if i % 100 == 0: print(i, len(out), flush=True)
    return out


def table():
    return [l.rstrip("\n").split("\t") for l in open(os.path.join(os.path.dirname(__file__), "produce.tsv")) if l.strip() and l[0] != "#"]


def list_produce(names):
    T = table()
    counts = json.load(open(os.path.join(W, "oi_counts.json")))
    mid = {}
    for r in T:
        for l in filter(None, r[4].split("|")):
            if l not in counts: print("étiquette absente", l); continue
            mid[counts[l][0]] = r[0]
    food = re.compile(r"fruit|vegetable|food|dish|plant|salad|soup|produce|cuisine|leaf|flower|juice|berry|bean|squash|gourd|melon|citrus|pepper", re.I)
    vague = {v[0] for k, v in counts.items() if food.search(k)}
    B = "https://storage.googleapis.com/openimages/v7/oidv7-"
    out = []
    for sp, u, cap in (("train", "train", 330), ("val", "validation", 40), ("test", "test", 60)):
        pos, veg = collections.defaultdict(set), set()
        neg = []
        with urllib.request.urlopen(urllib.request.Request(B + sp + "-annotations-human-imagelabels.csv", headers={"User-Agent": UA}), timeout=300) as r:
            next(r)
            for line in r:
                p = line.decode().rstrip().split(",")
                if p[3] not in ("1", "1.0"): continue
                if p[2] in mid: pos[p[0]].add(mid[p[2]])
                if p[2] in vague: veg.add(p[0])
                elif h(p[0]) % (400 if sp == "train" else 60) == 0: neg.append(p[0])
        by = collections.defaultdict(list)
        for i, ks in pos.items():
            if len(ks) == 1: by[next(iter(ks))].append(i)   # image d'un seul produit : étiquette sans ambiguïté
        for k, l in by.items():
            l.sort(key=h)
            print(sp, k, len(l), end=" ; ")
            out += [dict(name=k, url=f"https://open-images-dataset.s3.amazonaws.com/{u}/{i}.jpg", src="openimages", id=i, lic="cc-by", by="", date="", split="train" if sp == "train" else "test") for i in l[:cap]]
        neg = sorted({i for i in neg if i not in pos and i not in veg}, key=h)[:2600 if sp == "train" else 300]
        print("\n", sp, "autre", len(neg), flush=True)
        out += [dict(name="autre", url=f"https://open-images-dataset.s3.amazonaws.com/{u}/{i}.jpg", src="openimages", id=i, lic="cc-by", by="", date="", split="train" if sp == "train" else "test") for i in neg]
    for r in T:
        for c in filter(None, r[5].split("|")):
            ph = commons_photos(c, r[0]); print("commons", c, len(ph))
            for p in ph: p["split"] = "test" if h(p["by"]) % 4 == 0 else "train"   # auteurs séparés
            out += ph
    return out


def work(a):
    shard, k = a
    from ai_edge_litert.interpreter import Interpreter
    it = Interpreter(model_path=os.path.join(W, "backbone.tflite"), num_threads=1); it.allocate_tensors()
    i, o = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
    F, ok = [], []
    def get(t):
        try:
            im = load(fetch(t[1]["url"], tries=2, timeout=30)); im.thumbnail((1024, 1024)) if max(im.size) > 1600 else None
            return t[0], pre_iris(im)
        except Exception: return t[0], None
    with ThreadPoolExecutor(8) as ex:
        for s in range(0, len(shard), 64):
            for j, x in ex.map(get, shard[s:s + 64]):
                if x is None: continue
                it.set_tensor(i, x); it.invoke(); F.append(it.get_tensor(o)[0].astype(np.float16)); ok.append(j)
            if s % 1280 == 0: print(k, s, len(shard), flush=True)
    return ok, F


if __name__ == "__main__":
    lot = sys.argv[1]
    from backbone import cut
    cut()
    names = Names()
    L = dict(plants=list_plants, old=list_old, produce=list_produce)[lot](names)
    X = list(enumerate(L)); print("photos à lire", len(X), flush=True)
    with mp.Pool(4) as p: R = p.map(work, [(X[k::4], k) for k in range(4)])
    idx = [j for ok, _ in R for j in ok]; F = np.stack([f for _, fs in R for f in fs])
    np.savez_compressed(os.path.join(W, f"feat_{lot}.npz"), f=F)
    json.dump([L[j] for j in idx], gzip.open(os.path.join(W, f"meta_{lot}.json.gz"), "wt"))
    print(lot, F.shape, "échecs", len(L) - len(idx))
