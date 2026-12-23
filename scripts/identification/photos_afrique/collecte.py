"""Listes de photos candidates (aucune image n'est téléchargée ici). Une source par fichier, reprenable.
  collecte.py <source> <dossier>    source : commons openverse gbif inat pmc wikis sites robots
Exclus d'emblée : ND, licence inconnue (gardées à part, usage décidé ensuite), Pl@ntNet (consigne : aucune requête), planches d'herbier."""
import collections, gzip, html, io, json, os, re, sys, time, urllib.parse, urllib.request, zipfile
import xml.etree.ElementTree as ET
from cibles import SP, PROD
UA = "WorldGreen/1.0 (github.com/spiritua/worldgreen-android)"
SRC, OUT = sys.argv[1], sys.argv[2]; os.makedirs(OUT, exist_ok=True); L = []; T0 = time.time(); err = collections.Counter()
Q = urllib.parse.urlencode; strip = lambda s: re.sub(r"\s+", " ", re.sub("<[^>]+>", " ", html.unescape(str(s or "")))).strip()


def get(u, gap=1.0, tries=3, raw=False, accept=None):
    for k in range(tries):
        time.sleep(gap)
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA, **({"Accept": accept} if accept else {})}), timeout=40) as r: d = r.read()
            if raw: return d
            d = json.loads(d)
            if isinstance(d, dict) and "error" in d and "commons" in u:   # maxlag : les serveurs demandent d'attendre
                err["commons " + str(d["error"].get("code"))] += 1; time.sleep(8 * (k + 1)); continue
            return d
        except urllib.error.HTTPError as e:
            err[f"{e.code} {u.split('/')[2]}"] += 1
            if e.code in (401, 403, 404, 410): return None   # refus : on n'insiste pas
            time.sleep(min(120, int(e.headers.get("Retry-After") or 0) or 20 * (k + 1)))
        except Exception as e: err[repr(e)[:60]] += 1; time.sleep(5 * (k + 1))
    return None


def lic_of(s):
    s = strip(s).lower().replace("_", "-")
    if re.search(r"publicdomain|\bcc0\b|\bcc-zero|\bpdm\b|public domain|no known copyright", s): return "cc0"
    m = re.search(r"licenses/(by[a-z-]*)", s) or re.search(r"\bcc[ -]+(by(?:[ -](?:nc|nd|sa))*)\b", s) or re.fullmatch(r"(by(?:-(?:nc|nd|sa))*)", s)
    return "cc-" + re.sub(r"[ -]+", "-", m[1]).strip("-") if m else "autre"


def garder():
    vu, K = set(), []
    for x in L:
        i = (x["name"], x["src"], str(x["id"]))
        if i not in vu: vu.add(i); K.append(x)
    with gzip.open(os.path.join(OUT, f"cand_{SRC}.json.gz"), "wt") as f: json.dump(K, f, ensure_ascii=False)
    return K


def add(**k):
    k["pris"] = time.strftime("%Y-%m-%d"); L.append(k)
    if len(L) % 25 == 0: garder()   # une tâche coupée ne perd rien


def commons_pages(d, key, q):
    for pg in ((d.get("query") or {}).get("pages") or {}).values():
        if not pg.get("imageinfo"): continue
        ii = pg["imageinfo"][0]; md = ii.get("extmetadata") or {}; g = lambda k: strip((md.get(k) or {}).get("value"))
        if ii.get("mime") not in ("image/jpeg", "image/png", "image/webp", "image/tiff"): continue
        add(name=key, url=ii.get("thumburl") or ii["url"], page=ii.get("descriptionurl"), src="commons", id=pg["title"], pageid=pg["pageid"], sha1=ii.get("sha1"), lic=lic_of(g("LicenseShortName") + " " + g("LicenseUrl")), lic_brut=g("LicenseShortName"),
            by=(g("Artist") or ii.get("user") or "?")[:80], date=g("DateTimeOriginal")[:20], q=q, desc=g("ImageDescription")[:300], cats=g("Categories")[:300])


