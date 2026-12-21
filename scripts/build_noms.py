"""
Noms locaux (vernaculaires) multilingues des plantes du catalogue WorldGreen, hors ligne.

Sources (aucune valeur inventée ; chaque nom garde sa source) :
  - Wikidata (CC0) : P1843 « nom commun du taxon », libellés et alias par langue, rapprochés par
    P225 (nom scientifique) — fichier produit par scripts/noms_wikidata.py ;
  - GBIF Backbone Taxonomy (CC BY 4.0) : VernacularName.tsv (langue + pays quand la source le donne) ;
  - WCVP (Kew, CC BY 4.0) : rattachement des synonymes au nom accepté (le catalogue de l'appli).
  - Carte : WGSRPD (TDWG) niveau 3 (contours simplifiés) et niveau 4 (codes pays ISO) ;
  - Langues et pays : Unicode CLDR (noms FR/EN des langues et pays, langues parlées par pays).

Sortie : assets/noms/noms.db.gz + noms.properties (SQLite, index plein texte FTS4 sans contenu).

Usage : python3 scripts/build_noms.py --catalogue catalogue.db --wcvp wcvp.zip --gbif backbone.zip \
          --wikidata wd.tsv.gz --geo3 level3.geojson --geo4 level4.geojson --cldr cldr/ --out app/src/main/assets/noms
"""
from __future__ import annotations

import argparse
import csv
import gzip
import io
import json
import os
import re
import sqlite3
import struct
import sys
import time
import unicodedata
import zipfile
from collections import Counter, defaultdict

csv.field_size_limit(sys.maxsize)

# Langues mises en avant (ordre d'affichage) : français, anglais, puis Afrique centrale et de l'Ouest.
PRIORITY = ["fr", "en", "ewo", "bas", "dua", "bum", "fan", "ln", "ha", "ff", "yo", "wo", "ig", "sg", "kg", "lua",
            "bm", "ee", "ak", "tw", "mos", "dyu", "sus", "kr", "kcg", "tiv", "efi", "ibb", "nup", "sw", "rw", "lg",
            "mg", "sn", "ny", "zu", "xh", "am", "om", "so", "ti", "af", "pt", "es", "ar"]
# Langues africaines (codes ISO 639) — pour le comptage « langues africaines » et la mise en avant.
AFRICAN = {"ewo", "bas", "dua", "bum", "fan", "ln", "ha", "ff", "ful", "yo", "wo", "ig", "sg", "kg", "kon", "lua", "lu",
           "bm", "ee", "ak", "tw", "fat", "mos", "dyu", "sus", "kr", "kcg", "tiv", "efi", "ibb", "nup", "sw", "rw", "rn",
           "lg", "mg", "sn", "ny", "zu", "xh", "st", "tn", "ts", "ss", "ve", "nr", "nso", "am", "om", "so", "ti", "af",
           "dag", "dga", "din", "mcn", "nqo", "ki", "kam", "luo", "mer", "guz", "kln", "kab", "ber", "tzm", "shi",
           "zgh", "gaa", "fon", "gur", "kbp", "men", "tem", "kri", "vai", "dyo", "snk", "srr", "mfe", "nd", "lun",
           "loz", "bem", "toi", "tum", "nyn", "cgg", "teo", "ach", "lgg", "aa", "sid", "wal", "gez", "nus", "bin",
           "ijs", "izz", "urh", "ann", "anw", "tvd", "bfd", "nmg", "agq", "bss", "ksf", "mua", "ybb", "jgo", "nnh",
           "bax", "mgo", "kkj", "vut", "yav", "lem", "pny", "mcp", "nla", "bkm", "bbj", "yat", "gya", "kea", "pcm",
           "wes", "ady", "mnk", "kss", "lmp", "son", "dje", "kpe", "gjn", "hna", "mzw", "sba", "ses", "twq", "khq"}
