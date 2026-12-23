#!/usr/bin/env python3
"""
Finition du catalogue des aliments (aliments.db.gz), après build_aliments.py :

1. noms français des aliments USDA (aliments_fr.py) ; le libellé d'origine reste dans name_en ;
2. regroupement du même aliment dans le même état (aliments_fr/regroupements.txt) : table food_group, sans toucher aux valeurs ;
3. photos : seulement des images contrôlées à l'œil (aliments_fr/photos.txt et photos_credits.tsv) ;
4. mêmes noms français reportés dans nutrition.db.gz ;
5. contrôles : tout traduit, pas de mot anglais oublié, pas deux aliments différents sous le même nom, valeurs identiques.

Peut être relancé sans risque (résultat identique). --strict : échec si un libellé n'est pas traduit (sinon il garde son nom anglais).
N'utilise que la bibliothèque standard de Python.
"""
from __future__ import annotations

import argparse
import gzip
import json
import os
import re
import sqlite3
import sys
import tempfile
from collections import defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from aliments_fr import DIR, Translator, segments  # noqa: E402
from build_aliments import FIELDS, norm  # noqa: E402

PHOTO = ["photo_thumb", "photo_url", "photo_author", "photo_license", "photo_page"]


def lines(name: str) -> list[str]:
    with open(os.path.join(DIR, name), encoding="utf-8") as f:
        return [x.strip() for x in f if x.strip() and not x.startswith("#")]


def words(s: str) -> set[str]:
    return set(re.findall(r"[a-zà-ÿœ]+", s.lower()))


def edit(gz: str, work):
    """Décompresse la base, applique [work], puis la recompresse, seulement si son contenu a changé."""
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "base.db")
        with gzip.open(gz, "rb") as fi, open(path, "wb") as fo:
            fo.write(fi.read())
        db = sqlite3.connect(path)
        old = list(db.iterdump())
        out = work(db)
        db.commit()
        if list(db.iterdump()) == old:
            db.close()
            return out, None, os.path.getsize(gz)
        db.execute("VACUUM")
        db.close()
        raw = os.path.getsize(path)
        with open(path, "rb") as fi, open(gz, "wb") as f, gzip.GzipFile("", "wb", compresslevel=9, fileobj=f, mtime=0) as fo:
            fo.write(fi.read())
    return out, raw, os.path.getsize(gz)


def values(db, id_col: str) -> list[tuple]:
    return db.execute(f"SELECT {id_col}, {', '.join(FIELDS)} FROM food ORDER BY {id_col}").fetchall()


def set_props(path: str, raw: int, size: int, extra: dict):
    """Nouvelle version : l'appli recopie alors la base. Rien si la base n'a pas changé."""
    if raw is None:
        return
    props = dict(x.split("=", 1) for x in open(path, encoding="utf-8").read().split("\n") if "=" in x)
    props["version"] = re.sub(r"\d+(-f)?$", f"{size}-f", props["version"])
    props.update(raw_bytes=str(raw), gz_bytes=str(size), **{k: str(v) for k, v in extra.items()})
    with open(path, "w", encoding="utf-8") as f:
        f.write("".join(f"{k}={v}\n" for k, v in props.items()))


