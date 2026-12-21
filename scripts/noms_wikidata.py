"""
Noms vernaculaires Wikidata (CC0) des espèces du catalogue WorldGreen, par lots polis sur le
service SPARQL officiel (query.wikidata.org).

Pour chaque nom scientifique (P225 « nom scientifique du taxon ») on récupère :
  - P1843 « nom commun du taxon » (texte monolingue : nom + langue)   -> type 1
  - le libellé de l'élément dans chaque langue                          -> type 2
  - les alias de l'élément dans chaque langue                           -> type 3
Le filtrage (noms latins, doublons…) est fait ensuite par build_noms.py.

Entrée : fichier texte, un nom scientifique par ligne.
Sortie : TSV texte (ajout ligne à ligne, sûr en cas de coupure) : sci \t qid \t type \t langue \t nom ; reprise possible (lots déjà faits ignorés).

Usage : python3 scripts/noms_wikidata.py --names names.txt --out wd.tsv [--batch 250] [--workers 2]
Bibliothèque standard uniquement.
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed

ENDPOINT = "https://query.wikidata.org/sparql"
UA = "WorldGreenBuild/1.0 (open-data build of a plant app; https://github.com/spiritua/worldgreen-android)"

QUERY = """SELECT ?name ?item ?p ?cn WHERE {
  VALUES ?name { %s }
  ?item wdt:P225 ?name .
  { ?item wdt:P1843 ?cn . BIND(1 AS ?p) }
  UNION { ?item rdfs:label ?cn . BIND(2 AS ?p) }
  UNION { ?item skos:altLabel ?cn . BIND(3 AS ?p) }
}"""


def lit(s: str) -> str:
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'


def run_query(names: list[str], tries: int = 7) -> list[tuple]:
    q = QUERY % " ".join(lit(n) for n in names)
    data = urllib.parse.urlencode({"query": q, "format": "json"}).encode()
    delay = 5.0
    for t in range(tries):
        req = urllib.request.Request(ENDPOINT, data=data, headers={
            "User-Agent": UA, "Accept": "application/sparql-results+json",
            "Content-Type": "application/x-www-form-urlencoded"})
        try:
            with urllib.request.urlopen(req, timeout=180) as r:
                js = json.load(r)
            out = []
            for b in js["results"]["bindings"]:
                cn = b.get("cn", {})
                lang = cn.get("xml:lang", "")
                val = cn.get("value", "").replace("\t", " ").replace("\n", " ").strip()
                if not val or not lang:
                    continue
                qid = b["item"]["value"].rsplit("/", 1)[-1]
                out.append((b["name"]["value"], qid, b["p"]["value"], lang, val))
            return out
        except urllib.error.HTTPError as e:
            ra = e.headers.get("Retry-After") if e.headers else None
            wait = float(ra) if ra and ra.isdigit() else delay
            print(f"  HTTP {e.code} ({len(names)} noms), nouvel essai dans {wait:.0f} s", flush=True)
            time.sleep(wait)
            delay = min(delay * 2, 120)
            if e.code == 400 or (e.code in (500, 502, 504) and len(names) > 20 and t >= 2):
                # Requête trop lourde : moitié par moitié.
                h = len(names) // 2
                return run_query(names[:h]) + run_query(names[h:])
        except Exception as e:  # coupure réseau, délai dépassé
            print(f"  erreur {e!r} ({len(names)} noms), nouvel essai dans {delay:.0f} s", flush=True)
            time.sleep(delay)
            delay = min(delay * 2, 120)
            if t >= 2 and len(names) > 20:
                h = len(names) // 2
                return run_query(names[:h]) + run_query(names[h:])
    raise RuntimeError(f"échec définitif sur un lot de {len(names)} noms")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--names", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--batch", type=int, default=250)
    ap.add_argument("--workers", type=int, default=2)
    ap.add_argument("--max-minutes", type=float, default=200)
    args = ap.parse_args()

    names = [l.strip() for l in open(args.names, encoding="utf-8") if l.strip()]
    batches = [names[i:i + args.batch] for i in range(0, len(names), args.batch)]
    done_path = args.out + ".done"
    done = set()
    if os.path.exists(done_path):
        done = {int(x) for x in open(done_path) if x.strip().isdigit()}
    todo = [i for i in range(len(batches)) if i not in done]
    print(f"{len(names)} noms, {len(batches)} lots, {len(todo)} à faire", flush=True)
    lock = threading.Lock()
    t0 = time.time()
    rows = 0
    with open(args.out, "a", encoding="utf-8") as out, open(done_path, "a") as dn, \
            ThreadPoolExecutor(args.workers) as ex:
        futs = {}
        it = iter(todo)

        def submit_next():
            i = next(it, None)
            if i is not None and (time.time() - t0) / 60 < args.max_minutes:
                futs[ex.submit(run_query, batches[i])] = i

        for _ in range(args.workers * 2):
            submit_next()
        n = 0
        while futs:
            for f in as_completed(list(futs)):
                i = futs.pop(f)
                res = f.result()
                with lock:
                    for r in res:
                        out.write("\t".join(r) + "\n")
                    rows += len(res)
                    out.flush()
                    dn.write(f"{i}\n")
                    dn.flush()
                n += 1
                if n % 50 == 0:
                    el = time.time() - t0
                    print(f"  {n}/{len(todo)} lots, {rows} lignes, {el / 60:.1f} min", flush=True)
                time.sleep(0.3)  # politesse
                submit_next()
                break
    left = len(batches) - len({int(x) for x in open(done_path) if x.strip().isdigit()})
    print(f"Terminé : {rows} lignes ajoutées, {left} lots restants", flush=True)
    return 0 if left == 0 else 3


if __name__ == "__main__":
    sys.exit(main())