PROP = dict(action="query", format="json", prop="imageinfo", maxlag=5, iiprop="url|extmetadata|mime|sha1|user", iiurlwidth=500, iiextmetadatafilter="LicenseShortName|LicenseUrl|Artist|ImageDescription|Categories|DateTimeOriginal")
def commons(q, key, n=300):
    cont, k0 = {}, len(L)
    while len(L) - k0 < n:
        d = get("https://commons.wikimedia.org/w/api.php?" + Q(dict(PROP, generator="search", gsrsearch=q + " filetype:bitmap", gsrnamespace=6, gsrlimit=50, **cont)), .8, 7)
        if not d: break
        commons_pages(d, key, q); cont = d.get("continue") or {}
        if not cont: break


def s_commons():
    """Reprend la liste déjà faite ; produits d'abord (les espèces ont été lues au premier passage)."""
    f = os.path.join(os.path.dirname(os.path.abspath(__file__)), "listes", "cand_commons.json.gz"); L.extend(json.load(gzip.open(f, "rt")))
    fait = {x["q"] for x in L}
    for p in ("taro", "igname", "banane-plantain", "manioc", "okok", "njansang", "bitter-kola", "mangue-sauvage", "safou", "kola", "ndole", "navet", "gombo"):
        for t in PROD[p][1]:
            if f'"{t}"' in fait: continue
            if time.time() - T0 > 5400: print("arrêt au temps", p, t); return
            commons(f'"{t}"', p, 120); print(p, t, len(L), dict(err), round(time.time() - T0), flush=True)


def qid(sp):
    d = get("https://www.wikidata.org/w/api.php?" + Q(dict(action="wbsearchentities", format="json", search=sp, language="en", type="item", limit=5))) or {}
    return [h["id"] for h in d.get("search", []) if h.get("label", "").lower() == sp.lower()][:2]


def s_wikis():
    """Images des articles Wikipédia de toutes les langues : seules celles hébergées par Commons sont gardées (licence vérifiable)."""
    for sp in SP:
        files = set()
        for h in [dict(title=x) for x in qid(sp)]:
            e = get("https://www.wikidata.org/w/api.php?" + Q(dict(action="wbgetentities", format="json", ids=h["title"], props="sitelinks")))
            for s, v in ((e or {}).get("entities", {}).get(h["title"], {}).get("sitelinks") or {}).items():
                m = re.fullmatch(r"([a-z_]+)wiki", s)
                if not m or s in ("commonswiki", "specieswiki"): continue
                r = get(f"https://{m[1].replace('_', '-')}.wikipedia.org/w/api.php?" + Q(dict(action="query", format="json", prop="images", imlimit=100, titles=v["title"])), .5)
                for pg in ((r or {}).get("query") or {}).get("pages", {}).values(): files |= {"File:" + i["title"].split(":", 1)[1] for i in pg.get("images", []) if re.search(r"\.(jpe?g|png|webp)$", i["title"], re.I)}
        files = sorted(files); print(sp, len(files), flush=True)
        for i in range(0, len(files), 40):
            d = get("https://commons.wikimedia.org/w/api.php?" + Q(dict(PROP, titles="|".join(files[i:i + 40]))))
            if d: commons_pages(d, sp, "article wikipédia")


def s_openverse():
    """Flickr sous licence CC, par l'API publique d'Openverse. Limite anonyme : 20 par minute, 200 par jour ; on reste à 45 requêtes, espacées de 7 s.
    Un 429 avec une attente de plus de 15 minutes arrête tout (jamais de contournement)."""
    X = [("Garcinia kola", "bitter kola")] + [(sp, sp) for sp in list(SP)[1:]] + [("Pachylobus edulis", "Dacryodes edulis"), ("Prunus africana", "Pygeum africanum"), ("Milicia excelsa", "Chlorophora excelsa"), ("ndole", "Vernonia amygdalina")]
    X += [("okok", "okok"), ("okok", "okazi"), ("njansang", "njansang"), ("njansang", "akpi"), ("mangue-sauvage", "ogbono"), ("kola", "kola nuts"), ("kola", "noix de kola"), ("safou", "safou"), ("safou", "african pear"), ("ndole", "bitterleaf"), ("manioc", "cassava roots"), ("manioc", "cassava tubers"), ("manioc", "manioc"), ("taro", "taro root"), ("taro", "cocoyam"), ("taro", "macabo"), ("igname", "yam tubers"), ("igname", "igname"), ("banane-plantain", "plantains"), ("Prunus africana", "red stinkwood"), ("Aframomum melegueta", "grains of paradise"), ("Combretum micranthum", "kinkeliba"), ("Tabernanthe iboga", "iboga"), ("navet", "turnips"), ("gombo", "okra pods")]
    for key, t in X:
        time.sleep(7)
        try:
            with urllib.request.urlopen(urllib.request.Request("https://api.openverse.org/v1/images/?" + Q(dict(q=f'"{t}"', license="by,by-sa,cc0,pdm,by-nc,by-nc-sa", source="flickr", page_size=20)), headers={"User-Agent": UA}), timeout=60) as r: d = json.loads(r.read())
        except urllib.error.HTTPError as e:
            w = int(e.headers.get("Retry-After") or 0); print(key, t, e.code, "attente demandée", w, flush=True)
            if e.code == 429 and w > 900 or time.time() - T0 > 3000: print("arrêt"); return
            time.sleep(max(w + 5, 60)); continue
        except Exception as e: print(key, t, repr(e)[:80], flush=True); continue
        print(key, t, d.get("result_count"), flush=True)
        for r in d.get("results", []):
            add(name=key, url=r.get("url"), page=r.get("foreign_landing_url"), src="flickr", id=r["id"], lic=lic_of(r["license"]), lic_brut=r.get("license_url"), by=(r.get("creator") or "?")[:80], date="", q=t, desc=(r.get("title") or "")[:200], cats=" ".join(x["name"] for x in (r.get("tags") or []))[:300], total=d.get("result_count"))


