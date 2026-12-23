"""Version 2 : espèces et produits manquants. Lots courts et reprenables.
  v2.py compte              tableau des photos disponibles, par source et par licence (aucune image téléchargée)
  v2.py liste <source>      liste des photos (toutes licences notées, usage décidé à l'étape suivante)
  v2.py vecteurs <source>   télécharge et lit les photos AUTORISÉES ; s'arrête avant la limite du job, reprend au suivant
Licences utilisées : CC0, CC BY, CC BY-SA. Les photos NC ne sont lues que si WG_ALLOW_NC=1 (accord donné par l'utilisateur le 22 déc. 2026 pour la version d'essai seulement) ; ND et sans licence : jamais."""
import collections, csv, gzip, io, json, os, re, sys, time, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
import numpy as np
import common, features as F
from common import inat
from common import W, UA, Names, fetch, db, load, pre_iris

FREE = {"cc0", "cc-by", "cc-by-sa"}; NC = {"cc-by-nc", "cc-by-nc-sa"}
ALLOWED = FREE | (NC if os.environ.get("WG_ALLOW_NC") == "1" else set())
D = os.environ.get("WG_V2_DIR", os.path.join(W, "v2")); os.makedirs(D, exist_ok=True)
HERE = os.path.dirname(os.path.abspath(__file__))
PLANTS = {  # espèce (nom accepté) : autres noms cherchés
    "Garcinia kola": ["bitter kola"], "Cola acuminata": [], "Cola nitida": [], "Gnetum africanum": ["okok leaves", "eru vegetable"],
    "Pachylobus edulis": ["Dacryodes edulis", "safoutier"], "Prunus africana": ["Pygeum africanum"], "Ricinodendron heudelotii": ["njangsa", "njansang"],
    "Tabernanthe iboga": ["iboga"], "Combretum micranthum": ["kinkeliba"], "Vitellaria paradoxa": ["Butyrospermum parkii", "shea tree", "karité"],
    "Parkia biglobosa": ["African locust bean", "néré arbre"], "Irvingia gabonensis": ["ogbono", "African bush mango"], "Xylopia aethiopica": ["grains of Selim"],
    "Monodora myristica": ["calabash nutmeg"], "Aframomum melegueta": ["grains of paradise"], "Alstonia boonei": [], "Milicia excelsa": ["iroko tree"],
    "Newbouldia laevis": [], "Rauvolfia vomitoria": ["Rauwolfia vomitoria"], "Strophanthus gratus": [], "Solanum aethiopicum": ["Ethiopian eggplant"], "Solanum macrocarpon": ["gboma"]}
