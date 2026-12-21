#!/usr/bin/env python3
"""Enrichissement PubChem (PUG-REST) des composés du pilier « Chimie ».

1. Composés du Dr Duke (FARMACY_NEW.csv) : recherche du CID par n° CAS puis par nom (tel quel, puis avec
   les traits d'union entre mots remplacés par des espaces : « OLEIC-ACID » -> « OLEIC ACID »).
2. Tous les CID connus (Duke + LOTUS) : propriétés par lots de 500 (Title, formule, masse, SMILES, InChIKey).

Requêtes polies (au plus ~4,5 par seconde, pause sur « ServerBusy »), cache incrémental JSONL (une ligne par
clé, la dernière l'emporte) pour reprendre là où un passage précédent s'est arrêté. Budget de temps borné.
Aucune donnée n'est déduite : un nom sans résultat PubChem reste sans CID.
"""
import argparse
import csv
import gzip
import io
import json
import re
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
import urllib.error
import urllib.parse
import urllib.request
import zipfile

BASE = "https://pubchem.ncbi.nlm.nih.gov/rest/pug"
UA = "WorldGreen-chimie/1.0 (open data build; GitHub Actions)"
MIN_GAP = 0.23  # s entre deux requêtes (<= 5 req/s)
PROPS = "Title,MolecularFormula,MolecularWeight,SMILES,InChIKey"

csv.field_size_limit(10**8)
_last = 0.0
_gate = threading.Lock()


def _wait():
    """Porte de débit partagée par les fils : au plus une requête toutes les MIN_GAP secondes."""
    global _last
    with _gate:
        d = time.monotonic() - _last
        if d < MIN_GAP:
            time.sleep(MIN_GAP - d)
        _last = time.monotonic()


def http(url, data=None, tries=6):
    """Renvoie (statut, corps). 404 = introuvable (normal). Réessaie sur 5xx / ServerBusy / réseau."""
    delay = 2.0
    for i in range(tries):
        _wait()
        req = urllib.request.Request(url, data=data, headers={"User-Agent": UA})
        if data is not None:
            req.add_header("Content-Type", "application/x-www-form-urlencoded")
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                return r.status, r.read()
        except urllib.error.HTTPError as e:
            body = e.read() or b""
            if e.code in (400, 404):
                return e.code, body
            if e.code in (429, 500, 502, 503, 504):
                time.sleep(delay); delay = min(delay * 2, 60); continue
            return e.code, body
        except Exception:  # réseau
            time.sleep(delay); delay = min(delay * 2, 60)
    return 0, b""


