#!/usr/bin/env python3
"""
Construit la base « Médecine traditionnelle » de WorldGreen (assets/medecine/medecine.db.gz).

RÈGLE : aucune information n'est rédigée ici. Chaque usage, signal de toxicité, contre-indication ou
interaction provient d'une source ouverte citée ; un usage non documenté n'apparaît pas.

Sources retenues
  * Dr. Duke's Phytochemical and Ethnobotanical Databases (Duke, J.A., USDA-ARS ; archive Ag Data Commons,
    doi:10.15482/USDA.ADC/1239279 ; CC0 1.0). Table ETHNOBOT : usage, pays, nom local, référence.
  * Monographies de l'Union européenne (EMA / HMPC) : indications « usage bien établi » et « usage
    traditionnel », contre-indications (4.3), mises en garde (4.4), interactions (4.5), grossesse et
    allaitement (4.6). Réutilisation autorisée avec mention de la source (mentions légales de l'EMA).
    Les posologies (4.2) ne sont PAS reprises.
  * PubMed (NCBI E-utilities) : nombre d'articles par espèce (voir pubmed_counts.py) pour le niveau
    de recherche sur la plante.
Les noms sont rattachés au nom accepté de la WCVP (Kew, CC BY 4.0) via ses synonymes.

Étapes :
  --stage list  : écrit la liste des espèces (par priorité) pour PubMed
  --stage build : écrit la base
"""
from __future__ import annotations

import argparse
import csv
import gzip
import os
import re
import sqlite3
import sys
import time
import unicodedata
import zipfile
from collections import Counter, defaultdict

csv.field_size_limit(sys.maxsize)
HERE = os.path.dirname(os.path.abspath(__file__))
SCHEMA = 1

DUKE_DOI = "https://doi.org/10.15482/USDA.ADC/1239279"
DUKE_TITLE = "Dr. Duke's Phytochemical and Ethnobotanical Databases (table ETHNOBOT)"
DUKE_AUTHOR = "Duke, J.A. — U.S. Department of Agriculture, Agricultural Research Service"
DUKE_LICENSE = "CC0 1.0 (domaine public)"
EMA_AUTHOR = "European Medicines Agency — Committee on Herbal Medicinal Products (HMPC)"
EMA_LICENSE = "Reproduction autorisée, source EMA citée"

# Régions (code, FR, EN, ordre d'affichage)
REGIONS = [
    ("AFC", "Afrique centrale", "Central Africa"),
    ("AFO", "Afrique de l'Ouest", "West Africa"),
    ("AFE", "Afrique de l'Est et océan Indien", "East Africa and Indian Ocean"),
    ("AFA", "Afrique australe", "Southern Africa"),
    ("AFN", "Afrique du Nord", "North Africa"),
    ("AFX", "Afrique (pays non précisé)", "Africa (country not specified)"),
    ("EMA", "Europe — monographies de l'UE (EMA)", "Europe — EU monographs (EMA)"),
    ("EUR", "Europe (usages populaires)", "Europe (folk uses)"),
    ("MOY", "Moyen-Orient", "Middle East"),
    ("ASS", "Asie du Sud (Inde…)", "South Asia (India…)"),
    ("ASE", "Asie de l'Est (Chine, Japon…)", "East Asia (China, Japan…)"),
    ("ASO", "Asie du Sud-Est", "Southeast Asia"),
    ("ASC", "Asie centrale et Russie", "Central Asia and Russia"),
    ("AMN", "Amérique du Nord", "North America"),
    ("AMC", "Mexique et Amérique centrale", "Mexico and Central America"),
    ("CAR", "Caraïbes", "Caribbean"),
    ("AMS", "Amérique du Sud", "South America"),
    ("OCE", "Océanie et Pacifique", "Oceania and Pacific"),
    ("NA", "Région non précisée", "Region not specified"),
]