MAX_PER_LANG = 6            # noms gardés par espèce et par langue (les plus sûrs d'abord)
BUDGET_GZ = 19 * 1024 * 1024
RANK_MARK = re.compile(r"\b(subsp|ssp|var|subvar|f|forma|nothosubsp|nothovar|cv|convar|grex)\.?\s", re.I)
# Types de source : 1 = Wikidata P1843, 2 = libellé Wikidata, 3 = alias Wikidata, 4 = GBIF Backbone.
KIND_ORDER = {2: 0, 1: 1, 4: 2, 3: 3}


def key(s: str) -> str:
    """Clé de rapprochement des noms scientifiques : minuscules, sans ×, sans marqueurs de rang."""
    s = unicodedata.normalize("NFKC", s or "").replace("×", " ").replace("\u00d7", " ")
    s = RANK_MARK.sub(" ", s + " ")
    s = re.sub(r"[^0-9A-Za-z\-]+", " ", s).lower()
    return " ".join(s.split())


def fold(s: str) -> str:
    """Normalisation de recherche (identique au code Kotlin) : sans accents, minuscules, lettres de toutes écritures."""
    s = unicodedata.normalize("NFKD", s or "")
    s = "".join(c for c in s if not unicodedata.category(c).startswith("M"))
    s = s.lower()
    s = "".join(c if unicodedata.category(c)[0] in "LN" else " " for c in s)
    return " ".join(s.split())


def fix_mojibake(s: str) -> str:
    """Répare l'UTF-8 lu comme Mac Roman (« hiond√® ») ou Latin-1 (« cafÃ© ») dans certaines sources."""
    for enc, marks in (("latin-1", "ÃÂ"), ("mac_roman", "√≈∫ƒ")):
        if any(m in s for m in marks):
            try:
                t = s.encode(enc).decode("utf-8")
                if t != s:
                    return t
            except (UnicodeEncodeError, UnicodeDecodeError):
                pass
    return s


def clean_name(s: str) -> str:
    s = fix_mojibake(unicodedata.normalize("NFC", s or "").strip().strip('"').strip())
    s = re.sub(r"\s+", " ", s)
    return s


try:
    import pycountry  # facultatif : codes ISO 639-2/3 -> 639-1
except Exception:  # pragma: no cover
    pycountry = None

_lang_cache: dict[str, str] = {}


def norm_lang(code: str) -> str:
    c = (code or "").strip().lower().replace("_", "-")
    if not c:
        return ""
    if c in _lang_cache:
        return _lang_cache[c]
    base = c.split("-")[0]
    out = base
    if len(base) == 3 and pycountry is not None:
        l = pycountry.languages.get(alpha_3=base)
        if l is None:
            try:
                l = pycountry.languages.get(bibliographic=base)
            except Exception:
                l = None
        if l is not None and getattr(l, "alpha_2", None):
            out = l.alpha_2
    if out in ("nb", "nn"):
        out = "no"
    _lang_cache[c] = out
    return out


# ------------------------------------------------------------------------------------------ WCVP

def wcvp_maps(path: str, accepted_names: set[str]):
    """(clé -> nom accepté du catalogue, clés de tous les noms WCVP, genres)."""
    z = zipfile.ZipFile(path)
    member = [n for n in z.namelist() if n.lower().endswith("wcvp_names.csv")][0]
    f = io.TextIOWrapper(z.open(member), encoding="utf-8", newline="")
    rd = csv.reader(f, delimiter="|", quoting=csv.QUOTE_NONE)
    hdr = [h.strip().lower() for h in next(rd)]
    ix = {h: i for i, h in enumerate(hdr)}
    rows = {}
    for r in rd:
        g = lambda c: r[ix[c]].strip() if ix.get(c) is not None and ix[c] < len(r) else ""
        rows[g("plant_name_id")] = (g("taxon_name"), g("taxon_rank"), g("taxon_status"), g("accepted_plant_name_id"),
                                    g("parent_plant_name_id"), g("genus"))
    print(f"  WCVP : {len(rows)} noms", flush=True)
    by_key = {key(n): n for n in accepted_names}
    all_keys = set()
    genera = set()
    target: dict[str, set] = defaultdict(set)

    def species_of(pid: str, depth=0) -> str | None:
        t = rows.get(pid)
        if not t or depth > 3:
            return None
        name, rank, status, acc, parent, _ = t
        if status == "Accepted":
            if rank == "Species":
                return name if name in accepted_names else None
            if parent:
                return species_of(parent, depth + 1)
            return None
        if acc and acc != pid:
            return species_of(acc, depth + 1)
        return None

    for pid, (name, rank, status, acc, parent, genus) in rows.items():
        k = key(name)
        all_keys.add(k)
        if genus:
            genera.add(genus.lower())
        if k in by_key:
            continue
        sp = species_of(pid)
        if sp:
            target[k].add(sp)
    syn = {k: next(iter(v)) for k, v in target.items() if len(v) == 1}
    amb = sum(1 for v in target.values() if len(v) > 1)
    m = dict(syn)
    m.update(by_key)
    print(f"  rattachement : {len(by_key)} noms acceptés + {len(syn)} synonymes/infraspécifiques ({amb} ambigus écartés)", flush=True)
    return m, all_keys, genera


