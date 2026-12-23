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
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA, **({"Accept": accept} if accept else {})}), timeout=60) as r: d = r.read()
            return d if raw else json.loads(d)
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


def add(**k): k["pris"] = time.strftime("%Y-%m-%d"); L.append(k)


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
        d = get("https://commons.wikimedia.org/w/api.php?" + Q(dict(PROP, generator="search", gsrsearch=q + " filetype:bitmap", gsrnamespace=6, gsrlimit=50, **cont)), .6)
        if not d: break
        commons_pages(d, key, q); cont = d.get("continue") or {}
        if not cont: break


def s_commons():
    for sp, (syn, com) in SP.items():
        for n in [sp] + syn: commons(f'"{n}"', sp); commons(f'deepcat:"{n}"', sp)
        d = get("https://www.wikidata.org/w/api.php?" + Q(dict(action="query", format="json", list="search", srsearch=f'haswbstatement:P225="{sp}"', srlimit=3)))
        for h in ((d or {}).get("query") or {}).get("search", []): commons(f"haswbstatement:P180={h['title']}", sp)
        for t in com: commons(f'"{t}"', sp, 100)
    for p, (sp, terms) in PROD.items():
        for t in terms: commons(f'"{t}"', p, 200)


def s_wikis():
    """Images des articles Wikipédia de toutes les langues : seules celles hébergées par Commons sont gardées (licence vérifiable)."""
    for sp in SP:
        d = get("https://www.wikidata.org/w/api.php?" + Q(dict(action="query", format="json", list="search", srsearch=f'haswbstatement:P225="{sp}"', srlimit=2))); files = set()
        for h in ((d or {}).get("query") or {}).get("search", []):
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
    """Accès anonyme : 20 résultats par page, 200 requêtes par jour ; on reste à 170."""
    left = [170]; X = []
    for sp, (syn, com) in SP.items(): X += [(sp, n) for n in [sp] + syn + com]
    for p, (_, terms) in PROD.items(): X += [(p, t) for t in terms]
    seen = set()
    for key, t in X:
        if t.lower() in seen: continue
        seen.add(t.lower())
        for pg in range(1, 5):
            if left[0] <= 0: print("quota atteint avant", key, t); return
            left[0] -= 1
            d = get("https://api.openverse.org/v1/images/?" + Q(dict(q=f'"{t}"', license="by,by-sa,cc0,pdm,by-nc,by-nc-sa", excluded_source="wikimedia,inaturalist", page_size=20, page=pg)), 3.5, 2)
            if not d: break
            for r in d.get("results", []):
                add(name=key, url=r.get("url"), page=r.get("foreign_landing_url"), src="openverse/" + str(r.get("source")), id=r["id"], lic=lic_of(r["license"]), lic_brut=r.get("license_url"), by=(r.get("creator") or "?")[:80], date="", q=t, desc=(r.get("title") or "")[:200], cats=" ".join(x["name"] for x in (r.get("tags") or []))[:300], total=d.get("result_count"))
            if pg >= (d.get("page_count") or 1) or (key in ("navet", "gombo", "banane-plantain") and pg >= 2): break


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
        r = get(B + "search?" + Q(dict(query="(" + " OR ".join(f'FIG:"{n}"' for n in names) + ") AND OPEN_ACCESS:y", format="json", pageSize=200, resultType="core")), 1) or {}
        for a in (r.get("resultList") or {}).get("result", []):
            lic = lic_of((a.get("license") or "").replace("cc ", "cc-"))
            if not a.get("pmcid") or lic == "autre" or "nd" in lic: continue
            x = get(B + a["pmcid"] + "/fullTextXML", .5, 2, raw=True)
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
    """Sites botaniques sous licence CC affichée : Flora of the World (BY-NC-SA par photo), Korup (Scratchpad, BY), Annonaceae (Scratchpad, BY)."""
    page = lambda u, g=1.5: (get(u, g, 2, raw=True) or b"").decode("utf-8", "replace")
    F = {"Garcinia": "Clusiaceae", "Gnetum": "Gnetaceae", "Ricinodendron": "Euphorbiaceae", "Irvingia": "Irvingiaceae", "Tabernanthe": "Apocynaceae", "Prunus": "Rosaceae", "Cola": "Malvaceae", "Aframomum": "Zingiberaceae", "Alstonia": "Apocynaceae", "Milicia": "Moraceae", "Combretum": "Combretaceae", "Xylopia": "Annonaceae", "Dacryodes": "Burseraceae", "Pachylobus": "Burseraceae"}
    H = "https://floraoftheworld.org"
    for sp, (syn, _) in SP.items():
        for n in [sp] + syn:
            g, e = n.split()
            if g not in F: continue
            t = page(f"{H}/families/{F[g]}/genera/{g}"); tax = set(re.findall(r'/taxons/([0-9a-f-]{36})"[^>]*>(?:(?!</a>).)*?' + e, t, re.S)); occ = set()
            for i in tax: occ |= set(re.findall(r"/occurrences/([0-9a-f-]{36})", page(f"{H}/taxons/{i}")))
            print("FOTW", n, len(t), "taxons", len(tax), "obs", len(occ), flush=True)
            for o in sorted(occ):
                t = page(f"{H}/occurrences/{o}")
                if n not in strip(re.search(r"<title>(.*?)</title>", t, re.S)[1] if "<title>" in t else ""): continue
                li = re.findall(r"creativecommons\.org/licenses/([a-z-]+)", t); by = re.findall(r'/persons/[0-9a-f-]+"[^>]*>([^<]+)<', t)
                for m in re.finditer(r'<img[^>]+alt="([^"]*photo \d+)"[^>]*>', t):
                    u = re.search(r'src="([^"]+)"', m[0])
                    if u and li: add(name=sp, url=urllib.parse.urljoin(H, html.unescape(u[1])), page=f"{H}/occurrences/{o}", src="floraoftheworld", id=f"{o}/{m[1][-8:]}", lic="cc-" + li[0], by=strip(by[0]) if by else "Flora of the World", obs=o, date="", q="photo de terrain", desc=html.unescape(m[1]))
    noms = {n: sp for sp, (syn, _) in SP.items() for n in [sp] + syn}
    H = "https://korupplants.myspecies.info"
    for i in range(35, 420):
        t = page(f"{H}/taxonomy/term/{i}", 1.2); ti = strip(re.search(r"<title>(.*?)</title>", t, re.S)[1]) if "<title>" in t else ""
        sp = next((s for n, s in noms.items() if ti.startswith(n)), None)
        if not sp: continue
        ok = "creativecommons.org/licen" in t and "/by/" in t; fs = set(re.findall(r'href="(/sites/korupplants\.myspecies\.info/files/[^"]+\.(?:jpe?g|png))"', t, re.I)); print("Korup", ti, len(fs), ok, flush=True)
        t2 = page(f"{H}/taxonomy/term/{i}/media", 1.2); fs |= set(re.findall(r'href="(/sites/korupplants\.myspecies\.info/files/[^"]+\.(?:jpe?g|png))"', t2, re.I))
        for f in sorted(fs) if ok else []: add(name=sp, url=H + urllib.parse.quote(urllib.parse.unquote(f)), page=f"{H}/taxonomy/term/{i}", src="korup", id=f.split("/")[-1], lic="cc-by", by="Vascular Plants of Korup National Park", obs=f, date="", q=ti, desc=f.split("/")[-1])
    H = "https://annonaceae.myspecies.info"
    for i in (4020, 4021, 4022, 78, 82, 486, 487, 488):   # page « Xylopia aethiopica », 8 images
        t = page(f"{H}/file/{i}"); li = re.search(r"creativecommons\.org/licen[sc]es/([a-z-]+)", t); im = re.search(r'src="([^"]+/(?:files|assets)/[^"]+\.(?:jpe?g|png)[^"]*)"', t, re.I)
        if li and im: add(name="Xylopia aethiopica", url=urllib.parse.urljoin(H, html.unescape(im[1])), page=f"{H}/file/{i}", src="annonaceae", id=str(i), lic="cc-" + li[1], by="African Annonaceae (T. Couvreur et al.)", obs=str(i), date="", q="Scratchpad Annonaceae", desc=strip(re.search(r"<title>(.*?)</title>", t, re.S)[1]))
        else: print("Annonaceae", i, bool(li), bool(im), len(t))


globals()["s_" + SRC]()
if L:
    vu, K = set(), []
    for x in L:
        i = (x["name"], x["src"], str(x["id"]))
        if i not in vu: vu.add(i); K.append(x)
    with gzip.open(os.path.join(OUT, f"cand_{SRC}.json.gz"), "wt") as f: json.dump(K, f, ensure_ascii=False)
    n = collections.Counter(x["name"] for x in K); print(SRC, len(K), dict(n), collections.Counter(x["lic"] for x in K))
print("erreurs", dict(err), round(time.time() - T0), "s")