def s_gbif():
    names = list(SP) + ["Gymnanthemum amygdalinum"]
    for sp in names:
        k = get("https://api.gbif.org/v1/species/match?" + Q(dict(name=sp, kingdom="Plantae")), .3) or {}
        if k.get("matchType") != "EXACT": print("GBIF : pas de correspondance", sp); continue
        off = 0
        while off < 3000:
            d = get("https://api.gbif.org/v1/occurrence/search?" + Q([("taxonKey", k.get("acceptedUsageKey") or k["usageKey"]), ("mediaType", "StillImage"), ("limit", 300), ("offset", off)] + [("basisOfRecord", b) for b in ("HUMAN_OBSERVATION", "OBSERVATION", "LIVING_SPECIMEN", "MACHINE_OBSERVATION", "OCCURRENCE", "MATERIAL_SAMPLE")]), .5)
            if not d: break
            for o in d["results"]:
                if o.get("datasetKey") == "50c9509d-22c7-4a22-a47d-8c48425ef4a7": continue   # iNaturalist : lu à la source
                for m in o.get("media") or []:
                    u = m.get("identifier")
                    if u: add(name="ndole" if sp.startswith("Gymn") else sp, url=u, page=m.get("references") or f"https://www.gbif.org/occurrence/{o['key']}", src="gbif", id=f"{o['key']}/{u[-40:]}", lic=lic_of(m.get("license")), lic_brut=str(m.get("license") or "")[:200], lic_obs=o.get("license"), by=str(m.get("creator") or m.get("rightsHolder") or o.get("recordedBy") or "?")[:80], obs=o["key"], date=(o.get("eventDate") or "")[:10],
                              q=o.get("datasetTitle") or o.get("datasetKey"), jeu=o.get("datasetKey"), desc=str(m.get("description") or m.get("title") or "")[:200], cats=f"{o.get('basisOfRecord')} {o.get('country')} {o.get('identificationVerificationStatus') or ''} {o.get('scientificName')}")
            off += 300
            if d.get("endOfRecords"): break
        print(sp, len(L), flush=True)


def s_inat():
    for sp in list(SP) + ["Vernonia amygdalina"]:
        t = get("https://api.inaturalist.org/v1/taxa?" + Q(dict(q=sp, rank="species", per_page=5)), 1.1) or {}
        t = [x for x in t.get("results", []) if x["name"] == sp or x.get("matched_term") == sp]
        if not t: print("iNat : absent", sp); continue
        for pg in range(1, 6):
            d = get("https://api.inaturalist.org/v1/observations?" + Q(dict(taxon_id=t[0]["id"], photo_license="cc0,cc-by,cc-by-sa,cc-by-nc,cc-by-nc-sa", photos="true", per_page=200, page=pg)), 1.1)
            if not d: break
            for o in d["results"]:
                nid = len({i["user"]["id"] for i in o.get("identifications") or [] if i.get("current") and (i.get("taxon") or {}).get("name") == o["taxon"]["name"] and i["user"]["id"] != o["user"]["id"]})
                for ph in (o.get("photos") or [])[:6]:
                    if ph.get("license_code"):
                        add(name="ndole" if sp.startswith("Vern") else sp, url=f"https://inaturalist-open-data.s3.amazonaws.com/photos/{ph['id']}/medium.{ph['url'].rsplit('.', 1)[-1].split('?')[0]}", page=o["uri"], src="inat", id=ph["id"], lic=lic_of(ph["license_code"]), by=o["user"].get("login") or "?", obs=o["id"], date=o["created_at"][:10], q=o.get("quality_grade"), confirme=nid, captive=o.get("captive"), desc=(o.get("species_guess") or "")[:80], cats=(o.get("place_guess") or "")[:80])
            if len(d["results"]) < 200: break
        print(sp, len(L), flush=True)


