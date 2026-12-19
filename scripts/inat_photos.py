#!/usr/bin/env python3
"""
Photos des espèces du catalogue à partir du jeu de données ouvert iNaturalist (AWS Open Data,
bucket public « inaturalist-open-data » : taxa, observations, photos, observers — fichiers TSV gzip).

Les gros fichiers (observations ≈ 14 Go, photos ≈ 21 Go compressés) sont lus EN FLUX et filtrés par
awk dans le workflow (.github/workflows/photos.yml) ; ce script fait les étapes légères :

  taxa      : WCVP (noms acceptés + synonymes) × taxa.csv.gz -> taxa_map.tsv (taxon iNat -> plant_name_id WCVP)
  select    : observations candidates -> obs_sel.tsv (≤ 10 observations par espèce, qualité « research » d'abord,
              observateurs variés)
  finalize  : photos retenues + observers.csv.gz -> inat_photos.tsv.gz
              (plant_name_id, rang, photo_id, extension, licence, auteur, qualité)

Licences gardées : CC0, CC-BY, CC-BY-SA, CC-BY-NC, CC-BY-NC-SA (pas de ND ni « tous droits réservés »).
N'utilise que la bibliothèque standard.
"""
from __future__ import annotations

import argparse
import csv
import gzip
import io
import os
import sys
import zipfile
from collections import defaultdict

csv.field_size_limit(sys.maxsize)

PLANTAE = "47126"
OPEN_LICENSES = {"CC0", "CC-BY", "CC-BY-SA", "CC-BY-NC", "CC-BY-NC-SA"}
MAX_OBS = 10        # observations gardées par espèce avant de lire photos.csv
MAX_PHOTOS = 5      # 1 principale + 4


def wcvp_rows(path: str, name: str):
    z = zipfile.ZipFile(path) if zipfile.is_zipfile(path) else None
    if z:
        member = [n for n in z.namelist() if n.split("/")[-1].lower() == name][0]
        f = io.TextIOWrapper(z.open(member), encoding="utf-8", newline="")
    else:
        f = open(os.path.join(path, name), encoding="utf-8", newline="")
    rd = csv.reader(f, delimiter="|", quoting=csv.QUOTE_NONE)
    head = [h.strip().lower() for h in next(rd)]
    idx = {h: i for i, h in enumerate(head)}
    for r in rd:
        yield {k: (r[i].strip() if i < len(r) else "") for k, i in idx.items()}


def load_wcvp_names(path: str):
    """name -> plant_name_id de l'espèce acceptée (nom accepté prioritaire sur un synonyme)."""
    accepted: dict[str, str] = {}
    syn: dict[str, set] = defaultdict(set)
    acc_ids = set()
    for r in wcvp_rows(path, "wcvp_names.csv"):
        if r.get("taxon_rank") != "Species":
            continue
        st = r.get("taxon_status")
        if st == "Accepted":
            accepted[r["taxon_name"]] = r["plant_name_id"]
            acc_ids.add(r["plant_name_id"])
        elif st == "Synonym" and r.get("accepted_plant_name_id"):
            syn[r["taxon_name"]].add(r["accepted_plant_name_id"])
    names = dict(accepted)
    for n, ids in syn.items():
        ids = ids & acc_ids
        if n not in names and len(ids) == 1:   # synonyme non ambigu seulement
            names[n] = next(iter(ids))
    return names, accepted, acc_ids


def key(name: str) -> str:
    return " ".join(name.split()).lower()


def cmd_taxa(a):
    names, accepted, _ = load_wcvp_names(a.wcvp)
    by_key = {key(n): pid for n, pid in names.items()}
    acc_keys = {key(n) for n in accepted}
    print(f"WCVP : {len(accepted)} espèces acceptées, {len(names)} noms utilisables", flush=True)
    out = []
    seen_acc = 0
    with gzip.open(a.taxa, "rt", encoding="utf-8", newline="") as f:
        rd = csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
        for r in rd:
            if r["rank"] != "species" or PLANTAE not in r["ancestry"].split("/"):
                continue
            k = key(r["name"])
            pid = by_key.get(k)
            if pid:
                out.append((r["taxon_id"], pid, r["active"]))
                seen_acc += k in acc_keys
    os.makedirs(a.work, exist_ok=True)
    with open(os.path.join(a.work, "taxa_map.tsv"), "w") as f:
        for t, pid, act in out:
            f.write(f"{t}\t{pid}\n")
    with open(os.path.join(a.work, "taxa_ids.txt"), "w") as f:
        f.write("\n".join(t for t, _, _ in out) + "\n")
    pids = {p for _, p, _ in out}
    print(f"iNaturalist : {len(out)} taxons de plantes reliés à {len(pids)} espèces WCVP "
          f"({seen_acc} par nom accepté, {len(out) - seen_acc} par synonyme)", flush=True)