def finish(db, enriched: dict[str, str], strict: bool) -> dict:
    before = values(db, "src || '-' || code")
    tr = Translator()
    rows = {}
    for src, code, fr, en, cat, etat in db.execute("SELECT src, code, name_fr, name_en, cat, etat FROM food"):
        rows[f"{src}-{code}"] = dict(src=src, code=code, fr=fr, en=en, cat=cat, etat=etat)

    # 1. Noms ---------------------------------------------------------------------------------------------------------
    missing = []
    for r in rows.values():
        if not r["src"].startswith("usda"):
            continue
        r["fr"] = tr.translate(r["en"])
        if r["fr"] is None:
            missing.append(r["en"])
        db.execute("UPDATE food SET name_fr = ?, norm = ? WHERE src = ? AND code = ?",
                   (r["fr"], norm(" ".join(x for x in (r["fr"], r["en"]) if x)), r["src"], r["code"]))
    usda = [r for r in rows.values() if r["src"].startswith("usda")]
    print(f"Noms : {len(usda) - len(missing)}/{len(usda)} libellés USDA traduits "
          f"({len({r['fr'] for r in usda if r['fr']})} noms différents)")
    for m in missing:
        print("  non traduit :", m)
    french = set().union(*(words(r["fr"]) for r in rows.values() if r["src"] == "ciqual"))
    english = set().union(*(words(r["en"]) for r in usda))
    allowed = set(" ".join(lines("mots_admis.txt")).split())
    left = {w: r["fr"] for r in usda if r["fr"] for w in (words(r["fr"]) & english) - french - allowed}
    for w, n in left.items():
        print(f"  mot anglais ? « {w} » : {n}")
    # Même nom = même aliment : les libellés anglais ne diffèrent que par l'ordre ou la ponctuation, ou la paire a été vérifiée.
    by_name = defaultdict(list)
    for k, r in rows.items():
        if r["fr"]:
            by_name[r["fr"]].append(k)
    checked = set(lines("memes_noms.txt"))
    doubt = []
    for n, ks in by_name.items():
        if len({tuple(sorted(segments(rows[k]["en"]))) for k in ks if rows[k]["src"] != "ciqual"}) > 1 and n not in checked:
            doubt.append(n)
            print("  même nom, libellés différents :", n, "<=", " | ".join(sorted({rows[k]["en"] for k in ks})))

    # 2. Regroupements ------------------------------------------------------------------------------------------------
    groups, used = [], {}
    problems = []

    def add(ids: list[str], label: str):
        twice = [i for i in ids if i in used]
        if twice:
            problems.append(f"{label} : déjà regroupé {twice}")
        elif len(ids) > 1:
            groups.append(ids)
            used.update((i, len(groups)) for i in ids)

    for line in lines("regroupements.txt"):
        ids, names = [], line
        if line.startswith("@"):
            eid, names = line[1:].split(" = ", 1)
            if eid not in enriched:
                problems.append(f"fiche vérifiée inconnue : {eid}")
                continue
            ids.append(eid)
        for n in names.split(" | "):
            if n not in by_name:
                problems.append(f"aliment introuvable : {n}")
            ids += [k for k in by_name.get(n, []) if k not in ids]
        add(ids, line)
    for n, ks in sorted(by_name.items()):
        if len(ks) > 1 and not any(k in used for k in ks):
            add(ks, n)
    for p in problems:
        print("  regroupement :", p)

    count = {k: sum(v is not None for v in vals) for k, *vals in before}
    energy = {k: vals[0] is not None for k, *vals in before}

    def rank(i: str):
        # Fiche vérifiée, puis Ciqual si elle est assez complète, puis la fiche qui a le plus de valeurs, puis la plus récente.
        if i in enriched:
            return (0,)
        ciqual = rows[i]["src"] == "ciqual" and energy[i] and count[i] >= 15
        return (1 if ciqual else 2, not energy[i], -count[i], rows[i]["src"], -int(rows[i]["code"]))

    db.execute("DROP TABLE IF EXISTS food_group")
    db.execute("CREATE TABLE food_group(item TEXT PRIMARY KEY, grp INTEGER NOT NULL, rang INTEGER NOT NULL)")
    for g, ids in enumerate(groups, start=1):
        for n, i in enumerate(sorted(ids, key=rank)):
            db.execute("INSERT INTO food_group VALUES (?, ?, ?)", (i, g, n))
    merged = sum(len(g) - 1 for g in groups)
    print(f"Regroupements : {len(groups)} aliments pour {len(used)} fiches ({merged} doublons en moins dans les listes)")

    # 3. Photos -------------------------------------------------------------------------------------------------------
    # Liste blanche : une photo n'est montrée que si une règle de photos.txt relie cet aliment à une image regardée à l'œil
    # (photos_credits.tsv). Les vignettes trouvées automatiquement par build_aliments.py --thumbs sont écartées.
    if "photo_from" not in {r[1] for r in db.execute("PRAGMA table_info(food)")}:
        db.execute("ALTER TABLE food ADD COLUMN photo_from TEXT")
    credits = {}
    with open(os.path.join(DIR, "photos_credits.tsv"), encoding="utf-8") as f:
        for line in f:
            if not line.startswith("#"):
                key, *meta = line.rstrip("\n").split("\t")
                assert len(meta) == 5 and all(meta) and all(meta[x].startswith("https://") for x in (0, 1, 4)), key
                credits[key] = meta
    rules = dict(x.split(" = ", 1) for x in lines("photos.txt"))
    bad = [v for v in rules.values() if v != "-" and v not in credits and not (v.startswith("fiche:") and enriched.get(v[6:]))]
    problems += [f"photo sans crédit : {v}" for v in bad]

    def rule(name: str) -> str | None:
        """Début de nom exact, jusqu'à une virgule (« Pomme » ne vaut pas pour « Pomme cajou »), le plus long d'abord ; « * » dans une règle = n'importe quel texte ; « - » = pas de photo, volontairement."""
        best = max((a for a in rules if re.match(re.escape(a).replace(r"\*", ".*") + r"(?=$|,)", name)), key=len, default=None)
        return rules[best] if best else None

    db.execute(f"UPDATE food SET {', '.join(c + ' = NULL' for c in PHOTO)}, photo_from = NULL")
    pick = {k: rule(r["fr"] or "") for k, r in rows.items()}
    shown = 0
    for k, r in rows.items():
        key = pick[k]
        if key is None and k in used:   # même aliment, même état dans une autre table
            key = next((pick[i] for i in groups[used[k] - 1] if pick.get(i)), None)
        if key in (None, "-") or key in bad:
            continue
        meta = [None] * 5 if key.startswith("fiche:") else credits[key]
        db.execute(f"UPDATE food SET {', '.join(c + ' = ?' for c in PHOTO)}, photo_from = ? WHERE src = ? AND code = ?",
                   (*meta, key if key.startswith("fiche:") else None, r["src"], r["code"]))
        shown += 1
    unused = set(credits) - set(rules.values())
    print(f"Photos : {shown}/{len(rows)} aliments illustrés, {len(credits)} images contrôlées" + (f", inutilisées {sorted(unused)}" if unused else ""))

    if values(db, "src || '-' || code") != before:
        raise SystemExit("ERREUR : une valeur nutritionnelle a changé")
    print("Valeurs nutritionnelles : identiques")
    if strict and (missing or left or doubt or problems):
        raise SystemExit("ERREUR : contrôles à corriger (voir ci-dessus)")
    return dict(translated=len(usda) - len(missing), groups=len(groups), merged=merged, with_photo=shown,
                names={k: r["fr"] for k, r in rows.items() if r["src"].startswith("usda") and r["fr"]})