BAD = re.compile(r"chromatogra|spectr|histolog|microscop|graph|\bmap\b|HPLC|scheme|structure|phylogen|expression|docking|western|gel |curve|diagram|flow ?chart|plot|SEM\b|rats?\b|mice|cells?\b", re.I)
def s_pmc():
    """Figures d'articles en accès libre (Europe PMC) dont la LÉGENDE nomme l'espèce."""
    B = "https://www.ebi.ac.uk/europepmc/webservices/rest/"
    for sp, (syn, _) in list(SP.items()) + [("ndole", (["Vernonia amygdalina"], []))]:
        names = ([sp] if " " in sp else []) + syn; short = [n[0] + ". " + n.split()[1] for n in names]; seen = 0
        r = get(B + "search?" + Q(dict(query="(" + " OR ".join(f'FIG:"{n}"' for n in names) + ") AND OPEN_ACCESS:y", format="json", pageSize=100, resultType="core")), 1) or {}
        for a in (r.get("resultList") or {}).get("result", []):
            lic = lic_of((a.get("license") or "").replace("cc ", "cc-"))
            if not a.get("pmcid") or lic == "autre" or "nd" in lic: continue
            if time.time() - T0 > 5400: print("arrêt au temps", sp, a["pmcid"]); return
            x = get(B + a["pmcid"] + "/fullTextXML", .4, 1, raw=True)
            if not x: continue
            try: root = ET.fromstring(x)
            except Exception: continue
            for f in root.iter("fig"):
                cap = " ".join("".join(f.itertext()).split()); g = [e.get("{http://www.w3.org/1999/xlink}href") for e in f.iter("graphic")]
                if g and any(n.lower() in cap.lower() for n in names + short) and not BAD.search(cap):
                    add(name=sp, url="", page=f"https://europepmc.org/article/PMC/{a['pmcid']}", src="pmc", id=a["pmcid"] + "/" + str(g[0]), lic=lic, lic_brut=a.get("license"), by=(a.get("authorString") or "?")[:80], obs=a["pmcid"], date=a.get("firstPublicationDate") or "", q=a.get("journalInfo", {}).get("journal", {}).get("title"), desc=cap[:600], cats=a.get("doi") or ""); seen += 1
        print(sp, r.get("hitCount"), "articles,", seen, "figures", flush=True)


def s_robots():
    """Journal des règles des sites sans licence libre : robots.txt, TDM (tdmrep.json, en-têtes, balises)."""
    import urllib.robotparser as RP
    J = {}
    for l in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "sites_tdm.txt")):
        u = l.split("#")[0].strip()
        if not u: continue
        h = "/".join(u.split("/")[:3]); e = J[u] = dict(date=time.strftime("%Y-%m-%d"))
        def brut(v):
            try:
                with urllib.request.urlopen(urllib.request.Request(v, headers={"User-Agent": UA}), timeout=40) as r: return r.status, dict(r.headers), r.read(400_000).decode("utf-8", "replace")
            except urllib.error.HTTPError as x: return x.code, dict(x.headers), ""
            except Exception as x: return repr(x)[:80], {}, ""
        c, _, t = brut(h + "/robots.txt"); e["robots_code"] = c; e["robots"] = t[:6000] if "<html" not in t.lower() else "(page html)"
        rp = RP.RobotFileParser(); rp.parse(t.splitlines()); e["permis"] = {a: rp.can_fetch(a, u) for a in ("WorldGreen", "*", "GPTBot", "CCBot", "Google-Extended", "ClaudeBot", "anthropic-ai", "Bytespider", "Applebot-Extended")}
        time.sleep(2); c, _, t = brut(h + "/.well-known/tdmrep.json"); e["tdmrep"] = (c, t[:500] if "<html" not in t.lower() else "(page html)")
        time.sleep(2); c, hd, t = brut(u); e["page_code"] = c; e["entetes"] = {k: v for k, v in hd.items() if re.search("robots|tdm|ai", k, re.I)}; e["balises"] = re.findall(r"<meta[^>]+(?:robots|tdm|noai)[^>]*>", t, re.I)[:5]; e["mots"] = sorted({m.lower() for m in re.findall(r"text and data mining|data mining|machine learning|artificial intelligence|fouille de|scrap\w+|44b|automated|noai", t, re.I)})
        print(u, e["robots_code"], e["permis"], e["tdmrep"], e["page_code"], e["entetes"], e["balises"], e["mots"], "\n   ", e["robots"][:1500].replace("\n", " | "), flush=True); time.sleep(2)
    json.dump(J, open(os.path.join(OUT, "journal_sites.json"), "w"), ensure_ascii=False, indent=1)