def looks_latin(name: str, sci: str, all_keys: set[str], genera: set[str], kind: int) -> bool:
    k = key(name)
    if not re.search(r"[A-Za-z]", name):
        return False             # autre écriture (cyrillique, devanagari…) : jamais un nom latin
    if not k:
        return True
    if k in all_keys or k == key(sci) or k.startswith(key(sci) + " "):
        return True
    toks = name.split()
    if not toks:
        return True
    g = toks[0].lower().strip("×")
    if g in genera:
        if len(toks) >= 2 and toks[1][:1].islower() and re.fullmatch(r"[a-z\-]+\.?", toks[1]):
            return True          # « Genre épithète … » : nom latin
        if len(toks) == 1 and kind in (2, 3):
            return True          # genre seul copié en libellé/alias
    if re.search(r"\b(var|subsp|ssp|cv)\.", name):
        return True
    return False


# ------------------------------------------------------------------------------------------ main

def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--catalogue", required=True)
    ap.add_argument("--wcvp", required=True)
    ap.add_argument("--gbif", required=True)
    ap.add_argument("--wikidata", required=True)
    ap.add_argument("--geo3", required=True)
    ap.add_argument("--geo4", required=True)
    ap.add_argument("--cldr", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--work", default="/tmp/noms")
    ap.add_argument("--gbif-version", default="")
    args = ap.parse_args()
    t0 = time.time()
    os.makedirs(args.work, exist_ok=True)
    os.makedirs(args.out, exist_ok=True)

    cat = sqlite3.connect(args.catalogue)
    accepted = [r[0] for r in cat.execute("SELECT name FROM species ORDER BY id")]
    acc_set = set(accepted)
    print(f"Catalogue : {len(accepted)} espèces", flush=True)
    resolve, all_keys, genera = wcvp_maps(args.wcvp, acc_set)

    # (espèce, langue, nom plié) -> [nom, langue, pays, source, type]
    names: dict[str, dict[tuple, list]] = defaultdict(dict)
    stat = Counter()

    def add(sp: str, name: str, lang: str, cc: str, src: int, kind: int):
        name = clean_name(name)
        if len(name) < 2 or len(name) > 60:
            stat["rejet_longueur"] += 1
            return
        if looks_latin(name, sp, all_keys, genera, kind):
            stat["rejet_latin"] += 1
            return
        lang = norm_lang(lang)
        if lang == "arz" and kind in (2, 3):
            # Wikipédia en arabe égyptien : beaucoup de libellés sont des translittérations du nom latin.
            stat["rejet_arz_translitteration"] += 1
            return
        if not lang or lang in ("mul", "und", "zxx", "la"):
            stat["rejet_langue"] += 1
            return
        k = (lang, fold(name))
        if not k[1]:
            return
        cur = names[sp].get(k)
        if cur is None:
            names[sp][k] = [name, lang, cc, src, kind]
        else:
            if KIND_ORDER[kind] < KIND_ORDER[cur[4]]:
                cur[3], cur[4] = src, kind
            if cc and not cur[2]:
                cur[2] = cc

    # ---------------------------------------------------------------- Wikidata
    print("Wikidata…", flush=True)
    n = 0
    qids: dict[str, str] = {}
    opener = gzip.open if args.wikidata.endswith(".gz") else open
    with opener(args.wikidata, "rt", encoding="utf-8", errors="replace") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) != 5:
                continue
            sci, qid, kind, lang, val = p
            sp = sci if sci in acc_set else resolve.get(key(sci))
            if not sp:
                continue
            qids.setdefault(sp, qid)
            add(sp, val, lang, "", 1, int(kind))
            n += 1
    print(f"  {n} lignes Wikidata rattachées, {len(qids)} espèces avec un élément Wikidata", flush=True)

    # ---------------------------------------------------------------- GBIF Backbone
    print("GBIF Backbone…", flush=True)
    z = zipfile.ZipFile(args.gbif)
    vern: dict[str, list] = defaultdict(list)
    with io.TextIOWrapper(z.open("VernacularName.tsv"), encoding="utf-8", newline="") as f:
        rd = csv.reader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
        hdr = next(rd)
        ix = {h: i for i, h in enumerate(hdr)}
        for r in rd:
            if len(r) < len(hdr):
                r = r + [""] * (len(hdr) - len(r))
            tid, vn, lang, cc = r[ix["taxonID"]], r[ix["vernacularName"]], r[ix["language"]], r[ix["countryCode"]]
            if not vn or not lang:
                stat["gbif_sans_langue"] += 1
                continue
            vern[tid].append((vn, lang, (cc or "").upper()[:2], r[ix["source"]]))
    print(f"  {sum(len(v) for v in vern.values())} noms GBIF avec langue, {len(vern)} taxons", flush=True)
    gsrc: dict[str, int] = {}
    matched = 0
    with io.TextIOWrapper(z.open("Taxon.tsv"), encoding="utf-8", newline="") as f:
        rd = csv.reader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
        hdr = next(rd)
        ix = {h: i for i, h in enumerate(hdr)}
        it, ik, ic, ir = ix["taxonID"], ix["kingdom"], ix["canonicalName"], ix["taxonRank"]
        for r in rd:
            if len(r) <= max(it, ik, ic, ir):
                continue
            tid = r[it]
            if tid not in vern or r[ik] != "Plantae":
                continue
            if r[ir] not in ("species", "subspecies", "variety", "form"):
                continue
            canon = r[ic]
            sp = canon if canon in acc_set else resolve.get(key(canon))
            if not sp:
                stat["gbif_non_rattache"] += 1
                continue
            matched += 1
            for vn, lang, cc, source in vern[tid]:
                s = gsrc.setdefault(source or "GBIF Backbone Taxonomy", 100 + len(gsrc))
                add(sp, vn, lang, cc, s, 4)
    del vern
    print(f"  {matched} taxons GBIF rattachés au catalogue", flush=True)
    print("  statistiques :", dict(stat), flush=True)

    # ---------------------------------------------------------------- tri, plafond par langue
    lang_count = Counter()
    rows = []  # (sp, name, lang, cc, src, kind)
    for sp, d in names.items():
        by_lang = defaultdict(list)
        for v in d.values():
            by_lang[v[1]].append(v)
        for lang, lst in by_lang.items():
            lst.sort(key=lambda v: (KIND_ORDER[v[4]], 0 if v[2] else 1, len(v[0])))
            for v in lst[:MAX_PER_LANG]:
                rows.append((sp, v[0], lang, v[2], v[3], v[4]))
                lang_count[lang] += 1
    print(f"{len(rows)} noms pour {len(names)} espèces, {len(lang_count)} langues", flush=True)

    # ---------------------------------------------------------------- CLDR
    def cldr(path):
        p = os.path.join(args.cldr, path)
        return json.load(open(p, encoding="utf-8")) if os.path.exists(p) else None

    lang_names = {}
    terr_names = {}
    for loc in ("fr", "en"):
        js = cldr(f"languages_{loc}.json")
        lang_names[loc] = js["main"][loc]["localeDisplayNames"]["languages"] if js else {}
        js = cldr(f"territories_{loc}.json")
        terr_names[loc] = js["main"][loc]["localeDisplayNames"]["territories"] if js else {}
    ti = cldr("territoryInfo.json")
    lang_terr = []
    if ti:
        for iso, info in ti["supplemental"]["territoryInfo"].items():
            if not re.fullmatch(r"[A-Z]{2}", iso):
                continue
            for lc, li in (info.get("languagePopulation") or {}).items():
                base = norm_lang(lc.split("_")[0])
                pct = float(li.get("_populationPercent", "0") or 0)
                off = 1 if "official" in (li.get("_officialStatus") or "") else 0
                if pct >= 1 or off:
                    lang_terr.append((base, iso, pct, off))

    # ---------------------------------------------------------------- budget de taille
    def prio(lang: str) -> int:
        return PRIORITY.index(lang) if lang in PRIORITY else (len(PRIORITY) + (0 if lang in AFRICAN else 1))

    dropped_langs: list[str] = []

    def build(rows_in) -> tuple[str, int, int]:
        db_path = os.path.join(args.work, "noms.db")
        if os.path.exists(db_path):
            os.remove(db_path)
        db = sqlite3.connect(db_path)
        db.executescript("""
            PRAGMA page_size = 4096; PRAGMA journal_mode = OFF; PRAGMA synchronous = OFF;
            CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
            CREATE TABLE lang(id INTEGER PRIMARY KEY, code TEXT NOT NULL, fr TEXT, en TEXT, prio INTEGER, african INTEGER, n INTEGER);
            CREATE TABLE src(id INTEGER PRIMARY KEY, label TEXT NOT NULL, url TEXT, license TEXT);
            CREATE TABLE country(iso TEXT PRIMARY KEY, fr TEXT, en TEXT);
            CREATE TABLE sp(id INTEGER PRIMARY KEY, name TEXT NOT NULL, qid TEXT);
            CREATE TABLE vern(sp INTEGER PRIMARY KEY, fr TEXT, en TEXT);
            CREATE TABLE name(id INTEGER PRIMARY KEY, sp INTEGER NOT NULL, name TEXT NOT NULL, lang INTEGER NOT NULL,
                              cc TEXT, src INTEGER NOT NULL, kind INTEGER NOT NULL);
            CREATE TABLE region_iso(code TEXT NOT NULL, iso TEXT NOT NULL, PRIMARY KEY(code, iso)) WITHOUT ROWID;
            CREATE TABLE lang_terr(lang TEXT NOT NULL, iso TEXT NOT NULL, pct REAL, official INTEGER, PRIMARY KEY(lang, iso)) WITHOUT ROWID;
            CREATE TABLE shape(code TEXT PRIMARY KEY, l1 INTEGER, minx INTEGER, miny INTEGER, maxx INTEGER, maxy INTEGER, data BLOB) WITHOUT ROWID;
            CREATE VIRTUAL TABLE name_fts USING fts4(content="", n);
        """)
        langs = sorted({r[2] for r in rows_in}, key=lambda l: (prio(l), -lang_count[l], l))
        lid = {l: i + 1 for i, l in enumerate(langs)}
        lc = Counter(r[2] for r in rows_in)
        for l in langs:
            fr = lang_names["fr"].get(l) or lang_names["en"].get(l)
            en = lang_names["en"].get(l) or fr
            db.execute("INSERT INTO lang VALUES (?,?,?,?,?,?,?)", (lid[l], l, fr, en, prio(l), 1 if l in AFRICAN else 0, lc[l]))
        db.execute("INSERT INTO src VALUES (1, 'Wikidata', 'https://www.wikidata.org/', 'CC0 1.0')")
        for label, i in gsrc.items():
            db.execute("INSERT INTO src VALUES (?,?,?,?)", (i, f"GBIF Backbone Taxonomy — {label}",
                                                           "https://doi.org/10.15468/39omei", "CC BY 4.0"))
        ccs = {r[3] for r in rows_in if r[3]} | {t[1] for t in lang_terr}
        for iso in sorted(ccs):
            db.execute("INSERT INTO country VALUES (?,?,?)", (iso, terr_names["fr"].get(iso), terr_names["en"].get(iso)))
        sp_ids = {}
        by_sp = defaultdict(list)
        for r in rows_in:
            by_sp[r[0]].append(r)
        order = sorted(by_sp, key=lambda s: accepted_index.get(s, 1 << 30))
        name_rows, fts_rows, vern_rows = [], [], []
        nid = 0
        for i, s in enumerate(order, 1):
            sp_ids[s] = i
            lst = by_sp[s]
            lst.sort(key=lambda r: (prio(r[2]), KIND_ORDER[r[5]], len(r[1])))
            main = {}
            for r in lst:
                if r[2] in ("fr", "en") and r[2] not in main:
                    main[r[2]] = r[1]
                nid += 1
                name_rows.append((nid, i, r[1], lid[r[2]], r[3] or None, r[4], r[5]))
                fts_rows.append((nid, fold(r[1])))
            if main:
                vern_rows.append((i, main.get("fr"), main.get("en")))
        db.executemany("INSERT INTO sp VALUES (?,?,?)", [(sp_ids[s], s, qids.get(s)) for s in order])
        db.executemany("INSERT INTO name VALUES (?,?,?,?,?,?,?)", name_rows)
        db.executemany("INSERT INTO vern VALUES (?,?,?)", vern_rows)
        db.executemany("INSERT INTO name_fts(docid, n) VALUES (?,?)", fts_rows)
        db.execute("INSERT INTO name_fts(name_fts) VALUES ('optimize')")
        db.execute("CREATE UNIQUE INDEX sp_name ON sp(name)")
        db.execute("CREATE INDEX name_sp ON name(sp)")
        db.executemany("INSERT OR IGNORE INTO region_iso VALUES (?,?)", region_iso)
        db.executemany("INSERT OR IGNORE INTO lang_terr VALUES (?,?,?,?)", lang_terr)
        db.executemany("INSERT INTO shape VALUES (?,?,?,?,?,?,?)", shapes)
        african_sp = len({r[0] for r in rows_in if r[2] in AFRICAN})
        meta = {
            "schema": "1", "built": time.strftime("%Y-%m-%d"), "species": str(len(order)), "names": str(len(name_rows)),
            "languages": str(len(langs)), "african_species": str(african_sp),
            "african_names": str(sum(1 for r in rows_in if r[2] in AFRICAN)),
            "sources": "Wikidata (CC0 1.0) ; GBIF Backbone Taxonomy " + args.gbif_version + " (CC BY 4.0, doi:10.15468/39omei) ; "
                       "WCVP, Royal Botanic Gardens, Kew (CC BY 4.0) ; WGSRPD (TDWG) ; Unicode CLDR (licence Unicode)",
            "dropped_languages": ",".join(dropped_langs),
        }
        db.executemany("INSERT INTO meta VALUES (?,?)", meta.items())
        db.commit()
        db.execute("VACUUM")
        db.close()
        gz = os.path.join(args.work, "noms.db.gz")
        with open(db_path, "rb") as fi, gzip.open(gz, "wb", compresslevel=9) as fo:
            while True:
                b = fi.read(1 << 20)
                if not b:
                    break
                fo.write(b)
        return gz, os.path.getsize(db_path), os.path.getsize(gz)

    accepted_index = {n: i for i, n in enumerate(accepted)}

    # ---------------------------------------------------------------- géographie
    region_iso = []
    g4 = json.load(open(args.geo4, encoding="utf-8"))
    for ft in g4["features"]:
        p = ft["properties"]
        iso = (p.get("ISO_Code") or "").strip().upper()
        l3 = (p.get("Level3_cod") or "").strip().upper()
        if l3 and re.fullmatch(r"[A-Z]{2}", iso):
            region_iso.append((l3, iso))
    shapes = make_shapes(args.geo3)
    print(f"Géographie : {len(set(r[0] for r in region_iso))} régions avec pays ISO, {len(shapes)} contours", flush=True)

    cur_rows = rows
    while True:
        gz, raw, size = build(cur_rows)
        print(f"Base : {raw / 1e6:.1f} Mo, compressée {size / 1e6:.1f} Mo ({len(cur_rows)} noms)", flush=True)
        if size <= BUDGET_GZ:
            break
        # Trop gros : on retire d'abord les langues hors priorité les moins fournies, puis on réduit le plafond.
        present = Counter(r[2] for r in cur_rows)
        candidates = [l for l in present if l not in PRIORITY and l not in AFRICAN]
        if candidates:
            candidates.sort(key=lambda l: present[l])
            total = len(cur_rows)
            cut = set()
            removed = 0
            excess = (size - BUDGET_GZ) / size
            for l in candidates:
                cut.add(l)
                removed += present[l]
                if removed >= total * max(excess, 0.05):
                    break
            dropped_langs.extend(sorted(cut))
            cur_rows = [r for r in cur_rows if r[2] not in cut]
        else:
            # Dernier recours : alias Wikidata des langues non prioritaires.
            before = len(cur_rows)
            cur_rows = [r for r in cur_rows if not (r[5] == 3 and r[2] not in PRIORITY[:12])]
            if len(cur_rows) == before:
                print("ATTENTION : budget de taille dépassé, rien d'autre à retirer", flush=True)
                break

    os.replace(gz, os.path.join(args.out, "noms.db.gz"))
    db = sqlite3.connect(os.path.join(args.work, "noms.db"))
    meta = dict(db.execute("SELECT key, value FROM meta"))
    top = db.execute("SELECT code, n FROM lang ORDER BY n DESC LIMIT 25").fetchall()
    afr = db.execute("SELECT code, n FROM lang WHERE african = 1 ORDER BY n DESC LIMIT 30").fetchall()
    db.close()
    print("Langues les plus fournies :", top, flush=True)
    print("Langues africaines :", afr, flush=True)
    version = f"{meta['built']}-{meta['species']}-{meta['names']}-{size}"
    with open(os.path.join(args.out, "noms.properties"), "w", encoding="utf-8") as f:
        f.write(f"schema=1\nversion={version}\nspecies={meta['species']}\nnames={meta['names']}\n"
                f"languages={meta['languages']}\nafrican_species={meta['african_species']}\n"
                f"african_names={meta['african_names']}\nraw_bytes={raw}\ngz_bytes={size}\nfile=noms.db.gz\n")
    print(open(os.path.join(args.out, "noms.properties")).read())
    print(f"Terminé en {(time.time() - t0) / 60:.1f} min", flush=True)
    return 0