def load_cache(path):
    cache = {}
    try:
        with open(path, encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if line:
                    o = json.loads(line)
                    cache[o["k"]] = o
    except FileNotFoundError:
        pass
    return cache


def cas_fmt(v):
    v = re.sub(r"\D", "", v or "")
    if len(v) < 5:
        return None
    return f"{v[:-3]}-{v[-3:-1]}-{v[-1]}"


# Entrées Duke qui ne désignent pas une molécule précise (fractions, groupes, mélanges, pluriels de classes) :
# pas de recherche PubChem (le nom seul pourrait renvoyer une molécule sans rapport).
NOT_A_COMPOUND = {
    "FAT", "PROTEIN", "EO", "ASH", "CARBOHYDRATES", "FIBER", "TANNIN", "KILOCALORIES", "STARCH", "RESIN", "PECTIN",
    "MUCILAGE", "GUM", "OIL", "WAX", "LIGNIN", "CELLULOSE", "HEMICELLULOSE", "CALORIES", "KJ", "ENERGY", "SUGAR",
    "SUGARS", "DIETARY-FIBER", "NFE", "N", "TOTAL-NITROGEN", "BITTER-PRINCIPLE", "ESSENTIAL-OIL", "FIXED-OIL", "LATEX",
    "SAPONIN", "FLAVONOID", "ALKALOID", "GLYCOSIDE", "VOLATILE-OIL", "PENTOSANS", "PHYTOSTEROLS", "ALKALOIDS",
}
PLURAL_CLASS = re.compile(r"(OIDS|INS|ATES|IDES|OLS|ENES|ANS|ONES|ICS|ERS|ALS|ACIDS|ITES)$")


def is_lookup_candidate(name):
    n = name.strip().upper()
    return n not in NOT_A_COMPOUND and not PLURAL_CLASS.search(n) and len(n) > 2


def name_variants(name):
    out = [name]
    v2 = re.sub(r"(?<=[A-Za-z]{3})-(?=[A-Za-z]{3})", " ", name)
    if v2 != name:
        out.append(v2)
    return out


def duke_chems(zip_path):
    z = zipfile.ZipFile(zip_path)
    def rows(n):
        return csv.DictReader(io.TextIOWrapper(z.open(n), encoding="latin-1"))
    cas = {}
    for r in rows("CHEMICALS.csv"):
        if r["CASNUM"].strip():
            cas[r["CHEM"]] = r["CASNUM"].strip()
    chems = {}
    freq = {}
    for r in rows("FARMACY_NEW.csv"):
        c = r["CHEM"].strip()
        if c:
            chems.setdefault(c, cas.get(c))
            freq[c] = freq.get(c, 0) + 1
    # Les composés les plus cités d'abord (utile si le budget de temps est atteint).
    return dict(sorted(chems.items(), key=lambda kv: (-freq[kv[0]], kv[0])))


def lotus_cids(path):
    s = set()
    with gzip.open(path, "rt", encoding="utf-8") as f:
        for r in csv.DictReader(f):
            c = r["structure_cid"].strip()
            if c.isdigit():
                s.add(int(c))
    return s


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--duke", required=True)
    ap.add_argument("--lotus", required=True)
    ap.add_argument("--cache", required=True)
    ap.add_argument("--budget-min", type=float, default=280)
    ap.add_argument("--status", help="fichier où écrire « left=N » (éléments restants)")
    a = ap.parse_args()
    t_end = time.monotonic() + a.budget_min * 60
    cache = load_cache(a.cache)
    out = open(a.cache, "a", encoding="utf-8")

    def put(o):
        cache[o["k"]] = o
        out.write(json.dumps(o, ensure_ascii=False, separators=(",", ":")) + "\n")

    chems = duke_chems(a.duke)
    todo = [c for c in chems if f"duke:{c}" not in cache and is_lookup_candidate(c)]
    print(f"Duke : {len(chems)} composés, {len(todo)} à chercher", flush=True)
    lock = threading.Lock()
    done = [0]

    def lookup(c):
        if time.monotonic() > t_end:
            return
        tries = []
        cas = cas_fmt(chems[c])
        if cas:
            tries.append(("cas", cas))
        tries += [("name" if i == 0 else "name2", v) for i, v in enumerate(name_variants(c))]
        res = {"k": f"duke:{c}", "cid": None}
        failed = False
        for via, q in tries:
            st, body = http(f"{BASE}/compound/name/{urllib.parse.quote(q, safe='')}/cids/JSON")
            if st == 200:
                try:
                    cids = json.loads(body)["IdentifierList"]["CID"]
                except Exception:
                    cids = []
                if cids and cids[0]:
                    res.update(cid=int(cids[0]), via=via, q=q)
                    break
            elif st not in (400, 404):
                failed = True  # erreur serveur persistante : pas de mise en cache, on réessaiera
        if failed and res["cid"] is None:
            return
        with lock:
            put(res)
            done[0] += 1
            if done[0] % 500 == 0:
                out.flush()
                print(f"  {done[0]}/{len(todo)} noms", flush=True)

    with ThreadPoolExecutor(max_workers=4) as ex:
        list(ex.map(lookup, todo))
    if time.monotonic() > t_end:
        print("Budget de temps atteint (noms)", flush=True)
    out.flush()

    cids = {o["cid"] for k, o in cache.items() if k.startswith("duke:") and o.get("cid")}
    cids |= lotus_cids(a.lotus)
    todo = sorted(c for c in cids if f"cid:{c}" not in cache)
    print(f"CID : {len(cids)} au total, {len(todo)} à décrire", flush=True)
    for i in range(0, len(todo), 500):
        if time.monotonic() > t_end:
            print("Budget de temps atteint (propriétés)", flush=True)
            break
        chunk = todo[i:i + 500]
        st, body = http(f"{BASE}/compound/cid/property/{PROPS}/JSON",
                        data=urllib.parse.urlencode({"cid": ",".join(map(str, chunk))}).encode())
        if st != 200:
            print(f"  lot {i}: statut {st}", flush=True)
            continue
        got = set()
        for p in json.loads(body).get("PropertyTable", {}).get("Properties", []):
            cid = int(p["CID"])
            got.add(cid)
            mw = p.get("MolecularWeight")
            put({"k": f"cid:{cid}", "t": p.get("Title"), "f": p.get("MolecularFormula"),
                 "w": float(mw) if mw not in (None, "") else None,
                 "s": p.get("SMILES") or p.get("IsomericSMILES") or p.get("CanonicalSMILES"), "ik": p.get("InChIKey")})
        for cid in chunk:
            if cid not in got:
                put({"k": f"cid:{cid}", "missing": True})
        if (i // 500) % 20 == 0:
            out.flush()
            print(f"  {i + len(chunk)}/{len(todo)} CID", flush=True)
    out.close()
    left_n = sum(1 for c in chems if f"duke:{c}" not in cache and is_lookup_candidate(c))
    left_c = sum(1 for c in cids if f"cid:{c}" not in cache)
    print(f"Reste : {left_n} noms, {left_c} CID", flush=True)
    if a.status:
        with open(a.status, "w") as f:
            f.write(f"left={left_n + left_c}\n")


if __name__ == "__main__":
    sys.exit(main())