def s_sites():
    """Flora of the World : licence CC BY-NC-SA affichée sous chaque photo. (Scratchpads Korup et Annonaceae, CC BY : le site refuse les robots et réserve l'apprentissage ; non lus.)"""
    page = lambda u, g=1.5: (get(u, g, 2, raw=True) or b"").decode("utf-8", "replace")
    F = {"Garcinia": "Clusiaceae", "Gnetum": "Gnetaceae", "Ricinodendron": "Euphorbiaceae", "Irvingia": "Irvingiaceae", "Tabernanthe": "Apocynaceae", "Prunus": "Rosaceae", "Cola": "Malvaceae", "Aframomum": "Zingiberaceae", "Alstonia": "Apocynaceae", "Milicia": "Moraceae", "Combretum": "Combretaceae", "Xylopia": "Annonaceae", "Dacryodes": "Burseraceae", "Pachylobus": "Burseraceae", "Gymnanthemum": "Asteraceae", "Vernonia": "Asteraceae"}
    H = "https://floraoftheworld.org"
    for sp, (syn, _) in list(SP.items()) + [("ndole", (["Gymnanthemum amygdalinum", "Vernonia amygdalina"], []))]:
        for n in ([sp] if " " in sp else []) + syn:
            g, e = n.split()
            if g not in F: continue
            def pages(u):   # listes de 12 en 12
                o = ""
                for p in range(1, 12):
                    t = page(f"{u}?page={p}"); o += t; m = re.search(r"Showing\D*\d+\D+(\d+)\D+of\D*(\d+)", re.sub(r"<!--.*?-->", "", t))
                    if not m or int(m[1]) >= int(m[2]): break
                return o
            t = pages(f"{H}/families/{F[g]}/genera/{g}"); tax = set(re.findall(r'/taxons/([0-9a-f-]{36})"[^>]*>(?:(?!</a>).)*?' + e, t, re.S)); occ = set()
            for i in tax: occ |= set(re.findall(r"/occurrences/([0-9a-f-]{36})", pages(f"{H}/taxons/{i}")))
            print("FOTW", n, len(t), "taxons", len(tax), "obs", len(occ), flush=True)
            for o in sorted(occ):
                t = page(f"{H}/occurrences/{o}")
                if n not in strip(re.search(r"<title>(.*?)</title>", t, re.S)[1] if "<title>" in t else ""): continue
                li = re.findall(r"creativecommons\.org/licenses/([a-z-]+)", t); by = re.findall(r'/persons/[0-9a-f-]+"[^>]*>([^<]+)<', t)
                for m in re.finditer(r'<img[^>]+alt="([^"]*photo \d+)"[^>]*>', t):
                    u = re.search(r'src="([^"]+)"', m[0])
                    if u and li: add(name=sp, url=urllib.parse.urljoin(H, html.unescape(u[1])), page=f"{H}/occurrences/{o}", src="floraoftheworld", id=f"{o}/{m[1][-8:]}", lic="cc-" + li[0], by=strip(by[0]) if by else "Flora of the World", obs=o, date="", q="photo de terrain", desc=html.unescape(m[1]))


