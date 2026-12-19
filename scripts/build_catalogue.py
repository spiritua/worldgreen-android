#!/usr/bin/env python3
"""
Construit le catalogue mondial des plantes de WorldGreen à partir de la
World Checklist of Vascular Plants (WCVP, Royal Botanic Gardens, Kew — CC BY 4.0).

Entrée : l'archive wcvp.zip (ou un dossier) contenant wcvp_names.csv et
wcvp_distribution.csv (séparateur « | »).
Sortie : une base SQLite compacte (espèces acceptées + répartition native en
codes WGSRPD niveau 3 + synonymes principaux + index plein texte FTS4 sans
accents), compressée en gzip et découpée en morceaux si nécessaire.

Usage :
  python3 scripts/build_catalogue.py --wcvp wcvp.zip --out app/src/main/assets/catalogue \
      --source-version "WCVP (téléchargé le 2026-12-19)"

N'utilise que la bibliothèque standard de Python.
"""
from __future__ import annotations

import argparse
import csv
import gzip
import io
import os
import re
import sqlite3
import sys
import time
import unicodedata
import zipfile
from collections import defaultdict

SCHEMA_VERSION = 1
MAX_SYNONYMS = 5          # synonymes conservés par espèce (affichage + recherche)
CHUNK_BYTES = 45 * 1024 * 1024  # < 50 Mo : pas d'avertissement GitHub

csv.field_size_limit(sys.maxsize)


def norm(s: str) -> str:
    """Minuscules, sans accents, signe hybride retiré, espaces simples."""
    s = unicodedata.normalize("NFKD", s or "")
    s = "".join(c for c in s if not unicodedata.combining(c))
    s = s.replace("×", " ").lower()
    s = re.sub(r"[^0-9a-z]+", " ", s)
    return " ".join(s.split())


class Source:
    """Accès uniforme aux fichiers de l'archive WCVP (zip ou dossier)."""

    def __init__(self, path: str):
        self.path = path
        self.zip = zipfile.ZipFile(path) if zipfile.is_zipfile(path) else None

    def open(self, name: str):
        if self.zip:
            match = [n for n in self.zip.namelist() if n.split("/")[-1].lower() == name.lower()]
            if not match:
                raise FileNotFoundError(f"{name} absent de l'archive : {self.zip.namelist()}")
            raw = self.zip.open(match[0])
        else:
            raw = open(os.path.join(self.path, name), "rb")
        return io.TextIOWrapper(raw, encoding="utf-8", newline="")

    def rows(self, name: str):
        f = self.open(name)
        reader = csv.reader(f, delimiter="|", quoting=csv.QUOTE_NONE)
        header = [h.strip().lower() for h in next(reader)]
        idx = {h: i for i, h in enumerate(header)}
        print(f"  {name} : colonnes = {header}", flush=True)
        for row in reader:
            yield idx, row


def col(idx, row, name, default=""):
    i = idx.get(name)
    if i is None or i >= len(row):
        return default
    return row[i].strip()