# Domaines thérapeutiques de l'EMA (libellés officiels anglais) -> français ; mots-clés pour rattacher
# chaque phrase d'indication au bon domaine.
EMA_AREAS = {
    "Cough and cold": ("Toux et rhume", r"cough|cold|catarrh|expector|bronch|respirat"),
    "Gastrointestinal disorders": ("Troubles digestifs", r"digest|dyspep|bloat|flatul|gastr|constipat|diarrh|stomach|intestin|bowel|spasm"),
    "Urinary tract and genital disorders": ("Troubles urinaires et génitaux", r"urin|bladder|prostat|flush|kidney|micturition"),
    "Sleep disorders and temporary insomnia": ("Troubles du sommeil", r"sleep|insomn"),
    "Mental stress and mood disorders": ("Stress et humeur", r"stress|anxi|mood|nervous|exhaust|mental"),
    "Skin disorders and minor wounds": ("Peau et petites plaies", r"skin|wound|burn|eczema|dermat|ulcer|inflammation of the skin|cut|sunburn|bruis"),
    "Pain and inflammation": ("Douleur et inflammation", r"pain|ache|muscle|joint|rheumat|inflamm|sprain"),
    "Circulatory disorders": ("Troubles circulatoires", r"venous|vein|circulat|haemorrhoid|hemorrhoid|leg|capillar"),
    "Fatigue and weakness": ("Fatigue et faiblesse", r"fatigue|weakness|asthenia|tired"),
    "Mouth and throat disorders": ("Bouche et gorge", r"mouth|throat|oral|gum|pharyn"),
    "Menstrual and menopausal complaints": ("Troubles menstruels et ménopause", r"menstru|menopaus|premenstrual|cramp|hot flush"),
    "Appetite loss": ("Perte d'appétit", r"appetite"),
    "Eye disorders": ("Troubles oculaires", r"eye"),
    "Weight loss": ("Perte de poids", r"weight"),
    "Cardiovascular disorders": ("Troubles cardiovasculaires", r"heart|cardi"),
}

# Activités de la table ETHNOBOT qui signalent une toxicité (affichées dans les garde-fous, pas comme usage).
TOX_RE = re.compile(r"(?i)^(\??)(poison|fish ?poison|arrow ?poison|piscicide|toxic|abortifacient|ichthyotoxic|"
                    r"homicide|suicide|criminal ?poison|cattle ?poison|ordeal ?poison|vesicant|narcotic)")


def norm(s: str) -> str:
    s = unicodedata.normalize("NFKD", s or "")
    s = "".join(c for c in s if not unicodedata.combining(c))
    s = re.sub(r"[^0-9a-z]+", " ", s.lower())
    return " ".join(s.split())


BINOMIAL = re.compile(r"^(?:× ?)?([A-Z][a-z-]+) (?:× ?)?([a-z][a-z-]+)")


def binomial(s: str) -> str | None:
    s = (s or "").strip().replace("\u00a0", " ")
    m = BINOMIAL.match(s)
    if not m or m.group(2) in ("sp", "spp", "x"):
        return None
    return f"{m.group(1)} {m.group(2)}"