def make_shapes(path: str):
    """Contours WGSRPD niveau 3 simplifiés : int16 (centièmes de degré), anneaux extérieurs uniquement."""
    from shapely.geometry import shape as to_shape, Polygon, MultiPolygon
    g = json.load(open(path, encoding="utf-8"))
    out = []
    for ft in g["features"]:
        p = ft["properties"]
        code = (p.get("LEVEL3_COD") or p.get("Level3_cod") or p.get("level3_cod") or "").strip().upper()
        l1 = int(p.get("LEVEL1_COD") or p.get("Level1_cod") or 0)
        if not code or not ft.get("geometry"):
            continue
        geom = to_shape(ft["geometry"])
        if not geom.is_valid:
            geom = geom.buffer(0)
        geom = geom.simplify(0.12, preserve_topology=True)
        polys = list(geom.geoms) if isinstance(geom, MultiPolygon) else [geom] if isinstance(geom, Polygon) else \
            [x for x in getattr(geom, "geoms", []) if isinstance(x, Polygon)]
        polys.sort(key=lambda q: -q.area)
        keep = [q for i, q in enumerate(polys) if i == 0 or q.area >= 0.04]
        rings = []
        for q in keep:
            pts = list(q.exterior.coords)[:-1]
            if len(pts) < 3:
                continue
            rings.append([(max(-18000, min(18000, round(x * 100))), max(-9000, min(9000, round(y * 100)))) for x, y in pts])
        if not rings:
            continue
        buf = bytearray(struct.pack("<H", len(rings)))
        xs, ys = [], []
        for ring in rings:
            buf += struct.pack("<H", len(ring))
            for x, y in ring:
                buf += struct.pack("<hh", x, y)
                xs.append(x)
                ys.append(y)
        out.append((code, l1, min(xs), min(ys), max(xs), max(ys), bytes(buf)))
    return out


if __name__ == "__main__":
    sys.exit(main())
