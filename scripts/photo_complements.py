#!/usr/bin/env python3
"""
Photos libres complémentaires pour les espèces du catalogue SANS photo iNaturalist (Open Data).

Cascade, espèce par espèce (on ne passe à la source suivante que si la précédente n'a rien donné) :
  1. Wikidata  : image (P18) de l'élément dont le nom de taxon (P225) est le nom accepté ou un synonyme WCVP
                 (service SPARQL query.wikidata.org, par lots), auteur + licence lus sur Commons (extmetadata).
  2. Commons   : catégorie « Category:<nom scientifique> » -> meilleurs fichiers (photos d'abord ; planches
                 d'herbier et illustrations anciennes seulement s'il n'y a pas de photo, et marquées comme telles).
  3. GBIF      : images d'occurrences (api.gbif.org, mediaType=StillImage), licences CC0 / CC BY / CC BY-NC.

Ne garde QUE des fichiers avec auteur connu et licence libre vérifiée (CC0, domaine public, CC BY, CC BY-SA,
CC BY-NC pour GBIF ; jamais ND ni « tous droits réservés »).

Incrémental : résultats (y compris « rien trouvé ») gardés dans --cache (wikidata.tsv.gz, commons.tsv.gz,
gbif.tsv.gz, branche « photos-data » du dépôt) ; chaque passage reprend où le précédent s'est arrêté, dans
la limite de --budget-min minutes. N'utilise que la bibliothèque standard.
"""
from __future__ import annotations

import argparse
import concurrent.futures as cf
import csv
import gzip
import hashlib
import html
import io
import json
import os
import re
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from collections import defaultdict

csv.field_size_limit(sys.maxsize)
UA = "WorldGreen/1.0 (github.com/spiritua/worldgreen-android)"
SOURCES = ("wikidata", "commons", "gbif")
COLS = ("pid", "status", "rank", "ref", "okey", "w", "license", "author", "kind")
# kind : 0 photo, 1 planche d'herbier / spécimen, 2 illustration ancienne
MAX_PER_SOURCE = {"wikidata": 1, "commons": 3, "gbif": 3}
EXTMETA = "LicenseShortName|Artist|Credit|NonFree|Categories|UsageTerms"


def log(*a):
    print(*a, flush=True)


# ------------------------------------------------------------------------------------------ HTTP

_local = threading.local()


class _Failed(dict):
    """Échec passager (429 / 5xx / réseau) après tous les essais : vide (faux), mais distinct de « rien trouvé »."""


FAILED = _Failed()
_n429 = [0]


