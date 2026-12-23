"""Photos de fruits et légumes en deux lots : « oi » (Open Images) et « commons » (Wikimedia Commons, téléchargement lent et poli)."""
import gzip, json, os, re, sys, time, urllib.parse, urllib.request, multiprocessing as mp
from concurrent.futures import ThreadPoolExecutor
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import features as F
from common import W, Names, fetch
# Autres catégories et recherches de titres, pour les produits peu présents dans Open Images.
MORE = {
    "cacao": ["Theobroma cacao (fruit)", "Theobroma cacao fruits", "Cacao pods", "Cocoa fruit", "?cocoa pod", "?cacao pod", "?cabosse"],
    "datte": ["Dates", "Phoenix dactylifera (fruit)", "Phoenix dactylifera fruits", "?dates fruit", "?dattes"],
    "igname": ["Yam tubers", "Yams", "Dioscorea alata", "Dioscorea cayenensis", "Yams as food", "?yam tuber", "?yam tubers", "?yams market", "?igname", "?ignames"],
    "manioc": ["Manihot esculenta (roots)", "Manihot esculenta (tubers)", "Cassava tubers", "Manihot esculenta roots", "?cassava root", "?cassava roots", "?cassava tubers", "?manioc racine"],
    "kola": ["Kola nut", "Cola nuts", "Cola acuminata", "Cola nitida", "?kola nut", "?kola nuts", "?cola nuts", "?noix de kola"],
    "safou": ["Pachylobus edulis", "?safou", "?safous", "?dacryodes edulis", "?african pear fruit"],
    "taro": ["Taro", "Colocasia esculenta (corms)", "Colocasia esculenta (tubers)", "Taro roots", "?taro corm", "?taro root", "?taro corms", "?cocoyam tubers", "?macabo"],
    "gombo": ["Abelmoschus esculentus (fruit)", "Abelmoschus esculentus fruits", "Okra as food", "?okra pods", "?gombo", "?okra vegetable"],
    "banane-plantain": ["Plantain (cooking)", "Cooking plantains", "?plantain bananas", "?plantains market", "?banane plantain"],
    "corossol": ["Annona muricata fruits", "?soursop fruit", "?corossol"],
    "goyave": ["Psidium guajava fruits", "Guavas", "?guava fruit", "?goyave"],
    "tamarin": ["Tamarindus indica fruits", "Tamarinds", "?tamarind pods", "?tamarind fruit"],
    "fruit-a-pain": ["Breadfruit", "Artocarpus altilis fruits", "?breadfruit"],
    "mangoustan": ["Garcinia mangostana (fruit)", "Garcinia mangostana fruits", "Mangosteen", "?mangosteen"],
    "aubergine-africaine": ["?solanum aethiopicum", "?african eggplant", "?garden eggs", "?djakattou"],
    "papaye": ["Carica papaya fruits", "Papayas", "?papaya fruit"], "mangue": ["Mangifera indica (fruit)", "Mangifera indica fruits", "Mangos", "?mango fruit"],
    "avocat": ["Persea americana (fruit)", "Avocado", "?avocado fruit"], "gingembre": ["Ginger", "Zingiber officinale (rhizomes)", "?ginger root"],
    "patate-douce": ["Ipomoea batatas (tubers)", "Sweet potato", "?sweet potato tubers", "?sweet potatoes"], "navet": ["Turnip", "?turnips"],
    "litchi": ["Litchi chinensis (fruit)", "Litchi chinensis fruits", "?lychee fruit"], "chataigne": ["?chestnuts castanea"], "pistache": ["?pistachio nuts"],
}
def commons(cat, key, n_max=160):
    out = one(cat, key, n_max)
    for c in MORE.pop(key, []):
        if len(out) >= 260: break
        e = one(c, key, n_max); have = {p["id"] for p in out}; e = [p for p in e if p["id"] not in have]
        print("   +", c, len(e)); out += e
    return out
