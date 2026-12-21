#!/usr/bin/env python3
"""Construit l'asset SQLite du pilier « Chimie » (assets/chimie/chimie.db.gz).

Sources (aucune donnée inventée ; chaque lien et chaque activité porte sa source) :
- Dr. Duke's Phytochemical and Ethnobotanical Databases (USDA-ARS, Ag Data Commons, CC0) :
  plantes -> composés (partie de la plante, ppm, référence) et composés -> activités biologiques.
- LOTUS (frozen dataset, Zenodo, CC BY 4.0) : occurrences composé–organisme référencées (DOI),
  classes NPClassifier.
- PubChem (NCBI, domaine public) : CID, titre, formule, masse molaire, SMILES, InChIKey (cache produit par
  scripts/chimie_pubchem.py).
- WCVP (Kew, CC BY 4.0, base de l'appli) : rapprochement des noms de plantes vers le nom accepté.

Rapprochement des plantes : binôme (genre + épithète) égal à un nom accepté WCVP, sinon à un synonyme WCVP
qui ne renvoie qu'à un seul nom accepté. Les rangs infraspécifiques sont ramenés à l'espèce.
"""
import argparse
import collections
import csv
import gzip
import io
import json
import os
import re
import shutil
import sqlite3
import sys
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from chimie_pubchem import is_lookup_candidate  # noqa: E402  (même règle que l'enrichissement)

csv.field_size_limit(10**8)

TOXIC = re.compile(r"toxic|poison|carcinogen|mutagen|teratogen|lethal|abortifacient", re.I)
# Exclus : activités contre une toxicité, toxicité pour d'autres organismes (champignons, plantes) ou activité
# cellulaire in vitro (cytotoxique, cible souvent anticancéreuse), et « oxytoxic » (= ocytocique).
NOT_TOXIC = re.compile(r"anti|detox|desmutagen|chemoprevent|protect|cytotoxic|fungitoxic|phytotoxic|autotoxic|"
                       r"topoisomerase|oxytoxic|intoxicant", re.I)


def is_toxic(act):
    return bool(TOXIC.search(act)) and not NOT_TOXIC.search(act)


def pretty_duke(name):
    """Nom Duke (MAJUSCULES) en minuscules lisibles ; « -ACID » -> « acid »... sans rien ajouter."""
    s = name.lower()
    for i, ch in enumerate(s):
        if ch.isalpha():
            return s[:i] + ch.upper() + s[i + 1:]
    return s


def load_wcvp(asset_dir, tmp):
    props = {}
    with open(os.path.join(asset_dir, "catalogue.properties"), encoding="utf-8") as f:
        for line in f:
            if "=" in line:
                k, v = line.strip().split("=", 1)
                props[k] = v
    db = os.path.join(tmp, "catalogue.db")
    with open(db, "wb") as out:
        parts = [p.strip() for p in props["parts"].split(",") if p.strip()]
        raw = io.BytesIO()
        for p in parts:
            with open(os.path.join(asset_dir, p), "rb") as f:
                shutil.copyfileobj(f, raw)
        raw.seek(0)
        with gzip.GzipFile(fileobj=raw) as gz:
            shutil.copyfileobj(gz, out)
    d = sqlite3.connect(db)
    acc = {}
    for (n,) in d.execute("SELECT name FROM species"):
        acc[n.lower()] = n
    syn = collections.defaultdict(set)
    for n, s in d.execute("SELECT name, synonyms FROM species WHERE synonyms IS NOT NULL AND synonyms <> ''"):
        for x in s.split("|"):
            x = x.strip().lower()
            if x:
                syn[x].add(n)
    meta = dict(d.execute("SELECT key, value FROM meta").fetchall())
    d.close()
    os.remove(db)
    return acc, syn, meta


class Matcher:
    def __init__(self, acc, syn):
        self.acc, self.syn, self.memo = acc, syn, {}

    def __call__(self, name):
        if not name:
            return None
        toks = [t for t in name.replace("×", " × ").split() if t]
        if toks and toks[0] == "×":
            toks = toks[1:]
        if len(toks) < 2 or toks[1] in ("sp", "sp.", "spp", "spp."):
            return None
        b = f"{toks[0]} {toks[1]}".lower()
        if b in self.memo:
            return self.memo[b]
        r = self.acc.get(b)
        if r is None:
            s = self.syn.get(b)
            if s and len(s) == 1:
                r = next(iter(s))
        self.memo[b] = r
        return r


