#!/usr/bin/env python3
"""
Télécharge les monographies finales de l'Union européenne (EMA / HMPC) des plantes médicinales.

Entrée : le tableau officiel de l'EMA « medicines-output-herbal_medicines-report_en.xlsx »
(https://www.ema.europa.eu/en/medicines/download-medicine-data). Réutilisation autorisée,
y compris commerciale, à condition de citer l'EMA comme source (mentions légales de l'EMA).

Pour chaque substance « F: Assessment finalised » dont le résultat est une monographie de l'UE,
la page de la substance est lue pour trouver le PDF « final European Union herbal monograph »
(version en vigueur : ni « draft », ni « superseded »), qui est téléchargé puis converti en texte
(pdftotext). Sortie : <out>/index.tsv + un fichier texte par substance.

Aucune donnée n'est rédigée ici : tout le texte provient des PDF de l'EMA.
"""
from __future__ import annotations

import argparse
import csv
import html
import json
import os
import re
import subprocess
import sys
import time
import urllib.request

UA = "WorldGreenBuild/1.0 (open-data build script; non-commercial research use of public documents)"
BASE = "https://www.ema.europa.eu"


def get(url: str, binary: bool = False, tries: int = 4):
    last = None
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=90) as r:
                data = r.read()
                return data if binary else data.decode("utf-8", "replace")
        except Exception as e:  # noqa: BLE001
            last = e
            time.sleep(4 * (i + 1))
    raise RuntimeError(f"{url}: {last}")


def rows(xlsx: str):
    import openpyxl
    wb = openpyxl.load_workbook(xlsx, read_only=True)
    ws = wb.worksheets[0]
    header = None
    for row in ws.iter_rows(values_only=True):
        cells = ["" if v is None else str(v).strip() for v in row]
        if header is None:
            if "Latin name" in cells and "Botanical name" in cells:
                header = cells
            continue
        if not any(cells):
            continue
        yield dict(zip(header, cells))


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--xlsx", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--delay", type=float, default=1.0)
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    out_rows = []
    n_ok = n_skip = n_fail = 0
    for r in rows(a.xlsx):
        status = r.get("Status", "")
        outcome = r.get("Outcome of European assessment", "")
        url = r.get("Herbal medicine URL", "")
        if not status.startswith("F") or "monograph" not in outcome.lower() or not url.startswith(BASE):
            n_skip += 1
            continue
        slug = url.rstrip("/").rsplit("/", 1)[-1]
        meta_path = os.path.join(a.out, slug + ".meta.json")
        if os.path.exists(meta_path) and os.path.exists(os.path.join(a.out, slug + ".txt")):
            meta = json.load(open(meta_path, encoding="utf-8"))
            if meta.get("updated") == r.get("Last updated date", ""):
                out_rows.append(meta)   # cache : monographie inchangée depuis le dernier passage
                n_ok += 1
                continue
        try:
            page = get(url)
            links = re.findall(r'href="([^"]*/documents/herbal-monograph/[^"]+\.pdf)"', page)
            links = [html.unescape(l) for l in links]
            links = [l if l.startswith("http") else BASE + l for l in links]
            ok = [l for l in links if "draft" not in l.lower() and "superseded" not in l.lower()]
            final = [l for l in ok if "/final-" in l] or ok
            if not final:
                print(f"  pas de monographie finale : {slug}", flush=True)
                n_fail += 1
                continue
            pdf_url = final[0]
            pdf = get(pdf_url, binary=True)
            pdf_path = os.path.join(a.out, slug + ".pdf")
            with open(pdf_path, "wb") as f:
                f.write(pdf)
            txt_path = os.path.join(a.out, slug + ".txt")
            subprocess.run(["pdftotext", "-enc", "UTF-8", pdf_path, txt_path], check=True)
            os.remove(pdf_path)
            m = re.search(r"EMA/HMPC/\d+/\d{4}", open(txt_path, encoding="utf-8", errors="replace").read())
            meta = {
                "slug": slug,
                "latin": r.get("Latin name", ""),
                "common_en": r.get("English common name", ""),
                "botanical": r.get("Botanical name", ""),
                "combination": r.get("Combination", ""),
                "areas": r.get("Therapeutic area", ""),
                "page_url": url,
                "pdf_url": pdf_url,
                "doc_ref": m.group(0) if m else "",
                "updated": r.get("Last updated date", ""),
            }
            json.dump(meta, open(meta_path, "w", encoding="utf-8"))
            out_rows.append(meta)
            n_ok += 1
        except Exception as e:  # noqa: BLE001
            print(f"  échec {slug}: {e}", flush=True)
            n_fail += 1
        time.sleep(a.delay)
    with open(os.path.join(a.out, "index.tsv"), "w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(out_rows[0].keys()) if out_rows else ["slug"], delimiter="\t")
        w.writeheader()
        w.writerows(out_rows)
    print(f"EMA : {n_ok} monographies, {n_skip} ignorées (non finalisées / pas de monographie), {n_fail} échecs", flush=True)
    return 0 if n_ok > 0 else 1


if __name__ == "__main__":
    sys.exit(main())
