"""
Nutrition des plantes du catalogue WorldGreen : relie les aliments végétaux (USDA FoodData Central,
ANSES-CIQUAL 2020 — base assets/aliments_catalogue) et la table FAO/INFOODS d'Afrique de l'Ouest 2019
(WAFCT) aux espèces du catalogue (nom scientifique accepté WCVP), avec la partie consommée.

Rattachement (du plus sûr au moins sûr ; chaque lien garde sa méthode) :
  1. « sr28 »    : nom scientifique donné par l'USDA (SR28, FOOD_DES.SciName, via le n° NDB) ;
  2. « wafct »   : nom scientifique donné par la table WAFCT 2019 ;
  3. « wikidata »: article Wikipédia associé à l'aliment -> élément Wikidata -> P225 (taxon) ou
                   P1582 « produit naturel du taxon » / P1672 « ce taxon est la source de » ;
                   lien marqué « à vérifier ».
Les noms obtenus sont rattachés au nom accepté du catalogue (WCVP : nom accepté ou synonyme non ambigu).

Sortie : assets/nutrition/nutrition.db.gz + nutrition.properties.
"""
from __future__ import annotations

import argparse
import gzip
import json
import os
import re
import sqlite3
import sys
import time
import urllib.parse
import urllib.request
import zipfile
from collections import Counter, defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from build_noms import wcvp_maps, key  # noqa: E402

NUTRIENTS = ["energie_kcal", "eau_g", "proteines_g", "glucides_g", "sucres_g", "fibres_g", "lipides_g", "ag_satures_g",
             "ag_mono_g", "ag_poly_g", "calcium_mg", "fer_mg", "magnesium_mg", "phosphore_mg", "potassium_mg",
             "sodium_mg", "zinc_mg", "vitamine_c_mg", "vitamine_a_ug_er", "vitamine_b1_mg", "vitamine_b2_mg",
             "vitamine_b3_mg", "vitamine_b6_mg", "vitamine_b9_ug", "vitamine_e_mg", "vitamine_k_ug"]
# Balises INFOODS (WAFCT) -> clés de l'appli (mêmes unités : g, mg, µg pour 100 g de partie comestible).
INFOODS = {"WATER": "eau_g", "PROTCNT": "proteines_g", "FAT": "lipides_g", "CHOAVLDF": "glucides_g",
           "SUGAR": "sucres_g", "FIBTG": "fibres_g", "FASAT": "ag_satures_g", "FAMS": "ag_mono_g", "FAPU": "ag_poly_g",
           "CA": "calcium_mg", "FE": "fer_mg", "MG": "magnesium_mg", "P": "phosphore_mg", "K": "potassium_mg",
           "NA": "sodium_mg", "ZN": "zinc_mg", "VITC": "vitamine_c_mg", "VITA_RAE": "vitamine_a_ug_er",
           "THIA": "vitamine_b1_mg", "RIBF": "vitamine_b2_mg", "NIA": "vitamine_b3_mg", "VITB6C": "vitamine_b6_mg",
           "VITB6A": "vitamine_b6_mg", "VITB6-": "vitamine_b6_mg", "FOL": "vitamine_b9_ug", "FOLDFE": None,
           "VITE": "vitamine_e_mg", "VITK1": "vitamine_k_ug", "VITK": "vitamine_k_ug"}
UA = "WorldGreenBuild/1.0 (open-data build of a plant app; https://github.com/spiritua/worldgreen-android)"