# ------------------------------------------------------------------------------------------ WCVP
def load_wcvp(path: str):
    """nom (binôme) -> (nom accepté, id WCVP), via les espèces acceptées puis les synonymes non ambigus."""
    z = zipfile.ZipFile(path)
    fn = [n for n in z.namelist() if n.split("/")[-1].lower() == "wcvp_names.csv"][0]
    acc_species: dict[str, str] = {}         # nom -> id
    recs: dict[str, tuple] = {}              # id -> (status, rank, genus, species, accepted_id)
    syn_by_name: dict[str, set] = defaultdict(set)
    with z.open(fn) as fh:
        rd = csv.reader((l.decode("utf-8", "replace") for l in fh), delimiter="|")
        hdr = next(rd)
        ix = {h: i for i, h in enumerate(hdr)}
        for r in rd:
            if len(r) < len(hdr):
                continue
            pid = r[ix["plant_name_id"]]
            status = r[ix["taxon_status"]]
            rank = r[ix["taxon_rank"]]
            name = r[ix["taxon_name"]]
            recs[pid] = (status, rank, r[ix["genus"]], r[ix["species"]], r[ix["accepted_plant_name_id"]])
            if status == "Accepted" and rank == "Species":
                acc_species[name] = pid
            elif status == "Synonym":
                b = binomial(name)
                if b and rank == "Species":
                    syn_by_name[b].add(r[ix["accepted_plant_name_id"]])
    acc_name_by_id = {v: k for k, v in acc_species.items()}

    def species_of(acc_id: str) -> str | None:
        if acc_id in acc_name_by_id:
            return acc_name_by_id[acc_id]
        rec = recs.get(acc_id)
        if rec and rec[0] == "Accepted" and rec[2] and rec[3]:   # taxon infraspécifique accepté -> son espèce
            n = f"{rec[2]} {rec[3]}"
            return n if n in acc_species else None
        return None

    resolve: dict[str, tuple] = {}
    for n, pid in acc_species.items():
        b = binomial(n)
        if b:
            resolve[b] = (n, pid)
    ambiguous = 0
    for b, accs in syn_by_name.items():
        if b in resolve:
            continue
        targets = {species_of(a) for a in accs} - {None}
        if len(targets) == 1:
            t = targets.pop()
            resolve[b] = (t, acc_species[t])
        elif len(targets) > 1:
            ambiguous += 1
    print(f"WCVP : {len(acc_species)} espèces acceptées, {len(resolve)} binômes résolus, {ambiguous} synonymes ambigus ignorés", flush=True)
    return resolve


# ------------------------------------------------------------------------------------------ Duke
def read_csv(z: zipfile.ZipFile, name: str):
    fn = [n for n in z.namelist() if n.split("/")[-1].upper() == name.upper()][0]
    raw = z.read(fn).decode("latin-1")
    return list(csv.DictReader(raw.splitlines()))


def load_regions():
    m = {}
    with open(os.path.join(HERE, "regions.tsv"), encoding="utf-8") as f:
        for r in csv.DictReader(f, delimiter="\t"):
            m[r["country"].strip().lower()] = r["region"].strip()
    return m


def region_of(country: str, table: dict) -> str | None:
    c = (country or "").strip()
    if not c:
        return "NA"
    for k in (c.lower(), c.split("(")[0].strip().lower(), re.split(r"[,;/]", c)[0].strip().lower()):
        if k in table:
            return table[k]
    return None


def load_indications():
    """activité anglaise -> (fr, catégorie). Catégories : use, tox, skip."""
    m = {}
    p = os.path.join(HERE, "indications.tsv")
    if os.path.exists(p):
        with open(p, encoding="utf-8") as f:
            for r in csv.DictReader(f, delimiter="\t"):
                m[r["en"].strip()] = (r.get("fr", "").strip() or None, (r.get("cat") or "use").strip())
    return m


def pretty_en(act: str) -> str:
    """« Ache(Head) » -> « Ache (head) » : mise en forme seulement, sans changer le sens."""
    a = act.strip()
    a = re.sub(r"\(\s*", " (", a)
    a = re.sub(r"\s+\)", ")", a)
    m = re.match(r"^(.*?) \((.*)\)$", a)
    if m:
        a = f"{m.group(1)} ({m.group(2).lower()})"
    return a


# ------------------------------------------------------------------------------------------ EMA
SECTION = re.compile(r"(?m)^\s*(4\.[1-9]|5\.\d|6\.)\.?\s+([A-Z][^\n]{2,80})$")
NOISE = re.compile(r"(?im)^\s*(well-established use|traditional use|page \d+/\d+|EMA/HMPC/\d+/\d{4}.*|"
                   r"european union herbal monograph on .*|community herbal monograph on .*|"
                   r"official address.*|telephone.*|an agency of the european union|© european medicines agency.*|"
                   r"send a question.*|www\.ema\.europa\.eu.*)\s*$")


def ema_sections(text: str) -> dict:
    text = text.replace("\f", "\n")
    hits = [(m.start(), m.end(), m.group(1)) for m in SECTION.finditer(text)]
    out = {}
    for i, (s, e, num) in enumerate(hits):
        if num in out:
            continue
        nxt = hits[i + 1][0] if i + 1 < len(hits) else len(text)
        body = NOISE.sub("", text[e:nxt])
        out[num] = body
    return out


