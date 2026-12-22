#!/usr/bin/env python3
"""
Teneurs Ciqual notées « traces » ou « < x » (limite de quantification) pour les filtres « Le plus de… / Le moins de… ».

La base aliments.db laisse ces teneurs vides (elles ne sont pas des nombres). Ce petit fichier les garde à part, telles
que publiées, pour ne les confondre ni avec un zéro ni avec une valeur manquante. Aucune valeur n'est calculée.

Sortie (TSV, une ligne par teneur) : code Ciqual <tab> champ de l'appli <tab> « t » (traces) ou le seuil x de « < x ».

Usage : python3 scripts/build_ciqual_seuils.py --ciqual ciqual_xml.zip --out app/src/main/assets/filtres/ciqual_seuils.tsv
"""
import argparse
import os

from build_aliments import CIQUAL_NUTRIENTS, ciqual_value, find_member, load_ciqual, open_member, xml_records


def seuil(s: str):
    """« traces » -> "t" ; « < 0,5 » -> "0.5" ; sinon None."""
    s = (s or "").strip()
    if s.lower().startswith("trace"):
        return "t"
    if s.startswith("<"):
        try:
            v = float(s.lstrip("<= ").replace(",", ".").replace(" ", ""))
        except ValueError:
            return None
        return f"{v:g}" if v > 0 else None
    return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ciqual", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()

    foods, version = load_ciqual(a.ciqual)
    kept = {f["code"] for f in foods}
    field_of = {i: k for k, ids in CIQUAL_NUTRIENTS.items() for i in ids}
    name = find_member(a.ciqual, r"^compo_")
    with open_member(a.ciqual, name) as fh:
        compo = fh.read()

    numeric, flagged = set(), {}
    for r in xml_records(compo, b"COMPO"):
        code = r.get("alim_code", "")
        cc = r.get("const_code", "")
        if code not in kept or not cc.isdigit() or int(cc) not in field_of:
            continue
        cell = (code, field_of[int(cc)])
        if ciqual_value(r.get("teneur", "")) is not None:
            numeric.add(cell)
        else:
            s = seuil(r.get("teneur", ""))
            if s is not None:
                flagged.setdefault(cell, s)
    rows = sorted((c, k, s) for (c, k), s in flagged.items() if (c, k) not in numeric)
    if len(rows) < 100:
        raise SystemExit(f"Trop peu de teneurs « traces » ou « < x » ({len(rows)}) : format à vérifier.")

    os.makedirs(os.path.dirname(a.out), exist_ok=True)
    with open(a.out, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# ANSES-CIQUAL {version} (CC BY 4.0) : teneurs « traces » (t) ou « < x » (seuil x), telles que publiées\n")
        for r in rows:
            f.write("\t".join(r) + "\n")
    print(f"{len(rows)} teneurs, dont {sum(r[2] == 't' for r in rows)} « traces » ; {os.path.getsize(a.out)} octets")


if __name__ == "__main__":
    main()