PRODUCE = {  # produit : (recherches de titres, catégories Commons, espèce)
    "safou": (["safou", "safous", "african pear dacryodes", "dacryodes edulis fruit", "prune africaine", "ube igbo pear"], ["Dacryodes edulis"], "Pachylobus edulis"),
    "kola": (["kola nut", "kola nuts", "cola nuts", "noix de kola", "noix de cola", "goro nuts", "obi abata"], ["Kola nuts"], "Cola nitida"),
    "manioc": (["cassava root", "cassava roots", "cassava tubers", "manioc racine", "yuca root", "mandioca raiz", "yuca tuber"], ["Cassava roots", "Cassava tubers", "Manihot esculenta (roots)", "Manihot esculenta (tubers)", "Cassava as food"], "Manihot esculenta"),
    "taro": (["taro root", "taro corm", "taro corms", "taro roots", "cocoyam", "macabo", "malanga root", "eddoe", "satoimo", "taros"], ["Taro corms", "Colocasia esculenta corms", "Taro (vegetable)", "Taro as food", "Eddoes"], "Colocasia esculenta"),
    "aubergine-africaine": (["african eggplant", "garden eggs vegetable", "scarlet eggplant", "solanum aethiopicum fruit", "djakattou", "jiló", "jilo fruit", "gilo"], ["Solanum aethiopicum", "Solanum aethiopicum (fruit)"], "Solanum aethiopicum"),
    "betterave": (["beetroot", "beetroots", "beets", "betterave rouge", "rote bete"], ["Beta vulgaris (root)", "Beetroot", "Beets", "Beta vulgaris roots", "Red beets"], "Beta vulgaris"),
    "haricot-sec": (["dried beans", "kidney beans", "pinto beans", "black beans dry", "haricots secs", "red beans"], ["Beans", "Kidney beans", "Phaseolus vulgaris (seeds)", "Pinto beans", "Black beans"], "Phaseolus vulgaris"),
    "kaki": (["persimmon", "persimmons", "kaki fruit", "diospyros kaki fruit"], ["Diospyros kaki (fruit)", "Diospyros kaki fruits", "Persimmon", "Persimmons"], "Diospyros kaki"),
    "navet": (["turnip", "turnips", "navets"], ["Turnips", "Brassica rapa subsp. rapa", "Turnip"], "Brassica rapa"),
    "pistache": (["pistachio", "pistachios", "pistaches"], ["Pistachios", "Pistachio nuts", "Pistacia vera (fruit)", "Pistacia vera fruits"], "Pistacia vera"),
    "poireau": (["leek vegetable", "leeks", "poireaux", "poireau"], ["Leeks", "Leek", "Allium ampeloprasum (Leek Group)", "Allium porrum"], "Allium ampeloprasum"),
    "rambutan": (["rambutan", "rambutans", "ramboutan"], ["Rambutans", "Rambutan", "Nephelium lappaceum (fruit)", "Nephelium lappaceum fruits"], "Nephelium lappaceum")}
SKIP = re.compile(r"herbar|holotype|isotype|specimen|illustration|drawing|köhler|kohler|blanco|plate |\bmap\b|distribution|diagram|stamp|wood|timber|powder|\boil\b|butter|soap|\bpdf\b|flora of|microscop|pollen|logo|screenshot|poster|book|poème|poem", re.I)


def lic_of(s):
    s = (s or "").lower().replace("_", "-")
    if "publicdomain" in s or "zero" in s or "cc0" in s or s.strip() in ("pdm", "public domain"): return "cc0"
    m = re.search(r"licenses/(by[a-z-]*)", s) or re.search(r"^cc[ -](by(?:-(?:nc|nd|sa))*)\b", s) or re.fullmatch(r"\s*(by(?:-(?:nc|nd|sa))*)\s*", s)
    return "cc-" + m[1].strip("-") if m else "autre"


def cat_syn(sp):
    r = db("catalogue", "catalogue").execute("SELECT synonyms FROM species WHERE name = ?", (sp,)).fetchone(); return [x for x in ((r and r[0]) or "").split("|") if x]


def targets():
    rest = [l.strip() for l in open(os.path.join(HERE, "especes_rares.txt")) if l.strip()]
    return list(PLANTS) + [r for r in rest if r not in PLANTS]


# ------------------------------------------------------------------ sources
def s_inat(sp, names, pages=1):
    out = []
    for lics in ("cc0,cc-by,cc-by-sa", "cc-by-nc,cc-by-nc-sa"):
        for pg in range(1, pages + 1):
            r = inat("observations", taxon_name=sp, photo_license=lics, photos="true", per_page=200, page=pg, order_by="votes")
            for o in r["results"]:
                t = o.get("taxon") or {}
                if names.accepted(" ".join(t.get("name", "").split()[:2])) != sp: continue
                q = o.get("quality_grade")
                if q == "needs_id" and not o.get("num_identification_agreements"): continue   # une seule personne : étiquette trop fragile
                for ph in (o.get("photos") or [])[:3]:
                    if ph.get("license_code"):
                        out.append(dict(name=sp, url=common.inat_url(ph["id"], ph["url"].rsplit(".", 1)[-1].split("?")[0]), src="inat", id=ph["id"], lic=ph["license_code"],
                                        by=o["user"].get("login") or "?", obs=o["id"], date=o["created_at"][:10], q=q))
            if len(r["results"]) < 200: break
    return out