PARTS = [  # (partie, motif) — dans cet ordre (le plus précis d'abord), sur le libellé EN + FR
    ("feuille", r"\b(leaf|leaves|leafy|greens|feuilles?|brèdes?)\b"),
    ("fleur", r"\b(flowers?|blossoms?|fleurs?|calyx|calices?|bissap)\b"),
    ("graine", r"\b(seeds?|kernels?|graines?|pépins?|nuts?|noix|amandes?|germ|germe de blé)\b"),
    ("bulbe", r"\b(bulbs?|bulbes?)\b"),
    ("racine", r"\b(roots?|tubers?|rhizomes?|racines?|tubercules?|cormes?|corms?)\b"),
    ("tige", r"\b(stems?|stalks?|shoots?|sprouts?|tiges?|pousses?|germes?|cœurs? de palmier|hearts? of palm)\b"),
    ("fruit", r"\b(fruits?|pulp|pulpe|pods?|gousses?|berr(y|ies)|baies?|snap|haricots? verts?|green beans?)\b"),
]
CAT_PART = {"fruit": "fruit", "legumineuse": "graine", "cereale": "graine", "noix": "graine", "tubercule": "racine"}


def part_of(text: str, cat: str | None) -> str:
    t = (text or "").lower()
    for p, rx in PARTS:
        if re.search(rx, t):
            return p
    return CAT_PART.get(cat or "", "autre")


def etat_of(name_en: str) -> str:
    t = (name_en or "").lower()
    if re.search(r"\bflour\b|\bmeal\b|\bstarch\b", t):
        return "farine"
    if re.search(r"\bjuice\b", t):
        return "jus"
    if re.search(r"\b(boiled|cooked|fried|roasted|steamed|grilled|baked|stewed|toasted)\b", t):
        return "cuit"
    if re.search(r"\b(dried|sun-dried|dehydrated)\b", t):
        return "seche"
    if re.search(r"\braw\b", t):
        return "cru"
    return "autre"


def binomial(s: str) -> str | None:
    s = (s or "").strip()
    s = re.sub(r"\(.*?\)", " ", s)
    s = re.sub(r"\s[xX]\s", " × ", s).replace("×", " × ")
    toks = s.replace(",", " ").split()
    if len(toks) < 2:
        return None
    if toks[1] == "×" and len(toks) >= 3:
        cand = f"{toks[0]} × {toks[2]}"
    else:
        cand = f"{toks[0]} {toks[1]}"
    if not re.fullmatch(r"[A-Z][a-z\-]+ (× )?[a-z\-]+", cand) or toks[1] in ("spp", "spp.", "sp", "sp."):
        return None
    return cand


def num(v) -> float | None:
    if v is None:
        return None
    s = str(v).strip().strip("[]").replace(",", ".")
    if s in ("", "-", "tr", "trace"):
        return None
    try:
        x = float(s)
        return x if x == x and x >= 0 else None
    except ValueError:
        return None