YEAR = re.compile(r"(1[5-9]\d\d|20\d\d)")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--wcvp", required=True, help="wcvp.zip ou dossier")
    ap.add_argument("--regions", default=os.path.join(os.path.dirname(__file__), "wgsrpd_l3.tsv"))
    ap.add_argument("--out", required=True, help="dossier de sortie (assets/catalogue)")
    ap.add_argument("--source-version", default="WCVP")
    ap.add_argument("--work", default="build/catalogue")
    args = ap.parse_args()

    t0 = time.time()
    src = Source(args.wcvp)
    os.makedirs(args.work, exist_ok=True)
    os.makedirs(args.out, exist_ok=True)

    # ---------------------------------------------------------------- espèces acceptées
    print("Lecture des noms…", flush=True)
    accepted: dict[str, dict] = {}
    syn_rows: list[tuple[str, str, str, str]] = []  # (accepted_id, name, rank, homotypic)
    stats = defaultdict(int)
    for idx, r in src.rows("wcvp_names.csv"):
        rank = col(idx, r, "taxon_rank")
        status = col(idx, r, "taxon_status")
        stats[f"{status}/{rank}"] += 1
        if status == "Accepted" and rank == "Species":
            pid = col(idx, r, "plant_name_id")
            name = col(idx, r, "taxon_name")
            if not pid or not name:
                continue
            m = YEAR.search(col(idx, r, "first_published"))
            accepted[pid] = {
                "name": name,
                "author": col(idx, r, "taxon_authors"),
                "family": col(idx, r, "family"),
                "genus": col(idx, r, "genus"),
                "year": int(m.group(1)) if m else None,
                "ipni": col(idx, r, "ipni_id"),
                "life": col(idx, r, "lifeform_description"),
                "climate": col(idx, r, "climate_description"),
                "geo": col(idx, r, "geographic_area"),
            }
        elif status == "Synonym":
            acc = col(idx, r, "accepted_plant_name_id")
            name = col(idx, r, "taxon_name")
            if acc and name:
                syn_rows.append((acc, name, rank, col(idx, r, "homotypic_synonym")))
    print(f"  {len(accepted)} espèces acceptées, {len(syn_rows)} synonymes lus", flush=True)
    top = sorted(stats.items(), key=lambda kv: -kv[1])[:12]
    print("  répartition statut/rang :", top, flush=True)
    if len(accepted) < 1000:
        print("ERREUR : trop peu d'espèces, format inattendu", file=sys.stderr)
        return 1

    # Synonymes : rang espèce d'abord, homotypiques d'abord, puis ordre alphabétique.
    syns: dict[str, list[tuple]] = defaultdict(list)
    for acc, name, rank, homo in syn_rows:
        if acc in accepted:
            syns[acc].append((0 if rank == "Species" else 1, 0 if homo else 1, name))
    del syn_rows

    # ---------------------------------------------------------------- répartition
    print("Lecture de la répartition…", flush=True)
    native: dict[str, set] = defaultdict(set)
    intro: dict[str, set] = defaultdict(set)
    area_names: dict[str, tuple[str, str]] = {}
    for idx, r in src.rows("wcvp_distribution.csv"):
        pid = col(idx, r, "plant_name_id")
        if pid not in accepted:
            continue
        code = col(idx, r, "area_code_l3").upper()
        if not code:
            continue
        area_names.setdefault(code, (col(idx, r, "area"), col(idx, r, "region_code_l2")))
        if col(idx, r, "location_doubtful") in ("1", "True", "true"):
            continue
        if col(idx, r, "introduced") in ("1", "True", "true"):
            intro[pid].add(code)
        else:
            native[pid].add(code)
    print(f"  {len(native)} espèces avec répartition native", flush=True)

    # ---------------------------------------------------------------- régions
    regions: dict[str, tuple[int, str, str]] = {}
    with open(args.regions, encoding="utf-8") as f:
        rd = csv.DictReader(f, delimiter="\t")
        for row in rd:
            regions[row["code"]] = (int(row["l2"]), row["name_en"], row["name_fr"])
    for code, (en, l2) in area_names.items():
        if code not in regions:
            l2i = int(l2) if l2.isdigit() else 0
            regions[code] = (l2i, en or code, en or code)
            print(f"  région sans nom français : {code} = {en}", flush=True)

    # ---------------------------------------------------------------- base SQLite
    db_path = os.path.join(args.work, "catalogue.db")
    if os.path.exists(db_path):
        os.remove(db_path)
    db = sqlite3.connect(db_path)
    db.executescript(
        """
        PRAGMA page_size = 4096;
        PRAGMA journal_mode = OFF;
        PRAGMA synchronous = OFF;
        CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE family (id INTEGER PRIMARY KEY, name TEXT NOT NULL, n INTEGER NOT NULL);
        CREATE TABLE region (code TEXT PRIMARY KEY, l1 INTEGER, l2 INTEGER, en TEXT, fr TEXT);
        CREATE TABLE species (
            id INTEGER PRIMARY KEY,
            name TEXT NOT NULL COLLATE NOCASE,
            author TEXT,
            family_id INTEGER NOT NULL,
            year INTEGER,
            wcvp TEXT,
            ipni TEXT,
            native TEXT,
            introduced TEXT,
            synonyms TEXT,
            life TEXT,
            climate TEXT
        );
        CREATE VIRTUAL TABLE species_fts USING fts4(content="", name, syn);
        """
    )

    fam_names = sorted({a["family"] for a in accepted.values() if a["family"]})
    fam_id = {n: i + 1 for i, n in enumerate(fam_names)}
    fam_count = defaultdict(int)

    order = sorted(accepted.items(), key=lambda kv: (kv[1]["name"].replace("× ", "").lower(), kv[0]))
    rows, fts = [], []
    for i, (pid, a) in enumerate(order, start=1):
        fid = fam_id.get(a["family"], 0)
        fam_count[fid] += 1
        s = sorted(set(syns.get(pid, [])))[:MAX_SYNONYMS]
        syn_names = [x[2] for x in s]
        rows.append((
            i, a["name"], a["author"] or None, fid, a["year"], pid, a["ipni"] or None,
            ",".join(sorted(native.get(pid, ()))) or None,
            ",".join(sorted(intro.get(pid, ()))) or None,
            "|".join(syn_names) or None,
            a["life"] or None, a["climate"] or None,
        ))
        fts.append((i, norm(a["name"]), norm(" ".join(syn_names))))
    db.executemany("INSERT INTO species VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", rows)
    db.executemany("INSERT INTO species_fts(docid, name, syn) VALUES (?,?,?)", fts)
    db.executemany("INSERT INTO family VALUES (?,?,?)",
                   [(fam_id[n], n, fam_count[fam_id[n]]) for n in fam_names])
    if fam_count.get(0):
        db.execute("INSERT INTO family VALUES (0, '?', ?)", (fam_count[0],))
    db.executemany(
        "INSERT INTO region VALUES (?,?,?,?,?)",
        [(c, l2 // 10, l2, en, fr) for c, (l2, en, fr) in sorted(regions.items())],
    )
    meta = {
        "schema": str(SCHEMA_VERSION),
        "source": "World Checklist of Vascular Plants (WCVP), Royal Botanic Gardens, Kew",
        "source_version": args.source_version,
        "license": "CC BY 4.0",
        "species": str(len(rows)),
        "families": str(len(fam_names)),
        "built": time.strftime("%Y-%m-%d"),
    }
    db.executemany("INSERT INTO meta VALUES (?,?)", meta.items())
    db.commit()
    print("Index…", flush=True)
    db.execute("CREATE INDEX idx_species_family ON species(family_id, id)")
    db.execute("INSERT INTO species_fts(species_fts) VALUES ('optimize')")
    db.commit()
    db.execute("VACUUM")
    db.close()
    raw = os.path.getsize(db_path)
    print(f"  base : {raw / 1e6:.1f} Mo", flush=True)

    # Vérification rapide de la recherche
    db = sqlite3.connect(db_path)
    sample = db.execute(
        "SELECT s.name FROM species_fts f JOIN species s ON s.id = f.docid "
        "WHERE species_fts MATCH 'mangifera* indica*' LIMIT 3").fetchall()
    print("  test recherche « mangifera indica » :", sample, flush=True)
    db.close()

    # ---------------------------------------------------------------- compression + découpage
    for f in os.listdir(args.out):
        if f.startswith("catalogue.db.gz"):
            os.remove(os.path.join(args.out, f))
    gz_path = os.path.join(args.work, "catalogue.db.gz")
    with open(db_path, "rb") as fi, gzip.GzipFile(gz_path, "wb", compresslevel=9, mtime=0) as fo:
        while True:
            b = fi.read(1 << 20)
            if not b:
                break
            fo.write(b)
    gz = os.path.getsize(gz_path)
    parts = []
    with open(gz_path, "rb") as fi:
        k = 0
        while True:
            b = fi.read(CHUNK_BYTES)
            if not b:
                break
            name = f"catalogue.db.gz.{k:03d}"
            with open(os.path.join(args.out, name), "wb") as fo:
                fo.write(b)
            parts.append(name)
            k += 1
    with open(os.path.join(args.out, "catalogue.properties"), "w", encoding="utf-8") as f:
        f.write(f"schema={SCHEMA_VERSION}\n")
        f.write(f"version={meta['built']}-{len(rows)}-{gz}\n")
        f.write(f"species={len(rows)}\n")
        f.write(f"raw_bytes={raw}\n")
        f.write(f"gz_bytes={gz}\n")
        f.write(f"parts={','.join(parts)}\n")
    print(f"  compressé : {gz / 1e6:.1f} Mo en {len(parts)} morceau(x) ; "
          f"{len(rows)} espèces ; {time.time() - t0:.0f} s", flush=True)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write(f"### Catalogue\n- espèces : {len(rows)}\n- familles : {len(fam_names)}\n"
                    f"- base : {raw / 1e6:.1f} Mo, gzip : {gz / 1e6:.1f} Mo ({len(parts)} morceau(x))\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