def http(url: str, data: dict | None = None, accept="application/json", tries=6, timeout=60):
    body = urllib.parse.urlencode(data).encode() if data else None
    delay = 5.0
    for i in range(tries):
        req = urllib.request.Request(url, data=body, headers={"User-Agent": UA, "Accept": accept})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return json.loads(r.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            if e.code in (429, 500, 502, 503, 504):
                if i == tries - 1:
                    log(f"  HTTP {e.code} persistant, abandon provisoire ({url[:80]})")
                    return FAILED
                ra = e.headers.get("Retry-After")
                wait = max(float(ra) if ra and ra.isdigit() else 0, delay)
                _n429[0] += 1
                if _n429[0] % 50 == 1:
                    log(f"  HTTP {e.code} (n° {_n429[0]}), nouvel essai dans {wait:.0f} s ({url[:80]})")
                time.sleep(min(wait, 120)); delay *= 2
                continue
            if e.code in (400, 404, 414):
                return None
            log(f"  HTTP {e.code} inattendu ({url[:80]})")
            return FAILED
        except (urllib.error.URLError, TimeoutError, ConnectionError, json.JSONDecodeError) as e:
            if i < tries - 1:
                log(f"  {type(e).__name__}, nouvel essai dans {delay:.0f} s")
                time.sleep(delay); delay *= 2
                continue
            return FAILED
    return FAILED


# ------------------------------------------------------------------------------------------ licences

PD = re.compile(r"^(public domain|pd\b|pd-|cc0|no restrictions)", re.I)
CC = re.compile(r"^cc[ -]by(-sa)?([ -]\d(\.\d)?)?([ -][a-z]{2,3})?$", re.I)
UNKNOWN_AUTHOR = re.compile(r"^(unknown|anonymous|anonyme|inconnu|not provided|see below|n/?a|-)\b", re.I)


def clean(s: str | None) -> str:
    if not s:
        return ""
    s = re.sub(r"<[^>]*>", " ", s)
    s = html.unescape(s)
    return re.sub(r"\s+", " ", s).strip()[:160]


def commons_license(meta: dict) -> tuple[str, str] | None:
    """(licence, auteur) si le fichier est libre (CC0 / domaine public / CC BY / CC BY-SA) avec auteur connu."""
    def v(k):
        return clean((meta.get(k) or {}).get("value"))
    if v("NonFree").lower() in ("true", "1", "yes"):
        return None
    lic = v("LicenseShortName")
    if not lic or "nd" in lic.lower().replace("-", " ").split() or "nc" in lic.lower().replace("-", " ").split():
        return None
    if not (PD.match(lic) or CC.match(lic)):
        return None
    author = v("Artist") or ""
    author = re.sub(r"^(author|auteur)\s*:\s*", "", author, flags=re.I)
    if not author or UNKNOWN_AUTHOR.match(author):
        return None
    return lic, author


BAD_FILE = re.compile(r"\b(map|carte|distribution|range|locator|areal|chorology)\b", re.I)
HERB = re.compile(r"herbari|specimen|holotype|isotype|lectotype|syntype|paratype|exsicc|\bherb\.|\bsheet\b", re.I)
ILLU = re.compile(r"illustrat|drawing|plate|\btab\.|tafel|lithograph|engraving|botanical magazine|"
                  r"köhler|kohler|curtis|flora (brasiliensis|danica|graeca)|icones|painting|aquarel|dessin|planche|"
                  r"flore des serres|\bvol\. ?\d+.{0,20}\bpage\b|\bpl\. ?\d+", re.I)


BARCODE = re.compile(r"\b[A-Z]{1,6}[-_]?\d{5,}\b|\(GBIF \d+\)|\bbarcode\b")


def kind_of(name: str, cats: str, author: str = "") -> int | None:
    text = f"{name} {cats} {author}"
    if BAD_FILE.search(name) or re.search(r"\bmaps?\b|distribution maps", cats, re.I):
        return None
    if HERB.search(text) or BARCODE.search(name):
        return 1
    if ILLU.search(text):
        return 2
    return 0


def commons_info(pages: list[dict]) -> dict[str, dict]:
    """Pages d'une réponse prop=imageinfo -> {titre sans « File: » : info validée}."""
    out = {}
    for p in pages:
        ii = (p.get("imageinfo") or [None])[0]
        if not ii:
            continue
        title = p.get("title", "")
        name = title.split(":", 1)[1] if ":" in title else title
        if ii.get("mime") not in ("image/jpeg", "image/png"):
            continue
        meta = ii.get("extmetadata") or {}
        ok = commons_license(meta)
        if not ok:
            continue
        k = kind_of(name, clean((meta.get("Categories") or {}).get("value")), ok[1])
        if k is None:
            continue
        w = int(ii.get("width") or 0)
        if w and w < 200:
            continue
        out[name] = dict(ref=name, w=w, license=ok[0], author=ok[1], kind=k)
    return out


# ------------------------------------------------------------------------------------------ cache

class Cache:
    def __init__(self, d: str):
        self.dir = d
        os.makedirs(d, exist_ok=True)
        self.data: dict[str, dict[str, list]] = {s: {} for s in SOURCES}
        self.lock = threading.Lock()
        for s in SOURCES:
            p = os.path.join(d, f"{s}.tsv.gz")
            if not os.path.exists(p):
                continue
            with gzip.open(p, "rt", encoding="utf-8", newline="") as f:
                for line in f:
                    r = line.rstrip("\n").split("\t")
                    if r[0] == "pid" or len(r) < 2:
                        continue
                    r += [""] * (len(COLS) - len(r))
                    lst = self.data[s].setdefault(r[0], [])
                    if r[1] == "ok":
                        lst.append(dict(zip(COLS, r)))
            log(f"  cache {s} : {len(self.data[s])} espèces déjà traitées")

    def put(self, src: str, pid: str, photos: list[dict]):
        with self.lock:
            self.data[src][pid] = photos

    def has(self, src: str, pid: str) -> bool:
        return pid in self.data[src]

    def ok(self, src: str, pid: str) -> bool:
        return bool(self.data[src].get(pid))

    def save(self):
        with self.lock:
            for s in SOURCES:
                p = os.path.join(self.dir, f"{s}.tsv.gz")
                with gzip.open(p + ".tmp", "wt", encoding="utf-8", compresslevel=9) as f:
                    f.write("\t".join(COLS) + "\n")
                    for pid in sorted(self.data[s], key=lambda x: int(x) if x.isdigit() else 0):
                        lst = self.data[s][pid]
                        if not lst:
                            f.write(f"{pid}\tnone\n")
                        for i, ph in enumerate(lst):
                            ph = dict(ph, pid=pid, status="ok", rank=str(i))
                            f.write("\t".join(str(ph.get(c, "")).replace("\t", " ").replace("\n", " ") for c in COLS) + "\n")
                os.replace(p + ".tmp", p)


# ------------------------------------------------------------------------------------------ WCVP

def load_species(path: str):
    z = zipfile.ZipFile(path) if zipfile.is_zipfile(path) else None

    def rows(name):
        if z:
            m = [n for n in z.namelist() if n.split("/")[-1].lower() == name][0]
            f = io.TextIOWrapper(z.open(m), encoding="utf-8", newline="")
        else:
            f = open(os.path.join(path, name), encoding="utf-8", newline="")
        rd = csv.reader(f, delimiter="|", quoting=csv.QUOTE_NONE)
        head = [h.strip().lower() for h in next(rd)]
        idx = {h: i for i, h in enumerate(head)}
        for r in rd:
            yield {k: (r[i].strip() if i < len(r) else "") for k, i in idx.items()}

    species, syn = {}, defaultdict(list)
    for r in rows("wcvp_names.csv"):
        if r.get("taxon_rank") != "Species":
            continue
        if r.get("taxon_status") == "Accepted":
            species[r["plant_name_id"]] = r["taxon_name"]
        elif r.get("taxon_status") == "Synonym" and r.get("accepted_plant_name_id"):
            syn[r["accepted_plant_name_id"]].append(r["taxon_name"])
    accepted_names = set(species.values())
    syns = {pid: [s for s in sorted(set(syn.get(pid, []))) if s not in accepted_names][:4] for pid in species}
    return species, syns


# ------------------------------------------------------------------------------------------ sources

class Runner:
    def __init__(self, a, species, syns, cache: Cache, deadline: float):
        self.a, self.species, self.syns, self.cache, self.deadline = a, species, syns, cache, deadline
        self.last_save = time.time()

    def time_left(self) -> float:
        return self.deadline - time.time()

    def checkpoint(self, force=False):
        if force or time.time() - self.last_save > 300:
            self.cache.save()
            self.last_save = time.time()

    # ---- 1. Wikidata P18
    def wikidata(self, todo: list[str]):
        pending = [p for p in todo if not self.cache.has("wikidata", p)]
        log(f"Wikidata : {len(pending)} espèces à traiter")
        B = 150
        for i in range(0, len(pending), B):
            if self.time_left() < 120:
                log("  budget atteint (Wikidata)"); return
            batch = pending[i:i + B]
            name_to_pid = {}
            for pid in batch:
                name_to_pid.setdefault(self.species[pid], pid)
            for pid in batch:
                for s in self.syns.get(pid, []):
                    name_to_pid.setdefault(s, pid)
            values = " ".join(json.dumps(n, ensure_ascii=False) for n in name_to_pid)
            q = f"SELECT ?name ?img WHERE {{ VALUES ?name {{ {values} }} ?item wdt:P225 ?name ; wdt:P18 ?img . }}"
            res = http("https://query.wikidata.org/sparql", {"query": q, "format": "json"},
                       accept="application/sparql-results+json")
            if not res:
                log("  requête SPARQL refusée ou en échec, lot ignoré pour ce passage"); time.sleep(5); continue
            files: dict[str, list[str]] = defaultdict(list)   # pid -> fichiers (nom accepté d'abord)
            for b in res.get("results", {}).get("bindings", []):
                name = b["name"]["value"]; img = b["img"]["value"]
                fname = urllib.parse.unquote(img.rsplit("/", 1)[-1]).replace("_", " ")
                pid = name_to_pid.get(name)
                if pid:
                    if name == self.species[pid]:
                        files[pid].insert(0, fname)
                    else:
                        files[pid].append(fname)
            info = self.commons_files({f for lst in files.values() for f in lst})
            for pid in batch:
                good = [info[f] for f in files.get(pid, []) if f in info]
                good.sort(key=lambda x: x["kind"] != 0)
                self.cache.put("wikidata", pid, good[:MAX_PER_SOURCE["wikidata"]])
            time.sleep(1.0)
            if (i // B) % 20 == 0:
                log(f"  Wikidata : {i + len(batch)}/{len(pending)}")
            self.checkpoint()

    def commons_files(self, files: set[str]) -> dict[str, dict]:
        out = {}
        lst = sorted(files)
        for i in range(0, len(lst), 50):
            titles = "|".join("File:" + f for f in lst[i:i + 50])
            res = http("https://commons.wikimedia.org/w/api.php", {
                "action": "query", "format": "json", "formatversion": "2", "prop": "imageinfo",
                "iiprop": "url|size|mime|extmetadata", "iiextmetadatafilter": EXTMETA, "titles": titles,
                "maxlag": "5"})
            if not res:
                continue
            q = res.get("query", {})
            norm = {n["to"]: n["from"] for n in q.get("normalized", [])}
            for name, inf in commons_info(q.get("pages", [])).items():
                orig = norm.get("File:" + name, "File:" + name).split(":", 1)[1]
                out[orig] = inf
                out[name] = inf
            time.sleep(0.2)
        return out

    # ---- 2. Catégorie Commons
    def commons(self, todo: list[str]):
        pending = [p for p in todo if not self.cache.ok("wikidata", p) and self.cache.has("wikidata", p)
                   and not self.cache.has("commons", p)]
        log(f"Commons (catégories) : {len(pending)} espèces à traiter")
        for i in range(0, len(pending), 50):
            if self.time_left() < 120:
                log("  budget atteint (Commons)"); return
            batch = pending[i:i + 50]
            res = http("https://commons.wikimedia.org/w/api.php", {
                "action": "query", "format": "json", "formatversion": "2", "prop": "categoryinfo",
                "titles": "|".join("Category:" + self.species[p] for p in batch), "maxlag": "5"})
            if not res:
                continue
            q = res.get("query", {})
            norm = {n["to"]: n["from"] for n in q.get("normalized", [])}
            has_files = set()
            for p in q.get("pages", []):
                if (p.get("categoryinfo") or {}).get("files", 0) > 0:
                    has_files.add(norm.get(p["title"], p["title"]).split(":", 1)[1])
            by_name = {self.species[p]: p for p in batch}
            for p in batch:
                if self.species[p] not in has_files:
                    self.cache.put("commons", p, [])

            def one(pid):
                r = http("https://commons.wikimedia.org/w/api.php", {
                    "action": "query", "format": "json", "formatversion": "2", "generator": "categorymembers",
                    "gcmtitle": "Category:" + self.species[pid], "gcmtype": "file", "gcmlimit": "20",
                    "prop": "imageinfo", "iiprop": "url|size|mime|extmetadata", "iiextmetadatafilter": EXTMETA,
                    "maxlag": "5"})
                if r is FAILED:
                    return
                pages = (r or {}).get("query", {}).get("pages", [])
                cands = list(commons_info(pages).values())
                photos = [c for c in cands if c["kind"] == 0]
                if not photos:   # dernier recours : illustration ancienne, puis planche d'herbier (marquées)
                    photos = sorted(cands, key=lambda c: (c["kind"] != 2, -c["w"]))
                else:
                    photos.sort(key=lambda c: -min(c["w"], 2000))
                self.cache.put("commons", pid, photos[:MAX_PER_SOURCE["commons"]])
                time.sleep(0.3)

            with cf.ThreadPoolExecutor(3) as ex:
                list(ex.map(one, [by_name[n] for n in has_files if n in by_name]))
            if (i // 50) % 40 == 0:
                log(f"  Commons : {i + len(batch)}/{len(pending)}")
            self.checkpoint()

    # ---- 3. GBIF
    @staticmethod
    def gbif_license(s: str) -> str | None:
        s = (s or "").lower().replace("_", "-")
        if "nd" in re.split(r"[-/ ]", s):
            return None
        if "zero" in s or "cc0" in s or "publicdomain" in s:
            return "CC0"
        if "by-nc" in s and "sa" not in re.split(r"[-/ ]", s):
            return "CC BY-NC"
        if re.search(r"licenses/by/|cc-by-4|cc-by$|^cc by( 4\.0)?$", s):
            return "CC BY"
        return None

    def gbif_cands(self, results: list, names: set[str], key: int | None = None) -> list[dict]:
        cands = []
        for o in results:
            if key is not None:
                if o.get("speciesKey") != key and o.get("taxonKey") != key:
                    continue
            else:
                sp = o.get("species") or ""
                sci = o.get("scientificName") or ""
                if sp not in names and not any(sci.startswith(n + " ") or sci == n for n in names):
                    continue
            basis = o.get("basisOfRecord") or ""
            kind = 1 if basis in ("PRESERVED_SPECIMEN", "MATERIAL_SAMPLE", "FOSSIL_SPECIMEN") else 0
            for m in o.get("media") or []:
                if m.get("type") != "StillImage" or not m.get("identifier"):
                    continue
                fmt = (m.get("format") or "").lower()
                if fmt and not fmt.startswith("image/jp") and fmt != "image/png":
                    continue
                lic = self.gbif_license(m.get("license") or o.get("license") or "")
                author = clean(m.get("creator") or m.get("rightsHolder") or o.get("recordedBy") or o.get("rightsHolder"))
                if not lic or not author or UNKNOWN_AUTHOR.match(author):
                    continue
                cands.append(dict(ref=hashlib.md5(m["identifier"].encode("utf-8")).hexdigest(), okey=str(o["key"]),
                                  w="", license=lic, author=author, kind=kind))
                break   # une image par occurrence
        cands.sort(key=lambda c: c["kind"])
        if any(c["kind"] == 0 for c in cands):
            cands = [c for c in cands if c["kind"] == 0]
        seen, out = set(), []
        for c in cands:            # auteurs variés
            if c["author"] in seen and len(cands) > 3:
                continue
            seen.add(c["author"]); out.append(c)
        return out[:MAX_PER_SOURCE["gbif"]]

    def gbif_keys(self, pending: list[str]) -> dict[str, int]:
        """Clé d'espèce du GBIF Backbone (fichier filtré --gbif-backbone) par plant_name_id, si sans ambiguïté."""
        path = self.a.gbif_backbone
        if not path or not os.path.exists(path):
            return {}
        acc, syn = {}, defaultdict(set)
        with open(path, encoding="utf-8") as f:
            for line in f:
                p = line.rstrip("\n").split("\t")
                if len(p) < 4 or not p[1].isdigit():
                    continue
                name, tid, is_syn, sp_key = p[:4]
                if is_syn == "f":
                    acc.setdefault(name, int(tid))
                elif sp_key.isdigit():
                    syn[name].add(int(sp_key))
        keys = {}
        for pid in pending:
            k = acc.get(self.species[pid])
            if k is None:
                ks = syn.get(self.species[pid], set())
                k = next(iter(ks)) if len(ks) == 1 else None
            if k is not None:
                keys[pid] = k
        count = defaultdict(int)
        for k in keys.values():
            count[k] += 1
        keys = {p: k for p, k in keys.items() if count[k] == 1}
        log(f"  GBIF Backbone : clé trouvée pour {len(keys)}/{len(pending)} espèces")
        return keys

    def gbif(self, todo: list[str]):
        """Requêtes groupées par clé de taxon GBIF (50 taxonKey par requête, paramètre répétable = OU, 300 résultats).
        Si tous les résultats tiennent dans la page, chaque espèce du lot est réglée d'un coup ; sinon les espèces
        absentes de la page sont reprises une par une. Sans clé : recherche par nom, une par une."""
        pending = [p for p in todo if self.cache.has("commons", p) and not self.cache.ok("commons", p)
                   and not self.cache.ok("wikidata", p) and not self.cache.has("gbif", p)]
        log(f"GBIF : {len(pending)} espèces à traiter")
        url = "https://api.gbif.org/v1/occurrence/search?"
        keys = self.gbif_keys(pending)

        def names_of(pid):
            return {self.species[pid], *self.syns.get(pid, [])}

        def one(pid):
            if self.time_left() < 120:
                return
            k = keys.get(pid)
            q = {"taxonKey": k} if k else {"scientificName": self.species[pid]}
            r = http(url + urllib.parse.urlencode(dict(q, mediaType="StillImage", limit=30)))
            if r is FAILED:
                return
            self.cache.put("gbif", pid, self.gbif_cands((r or {}).get("results", []), names_of(pid), k))
            time.sleep(0.2)

        def batch(pids):
            if self.time_left() < 120:
                return
            if len(pids) == 1 or pids[0] not in keys:
                for p in pids:
                    one(p)
                return
            q = [("taxonKey", keys[p]) for p in pids] + [("mediaType", "StillImage"), ("limit", 300)]
            r = http(url + urllib.parse.urlencode(q))
            if r is FAILED:
                return
            if r is None:
                for p in pids:
                    one(p)
                return
            results = r.get("results", [])
            complete = bool(r.get("endOfRecords")) or r.get("count", 0) <= len(results)
            rest = []
            for p in pids:
                c = self.gbif_cands(results, names_of(p), keys[p])
                if c or complete:
                    self.cache.put("gbif", p, c)
                else:
                    rest.append(p)
            time.sleep(0.3)
            # Page saturée par des espèces très photographiées : on redemande les autres en deux moitiés.
            if len(rest) > 3:
                h = len(rest) // 2
                batch(rest[:h]); batch(rest[h:])
            else:
                for p in rest:
                    one(p)

        with_key = [p for p in pending if p in keys]
        groups = [with_key[i:i + 50] for i in range(0, len(with_key), 50)]
        groups += [[p] for p in pending if p not in keys]
        for k in range(0, len(groups), 24):
            if self.time_left() < 120:
                log("  budget atteint (GBIF)"); return
            with cf.ThreadPoolExecutor(3) as ex:
                list(ex.map(batch, groups[k:k + 24]))
            if (k // 24) % 10 == 0:
                done = sum(1 for p in pending if self.cache.has("gbif", p))
                log(f"  GBIF : {done}/{len(pending)}")
            self.checkpoint()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--wcvp", required=True)
    ap.add_argument("--inat", help="inat_photos.tsv.gz (espèces déjà couvertes)")
    ap.add_argument("--cache", required=True)
    ap.add_argument("--budget-min", type=float, default=200)
    ap.add_argument("--status", help="fichier key=value écrit à la fin (reste à faire)")
    ap.add_argument("--gbif-backbone", help="TSV filtré du GBIF Backbone : nom canonique, id, synonyme (t/f), clé espèce")
    ap.add_argument("--sample", type=int, default=0, help="test : ne traiter qu'un échantillon de N espèces")
    a = ap.parse_args()
    deadline = time.time() + a.budget_min * 60
    species, syns = load_species(a.wcvp)
    inat = set()
    if a.inat and os.path.exists(a.inat):
        with gzip.open(a.inat, "rt", encoding="utf-8") as f:
            next(f, None)
            inat = {line.split("\t", 1)[0] for line in f}
    todo = sorted((p for p in species if p not in inat), key=lambda p: species[p])
    if a.sample:
        step = max(1, len(todo) // a.sample)
        todo = todo[::step][:a.sample]
    log(f"{len(species)} espèces, {len(inat)} avec photo iNaturalist, {len(todo)} à compléter")
    cache = Cache(a.cache)
    r = Runner(a, species, syns, cache, deadline)
    try:
        r.wikidata(todo)
        r.commons(todo)
        r.gbif(todo)
    finally:
        cache.save()
    cov = {s: sum(1 for p in todo if cache.ok(s, p)) for s in SOURCES}
    first = {"wikidata": 0, "commons": 0, "gbif": 0}
    remaining, none = 0, 0
    for p in todo:
        src = next((s for s in SOURCES if cache.ok(s, p)), None)
        if src:
            first[src] += 1
        elif all(cache.has(s, p) for s in SOURCES):
            none += 1
        else:
            remaining += 1
    lines = [f"species={len(species)}", f"inat={len(inat)}", f"wikidata={first['wikidata']}",
             f"commons={first['commons']}", f"gbif={first['gbif']}", f"without_photo={none}", f"remaining={remaining}"]
    log("Bilan : " + ", ".join(lines))
    if a.status:
        with open(a.status, "w") as f:
            f.write("\n".join(lines) + "\n")
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a") as f:
            f.write("### Photos complémentaires\n" + "\n".join(f"- {x}" for x in lines) + "\n")


if __name__ == "__main__":
    main()