def clean_paras(body: str, limit: int = 900) -> str | None:
    body = re.sub(r"-\n(?=[a-z])", "", body)
    paras = [" ".join(p.split()) for p in re.split(r"\n\s*\n", body)]
    seen, keep = set(), []
    for p in paras:
        if len(p) < 3:
            continue
        k = norm(p)
        if k in seen:
            continue
        seen.add(k)
        keep.append(p)
    t = " ".join(keep).strip()
    if not t or norm(t) in ("none", "none reported", "not applicable", "none known"):
        return None
    if len(t) > limit:
        cut = t[:limit].rsplit(" ", 1)[0]
        t = cut + " […]"
    return t


def ema_indications(sec41: str):
    t = " ".join(re.sub(r"-\n(?=[a-z])", "", sec41).split())
    sents = re.split(r"(?<=[.])\s+(?=[A-Z])", t)
    tu, weu = [], []
    for s in sents:
        s = s.strip()
        if re.match(r"(?i)^(indication \d+\)\s*)?traditional herbal medicinal product", s):
            tu.append(re.sub(r"(?i)^indication \d+\)\s*", "", s))
        elif re.match(r"(?i)^(indication \d+\)\s*)?herbal medicinal product", s):
            weu.append(re.sub(r"(?i)^indication \d+\)\s*", "", s))
    dedup = lambda xs: list(dict.fromkeys(xs))  # noqa: E731
    return dedup(weu), dedup(tu)