def sparql(q: str):
    data = urllib.parse.urlencode({"query": q, "format": "json"}).encode()
    for t in range(6):
        try:
            req = urllib.request.Request("https://query.wikidata.org/sparql", data=data,
                                         headers={"User-Agent": UA, "Accept": "application/sparql-results+json"})
            with urllib.request.urlopen(req, timeout=120) as r:
                return json.load(r)["results"]["bindings"]
        except Exception as e:
            print(f"  SPARQL : {e!r}, nouvel essai", flush=True)
            time.sleep(5 * (t + 1))
    raise RuntimeError("SPARQL indisponible")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--aliments", required=True, help="aliments.db.gz (assets/aliments_catalogue)")
    ap.add_argument("--catalogue", required=True)
    ap.add_argument("--wcvp", required=True)
    ap.add_argument("--sr28", required=True)
    ap.add_argument("--wafct", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--work", default="/tmp/nutrition")
    args = ap.parse_args()
    os.makedirs(args.work, exist_ok=True)
    os.makedirs(args.out, exist_ok=True)

    cat = sqlite3.connect(args.catalogue)
    acc = {r[0] for r in cat.execute("SELECT name FROM species")}
    resolve, _, _ = wcvp_maps(args.wcvp, acc)

    def to_species(sci: str | None) -> str | None:
        b = binomial(sci or "")
        if not b:
            return None
        return b if b in acc else resolve.get(key(b))

    # ------------------------------------------------------------- aliments USDA / Ciqual
    alim_path = os.path.join(args.work, "aliments.db")
    with gzip.open(args.aliments, "rb") as fi, open(alim_path, "wb") as fo:
        fo.write(fi.read())
    al = sqlite3.connect(alim_path)
    al.row_factory = sqlite3.Row
    foods = [dict(r) for r in al.execute(f"SELECT src, code, ndb, name_fr, name_en, cat, etat, wiki, {', '.join(NUTRIENTS)} FROM food")]
    sources = [tuple(r) for r in al.execute("SELECT src, title, url, license, citation FROM source")]
    print(f"{len(foods)} aliments USDA/Ciqual", flush=True)

    # SR28 : NDB -> nom scientifique
    sci_ndb = {}
    z = zipfile.ZipFile(args.sr28)
    for line in z.read("FOOD_DES.txt").decode("latin-1").splitlines():
        f = [x.strip("~") for x in line.split("^")]
        if len(f) >= 10 and f[9].strip():
            sci_ndb[f[0].lstrip("0") or "0"] = f[9].strip()
    print(f"SR28 : {len(sci_ndb)} aliments avec nom scientifique", flush=True)

    links = []  # (sp, food_id, sci, method, verified)
    stat = Counter()
    for fd in foods:
        fid = f"{fd['src']}-{fd['code']}"
        fd["id"] = fid
        fd["part"] = part_of(f"{fd['name_en'] or ''} | {fd['name_fr'] or ''}", fd["cat"])
        ndb = (fd["ndb"] or "").lstrip("0")
        if fd["src"].startswith("usda") and ndb in sci_ndb:
            sp = to_species(sci_ndb[ndb])
            if sp:
                links.append((sp, fid, sci_ndb[ndb], "sr28", 1))
                fd["linked"] = True
                stat["sr28"] += 1
            else:
                stat["sr28_non_rattache"] += 1

    # Wikidata pour les autres (article Wikipédia associé à l'aliment)
    titles = sorted({fd["wiki"] for fd in foods if not fd.get("linked") and fd["wiki"]})
    print(f"Wikidata : {len(titles)} articles à résoudre", flush=True)
    by_title: dict[str, set] = defaultdict(set)
    for i in range(0, len(titles), 80):
        vals = " ".join('"%s"@en' % t.replace('"', '\\"') for t in titles[i:i + 80])
        q = """SELECT ?t ?n WHERE { VALUES ?t { %s }
          ?a schema:about ?item ; schema:isPartOf <https://en.wikipedia.org/> ; schema:name ?t .
          { ?item wdt:P225 ?n } UNION { ?item wdt:P1582 ?x . ?x wdt:P225 ?n } UNION { ?y wdt:P1672 ?item . ?y wdt:P225 ?n } }""" % vals
        for b in sparql(q):
            by_title[b["t"]["value"]].add(b["n"]["value"])
        time.sleep(1)
    title_sp = {}
    for t, ns in by_title.items():
        sps = {s for s in (to_species(n) for n in ns) if s}
        if len(sps) == 1:
            title_sp[t] = (next(iter(sps)), sorted(ns)[0])
        elif len(sps) > 1:
            stat["wikidata_ambigu"] += 1
    for fd in foods:
        if fd.get("linked") or not fd["wiki"]:
            continue
        hit = title_sp.get(fd["wiki"])
        if hit:
            links.append((hit[0], fd["id"], hit[1], "wikidata", 0))
            fd["linked"] = True
            stat["wikidata"] += 1
    print("  liens :", dict(stat), flush=True)

    # ------------------------------------------------------------- WAFCT 2019
    import openpyxl
    wb = openpyxl.load_workbook(args.wafct, read_only=True, data_only=True)
    ws = next(w for w in wb.worksheets if w.title.startswith("05"))
    rows = list(ws.iter_rows(values_only=True))
    head, tags = rows[0], rows[2]
    col = {}
    for i, (h, t) in enumerate(zip(head, tags)):
        tag = (str(t).strip() if t else "")
        hs = str(h or "")
        if tag == "ENERC" and "kcal" in hs:
            col["energie_kcal"] = i
        elif tag in INFOODS and INFOODS[tag] and INFOODS[tag] not in col:
            col[INFOODS[tag]] = i
    print(f"WAFCT : colonnes reconnues {sorted(col)}", flush=True)
    wafct = []
    group = ""
    for r in rows[3:]:
        code = r[0]
        if code and not re.fullmatch(r"\d\d_\d+", str(code)):
            group = str(code)
            continue
        if not code or not r[3]:
            continue
        sci = str(r[3]).strip()
        sp = to_species(sci)
        if not sp:
            stat["wafct_non_rattache"] += 1
            continue
        name_en, name_fr = str(r[1] or ""), str(r[2] or "")
        vals = {k: num(r[i]) for k, i in col.items()}
        g = group.lower()
        catg = "tubercule" if "roots" in g else "legumineuse" if "pulses" in g else "noix" if "nuts" in g \
            else "fruit" if "fruits" in g else "cereale" if "cereals" in g else "legume" if "vegetables" in g else None
        fd = dict(src="wafct", code=str(code), name_en=name_en, name_fr=name_fr, cat=catg or "autre",
                  etat=etat_of(name_en), id=f"wafct-{code}", **{k: vals.get(k) for k in NUTRIENTS})
        fd["part"] = part_of(f"{name_en} | {name_fr}", catg)
        wafct.append(fd)
        links.append((sp, fd["id"], sci, "wafct", 1))
        stat["wafct"] += 1
    print(f"WAFCT : {len(wafct)} aliments rattachés à une espèce ; {dict(stat)}", flush=True)

    # Partie non précisée dans le libellé : si tous les autres aliments de l'espèce désignent une seule et
    # même partie (ex. épinard -> feuilles), on la reprend.
    by_id0 = {fd["id"]: fd for fd in foods + wafct}
    per_sp = defaultdict(set)
    for sp, fid, *_ in links:
        per_sp[sp].add(fid)
    for sp, fids in per_sp.items():
        known = {by_id0[f]["part"] for f in fids if by_id0[f]["part"] != "autre"}
        if len(known) == 1:
            p = next(iter(known))
            for f in fids:
                if by_id0[f]["part"] == "autre":
                    by_id0[f]["part"] = p
                    stat["partie_deduite"] += 1

    # ------------------------------------------------------------- base
    linked_ids = {l[1] for l in links}
    keep = [fd for fd in foods if fd["id"] in linked_ids] + wafct
    db_path = os.path.join(args.work, "nutrition.db")
    if os.path.exists(db_path):
        os.remove(db_path)
    db = sqlite3.connect(db_path)
    db.executescript(f"""
        PRAGMA journal_mode = OFF;
        CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE source(src TEXT PRIMARY KEY, title TEXT, url TEXT, license TEXT, citation TEXT);
        CREATE TABLE food(id TEXT PRIMARY KEY, src TEXT NOT NULL, code TEXT NOT NULL, name_fr TEXT, name_en TEXT,
                          cat TEXT, etat TEXT, part TEXT, {', '.join(n + ' REAL' for n in NUTRIENTS)});
        CREATE TABLE link(sp TEXT NOT NULL, food TEXT NOT NULL, sci TEXT, method TEXT NOT NULL, verified INTEGER NOT NULL);
        CREATE TABLE best(sp TEXT NOT NULL, key TEXT NOT NULL, value REAL NOT NULL, food TEXT NOT NULL, etat TEXT);
    """)
    db.executemany("INSERT INTO source VALUES (?,?,?,?,?)", sources)
    db.execute("INSERT INTO source VALUES (?,?,?,?,?)", (
        "wafct", "FAO/INFOODS Food Composition Table for Western Africa (2019)",
        "https://www.fao.org/infoods/infoods/tables-and-databases/africa/en/",
        "Conditions de réutilisation de la FAO (citation de la source obligatoire)",
        "Vincent A., Grande F., Compaoré E. et al. 2020. FAO/INFOODS Food Composition Table for Western Africa (2019). "
        "User Guide & Condensed Food Composition Table. Rome, FAO."))
    cols = ["id", "src", "code", "name_fr", "name_en", "cat", "etat", "part"] + NUTRIENTS
    db.executemany(f"INSERT INTO food({', '.join(cols)}) VALUES ({', '.join('?' * len(cols))})",
                   [tuple(fd.get(c) for c in cols) for fd in keep])
    db.executemany("INSERT INTO link VALUES (?,?,?,?,?)", sorted(set(links)))
    # Meilleure valeur par espèce et nutriment : aliments crus d'abord, sinon cuits (jamais séchés/farines/jus).
    by_id = {fd["id"]: fd for fd in keep}
    best = []
    sp_foods = defaultdict(list)
    for sp, fid, *_ in set(links):
        sp_foods[sp].append(by_id[fid])
    for sp, fl in sp_foods.items():
        for k in NUTRIENTS:
            for state in ("cru", "cuit"):
                cand = [(fd[k], fd["id"]) for fd in fl if fd["etat"] == state and fd.get(k) is not None]
                if cand:
                    v, fid = max(cand)
                    best.append((sp, k, v, fid, state))
                    break
    db.executemany("INSERT INTO best VALUES (?,?,?,?,?)", best)
    db.execute("CREATE INDEX link_sp ON link(sp)")
    db.execute("CREATE INDEX best_key ON best(key, value DESC)")
    db.execute("CREATE INDEX best_sp ON best(sp)")
    n_sp = len(sp_foods)
    meta = {"schema": "1", "built": time.strftime("%Y-%m-%d"), "species": str(n_sp), "foods": str(len(keep)),
            "links": str(len(set(links))), "links_sr28": str(stat["sr28"]), "links_wafct": str(stat["wafct"]),
            "links_wikidata": str(stat["wikidata"])}
    db.executemany("INSERT INTO meta VALUES (?,?)", meta.items())
    db.commit()
    db.execute("VACUUM")
    db.close()
    raw = os.path.getsize(db_path)
    gz = os.path.join(args.out, "nutrition.db.gz")
    with open(db_path, "rb") as fi, gzip.open(gz, "wb", compresslevel=9) as fo:
        fo.write(fi.read())
    size = os.path.getsize(gz)
    with open(os.path.join(args.out, "nutrition.properties"), "w", encoding="utf-8") as f:
        f.write(f"schema=1\nversion={meta['built']}-{n_sp}-{len(keep)}-{size}\nspecies={n_sp}\nfoods={len(keep)}\n"
                f"links={meta['links']}\nlinks_sr28={meta['links_sr28']}\nlinks_wafct={meta['links_wafct']}\n"
                f"links_wikidata={meta['links_wikidata']}\nraw_bytes={raw}\ngz_bytes={size}\nfile=nutrition.db.gz\n")
    print(open(os.path.join(args.out, "nutrition.properties")).read())
    parts = Counter(fd["part"] for fd in keep)
    print("Parties :", dict(parts))
    sample = sorted(sp_foods)[:0]
    for s in ("Moringa oleifera", "Spinacia oleracea", "Manihot esculenta", "Pachylobus edulis", "Abelmoschus esculentus"):
        print(s, [(fd["id"], fd["name_fr"] or fd["name_en"], fd["part"], fd["etat"], fd.get("fer_mg")) for fd in sp_foods.get(s, [])][:8])
    return 0


if __name__ == "__main__":
    sys.exit(main())