def s_ferns():
    """Useful Tropical Plants : robots.txt ouvert, licence affichée PAR photo ; seules celles qui en ont une sont gardées."""
    H = "https://tropical.theferns.info/"
    for sp, (syn, _) in list(SP.items()) + [("ndole", (["Vernonia amygdalina", "Gymnanthemum amygdalinum"], []))]:
        for n in ([sp] if " " in sp else []) + syn:
            t = (get(H + "image.php?" + Q(dict(id=n)), 2, 2, raw=True) or b"").decode("utf-8", "replace"); k0 = len(L)
            bl = re.split(r"(?=<img[^>]+plantimages/)", t)[1:]
            for b in bl:
                u = re.search(r'src="([^"]*plantimages/[^"]+)"', b); li = re.search(r"creativecommons\.org/(licenses/[a-z-]+|publicdomain)", b); who = re.search(r"(?:Photograph by:?|©)(.{3,120}?)(?:<br|</p|</div|</td)", b, re.S | re.I)
                if u: add(name=sp, url=urllib.parse.urljoin(H, html.unescape(u[1])), page=H + "image.php?" + Q(dict(id=n)), src="theferns", id=u[1].split("/")[-1], lic=lic_of(li[1]) if li else "autre", by=(strip(who[1]) if who else "?")[:80], obs=u[1], date="", q="Useful Tropical Plants", desc=strip(b)[:200])
            print("ferns", n, len(t), len(bl), len(L) - k0, flush=True)


def s_tdm():
    """Lot « sans licence libre » (exception de fouille de textes et de données, art. L122-5-3 CPI) : pages d'instituts, une par une.
    Une page n'est lue que si robots.txt n'écarte ni nous ni AUCUN robot d'IA, sans tdmrep.json, en-tête ni balise contraire."""
    import urllib.robotparser as RP
    J = {}; hotes = {}
    def brut(u):
        time.sleep(2)
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=50) as r: return r.status, dict(r.headers), r.read(3_000_000).decode("utf-8", "replace"), r.geturl()
        except urllib.error.HTTPError as e: return e.code, dict(e.headers), "", u
        except Exception as e: return repr(e)[:80], {}, "", u
    IA = ("WorldGreen", "GPTBot", "CCBot", "Google-Extended", "ClaudeBot", "anthropic-ai", "Bytespider", "Applebot-Extended", "img2dataset", "ImagesiftBot", "Amazonbot", "meta-externalagent", "cohere-ai", "Diffbot")
    OPP = re.compile(r"ai-train\s*=\s*no|noai|noimageai|tdm-reservation|text and data mining|data mining|machine learning|artificial intelligence|fouille de (?:textes|donn)|automated (?:means|access|collection)|\bscrap(?:e|ing)\b", re.I)
    for l in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "pages_tdm.tsv")):
        if not l.strip() or l[0] == "#": continue
        sp, u, motif = (l.rstrip("\n").split("\t") + [""])[:3]; h = "/".join(u.split("/")[:3])
        if h not in hotes:
            c, _, t, _ = brut(h + "/robots.txt"); t = "" if "<html" in t.lower() else t; rp = RP.RobotFileParser(); rp.parse(t.splitlines()); c2, _, t2, _ = brut(h + "/.well-known/tdmrep.json")
            hotes[h] = dict(robots_code=c, robots=t[:3000], ferme=[a for a in IA if not rp.can_fetch(a, u)] + ([OPP.search(t)[0]] if OPP.search(t) else []), tdmrep=c2 if "<html" not in t2.lower() else 404, rp=rp)
        e = hotes[h]; motifs = list(e["ferme"]) + (["tdmrep.json"] if e["tdmrep"] == 200 else []) + ([f"robots.txt illisible ({e['robots_code']})"] if e["robots_code"] not in (200, 404) else [])
        n = 0
        if not motifs:
            c, hd, t, fin = brut(u)
            if c != 200: motifs.append(f"page {c}")
            if any(OPP.search(f"{k}: {v}") for k, v in hd.items()): motifs.append("en-tête")
            if re.search(r"<meta[^>]*(?:noai|noimageai|tdm)", t, re.I) or OPP.search(strip(re.sub(r"<script.*?</script>", " ", t, flags=re.S))): motifs.append("mention dans la page")
            if not motifs:
                for m in re.finditer(r"<img[^>]+>|<a[^>]+href=[\"'][^\"']+\.(?:jpe?g|png)[\"'][^>]*>", t, re.I):
                    v = re.search(r"(?:data-src|src|href)=[\"']([^\"']+?\.(?:jpe?g|png|webp)[^\"']*)", m[0], re.I)
                    if not v or re.search(r"logo|icon|banner|avatar|sprite|header|footer", v[1], re.I): continue
                    x = urllib.parse.urljoin(fin, html.unescape(v[1])); x = urllib.parse.quote(x, safe=":/?&=%+,;@()~!*'")
                    if motif and not re.search(motif, m[0], re.I): continue
                    if not e["rp"].can_fetch("WorldGreen", x): continue
                    add(name=sp, url=x, page=u, src="tdm/" + h.split("//")[1], id=x[-90:], lic="sans-licence-libre", by=h.split("//")[1], obs=u, date="", q="exception TDM", desc=strip(" ".join(re.findall(r'(?:alt|title)="([^"]*)"', m[0])))[:200], preuve=f"robots.txt {e['robots_code']} sans exclusion de robot d'IA ; tdmrep.json {e['tdmrep']} ; ni en-tête, ni balise, ni mention contraire"); n += 1
        J[u] = dict(espece=sp, date=time.strftime("%Y-%m-%d"), refus=motifs, images=n); print(sp, u, motifs, n, flush=True)
    json.dump(dict(pages=J, hotes={h: {k: v for k, v in e.items() if k != "rp"} for h, e in hotes.items()}), open(os.path.join(OUT, "journal_tdm.json"), "w"), ensure_ascii=False, indent=1)


