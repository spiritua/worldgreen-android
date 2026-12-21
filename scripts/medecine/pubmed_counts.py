#!/usr/bin/env python3
"""
Compte, pour chaque espèce, les articles PubMed (NCBI E-utilities, esearch, rettype=count) qui citent
son nom scientifique dans le titre ou le résumé :

  trials : essais chez l'humain    "<nom>"[tiab] AND (clinical trial[pt] OR randomized controlled trial[pt]) AND humans[mh]
  lab    : études en laboratoire   "<nom>"[tiab] AND (plant extracts[mh] OR phytochemicals[mh] OR plant oils[mh]
                                    OR plant preparations[mh]) NOT (clinical trial[pt] OR randomized controlled trial[pt])
           (interrogé seulement si trials = 0)

Le cache (TSV : name, trials, lab, date) est complété à chaque passage, dans la limite d'un budget
de temps, en respectant la limite publique du NCBI (3 requêtes par seconde sans clé).
Ces nombres décrivent l'état de la recherche sur la PLANTE, tous usages confondus ; ils ne prouvent
aucune efficacité pour un usage donné.
"""
from __future__ import annotations

import argparse
import threading
from concurrent.futures import ThreadPoolExecutor
import csv
import json
import os
import sys
import time
import urllib.parse
import urllib.request

ESEARCH = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esearch.fcgi"
TOOL = "worldgreen_build"
TRIALS = '"{n}"[tiab] AND (clinical trial[pt] OR randomized controlled trial[pt]) AND humans[mh]'
LAB = ('"{n}"[tiab] AND (plant extracts[mh] OR phytochemicals[mh] OR plant oils[mh] OR plant preparations[mh]) '
       'NOT (clinical trial[pt] OR randomized controlled trial[pt])')
_last = [0.0]
_rate = threading.Lock()


def _slot():
    """Au plus ~2,8 requêtes par seconde au total (limite NCBI sans clé : 3/s)."""
    with _rate:
        wait = 0.36 - (time.time() - _last[0])
        if wait > 0:
            time.sleep(wait)
        _last[0] = time.time()


def count(term: str) -> int:
    for i in range(6):
        _slot()
        q = urllib.parse.urlencode({"db": "pubmed", "term": term, "rettype": "count", "retmode": "json", "tool": TOOL})
        try:
            with urllib.request.urlopen(ESEARCH + "?" + q, timeout=60) as r:
                d = json.loads(r.read().decode("utf-8"))
            res = d.get("esearchresult", {})
            if "ERROR" in res:
                raise RuntimeError(res["ERROR"])
            return int(res.get("count", "0"))
        except Exception as e:  # noqa: BLE001
            if i == 5:
                raise
            time.sleep(3 * (i + 1))
    return 0


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--species", required=True, help="un nom par ligne, par ordre de priorité")
    ap.add_argument("--cache", required=True)
    ap.add_argument("--budget-min", type=float, default=60)
    a = ap.parse_args()
    cache: dict[str, tuple] = {}
    if os.path.exists(a.cache):
        with open(a.cache, encoding="utf-8") as f:
            for r in csv.DictReader(f, delimiter="\t"):
                cache[r["name"]] = (r["trials"], r["lab"], r["date"])
    names = [l.strip() for l in open(a.species, encoding="utf-8") if l.strip()]
    todo = [n for n in names if n not in cache and "×" not in n]
    print(f"PubMed : {len(names)} espèces, {len(names) - len(todo)} déjà en cache, {len(todo)} à interroger", flush=True)
    end = time.time() + a.budget_min * 60
    day = time.strftime("%Y-%m-%d")
    done = errors = 0
    lock = threading.Lock()

    def one(n):
        nonlocal done, errors
        if time.time() > end or errors > 50:
            return
        try:
            t = count(TRIALS.format(n=n))
            lab = count(LAB.format(n=n)) if t == 0 else -1
        except Exception:  # noqa: BLE001
            with lock:
                errors += 1
            return
        with lock:
            cache[n] = (str(t), str(lab), day)
            done += 1
            if done % 500 == 0:
                print(f"  {done} espèces interrogées", flush=True)

    try:
        with ThreadPoolExecutor(max_workers=4) as ex:
            list(ex.map(one, todo))
    finally:
        tmp = a.cache + ".tmp"
        with open(tmp, "w", encoding="utf-8", newline="") as f:
            w = csv.writer(f, delimiter="\t", lineterminator="\n")
            w.writerow(["name", "trials", "lab", "date"])
            for n in sorted(cache):
                w.writerow([n, *cache[n]])
        os.replace(tmp, a.cache)
    left = len([n for n in names if n not in cache and "×" not in n])
    print(f"PubMed : {done} nouvelles espèces, {errors} erreurs, reste {left}", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