def s_gbif(sp, names):
    out = []
    k = json.loads(fetch("https://api.gbif.org/v1/species/match?" + urllib.parse.urlencode(dict(name=sp, kingdom="Plantae"))))
    if k.get("matchType") != "EXACT": return out
    q = [("taxonKey", k.get("acceptedUsageKey") or k["usageKey"]), ("mediaType", "StillImage"), ("limit", 300)] + [("basisOfRecord", b) for b in ("HUMAN_OBSERVATION", "OBSERVATION", "LIVING_SPECIMEN", "MACHINE_OBSERVATION", "OCCURRENCE")]
    for off in (0, 300):
        r = json.loads(fetch("https://api.gbif.org/v1/occurrence/search?" + urllib.parse.urlencode(q + [("offset", off)])))
        for o in r["results"]:
            if o.get("datasetKey") == "50c9509d-22c7-4a22-a47d-8c48425ef4a7": continue
            for m in (o.get("media") or [])[:3]:
                if not m.get("identifier"): continue
                who = m.get("creator") or m.get("rightsHolder") or o.get("recordedBy") or o.get("institutionCode") or "?"
                out.append(dict(name=sp, url=m["identifier"], src="gbif", id=f'{o["key"]}/{m["identifier"][-24:]}', lic=lic_of(m.get("license") or o.get("license")), by=str(who)[:60], obs=o["key"], date=(o.get("eventDate") or "")[:10], q=o.get("datasetName") or ""))
        if r.get("endOfRecords"): break
    return out