def s_plantnet():
    """Conditions du jeu « Pl@ntNet observations » de GBIF et de l'hébergeur d'images : journal seulement (la liste vient de cand_gbif)."""
    K = "7a3679ef-5582-4aaa-81f0-8c2545cafc81"; J = {}
    d = get(f"https://api.gbif.org/v1/dataset/{K}") or {}; J["jeu"] = {k: d.get(k) for k in ("title", "description", "license", "rights", "intellectualRights", "additionalInfo", "purpose", "samplingDescription", "doi")}; J["citation"] = (d.get("citation") or {}).get("text")
    J["contacts"] = [{k: c.get(k) for k in ("type", "firstName", "lastName", "organization")} for c in d.get("contacts") or []][:4]
    for u in ("https://bs.plantnet.org/robots.txt", "https://bs.plantnet.org/.well-known/tdmrep.json", "https://plantnet.org/robots.txt", "https://identify.plantnet.org/robots.txt", "https://identify.plantnet.org/terms-of-use", "https://plantnet.org/en/terms-of-use/", "https://plantnet.org/en/legal-notice/"):
        time.sleep(2)
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=40) as r: t = r.read(600_000).decode("utf-8", "replace"); J[u] = (r.status, {k: v for k, v in r.headers.items() if re.search("robots|tdm", k, re.I)}, strip(re.sub(r"<(script|style).*?</\1>", " ", t, flags=re.S))[:9000])
        except urllib.error.HTTPError as e: J[u] = (e.code,)
        except Exception as e: J[u] = (repr(e)[:80],)
    f = os.path.join(os.path.dirname(os.path.abspath(__file__)), "listes", "cand_gbif.json.gz"); N = collections.Counter()
    ks = sorted({x["obs"] for x in json.load(gzip.open(f, "rt")) if "plantnet" in x["url"]}); V = {}
    for i in ks:
        o = get(f"https://api.gbif.org/v1/occurrence/{i}", .25) or {}; V[i] = {k: o.get(k) for k in ("identificationVerificationStatus", "identificationRemarks", "identifiedBy", "basisOfRecord", "occurrenceRemarks", "dateIdentified", "taxonomicStatus")}; N[str(V[i]["identificationVerificationStatus"]) + "|" + str(V[i]["identificationRemarks"])[:60]] += 1
    J["verification"] = V; print(json.dumps({k: v for k, v in J.items() if k != "verification"}, ensure_ascii=False, indent=1)[:14000]); print(N)
    json.dump(J, open(os.path.join(OUT, "journal_plantnet.json"), "w"), ensure_ascii=False, indent=1)


globals()["s_" + SRC]()
if L:
    K = garder()
    n = collections.Counter(x["name"] for x in K); print(SRC, len(K), dict(n), collections.Counter(x["lic"] for x in K))
print("erreurs", dict(err), round(time.time() - T0), "s")