# ------------------------------------------------------------------------------------------ main
def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--stage", choices=["list", "build"], required=True)
    ap.add_argument("--duke", required=True)
    ap.add_argument("--wcvp", required=True)
    ap.add_argument("--ema", required=True, help="dossier produit par fetch_ema.py")
    ap.add_argument("--pubmed", default=os.path.join(HERE, "pubmed_cache.tsv"))
    ap.add_argument("--species-out")
    ap.add_argument("--out")
    ap.add_argument("--dump", help="dossier des listes de contrôle (pays et activités non reconnus)")
    a = ap.parse_args()

    resolve = load_wcvp(a.wcvp)
    regions = load_regions()
    inds = load_indications()
    dz = zipfile.ZipFile(a.duke)
    ethno = read_csv(dz, "ETHNOBOT.csv")
    refs = {r["REFERENCE"].strip(): r["LONGREF"].strip() for r in read_csv(dz, "REFERENCES.csv")}

    # --- Duke
    unmapped_names, unmapped_country, act_count = Counter(), Counter(), Counter()
    duke_rows = []
    for r in ethno:
        act = (r["ACTIVITY"] or "").strip()
        if not act:
            continue
        b = binomial(r["TAXON"]) or binomial(f'{r["GENUS"]} {r["SPECIES"]}')
        if not b:
            unmapped_names["(sp.)"] += 1
            continue
        hit = resolve.get(b)
        if not hit:
            unmapped_names[b] += 1
            continue
        country = (r["COUNTRY"] or "").strip()
        reg = region_of(country, regions)
        if reg is None:
            unmapped_country[country] += 1
            reg = "NA"
        act_count[act] += 1
        duke_rows.append((hit[0], hit[1], act, reg, country, (r["CNAME"] or "").strip(), (r["REFERENCE"] or "").strip(), b))
    print(f"Duke : {len(ethno)} lignes, {len(duke_rows)} rattachées à la WCVP, {sum(unmapped_names.values())} non rattachées "
          f"({len(unmapped_names)} noms) ; pays non reconnus : {sum(unmapped_country.values())} lignes", flush=True)
    ref_codes = Counter(r[6] for r in duke_rows)
    resolved_refs = sum(n for c, n in ref_codes.items() if c in refs)
    print(f"Duke : références résolues en citation complète : {resolved_refs}/{len(duke_rows)} lignes", flush=True)

    # --- EMA
    ema_index = []
    idx_path = os.path.join(a.ema, "index.tsv")
    if os.path.exists(idx_path):
        with open(idx_path, encoding="utf-8") as f:
            ema_index = list(csv.DictReader(f, delimiter="\t"))
    ema = []  # (accepted, wcvp, meta, weu, tu, guards)
    for m in ema_index:
        if m.get("combination", "").lower().startswith("y"):
            continue  # associations de plantes : non rattachées à une seule espèce
        p = os.path.join(a.ema, m["slug"] + ".txt")
        if not os.path.exists(p):
            continue
        secs = ema_sections(open(p, encoding="utf-8", errors="replace").read())
        weu, tu = ema_indications(secs.get("4.1", ""))
        guards = []
        for num, kind in (("4.3", 2), ("4.4", 5), ("4.5", 3), ("4.6", 4)):
            t = clean_paras(secs.get(num, "")) if num in secs else None
            if t:
                guards.append((kind, t))
        names = [binomial(x) for x in re.split(r";|\band\b|\bor\b", m["botanical"].replace("Combination:", ""))]
        seen = set()
        for b in names:
            if not b:
                continue
            hit = resolve.get(b)
            if not hit or hit[0] in seen:
                continue
            seen.add(hit[0])
            ema.append((hit[0], hit[1], m, weu, tu, guards))
    print(f"EMA : {len(ema_index)} monographies lues, {len(ema)} rattachements espèce", flush=True)

    # --- priorités
    n_uses = Counter(r[0] for r in duke_rows if not TOX_RE.match(r[2]))
    central = {r[0] for r in duke_rows if r[3] == "AFC"}
    ema_sp = {e[0] for e in ema}
    allsp = set(n_uses) | ema_sp | {r[0] for r in duke_rows}
    order = sorted(allsp, key=lambda s: (0 if s in central else 1 if s in ema_sp else 2, -n_uses.get(s, 0), s))

    if a.dump:
        os.makedirs(a.dump, exist_ok=True)
        with open(os.path.join(a.dump, "pays_non_reconnus.tsv"), "w", encoding="utf-8") as f:
            f.write("country\tn\n")
            for c, n in unmapped_country.most_common():
                f.write(f"{c}\t{n}\n")
        with open(os.path.join(a.dump, "activites.tsv"), "w", encoding="utf-8") as f:
            f.write("en\tn\tconnue\n")
            for c, n in act_count.most_common():
                f.write(f"{c}\t{n}\t{'oui' if c in inds else 'non'}\n")
        with open(os.path.join(a.dump, "noms_non_rattaches.tsv"), "w", encoding="utf-8") as f:
            f.write("name\tn\n")
            for c, n in unmapped_names.most_common(3000):
                f.write(f"{c}\t{n}\n")

    if a.stage == "list":
        with open(a.species_out, "w", encoding="utf-8") as f:
            f.write("\n".join(order) + "\n")
        print(f"Liste PubMed : {len(order)} espèces ({len(central)} d'Afrique centrale, {len(ema_sp)} EMA)", flush=True)
        return 0

    # --- PubMed
    pub = {}
    if os.path.exists(a.pubmed):
        with open(a.pubmed, encoding="utf-8") as f:
            for r in csv.DictReader(f, delimiter="\t"):
                pub[r["name"]] = (int(r["trials"]), int(r["lab"]), r["date"])

    # --- base
    os.makedirs(a.out, exist_ok=True)
    dbp = os.path.join(a.out, "medecine.db")
    if os.path.exists(dbp):
        os.remove(dbp)
    db = sqlite3.connect(dbp)
    db.executescript("""
        CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE region (code TEXT PRIMARY KEY, fr TEXT, en TEXT, ord INTEGER);
        -- kind : 0 Duke (référence citée par la base), 1 monographie EMA
        CREATE TABLE source (id INTEGER PRIMARY KEY, kind INTEGER, title TEXT, author TEXT, year TEXT, url TEXT, license TEXT, note TEXT);
        CREATE TABLE indication (id INTEGER PRIMARY KEY, en TEXT NOT NULL, fr TEXT, norm TEXT NOT NULL, n INTEGER NOT NULL);
        -- research : -1 non évalué, 0 aucune étude trouvée, 1 études en laboratoire, 2 essais chez l'humain
        CREATE TABLE species (id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE COLLATE NOCASE, wcvp TEXT,
            trials INTEGER, lab INTEGER, pubmed_date TEXT, research INTEGER NOT NULL, n_uses INTEGER NOT NULL, central INTEGER NOT NULL);
        -- level : 0 usage traditionnel rapporté, 1 usage traditionnel reconnu (EMA), 2 usage bien établi (EMA, essais cliniques)
        CREATE TABLE usage (species_id INTEGER NOT NULL, indication_id INTEGER NOT NULL, region TEXT NOT NULL, country TEXT,
            local_name TEXT, part TEXT, prep TEXT, detail TEXT, level INTEGER NOT NULL, source_id INTEGER NOT NULL, orig_name TEXT);
        -- kind : 1 signal de toxicité, 2 contre-indications, 3 interactions, 4 grossesse et allaitement, 5 mises en garde
        CREATE TABLE guard (species_id INTEGER NOT NULL, kind INTEGER NOT NULL, text TEXT NOT NULL, text_fr TEXT, lang TEXT NOT NULL,
            country TEXT, source_id INTEGER NOT NULL);
    """)
    for i, (c, fr, en) in enumerate(REGIONS):
        db.execute("INSERT INTO region VALUES (?,?,?,?)", (c, fr, en, i))

    src_ids: dict[tuple, int] = {}

    def source(kind, title, author, year, url, lic, note=None):
        k = (kind, title, url)
        if k not in src_ids:
            src_ids[k] = len(src_ids) + 1
            db.execute("INSERT INTO source VALUES (?,?,?,?,?,?,?,?)", (src_ids[k], kind, title, author, year, url, lic, note))
        return src_ids[k]

    ind_ids: dict[str, int] = {}
    ind_n = Counter()

    def indication(en, fr):
        if en not in ind_ids:
            ind_ids[en] = len(ind_ids) + 1
            db.execute("INSERT INTO indication VALUES (?,?,?,?,0)", (ind_ids[en], en, fr, norm(f"{en} {fr or ''}")))
        return ind_ids[en]

    sp_ids: dict[str, int] = {}
    wcvp_of = {r[0]: r[1] for r in duke_rows}
    wcvp_of.update({e[0]: e[1] for e in ema})

    def species(name):
        if name not in sp_ids:
            sp_ids[name] = len(sp_ids) + 1
        return sp_ids[name]

    usages, guards = [], []
    for acc, wid, act, reg, country, cname, ref, orig in duke_rows:
        sid = species(acc)
        longref = refs.get(ref)
        title = longref if longref else f"Référence abrégée « {ref or '—'} » (telle que donnée dans la base)"
        src = source(0, title, DUKE_AUTHOR, None, DUKE_DOI, DUKE_LICENSE, ref)
        fr, cat = inds.get(act, (None, "tox" if TOX_RE.match(act) else "use"))
        if cat == "skip":
            continue
        if cat == "tox":
            guards.append((sid, 1, pretty_en(act), fr, "en", country, src))
            continue
        iid = indication(pretty_en(act), fr)
        ind_n[iid] += 1
        usages.append((sid, iid, reg, country, cname or None, None, None, None, 0, src, orig if orig != acc else None))

    for acc, wid, m, weu, tu, gs in ema:
        sid = species(acc)
        year = m.get("doc_ref", "")[-4:] if m.get("doc_ref") else (m.get("updated", "")[-4:] or None)
        title = f"European Union herbal monograph on {m['latin']}" + (f" ({m['doc_ref']})" if m.get("doc_ref") else "")
        src = source(1, title, EMA_AUTHOR, year, m["pdf_url"], EMA_LICENSE, m["page_url"])
        areas = [x.strip() for x in m["areas"].split(";") if x.strip()]
        for level, sents in ((2, weu), (1, tu)):
            for s in sents:
                best, score = None, 0
                for ar in areas:
                    kw = EMA_AREAS.get(ar, (None, None))[1]
                    sc = len(re.findall(kw, s, re.I)) if kw else 0
                    if sc > score:
                        best, score = ar, sc
                ar = best or (areas[0] if areas else "Other")
                fr = EMA_AREAS.get(ar, (None,))[0]
                iid = indication(ar, fr)
                ind_n[iid] += 1
                usages.append((sid, iid, "EMA", "Union européenne", None, None, None, s, level, src, None))
        for kind, t in gs:
            guards.append((sid, kind, t, None, "en", None, src))

    # dédoublonnage (même espèce, indication, pays, source)
    seen, uniq = set(), []
    for u in usages:
        k = (u[0], u[1], u[3], u[7], u[9])
        if k in seen:
            continue
        seen.add(k)
        uniq.append(u)
    gseen, guniq = set(), []
    for g in guards:
        k = (g[0], g[1], g[2], g[5], g[6])
        if k in gseen:
            continue
        gseen.add(k)
        guniq.append(g)

    n_use = Counter(u[0] for u in uniq)
    central_ids = {u[0] for u in uniq if u[2] == "AFC"}
    research_dist = Counter()
    for name, sid in sp_ids.items():
        t, lab, d = pub.get(name, (None, None, None))
        if t is None:
            res = -1
        elif t > 0:
            res = 2
        elif lab and lab > 0:
            res = 1
        else:
            res = 0
        if n_use[sid]:
            research_dist[res] += 1
        db.execute("INSERT INTO species VALUES (?,?,?,?,?,?,?,?,?)",
                   (sid, name, wcvp_of.get(name), t, lab, d, res, n_use[sid], 1 if sid in central_ids else 0))
    db.executemany("INSERT INTO usage VALUES (?,?,?,?,?,?,?,?,?,?,?)", uniq)
    db.executemany("INSERT INTO guard VALUES (?,?,?,?,?,?,?)", guniq)
    for iid, n in ind_n.items():
        db.execute("UPDATE indication SET n = ? WHERE id = ?", (n, iid))
    db.executescript("""
        CREATE INDEX idx_usage_sp ON usage(species_id);
        CREATE INDEX idx_usage_ind ON usage(indication_id, level);
        CREATE INDEX idx_guard_sp ON guard(species_id);
    """)
    with_uses = len(n_use)
    with_guard = len({g[0] for g in guniq})
    level_dist = Counter(u[8] for u in uniq)
    stats = {
        "schema": SCHEMA,
        "built": time.strftime("%Y-%m-%d"),
        "species_with_uses": with_uses,
        "species_central_africa": len(central_ids),
        "species_with_guards": with_guard,
        "usages": len(uniq),
        "guards": len(guniq),
        "indications": len(ind_ids),
        "usage_level_0": level_dist[0],
        "usage_level_1": level_dist[1],
        "usage_level_2": level_dist[2],
        "research_unrated": research_dist[-1],
        "research_none": research_dist[0],
        "research_lab": research_dist[1],
        "research_human": research_dist[2],
        "ema_monographs": len({e[2]["slug"] for e in ema}),
        "pubmed_cached": len(pub),
    }
    for k, v in stats.items():
        db.execute("INSERT INTO meta VALUES (?,?)", (k, str(v)))
    db.commit()
    db.execute("VACUUM")
    db.close()
    raw = os.path.getsize(dbp)
    gz = os.path.join(a.out, "medecine.db.gz")
    with open(dbp, "rb") as fi, gzip.open(gz, "wb", compresslevel=9) as fo:
        fo.write(fi.read())
    os.remove(dbp)
    stats["raw_bytes"] = raw
    stats["gz_bytes"] = os.path.getsize(gz)
    stats["version"] = f"{stats['built']}-{with_uses}-{stats['gz_bytes']}"
    stats["file"] = "medecine.db.gz"
    with open(os.path.join(a.out, "medecine.properties"), "w", encoding="utf-8") as f:
        for k, v in stats.items():
            f.write(f"{k}={v}\n")
    for k, v in stats.items():
        print(f"  {k} = {v}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