def s_commons(query, key, n_max=200):
    out, cont = [], {}
    for _ in range(6):
        p = dict(action="query", format="json", generator="search", gsrsearch=query, gsrnamespace=6, gsrlimit=50, prop="imageinfo", maxlag=5,
                 iiprop="url|extmetadata|mime", iiextmetadatafilter="LicenseShortName|Artist", iiurlwidth=500, **cont)
        try: d = json.loads(fetch("https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode(p), tries=2))
        except Exception as e: print("commons", query, repr(e)[:70], flush=True); break
        for pg in ((d.get("query") or {}).get("pages") or {}).values():
            if not pg.get("imageinfo") or SKIP.search(pg["title"]): continue
            ii = pg["imageinfo"][0]; md = ii.get("extmetadata") or {}
            if ii.get("mime") != "image/jpeg": continue
            out.append(dict(name=key, url=ii.get("thumburl") or ii["url"], src="commons", id=pg["title"], lic=lic_of(md.get("LicenseShortName", {}).get("value")), by=re.sub("<[^>]+>", "", md.get("Artist", {}).get("value") or "?").strip()[:60], obs=pg["title"], date="", q=query))
        cont = {k: v for k, v in (d.get("continue") or {}).items()}
        time.sleep(.3)
        if not cont or len(out) >= n_max: break
    return out


def s_openverse(term, key):
    out = []
    for lics in ("by,by-sa,cc0,pdm", "by-nc,by-nc-sa"):
        try: d = json.loads(fetch("https://api.openverse.org/v1/images/?" + urllib.parse.urlencode(dict(q=f'"{term}"', license=lics, source="flickr", page_size=20)), tries=2))
        except Exception as e: print("openverse", term, repr(e)[:70], flush=True); time.sleep(20); continue
        for r in d.get("results", []):
            if SKIP.search(r.get("title") or ""): continue
            out.append(dict(name=key, url=r.get("url"), src="flickr", id=r["id"], lic=lic_of(r["license"]), by=(r.get("creator") or "?")[:60], obs=r["id"], date="", q=term, total=d.get("result_count")))
        time.sleep(3.3)
    return out


def uniq(L):
    s = set(); return [x for x in L if not (x["id"] in s or s.add(x["id"]))]


def save_list(src, L): json.dump(L, gzip.open(os.path.join(D, f"liste_{src}.json.gz"), "wt"))


def lister(src):
    names = Names(); L = []; common._last[0] = 0; t0 = time.time(); F.GAP = 1.1
    if src == "inat":
        for sp in targets(): 
            try: L += s_inat(sp, names)
            except Exception as e: print(sp, repr(e)[:80])
    elif src == "gbif":
        for sp in targets():
            try: L += s_gbif(sp, names)
            except Exception as e: print(sp, repr(e)[:80])
    elif src == "commons":
        for i, sp in enumerate(targets()):
            if time.time() - t0 > 60 * 90: print("arrêt à", i); break
            for n in ([sp] + cat_syn(sp) + PLANTS.get(sp, []))[: 6 if sp in PLANTS else 3]:
                L += s_commons(f'deepcat:"{n}" filetype:bitmap' if n[:1].isupper() and " " in n and not n.startswith("African") else f'intitle:"{n}" filetype:bitmap', sp)
            if sp in PLANTS: L += s_commons(f'intitle:"{sp}" filetype:bitmap', sp)
    elif src == "produits":
        for k, (terms, cats, _) in PRODUCE.items():
            for c in cats: L += s_commons(f'incategory:"{c}" filetype:bitmap', k)
            for t in terms: L += s_commons(f'intitle:"{t}" filetype:bitmap', k, 120)
    elif src == "flickr":
        for k, (terms, _, _) in PRODUCE.items():
            for t in terms[:4]: L += s_openverse(t, k)
        for sp in PLANTS: L += s_openverse(sp, sp)
    elif src == "banc":   # banc final : photos publiées depuis le 2026-10-01, d'auteurs absents de TOUTES les listes précédentes ; lu une seule fois, réglages figés
        from evaluate import AFRICA, COMMON
        import glob, random
        seen_by, seen_id = set(), set()
        for f in glob.glob(os.path.join(W, "meta_*.json.gz")) + glob.glob(os.path.join(W, "autres", "liste_*.json.gz")):
            for m in json.load(gzip.open(f, "rt")):
                if m["src"] == "inat": seen_by.add(m["by"]); seen_id.add(m["id"])
        for m in json.load(open(os.path.join(W, "test.json"))): seen_by.add(m["by"]); seen_id.add(m["pid"])
        print("auteurs exclus", len(seen_by), flush=True)
        groups = [("afrique", [x.strip() for x in AFRICA.split(";")]), ("courantes", [x.strip() for x in COMMON.split(";")])]
        iris = sorted({names.accepted(v) for v in json.load(open(os.path.join(W, "iris_model.json")))["species"].values()} - {None}); random.Random(23).shuffle(iris)
        groups.append(("tirage", iris[:120]))   # espèces d'Iris tirées au sort : le banc ne dépend pas de ma sélection
        for g, lst in groups:
            for n in lst:
                sp = names.accepted(n); k = collections.Counter(); c = 0
                if not sp: print("sans nom accepté", n); continue
                for pg in (1, 2):
                    try: r = inat("observations", taxon_name=n, photo_license="cc0,cc-by,cc-by-sa,cc-by-nc,cc-by-nc-sa", photos="true", quality_grade="research,casual", identifications="most_agree", per_page=200, page=pg, created_d1="2026-10-01", order_by="created_at")["results"]
                    except Exception as e: print(n, repr(e)[:60]); break
                    for o in r:
                        t = o.get("taxon") or {}; who = o["user"].get("login") or "?"
                        if who in seen_by or k[who] >= 2 or c >= 20 or names.accepted(" ".join(t.get("name", "").split()[:2])) != sp: continue
                        ph = (o.get("photos") or [{}])[0]
                        if ph.get("license_code") in FREE | NC and ph["id"] not in seen_id:
                            k[who] += 1; c += 1; L.append(dict(name=sp, url=common.inat_url(ph["id"], ph["url"].rsplit(".", 1)[-1].split("?")[0], "large"), src="inat", id=ph["id"], lic=ph["license_code"], by=who, obs=o["id"], date=o["created_at"][:10], q=g))
                    if len(r) < 200 or c >= 20: break
        print(collections.Counter(x["q"] for x in L), {g: len({x["name"] for x in L if x["q"] == g}) for g, _ in groups})
    elif src == "oiflickr":   # images d'Open Images absentes du miroir S3 : adresse Flickr d'origine, licence CC BY 2.0, auteur
        counts = json.load(open(os.path.join(W, "oi_counts.json"))); mid = {}
        extra = {"betterave": "Beetroot|Beet", "haricot-sec": "Kidney bean|Pinto bean|Navy bean|Black Beans", "kaki": "Persimmon|Common persimmon", "navet": "Turnip", "pistache": "Pistachio", "poireau": "Leek", "rambutan": "Rambutan", "taro": "Taro", "manioc": "Cassava"}
        for r in F.table():
            for l in filter(None, (r[4] + "|" + extra.get(r[0], "")).split("|")):
                if l in counts: mid[counts[l][0]] = r[0]
        pos = collections.defaultdict(set)
        with urllib.request.urlopen(urllib.request.Request("https://storage.googleapis.com/openimages/v7/oidv7-train-annotations-human-imagelabels.csv", headers={"User-Agent": UA}), timeout=300) as r:
            next(r)
            for line in r:
                p = line.decode().rstrip().split(",")
                if p[3] in ("1", "1.0") and p[2] in mid: pos[p[0]].add(mid[p[2]])
        pos = {i: next(iter(k)) for i, k in pos.items() if len(k) == 1}; print("images étiquetées", len(pos), flush=True)
        with urllib.request.urlopen(urllib.request.Request("https://storage.googleapis.com/openimages/2018_04/image_ids_and_rotation.csv", headers={"User-Agent": UA}), timeout=300) as r:
            rd = csv.DictReader(io.TextIOWrapper(r, "utf-8"))
            for x in rd:
                if x["ImageID"] in pos:
                    L.append(dict(name=pos[x["ImageID"]], url=x["OriginalURL"], src="openimages", id=x["ImageID"], lic=lic_of(x["License"]), by=x["Author"][:60], obs=x["ImageID"], date="", q="", thumb=x.get("Thumbnail300KURL") or ""))
        n = collections.Counter(); K = []
        have = {m["id"] for m in json.load(gzip.open(os.path.join(W, "meta_produce.json.gz"), "rt"))} if os.path.exists(os.path.join(W, "meta_produce.json.gz")) else set()
        for x in sorted(L, key=lambda x: F.h(x["id"])):
            if x["id"] not in have and n[x["name"]] < (400 if x["name"] in PRODUCE else 150): n[x["name"]] += 1; K.append(x)
        L = K
    L = uniq(L); save_list(src, L); print(src, len(L), collections.Counter(x["lic"] for x in L), round(time.time() - t0), "s", flush=True)


def compter():
    """Comptes iNaturalist exacts par licence (l'API compte les observations) ; les autres sources viennent des listes."""
    res = {}
    for sp in list(PLANTS) + sorted({v[2] for v in PRODUCE.values()}):
        res[sp] = {}
        for l in ("cc0", "cc-by", "cc-by-sa", "cc-by-nc", "cc-by-nc-sa"):
            for q in ("research", "casual,needs_id"):
                try: res[sp][f"{l}|{q}"] = inat("observations", taxon_name=sp, photo_license=l, photos="true", quality_grade=q, per_page=0)["total_results"]
                except Exception as e: res[sp][f"{l}|{q}"] = None
        print(sp, res[sp], flush=True)
    json.dump(res, open(os.path.join(D, "compte_inat.json"), "w"), ensure_ascii=False)


# ------------------------------------------------------------------ vecteurs
def pick(L):
    """Photos autorisées, plafonnées par auteur et par observation pour rester variées."""
    by, ob, n, out = collections.Counter(), collections.Counter(), collections.Counter(), []
    for x in sorted(L, key=lambda x: x["lic"] not in FREE):   # les photos libres d'abord : le modèle « libre » n'y perd rien
        if x["lic"] not in ALLOWED or not x["url"]: continue
        if by[x["name"], x["by"]] >= 15 or ob[x["name"], x["obs"]] >= 2 or n[x["name"]] >= (400 if x["src"] == "openimages" else 160 if x["lic"] in FREE else 100): continue
        by[x["name"], x["by"]] += 1; ob[x["name"], x["obs"]] += 1; n[x["name"]] += 1; out.append(x)
    return out


def vecteurs(src, minutes=45):
    from ai_edge_litert.interpreter import Interpreter
    L = pick(json.load(gzip.open(os.path.join(D, f"liste_{src}.json.gz"), "rt")))
    fv, fm = os.path.join(D, f"vec_{src}.npz"), os.path.join(D, f"vmeta_{src}.json.gz")
    X, M = (list(np.load(fv)["f"]), json.load(gzip.open(fm, "rt"))) if os.path.exists(fv) else ([], [])
    fail = set(json.load(open(fv + ".echecs"))) if os.path.exists(fv + ".echecs") else set()
    done = {m["id"] for m in M} | fail; todo = [x for x in L if x["id"] not in done]
    it = Interpreter(model_path=os.path.join(W, "backbone.tflite"), num_threads=4); it.allocate_tensors(); i, o = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
    end = time.time() + 60 * minutes; bad = collections.Counter()
    def get(x):
        for k in range(4):
            if time.time() > end: return "tard"
            try:
                u = x["url"] if k < 2 or not x.get("thumb") else x["thumb"]
                with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=30) as r: d = r.read(40_000_000)
                im = load(d); im.thumbnail((1400, 1400)); v = [pre_iris(im)]
                w, h = im.size; c = im.crop((int(w * .12), int(h * .12), int(w * .88), int(h * .88))); v += [pre_iris(im.transpose(0)), pre_iris(c), pre_iris(c.transpose(0))]   # augmentation : miroir, plan plus serré
                return v
            except Exception as e:
                s = str(e)[:30]; bad[s] += 1
                if "404" in s or "410" in s or "403" in s or "identify" in s: return None
                time.sleep(6 * (k + 1))
        return None
    n0 = len(M)
    with ThreadPoolExecutor(3 if src in ("commons", "produits") else 8) as ex:
        for s in range(0, len(todo), 48):
            if time.time() > end: break
            for x, v in zip(todo[s:s + 48], ex.map(get, todo[s:s + 48])):
                if isinstance(v, str): continue
                if v is None: fail.add(x["id"]); continue
                q = []
                for a in v: it.set_tensor(i, a); it.invoke(); q.append(it.get_tensor(o)[0].astype(np.float16))
                X.append(np.stack(q)); M.append(x)
            if s % 480 == 0: print(src, s, len(todo), dict(bad), flush=True)
    if X: np.savez_compressed(fv, f=np.stack(X)); json.dump(M, gzip.open(fm, "wt"))
    json.dump(sorted(map(str, fail)), open(fv + ".echecs", "w")); print(src, "autorisées", len(L), "lues", len(M), "dont ce lot", len(M) - n0, "échecs", len(fail), "| reste", len(L) - len(M) - len(fail), flush=True)


if __name__ == "__main__":
    c = sys.argv[1]
    if c == "compte": compter()
    elif c == "liste":
        if os.path.exists(os.path.join(D, f"liste_{sys.argv[2]}.json.gz")): print("liste déjà faite")
        else: lister(sys.argv[2])
    else:
        if not os.path.exists(os.path.join(W, "backbone.tflite")):
            from backbone import cut
            cut()
        vecteurs(sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 45)