def main():
    root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "assets")
    ap = argparse.ArgumentParser()
    ap.add_argument("--assets", default=root)
    ap.add_argument("--strict", action="store_true")
    a = ap.parse_args()
    # Fiches vérifiées de l'appli -> photo embarquée ou non.
    enriched = {}
    for f in sorted(os.listdir(os.path.join(a.assets, "aliments"))):
        if f.endswith(".json"):
            with open(os.path.join(a.assets, "aliments", f), encoding="utf-8") as fh:
                i = json.load(fh)["id"]
            enriched[i] = i if os.path.exists(os.path.join(a.assets, "photos_aliments", i + ".jpg")) else ""
    cat = os.path.join(a.assets, "aliments_catalogue")
    st, raw, size = edit(os.path.join(cat, "aliments.db.gz"), lambda db: finish(db, enriched, a.strict))
    set_props(os.path.join(cat, "aliments.properties"), raw, size,
              dict(with_photo=st["with_photo"], translated=st["translated"], groups=st["groups"], merged=st["merged"]))
    print(f"aliments.db.gz : {size} octets")

    nut = os.path.join(a.assets, "nutrition")

    def rename(db):
        before = values(db, "id")
        db.executemany("UPDATE food SET name_fr = ? WHERE id = ?", [(v, k) for k, v in st["names"].items()])
        assert values(db, "id") == before
        return db.execute("SELECT count(*) FROM food WHERE src LIKE 'usda%' AND name_fr IS NULL").fetchone()[0]

    left, raw, size = edit(os.path.join(nut, "nutrition.db.gz"), rename)
    set_props(os.path.join(nut, "nutrition.properties"), raw, size, {})
    print(f"nutrition.db.gz : {size} octets, {left} noms USDA non traduits")


if __name__ == "__main__":
    main()