def one(cat, key, n_max=160):
    out, cont = [], {}
    for _ in range(8):
        p = dict(action="query", format="json", **(dict(generator="search", gsrsearch='intitle:"%s" filetype:bitmap' % cat[1:], gsrnamespace=6, gsrlimit=50) if cat[0] == "?"
                     else dict(generator="categorymembers", gcmtitle="Category:" + cat, gcmtype="file", gcmlimit=50)),
                 prop="imageinfo", iiprop="url|extmetadata|mime", iiextmetadatafilter="LicenseShortName|Artist", iiurlwidth=500, **cont)
        try: d = json.loads(fetch("https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode(p)))
        except Exception as e: print("commons", cat, repr(e)[:80]); break
        for pg in (d.get("query", {}).get("pages") or {}).values():
            if not pg.get("imageinfo"): continue
            ii = pg["imageinfo"][0]; md = ii.get("extmetadata") or {}
            lic = (md.get("LicenseShortName", {}).get("value") or "").lower()
            ok = "cc0" if "cc0" in lic or "public domain" in lic else "cc-by-sa" if lic.startswith("cc by-sa") else "cc-by" if lic.startswith("cc by") else None
            if ok and "nc" not in lic and "nd" not in lic and ii.get("mime") == "image/jpeg":
                by = re.sub("<[^>]+>", "", md.get("Artist", {}).get("value") or "?").strip()[:60]
                out.append(dict(name=key, url=ii.get("thumburl") or ii["url"], src="commons", id=pg["title"], lic=ok, by=by, date=""))
        cont = d.get("continue")
        if not cont or len(out) >= n_max: break
    return out[:n_max]
F.commons_photos = commons


def polite(L, minutes):
    """Commons : 3 téléchargements à la fois, pause sur 429, durée totale bornée."""
    from ai_edge_litert.interpreter import Interpreter
    from common import UA, load, pre_iris
    it = Interpreter(model_path=os.path.join(W, "backbone.tflite"), num_threads=4); it.allocate_tensors()
    i, o = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
    end = time.time() + 60 * minutes; bad = {}
    def get(t):
        for k in range(3):
            if time.time() > end: return None
            try:
                with urllib.request.urlopen(urllib.request.Request(t["url"], headers={"User-Agent": UA}), timeout=30) as r: return pre_iris(load(r.read()))
            except Exception as e:
                bad[str(e)[:40]] = bad.get(str(e)[:40], 0) + 1
                time.sleep(5 * (k + 1))
        return None
    ok, F_ = [], []
    with ThreadPoolExecutor(3) as ex:
        for s in range(0, len(L), 60):
            for j, x in zip(range(s, s + 60), ex.map(get, L[s:s + 60])):
                if x is not None: it.set_tensor(i, x); it.invoke(); F_.append(it.get_tensor(o)[0].astype(np.float16)); ok.append(j)
            if s % 600 == 0: print(s, len(L), len(ok), bad, flush=True)
    return ok, F_


def save(lot, L, idx, X):
    np.savez_compressed(os.path.join(W, f"feat_{lot}.npz"), f=np.stack(X))
    json.dump([L[j] for j in idx], gzip.open(os.path.join(W, f"meta_{lot}.json.gz"), "wt")); print(lot, "lus", len(idx), "sur", len(L))


if __name__ == "__main__":
    from backbone import cut
    cut(); lot = sys.argv[1]
    if lot == "oi":
        F.commons_photos = lambda c, k: []
        L = F.list_produce(None); X = list(enumerate(L))
        with mp.Pool(4) as p: R = p.map(F.work, [(X[k::4], k) for k in range(4)])
        save(lot, L, [j for ok, _ in R for j in ok], [f for _, fs in R for f in fs])
    elif lot == "commons":
        few = set(MORE); L = []   # d'abord les produits rares dans Open Images
        T = sorted(F.table(), key=lambda r: r[0] not in few)
        for r in T:
            for c in filter(None, r[5].split("|")):
                ph = commons(c, r[0], 120 if r[0] in few else 40); print(r[0], c, len(ph)); L += ph
        for p in L: p["split"] = "test" if F.h(p["by"]) % 4 == 0 else "train"
        save(lot, L, *polite(L, 100))
    elif lot == "old2":  # rappel des espèces d'Iris : 36 photos par espèce, pour réapprendre la tête entière sans les oublier
        F.GAP = 1.1; names = Names(); iris = json.load(open(os.path.join(W, "iris_model.json")))["species"].values(); L = []
        for i, n in enumerate(iris):
            a = names.accepted(n)
            if not a: continue
            try: ph = F.inat_photos(n, names, a, 40, created_d2="2026-09-30")
            except Exception as e: print(n, repr(e)[:80]); continue
            for p in ph: p["split"] = "holdout" if F.h(p["by"]) % 8 == 0 else "train"
            L += ph
            if i % 200 == 0: print(i, len(L), flush=True)
        X = list(enumerate(L))
        with mp.Pool(4) as p: R = p.map(F.work, [(X[k::4], k) for k in range(4)])
        save(lot, L, [j for ok, _ in R for j in ok], [f for _, fs in R for f in fs])
    else:  # espèces rares
        import rares
        _c = rares.commons; L = rares.listing(Names()); save("rare", L, *polite(L, 130))