def cmd_select(a):
    tmap = {}
    with open(os.path.join(a.work, "taxa_map.tsv")) as f:
        for line in f:
            t, pid = line.rstrip("\n").split("\t")
            tmap[t] = pid
    cand: dict[str, list] = defaultdict(list)
    n = 0
    with open(a.obs) as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) < 5:
                continue
            uuid, taxon, observer, observed, quality = p[:5]
            pid = tmap.get(taxon)
            if not pid:
                continue
            n += 1
            year = int(observed[:4]) if observed[:4].isdigit() else 0
            cand[pid].append((quality != "research", year < 2014, -year, uuid, observer, quality))
    with open(os.path.join(a.work, "obs_sel.tsv"), "w") as fo:
        for pid, lst in cand.items():
            lst.sort()
            chosen, per_obs = [], defaultdict(int)
            for limit in (1, 2, 99):            # observateurs variés d'abord
                for c in lst:
                    if len(chosen) >= MAX_OBS:
                        break
                    if c in chosen or per_obs[c[4]] >= limit:
                        continue
                    chosen.append(c)
                    per_obs[c[4]] += 1
            for i, c in enumerate(chosen):
                fo.write(f"{c[3]}\t{pid}\t{i}\t{c[5]}\n")
    print(f"Observations candidates : {n} ; espèces avec observation : {len(cand)}", flush=True)


def cmd_finalize(a):
    sel = {}
    with open(os.path.join(a.work, "obs_sel.tsv")) as f:
        for line in f:
            uuid, pid, rank, quality = line.rstrip("\n").split("\t")
            sel[uuid] = (pid, int(rank), quality)
    per: dict[str, list] = defaultdict(list)
    observers_needed = set()
    with open(a.photos) as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) < 9:
                continue
            photo_uuid, photo_id, obs_uuid, observer, ext, lic, w, h, pos = p[:9]
            if lic not in OPEN_LICENSES or obs_uuid not in sel or not photo_id.isdigit():
                continue
            pid, rank, quality = sel[obs_uuid]
            try:
                size = min(int(w or 0), int(h or 0))
                pos_i = int(pos or 0)
            except ValueError:
                size, pos_i = 0, 9
            per[pid].append((rank, pos_i, size < 400, int(photo_id), ext or "jpg", lic, observer, quality, obs_uuid))
    for lst in per.values():
        for x in lst:
            observers_needed.add(x[6])
    names = {}
    with gzip.open(a.observers, "rt", encoding="utf-8", newline="") as f:
        rd = csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
        for r in rd:
            if r["observer_id"] in observers_needed:
                nm = (r.get("name") or "").strip() or (r.get("login") or "").strip()
                if nm:
                    names[r["observer_id"]] = nm
    rows = 0
    with gzip.open(a.out, "wt", encoding="utf-8", compresslevel=9) as fo:
        fo.write("plant_name_id\trank\tphoto_id\text\tlicense\tauthor\tquality\n")
        for pid, lst in per.items():
            # Une photo par observation d'abord (la 1re de l'observation, assez grande), puis les autres.
            lst.sort(key=lambda x: (x[2], x[0], x[1]))
            out, used_obs = [], set()
            for x in lst:
                if x[8] not in used_obs and x[6] in names:
                    out.append(x)
                    used_obs.add(x[8])
            for x in lst:
                if len(out) >= MAX_PHOTOS:
                    break
                if x not in out and x[6] in names:
                    out.append(x)
            for r, x in enumerate(out[:MAX_PHOTOS]):
                fo.write(f"{pid}\t{r}\t{x[3]}\t{x[4]}\t{x[5]}\t{names[x[6]].replace(chr(9), ' ')}\t{x[7]}\n")
                rows += 1
    print(f"Photos iNaturalist : {rows} pour {len(per)} espèces", flush=True)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a") as f:
            f.write(f"### iNaturalist Open Data\n- espèces avec photo : {len(per)}\n- photos : {rows}\n")


def main():
    ap = argparse.ArgumentParser()
    sp = ap.add_subparsers(dest="cmd", required=True)
    t = sp.add_parser("taxa"); t.add_argument("--wcvp", required=True); t.add_argument("--taxa", required=True); t.add_argument("--work", required=True)
    s = sp.add_parser("select"); s.add_argument("--obs", required=True); s.add_argument("--work", required=True)
    f = sp.add_parser("finalize"); f.add_argument("--photos", required=True); f.add_argument("--observers", required=True)
    f.add_argument("--work", required=True); f.add_argument("--out", required=True)
    a = ap.parse_args()
    {"taxa": cmd_taxa, "select": cmd_select, "finalize": cmd_finalize}[a.cmd](a)


if __name__ == "__main__":
    main()