def num(v):
    v = (v or "").strip().replace(",", "")
    try:
        x = float(v)
        return x if x > 0 else None
    except ValueError:
        return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--duke", required=True)
    ap.add_argument("--lotus", required=True)
    ap.add_argument("--pubchem", required=True)
    ap.add_argument("--catalogue", required=True, help="dossier assets/catalogue")
    ap.add_argument("--out", required=True)
    ap.add_argument("--work", default="/tmp/chimie_work")
    ap.add_argument("--lotus-version", default="")
    ap.add_argument("--max-mb", type=float, default=8.0)
    a = ap.parse_args()
    os.makedirs(a.work, exist_ok=True)
    os.makedirs(a.out, exist_ok=True)

    acc, syn, wmeta = load_wcvp(a.catalogue, a.work)
    match = Matcher(acc, syn)
    print(f"WCVP : {len(acc)} noms acceptés", flush=True)

    pc = {}
    with open(a.pubchem, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                o = json.loads(line)
                pc[o["k"]] = o

    def cid_props(cid):
        o = pc.get(f"cid:{cid}")
        return o if o and not o.get("missing") else None

    # ------------------------------------------------------------------ composés
    comps = {}  # clé -> dict
    def comp(key):
        c = comps.get(key)
        if c is None:
            c = comps[key] = {"key": key, "nom": None, "duke": None, "cid": None, "f": None, "w": None, "wx": None,
                              "s": None, "ik": None, "cls": None, "cls_src": None, "src": set()}
        return c

    def fill_pubchem(c, cid):
        p = cid_props(cid)
        c["cid"] = cid
        if p:
            c["nom"] = c["nom"] or p.get("t")
            c["f"] = c["f"] or p.get("f")
            c["w"] = c["w"] or p.get("w")
            c["s"] = c["s"] or p.get("s")
            c["ik"] = c["ik"] or p.get("ik")
            c["src"].add("pubchem")

    z = zipfile.ZipFile(a.duke)
    def drows(n):
        return csv.DictReader(io.TextIOWrapper(z.open(n), encoding="latin-1"))

    tax = {r["FNFNUM"]: r for r in drows("FNFTAX.csv")}
    parts = {r["PPCO"].strip(): r["PPNA"].strip() for r in drows("PARTS.csv")}
    refs_long = {}
    for r in drows("REFERENCES.csv"):
        k = r["REFERENCE"].strip()
        if k:
            refs_long[k] = re.sub(r"\s+", " ", r["LONGREF"] or "").strip()

    # Table des références (texte court -> id).
    refs = {}
    def ref_id(kind, short):
        short = (short or "").strip()
        if not short:
            return None
        k = (kind, short)
        if k not in refs:
            refs[k] = len(refs) + 1
        return refs[k]

    duke_key = {}
    def duke_comp(chem):
        if chem in duke_key:
            return comps[duke_key[chem]]
        o = pc.get(f"duke:{chem}") if is_lookup_candidate(chem) else None
        cid = o.get("cid") if o else None
        key = f"cid:{cid}" if cid else f"duke:{chem}"
        c = comp(key)
        c["duke"] = c["duke"] or chem
        c["src"].add("duke")
        if cid:
            fill_pubchem(c, cid)
        duke_key[chem] = key
        return c

    links = []  # (plante, clé composé, partie, lo, hi, ref_id, src)
    plants_seen = collections.Counter()
    duke_cls = collections.defaultdict(collections.Counter)
    n_duke = n_duke_ok = 0
    for r in drows("FARMACY_NEW.csv"):
        chem = r["CHEM"].strip()
        t = tax.get(r["FNFNUM"])
        if not chem or not t:
            continue
        n_duke += 1
        pl = match(f"{t['GENUS']} {t['SPECIES']}")
        if not pl:
            continue
        n_duke_ok += 1
        c = duke_comp(chem)
        if r["CHEMCLASS"].strip():
            duke_cls[c["key"]][r["CHEMCLASS"].strip()] += 1
        lo = num(r["AMT_LO"]) or num(r["AMT_OR_LO"])
        hi = num(r["AMT_HI"]) or num(r["AMT_OR_HI"])
        unit = (r["QUANT_UNIT"] or "").strip()
        if unit:  # unité autre que ppm : la valeur n'est pas reprise
            lo = hi = None
        links.append((pl, c["key"], r["PPCO"].strip() or None, lo, hi, ref_id("duke", r["REFERENCE"]), "duke"))
        plants_seen[pl] += 1
    print(f"Duke : {n_duke} liens, {n_duke_ok} rapprochés du WCVP", flush=True)

    n_l = n_l_ok = 0
    lotus_cls = {}
    seen_l = set()
    with gzip.open(a.lotus, "rt", encoding="utf-8") as f:
        for r in csv.DictReader(f):
            n_l += 1
            pl = match(r["organism_taxonomy_09species"] or r["organism_name"])
            if not pl:
                continue
            ik = r["structure_inchikey"].strip()
            cid = r["structure_cid"].strip()
            cid = int(cid) if cid.isdigit() else None
            key = f"cid:{cid}" if cid else f"ik:{ik}"
            c = comp(key)
            if cid and c["cid"] is None:
                fill_pubchem(c, cid)
            c["src"].add("lotus")
            # Données de structure LOTUS (à défaut de PubChem).
            c["f"] = c["f"] or (r["structure_molecular_formula"] or None)
            if c["wx"] is None and num(r["structure_exact_mass"]):
                c["wx"] = num(r["structure_exact_mass"])
            c["s"] = c["s"] or (r["structure_smiles_2D"] or None)
            c["ik"] = c["ik"] or ik or None
            if not c["nom"] and r["structure_nameTraditional"] and r["structure_nameTraditional"] != "NA":
                c["nom_lotus"] = r["structure_nameTraditional"]
            if key not in lotus_cls:
                cl = r["structure_taxonomy_npclassifier_03class"] or r["structure_taxonomy_npclassifier_02superclass"]
                if cl and cl != "NA":
                    lotus_cls[key] = cl
            doi = (r["reference_doi"] or "").strip()
            doi = doi if doi and doi != "NA" else None
            k = (pl, key, doi)
            if k in seen_l:
                continue
            seen_l.add(k)
            n_l_ok += 1
            links.append((pl, key, None, None, None, ref_id("doi", doi), "lotus"))
            plants_seen[pl] += 1
    print(f"LOTUS : {n_l} occurrences, {n_l_ok} liens uniques rapprochés du WCVP", flush=True)

    for key, c in comps.items():
        if duke_cls.get(key):
            c["cls"], c["cls_src"] = duke_cls[key].most_common(1)[0][0], "duke"
        elif key in lotus_cls:
            c["cls"], c["cls_src"] = lotus_cls[key], "lotus"
        if not c["nom"]:
            c["nom"] = pretty_duke(c["duke"]) if c["duke"] else c.get("nom_lotus") or c["ik"] or c["key"]

    # ------------------------------------------------------------------ activités (Duke)
    acts = {}
    def act_id(name):
        if name not in acts:
            acts[name] = len(acts) + 1
        return acts[name]
    act_rows = []
    for r in drows("AGGREGAC.csv"):
        chem = r["CHEM"].strip()
        act = (r["ACTIVITY"] or "").strip()
        if not act or chem not in duke_key:
            continue
        act_rows.append((duke_key[chem], act_id(act), (r["DOSAGE"] or "").strip() or None, ref_id("duke", r["REFERENCE"])))
    print(f"Activités : {len(act_rows)} lignes, {len(acts)} activités distinctes", flush=True)

    all_links = links
    for thr in (2, 3, 4, 6, 10):
        # ------------------------------------------------------------------ écriture
        dbp = os.path.join(a.work, "chimie.db")
        if os.path.exists(dbp):
            os.remove(dbp)
        d = sqlite3.connect(dbp)
        d.executescript("""
            PRAGMA page_size = 4096;
            CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
            CREATE TABLE sources (id TEXT PRIMARY KEY, titre TEXT, url TEXT, licence TEXT, licence_url TEXT, version TEXT, citation TEXT);
            CREATE TABLE plantes (id INTEGER PRIMARY KEY, nom TEXT NOT NULL COLLATE NOCASE, n INTEGER);
            CREATE TABLE composes (
                id INTEGER PRIMARY KEY, nom TEXT NOT NULL, nom_duke TEXT, cid INTEGER, formule TEXT, masse REAL,
                masse_exacte REAL, smiles TEXT, inchikey TEXT, classe TEXT, classe_src TEXT, src TEXT NOT NULL,
                toxique INTEGER NOT NULL DEFAULT 0, n INTEGER NOT NULL DEFAULT 0);
            CREATE TABLE parties (code TEXT PRIMARY KEY, nom TEXT);
            CREATE TABLE refs (id INTEGER PRIMARY KEY, type TEXT, court TEXT, long TEXT);
            CREATE TABLE plante_compose (plante_id INTEGER NOT NULL, compose_id INTEGER NOT NULL, partie TEXT,
                ppm_min REAL, ppm_max REAL, ref_id INTEGER, src TEXT NOT NULL);
            CREATE TABLE activite (id INTEGER PRIMARY KEY, nom TEXT NOT NULL, toxique INTEGER NOT NULL);
            CREATE TABLE activites (compose_id INTEGER NOT NULL, activite_id INTEGER NOT NULL, dosage TEXT, ref_id INTEGER, src TEXT NOT NULL);
        """)
        lotus_ver = a.lotus_version or "260413"
        d.executemany("INSERT INTO sources VALUES (?,?,?,?,?,?,?)", [
            ("duke", "Dr. Duke's Phytochemical and Ethnobotanical Databases", "https://doi.org/10.15482/USDA.ADC/1239279",
             "CC0 1.0 (domaine public)", "https://creativecommons.org/publicdomain/zero/1.0/", "fichiers CSV 2016 (Ag Data Commons)",
             "U.S. Department of Agriculture, Agricultural Research Service. 1992-2016. Dr. Duke's Phytochemical and Ethnobotanical Databases."),
            ("lotus", "LOTUS — The natural products occurrence database (frozen dataset)", "https://doi.org/10.5281/zenodo.5794106",
             "CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/", lotus_ver,
             "Rutz A. et al. (2022). The LOTUS initiative for open knowledge management in natural products research. eLife 11:e70780."),
            ("pubchem", "PubChem (NCBI)", "https://pubchem.ncbi.nlm.nih.gov/", "Domaine public (données NCBI)",
             "https://www.ncbi.nlm.nih.gov/home/about/policies/", "PUG-REST", "Kim S. et al. PubChem 2025 update. Nucleic Acids Res."),
            ("wcvp", wmeta.get("source", "WCVP"), "https://powo.science.kew.org/", wmeta.get("license", "CC BY 4.0"),
             "https://creativecommons.org/licenses/by/4.0/", wmeta.get("source_version", ""), "Rapprochement des noms de plantes"),
        ])
        # Ordre des composés : les plus répandus d'abord (ids compacts pour les plus consultés).
        comp_plants = collections.defaultdict(set)
        for pl, key, *_ in all_links:
            comp_plants[key].add(pl)
        # Taille : les composés connus seulement par LOTUS et signalés dans moins de [thr] espèces sont écartés.
        keep = {k for k, ps in comp_plants.items() if "duke" in comps[k]["src"] or len(ps) >= thr}
        comp_plants = {k: v for k, v in comp_plants.items() if k in keep}
        # Une ligne par (plante, composé, partie, source) : fourchette ppm min–max, première référence.
        agg = {}
        for pl, key, part, lo, hi, rid, src in all_links:
            if key not in keep:
                continue
            t = (pl, key, part, src)
            o = agg.get(t)
            if o is None:
                agg[t] = [lo, hi, rid]
            else:
                if lo is not None: o[0] = lo if o[0] is None else min(o[0], lo)
                if hi is not None: o[1] = hi if o[1] is None else max(o[1], hi)
                if o[2] is None: o[2] = rid
        links = [(pl, key, part, v[0], v[1], v[2], src) for (pl, key, part, src), v in agg.items()]
        plant_ids = {p: i + 1 for i, p in enumerate(sorted({x[0] for x in links}))}
        toxic_act = {i for n, i in acts.items() if is_toxic(n)}
        tox_comp = {k for k, aid, _, _ in act_rows if aid in toxic_act}
        order = sorted(comp_plants, key=lambda k: (-len(comp_plants[k]), comps[k]["nom"].lower()))
        comp_ids = {k: i + 1 for i, k in enumerate(order)}
        rows = []
        for k in order:
            c = comps[k]
            # SMILES gardés pour les composés Duke seulement (les autres : PubChem en ligne) ; InChIKey si pas de CID.
            rows.append((comp_ids[k], c["nom"], c["duke"], c["cid"], c["f"], c["w"], c["wx"] if c["w"] is None else None,
                         c["s"] if "duke" in c["src"] else None, c["ik"] if c["cid"] is None else None, c["cls"],
                         c["cls_src"], ",".join(s for s in ("duke", "lotus", "pubchem") if s in c["src"]),
                         1 if k in tox_comp else 0, len(comp_plants[k])))
        d.executemany("INSERT INTO composes VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)", rows)
        pc_n = collections.Counter()
        seen = set()
        lrows = []
        for pl, key, part, lo, hi, rid, src in links:
            t = (pl, key, part, lo, hi, rid, src)
            if t in seen:
                continue
            seen.add(t)
            lrows.append((plant_ids[pl], comp_ids[key], part, lo, hi, rid, src))
        lrows.sort(key=lambda x: (x[0], x[1]))
        d.executemany("INSERT INTO plante_compose VALUES (?,?,?,?,?,?,?)", lrows)
        np_comp = collections.defaultdict(set)
        for p, c, *_ in lrows:
            np_comp[p].add(c)
        d.executemany("INSERT INTO plantes VALUES (?,?,?)", [(i, p, len(np_comp[i])) for p, i in plant_ids.items()])
        used_parts = {x[2] for x in lrows if x[2]}
        d.executemany("INSERT INTO parties VALUES (?,?)", [(k, parts.get(k, k)) for k in sorted(used_parts)])
        d.executemany("INSERT INTO activite VALUES (?,?,?)", [(i, n, 1 if i in toxic_act else 0) for n, i in acts.items()])
        arows = sorted({(comp_ids[k], aid, dos, rid, "duke") for k, aid, dos, rid in act_rows if k in comp_ids},
                       key=lambda x: (x[0], x[1], x[2] or "", x[3] or 0))
        d.executemany("INSERT INTO activites VALUES (?,?,?,?,?)", arows)
        used_refs = {x[5] for x in lrows if x[5]} | {x[3] for x in arows if x[3]}
        d.executemany("INSERT INTO refs VALUES (?,?,?,?)", [
            (i, kind, short, refs_long.get(short) if kind == "duke" else None)
            for (kind, short), i in refs.items() if i in used_refs])
        # Pas d'index dans l'asset (taille) : l'appli les crée une fois après décompression (ChimieRepository).
        n_species = len(plant_ids)
        n_comp = len(comp_ids)
        meta = {
            "schema": "1", "species": str(n_species), "composes": str(n_comp), "liens": str(len(lrows)),
            "activites": str(len(arows)), "composes_pubchem": str(sum(1 for k in order if "pubchem" in comps[k]["src"])),
            "composes_toxiques": str(len(tox_comp & set(order))),
            "liens_duke": str(sum(1 for x in lrows if x[6] == "duke")), "liens_lotus": str(sum(1 for x in lrows if x[6] == "lotus")),
            "especes_duke": str(len({x[0] for x in lrows if x[6] == "duke"})),
            "especes_lotus": str(len({x[0] for x in lrows if x[6] == "lotus"})),
            "lotus_version": lotus_ver, "lotus_min_especes": str(thr),
        }
        d.executemany("INSERT INTO meta VALUES (?,?)", list(meta.items()))
        d.commit()
        d.execute("VACUUM")
        d.close()

        gz = os.path.join(a.out, "chimie.db.gz")
        with open(dbp, "rb") as fi, gzip.GzipFile(gz, "wb", compresslevel=9, mtime=0) as fo:
            shutil.copyfileobj(fi, fo)
        raw, size = os.path.getsize(dbp), os.path.getsize(gz)
        version = f"{meta['species']}-{n_comp}-{size}"
        with open(os.path.join(a.out, "chimie.properties"), "w", encoding="utf-8") as f:
            f.write(f"schema=1\nversion={version}\nfile=chimie.db.gz\nraw_bytes={raw}\ngz_bytes={size}\n")
            for k, v in meta.items():
                f.write(f"{k}={v}\n")
        print(json.dumps(meta, indent=1), f"\nbrut {raw/1e6:.1f} Mo, gz {size/1e6:.1f} Mo", flush=True)
        if size <= a.max_mb * 1e6:
            break
        print(f"Asset trop gros ({size/1e6:.1f} Mo > {a.max_mb} Mo) avec le seuil LOTUS {thr} : seuil suivant", flush=True)
    else:
        print("ERREUR : asset trop gros même au seuil maximal")
        return 1


if __name__ == "__main__":
    sys.exit(main())
