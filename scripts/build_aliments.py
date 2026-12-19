#!/usr/bin/env python3
"""
Construit le catalogue complet des aliments végétaux de WorldGreen à partir de tables de composition ouvertes :

- USDA FoodData Central — SR Legacy (2018-04) et Foundation Foods (dernière version), domaine public (CC0 1.0) ;
- ANSES-CIQUAL 2020 (table française, XML ; dépôt officiel de l'ANSES sur Zenodo, CC BY 4.0 —
  diffusée aussi sur data.gouv.fr sous Licence Ouverte Etalab).

Seuls les aliments d'origine végétale sont gardés (fruits, légumes, tubercules, légumineuses, céréales,
noix et graines, épices et herbes ; champignons dans une catégorie à part), crus ou dans un autre état
(cuit, séché, en conserve, surgelé, jus…), l'état étant déduit du libellé officiel et indiqué sur la fiche.
Aucune valeur n'est calculée ni complétée : une valeur absente, « traces » ou « < x » reste vide.

Sortie : base SQLite compressée (gzip) + aliments.properties dans assets/aliments_catalogue/.

Usage :
  python3 scripts/build_aliments.py --sr sr_legacy.zip --foundation foundation.zip --ciqual ciqual_xml.zip \
      --out app/src/main/assets/aliments_catalogue --foundation-version 2026-10-29

N'utilise que la bibliothèque standard de Python.
"""
from __future__ import annotations

import argparse
import csv
import gzip
import html
import io
import os
import re
import sqlite3
import sys
import time
import unicodedata
import zipfile
from collections import Counter, defaultdict

SCHEMA_VERSION = 1
csv.field_size_limit(sys.maxsize)

# Champs nutritionnels de l'appli (data/model/Aliment.kt › pour_100g, domain/FoodRules.kt › FOOD_NUTRIENTS).
FIELDS = [
    "energie_kcal", "eau_g", "proteines_g", "glucides_g", "sucres_g", "fibres_g", "lipides_g",
    "ag_satures_g", "ag_mono_g", "ag_poly_g",
    "calcium_mg", "fer_mg", "magnesium_mg", "phosphore_mg", "potassium_mg", "sodium_mg", "zinc_mg",
    "vitamine_c_mg", "vitamine_a_ug_er", "vitamine_b1_mg", "vitamine_b2_mg", "vitamine_b3_mg",
    "vitamine_b6_mg", "vitamine_b9_ug", "vitamine_e_mg", "vitamine_k_ug",
]

# USDA : identifiants de nutriments (nutrient.csv) par ordre de préférence, avec l'unité attendue.
USDA_NUTRIENTS = {
    "energie_kcal": ([1008, 2048, 2047], "KCAL"),   # Energy ; sinon Atwater spécifique, puis général (Foundation)
    "eau_g": ([1051], "G"),
    "proteines_g": ([1003], "G"),
    "glucides_g": ([1005, 1050], "G"),              # by difference ; sinon by summation (Foundation)
    "sucres_g": ([2000, 1063], "G"),
    "fibres_g": ([1079], "G"),
    "lipides_g": ([1004, 1085], "G"),
    "ag_satures_g": ([1258], "G"),
    "ag_mono_g": ([1292], "G"),
    "ag_poly_g": ([1293], "G"),
    "calcium_mg": ([1087], "MG"),
    "fer_mg": ([1089], "MG"),
    "magnesium_mg": ([1090], "MG"),
    "phosphore_mg": ([1091], "MG"),
    "potassium_mg": ([1092], "MG"),
    "sodium_mg": ([1093], "MG"),
    "zinc_mg": ([1095], "MG"),
    "vitamine_c_mg": ([1162], "MG"),
    "vitamine_a_ug_er": ([1106], "UG"),             # Vitamin A, RAE (µg)
    "vitamine_b1_mg": ([1165], "MG"),
    "vitamine_b2_mg": ([1166], "MG"),
    "vitamine_b3_mg": ([1167], "MG"),
    "vitamine_b6_mg": ([1175], "MG"),
    "vitamine_b9_ug": ([1177], "UG"),               # Folate, total
    "vitamine_e_mg": ([1109], "MG"),                # alpha-tocopherol
    "vitamine_k_ug": ([1185], "UG"),                # phylloquinone (K1)
}

# CIQUAL : codes de constituants (const_*.xml). La vitamine A n'est pas fournie en équivalents
# (rétinol et bêta-carotène séparés) : le champ reste vide plutôt que d'être recalculé.
CIQUAL_NUTRIENTS = {
    "energie_kcal": [328, 333],     # Énergie, règlement UE 1169/2011 (kcal) ; sinon N x Jones avec fibres (kcal)
    "eau_g": [400],
    "proteines_g": [25000, 25003],  # N x facteur de Jones ; sinon N x 6,25
    "glucides_g": [31000],
    "sucres_g": [32000],
    "fibres_g": [34100],
    "lipides_g": [40000],
    "ag_satures_g": [40302],
    "ag_mono_g": [40303],
    "ag_poly_g": [40304],
    "calcium_mg": [10200],
    "fer_mg": [10260],
    "magnesium_mg": [10120],
    "phosphore_mg": [10150],
    "potassium_mg": [10190],
    "sodium_mg": [10110],
    "zinc_mg": [10300],
    "vitamine_c_mg": [55100],
    "vitamine_b1_mg": [56100],
    "vitamine_b2_mg": [56200],
    "vitamine_b3_mg": [56310],
    "vitamine_b6_mg": [56500],
    "vitamine_b9_ug": [56700],
    "vitamine_e_mg": [53100],
    "vitamine_k_ug": [54101],       # vitamine K1
}

SOURCES = {
    "usda-sr": dict(
        title="USDA FoodData Central — SR Legacy",
        url="https://fdc.nal.usda.gov/",
        license="CC0 1.0 (domaine public)",
        license_url="https://creativecommons.org/publicdomain/zero/1.0/",
        citation="U.S. Department of Agriculture, Agricultural Research Service. FoodData Central: SR Legacy (2018-04).",
    ),
    "usda-fnd": dict(
        title="USDA FoodData Central — Foundation Foods",
        url="https://fdc.nal.usda.gov/",
        license="CC0 1.0 (domaine public)",
        license_url="https://creativecommons.org/publicdomain/zero/1.0/",
        citation="U.S. Department of Agriculture, Agricultural Research Service. FoodData Central: Foundation Foods.",
    ),
    "ciqual": dict(
        title="ANSES-CIQUAL 2020 — Table de composition nutritionnelle des aliments",
        url="https://ciqual.anses.fr/",
        license="CC BY 4.0 (dépôt ANSES sur Zenodo) / Licence Ouverte Etalab (data.gouv.fr)",
        license_url="https://doi.org/10.5281/zenodo.4770600",
        citation="Anses. 2020. Table de composition nutritionnelle des aliments Ciqual. https://ciqual.anses.fr/",
    ),
}


def norm(s: str) -> str:
    """Minuscules, sans accents, espaces simples (même règle que CatalogueRepository.normalize)."""
    s = unicodedata.normalize("NFKD", s or "")
    s = "".join(c for c in s if not unicodedata.combining(c))
    s = s.replace("œ", "oe").replace("æ", "ae").lower()
    s = re.sub(r"[^0-9a-z]+", " ", s)
    return " ".join(s.split())


def base(member: str) -> str:
    return re.split(r"[\\/]", member)[-1]


def open_member(path: str, name: str):
    """Ouvre un fichier (par nom de base) dans une archive zip ou un dossier."""
    if zipfile.is_zipfile(path):
        z = zipfile.ZipFile(path)
        # Certaines archives USDA sont créées sous Windows (séparateur « \ » dans les noms).
        match = [n for n in z.namelist() if base(n).lower() == name.lower()]
        if not match:
            raise FileNotFoundError(f"{name} absent de {path} : {z.namelist()[:40]}")
        return z.open(match[0])
    for root, _, files in os.walk(path):
        for f in files:
            if f.lower() == name.lower():
                return open(os.path.join(root, f), "rb")
    raise FileNotFoundError(f"{name} absent de {path}")


def find_member(path: str, pattern: str) -> str:
    rx = re.compile(pattern, re.I)
    if zipfile.is_zipfile(path):
        for n in zipfile.ZipFile(path).namelist():
            if rx.search(base(n)):
                return base(n)
    else:
        for root, _, files in os.walk(path):
            for f in files:
                if rx.search(f):
                    return f
    raise FileNotFoundError(f"{pattern} absent de {path}")


def read_csv(path: str, name: str):
    with open_member(path, name) as fh:
        yield from csv.DictReader(io.TextIOWrapper(fh, encoding="utf-8-sig", newline=""))


# ----------------------------------------------------------------------------------------- états

STATE_LABELS = {
    "cru": ("cru", "raw"),
    "cuit": ("cuit", "cooked"),
    "seche": ("séché", "dried"),
    "conserve": ("en conserve", "canned"),
    "surgele": ("surgelé", "frozen"),
    "jus": ("jus", "juice"),
    "farine": ("farine / transformé", "flour / processed"),
    "autre": ("autre préparation", "other preparation"),
}

EN_STATE_RULES = [
    ("jus", r"\bjuices?\b|\bnectar\b"),
    ("conserve", r"\bcanned\b|\bbottled\b|\bjarred\b|\bin (?:heavy|light|extra light|extra heavy) syrup\b"),
    ("surgele", r"\bfrozen\b"),
    ("cuit", r"\bcooked\b|\bboiled\b|\bbaked\b|\broasted\b|\bfried\b|\bsteamed\b|\bmicrowaved\b|\bbraised\b|"
             r"\bgrilled\b|\bstewed\b|\bsauteed\b|\bblanched\b|\bheated\b|\btoasted\b|\bpopped\b"),
    ("seche", r"\bdried\b|\bdry\b|\bdehydrated\b|\bmature seeds, raw\b|\bsun-dried\b|\bfreeze-dried\b|\bpowder\b|\bground\b"),
    ("farine", r"\bflour\b|\bmeal\b|\bbran\b|\bgerm\b|\bstarch\b|\bflakes\b|\bpasta\b|\bnoodles\b|\bbutter\b|\bpaste\b|\boil\b"),
    ("cru", r"\braw\b|\bfresh\b"),
]
FR_STATE_RULES = [
    ("jus", r"\bjus\b|\bnectar\b"),
    ("conserve", r"appertis|\ben conserve\b|\bau sirop\b|\bau naturel\b|\begoutte"),
    ("surgele", r"surgel"),
    ("cuit", r"\bcuit|\bbouilli|\ba l eau\b|\bvapeur\b|\broti|\bfrit|\bgrill|\bsaute|\bpoele|\bau four\b|\bbraise|\bmicro ondes\b|"
             r"\bblanchi|\btoast|\bpopcorn\b|\bsouffle"),
    ("seche", r"\bsec\b|\bseche|\bsechee|\bdeshydrat|\blyophilis|\bpoudre\b|\bmoulu"),
    ("farine", r"\bfarine\b|\bsemoule\b|\bson de\b|\bgerme de\b|\bamidon\b|\bflocons?\b|\bpate\b|\bpates\b|\bpuree d\b|\bbeurre\b|\bhuile\b"),
    ("cru", r"\bcru\b|\bcrue\b|\bcrus\b|\bcrues\b|\bfrais\b|\bfraiche\b"),
]


def state_of(name: str, rules) -> str:
    n = norm(name) if rules is FR_STATE_RULES else name.lower()
    for code, rx in rules:
        if re.search(rx, n):
            return code
    return "autre"


# ------------------------------------------------------------------------------ filtres végétaux

# Ingrédients d'origine animale (préparations mixtes exclues : on ne garde que le végétal).
EN_ANIMAL = re.compile(
    r"\b(?:whole milk|nonfat milk|skim milk|lowfat milk|milk added|with milk|prepared with milk|"
    r"(?<!peanut )(?<!almond )(?<!cashew )(?<!sesame )(?<!nut )(?<!seed )(?<!apple )(?<!cocoa )(?<!soy )(?<!sunflower )"
    r"(?<!pumpkin )(?<!shea )butter(?! beans?)(?!nut)|margarine|cheese|sour cream|ice cream|egg|eggs|yolk|meat(?!less)|chicken|beef|"
    r"pork|ham|bacon(?! bits, meatless)|sausage|fish|tuna|salmon|shrimp|crab|lard|gelatin|honey|yogurt|whey|anchov|"
    r"turkey|veal|lamb|clam|oyster(?! mushroom)|casein|frankfurter)\b",
    re.I,
)
FR_ANIMAL = re.compile(
    r"\b(?:viande|poulet|boeuf|porc|jambon|lardon|lard|poisson|thon|saumon|crevette|crabe|oeufs?|fromage|"
    r"lait(?! de coco)(?! de soja)(?! d amande)(?! de riz)(?! d avoine)(?! vegetal)|lactose|creme(?! de marron)|"
    r"beurre(?! de cacahuete)(?! d arachide)(?! de cacao)(?! de karite)|miel|yaourt|gelatine|anchois|dinde|veau|agneau|"
    r"canard|moules?|huitres?|saucisse|chorizo)\b"
)
EN_MUSHROOM = re.compile(r"\b(?:mushrooms?|fungi|shiitake|enoki|maitake|chanterelle|morel|truffle|portabell|crimini|"
                         r"oyster mushroom|straw mushroom|cloud ears|jew'?s ear|wood ear)", re.I)
FR_MUSHROOM = re.compile(r"\b(?:champignons?|cepes?|girolles?|morilles?|truffes?|pleurotes?|shiitake|chanterelles?|trompettes? de la mort|"
                         r"pieds? de mouton|bolets?|oreilles? de judas|enoki)\b")
EN_SEAWEED = re.compile(r"\b(?:seaweed|kelp|spirulina|agar|wakame|nori|laver|irishmoss|kombu)\b", re.I)
FR_SEAWEED = re.compile(r"\b(?:algues?|spiruline|agar|wakame|nori|kombu|dulse|laitue de mer)\b")
EN_TUBER = re.compile(r"^(?:potato(?:es)?|sweet ?potato|yams?\b|cassava|taro|yautia|arrowroot|jerusalem.artichokes?|"
                      r"jicama|yambean|tapioca|malanga|oca\b|ulluco|tannier)", re.I)

# Catégories USDA (food_category.id) gardées.
USDA_CATS = {2: "epice", 9: "fruit", 11: "legume", 12: "noix", 16: "legumineuse", 20: "cereale"}


def classify_usda(desc: str, cat_id: int) -> str | None:
    base = USDA_CATS.get(cat_id)
    if base is None or EN_ANIMAL.search(desc):
        return None
    if EN_MUSHROOM.search(desc):
        return "champignon"
    if EN_SEAWEED.search(desc):
        return "autre"
    if base == "legume" and EN_TUBER.search(desc):
        return "tubercule"
    return base


def classify_ciqual(name_fr: str, grp: str, ssgrp: str, ssgrp_name: str, ssssgrp_name: str) -> str | None:
    n = norm(name_fr)
    if FR_ANIMAL.search(n):
        return None
    if FR_MUSHROOM.search(n):
        return "champignon"
    sub = norm(ssgrp_name + " " + ssssgrp_name)
    base = None
    if ssgrp == "0201":
        base = "legume"
    elif ssgrp == "0202":
        base = "tubercule"
    elif ssgrp == "0203":
        base = "legumineuse"
    elif ssgrp == "0204":
        base = "fruit"
    elif ssgrp == "0205":
        base = "noix"
    elif ssgrp == "0301" and "pain" not in sub:
        base = "cereale"
    elif re.search(r"\bepices?\b|\bherbes?\b|aromatiques", sub):
        base = "epice"
    if base is None:
        return None
    if FR_SEAWEED.search(n):
        return "autre"
    return base


def wiki_query(en_name: str) -> str | None:
    """Titre Wikipédia (anglais) probable pour la vignette : premier segment du libellé, adapté aux libellés génériques."""
    if not en_name:
        return None
    parts = [p.strip() for p in en_name.split(",") if p.strip()]
    if not parts:
        return None
    first = parts[0]
    second = parts[1] if len(parts) > 1 else ""
    generic_prefix = {"nuts", "seeds", "spices", "fruit", "cereals", "fungi", "vegetables", "leavening agents"}
    states = re.compile(r"\b(?:raw|cooked|boiled|canned|frozen|dried|mature|immature|fresh|without|with|drained|"
                        r"unprepared|prepared|whole|ground|all|other|commercial|regular)\b", re.I)
    if first.lower() in generic_prefix and second:
        return second
    if first.lower() in {"beans", "bean", "peas", "lentils", "peppers", "squash", "cabbage", "lettuce", "onions",
                         "rice", "wheat", "mushrooms"} and second and not states.search(second) and len(second) < 30:
        return f"{second} {first.lower()}"
    return first


# ---------------------------------------------------------------------------------------- USDA


def load_usda(path: str, src: str, wanted_type: str) -> list[dict]:
    units = {}
    for r in read_csv(path, "nutrient.csv"):
        try:
            units[int(r["id"])] = r["unit_name"].strip().upper()
        except ValueError:
            pass
    for key, (ids, unit) in USDA_NUTRIENTS.items():
        for i in ids:
            if i in units and units[i] != unit:
                raise SystemExit(f"Unité inattendue pour {key} (nutriment {i}) : {units[i]} au lieu de {unit}")

    foods = {}
    ndb = {}
    try:
        id_file = "sr_legacy_food.csv" if wanted_type == "sr_legacy_food" else "foundation_food.csv"
        for r in read_csv(path, id_file):
            ndb[r["fdc_id"]] = r.get("NDB_number", "")
    except FileNotFoundError:
        pass
    for r in read_csv(path, "food.csv"):
        if r["data_type"] != wanted_type:
            continue
        try:
            cat = int(r["food_category_id"] or 0)
        except ValueError:
            continue
        c = classify_usda(r["description"], cat)
        if c is None:
            continue
        foods[r["fdc_id"]] = dict(desc=r["description"].strip(), cat=c)

    wanted_ids = {i for ids, _ in USDA_NUTRIENTS.values() for i in ids}
    values: dict[str, dict[int, float]] = defaultdict(dict)
    for r in read_csv(path, "food_nutrient.csv"):
        fid = r["fdc_id"]
        if fid not in foods:
            continue
        try:
            nid = int(float(r["nutrient_id"]))
        except ValueError:
            continue
        if nid not in wanted_ids:
            continue
        a = (r.get("amount") or "").strip()
        if not a:
            continue
        try:
            values[fid][nid] = float(a)
        except ValueError:
            pass

    out = []
    for fid, f in foods.items():
        v = values.get(fid, {})
        row = dict(
            src=src, code=fid, ndb=ndb.get(fid, ""), name_fr=None, name_en=f["desc"], cat=f["cat"],
            etat=state_of(f["desc"], EN_STATE_RULES), wiki=wiki_query(f["desc"]),
        )
        n_ok = 0
        for key, (ids, _) in USDA_NUTRIENTS.items():
            val = next((v[i] for i in ids if i in v), None)
            row[key] = round(val, 4) if val is not None else None
            n_ok += val is not None
        if n_ok == 0:
            continue
        out.append(row)
    return out


# -------------------------------------------------------------------------------------- CIQUAL

REC = re.compile(rb"<(ALIM|ALIM_GRP|COMPO)>(.*?)</\1>", re.S)
FIELD = re.compile(rb"<([A-Za-z_]+)>(.*?)</\1>", re.S)


def xml_records(data: bytes, tag: bytes):
    """Lecture tolérante des fichiers XML Ciqual (windows-1252, valeurs entourées d'espaces)."""
    for m in REC.finditer(data):
        if m.group(1) != tag:
            continue
        rec = {}
        for f in FIELD.finditer(m.group(2)):
            rec[f.group(1).decode("ascii").lower()] = html.unescape(f.group(2).decode("cp1252")).strip()
        yield rec


def ciqual_value(s: str):
    s = (s or "").strip()
    if not s or s == "-" or s.lower().startswith("trace") or s.startswith("<"):
        return None
    try:
        return float(s.replace(",", ".").replace(" ", ""))
    except ValueError:
        return None


def load_ciqual(path: str) -> tuple[list[dict], str]:
    def read(pattern):
        name = find_member(path, pattern)
        with open_member(path, name) as fh:
            return name, fh.read()

    alim_name, alim = read(r"^alim_\d")
    _, grp = read(r"^alim_grp_")
    _, compo = read(r"^compo_")
    version = re.sub(r"^alim_|\.xml$", "", alim_name)

    groups = {}
    for g in xml_records(grp, b"ALIM_GRP"):
        groups[(g.get("alim_ssgrp_code", ""), g.get("alim_ssssgrp_code", ""))] = (
            g.get("alim_ssgrp_nom_fr", ""), g.get("alim_ssssgrp_nom_fr", ""))
        groups.setdefault((g.get("alim_ssgrp_code", ""), "*"), (g.get("alim_ssgrp_nom_fr", ""), ""))

    foods = {}
    for a in xml_records(alim, b"ALIM"):
        code = a.get("alim_code", "")
        ss = a.get("alim_ssgrp_code", "")
        sss = a.get("alim_ssssgrp_code", "")
        ssn, sssn = groups.get((ss, sss)) or groups.get((ss, "*")) or ("", "")
        name_fr = a.get("alim_nom_fr", "")
        c = classify_ciqual(name_fr, a.get("alim_grp_code", ""), ss, ssn, sssn)
        if c is None or not code:
            continue
        name_en = a.get("alim_nom_eng", "")
        etat = state_of(name_fr, FR_STATE_RULES)
        if etat == "autre" and "cuit" in norm(sssn):
            etat = "cuit"
        if etat == "autre" and re.search(r"\bcrus?\b|\bfrais\b", norm(ssn + " " + sssn)):
            etat = "cru"
        foods[code] = dict(name_fr=name_fr, name_en=name_en, cat=c, etat=etat)

    wanted = {i for ids in CIQUAL_NUTRIENTS.values() for i in ids}
    values: dict[str, dict[int, float]] = defaultdict(dict)
    for r in xml_records(compo, b"COMPO"):
        code = r.get("alim_code", "")
        if code not in foods:
            continue
        try:
            cc = int(r.get("const_code", "0"))
        except ValueError:
            continue
        if cc not in wanted:
            continue
        val = ciqual_value(r.get("teneur", ""))
        if val is not None:
            values[code][cc] = val

    # Diagnostic (journal du workflow) : teneurs brutes d'énergie de quelques fiches sans énergie retenue.
    no_energy = [c for c in foods if not any(i in values.get(c, {}) for i in CIQUAL_NUTRIENTS["energie_kcal"])]
    if no_energy:
        sample = set(no_energy[:3])
        print(f"CIQUAL : {len(no_energy)} fiches sans énergie ; exemples bruts :", flush=True)
        for r in xml_records(compo, b"COMPO"):
            if r.get("alim_code") in sample and r.get("const_code") in ("327", "328", "332", "333"):
                print("   ", foods[r["alim_code"]]["name_fr"], r, flush=True)

    out = []
    for code, f in foods.items():
        v = values.get(code, {})
        row = dict(src="ciqual", code=code, ndb="", name_fr=f["name_fr"], name_en=f["name_en"] or None,
                   cat=f["cat"], etat=f["etat"], wiki=wiki_query(f["name_en"]))
        n_ok = 0
        for key in FIELDS:
            ids = CIQUAL_NUTRIENTS.get(key, [])
            val = next((v[i] for i in ids if i in v), None)
            row[key] = round(val, 4) if val is not None else None
            n_ok += val is not None
        if n_ok == 0:
            continue
        out.append(row)
    return out, version


# ---------------------------------------------------------------------------------------- base


# ---------------------------------------------------------------------------------------- vignettes

WIKI_UA = "WorldGreen/1.0 (github.com/spiritua/worldgreen-android)"


def _wiki_api(host: str, params: dict) -> dict:
    import json
    import urllib.parse
    import urllib.request
    params = dict(params, format="json", formatversion="2", maxlag="5")
    body = urllib.parse.urlencode(params).encode()
    import urllib.error
    wait = 5.0
    for i in range(9):
        try:
            req = urllib.request.Request(f"https://{host}/w/api.php", data=body, headers={"User-Agent": WIKI_UA})
            with urllib.request.urlopen(req, timeout=60) as r:
                data = json.loads(r.read().decode("utf-8"))
            if data.get("error", {}).get("code") == "maxlag":
                time.sleep(wait); wait = min(wait * 2, 90); continue
            return data
        except urllib.error.HTTPError as e:
            ra = e.headers.get("Retry-After")
            w = float(ra) if ra and ra.isdigit() else wait
            print(f"  {host} : HTTP {e.code}, nouvel essai dans {w:.0f} s", flush=True)
            time.sleep(min(w, 120)); wait = min(wait * 2, 90)
        except Exception as e:  # réseau : nouvel essai
            print(f"  {host} : {type(e).__name__}, nouvel essai dans {wait:.0f} s", flush=True)
            time.sleep(wait); wait = min(wait * 2, 90)
    print(f"  {host} : abandon de ce lot", flush=True)
    return {}


def _singular(t: str) -> str:
    w = t.split()
    last = w[-1]
    if last.endswith("ies"):
        last = last[:-3] + "y"
    elif last.endswith(("oes", "ches", "shes")):
        last = last[:-2]
    elif last.endswith("s") and not last.endswith(("ss", "us", "is")):
        last = last[:-1]
    return " ".join(w[:-1] + [last])


def fetch_thumbs(rows: list[dict]) -> None:
    """Vignette Wikipédia (image principale libre de l'article anglais) + auteur et licence du fichier (Commons).

    Requêtes groupées par 50 titres. Ne garde que des fichiers sous licence libre avec auteur connu
    (même contrôle que scripts/photo_complements.py)."""
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    from photo_complements import commons_license
    cands: dict[int, list[str]] = {}
    titles: set[str] = set()
    generic = {"fruit", "fruits", "vegetable", "vegetables", "spice", "spices", "seeds", "nuts", "cereals", "mixed",
               "salad", "soup", "juice", "flour", "fungi", "fruit juice"}
    for i, r in enumerate(rows):
        w = (r.get("wiki") or "").strip()
        opts = []
        if w:
            opts += [w, _singular(w)]
            inner = re.findall(r"\(([^)]+)\)", w)
            bare = re.sub(r"\s*\([^)]*\)", "", w).strip()
            opts += [bare, _singular(bare) if bare else ""]
            opts += [x.strip() for x in inner if not re.search(r"variety|average|type", x, re.I)]
            if " or " in bare:
                opts.append(bare.split(" or ")[0].strip())
            words = bare.split()
            if len(words) > 2:
                opts.append(" ".join(words[:2]))
        lst = []
        for t in opts:
            t = re.sub(r"\s+", " ", t or "").strip(" ,-")
            if len(t) >= 3 and t.lower() not in generic:
                t = t[:1].upper() + t[1:]
                if t not in lst:
                    lst.append(t)
        cands[i] = lst[:7]
        titles.update(cands[i])
    titles_l = sorted(titles)
    page_of: dict[str, dict] = {}          # titre demandé -> {file, thumb}
    article_of: dict[str, str] = {}        # titre demandé -> article existant
    for k in range(0, len(titles_l), 50):
        chunk = titles_l[k:k + 50]
        d = _wiki_api("en.wikipedia.org", {
            "action": "query", "prop": "pageimages|pageprops", "piprop": "thumbnail|name", "pithumbsize": "330",
            "pilicense": "free", "ppprop": "disambiguation", "redirects": "1", "titles": "|".join(chunk)})
        q = d.get("query", {})
        back: dict[str, str] = {}
        for t in chunk:
            back[t] = t
        alias = {}
        for n in q.get("normalized", []) + q.get("redirects", []):
            alias[n["from"]] = n["to"]
        def final(t):
            seen = 0
            while t in alias and seen < 5:
                t = alias[t]; seen += 1
            return t
        pages = {p.get("title"): p for p in q.get("pages", [])}
        for t in chunk:
            p = pages.get(final(t))
            if not p or p.get("missing") or "disambiguation" in (p.get("pageprops") or {}):
                continue
            article_of[t] = p["title"]
            if p.get("pageimage") and (p.get("thumbnail") or {}).get("source"):
                page_of[t] = dict(file=p["pageimage"], thumb=p["thumbnail"]["source"].split("?")[0], article=p["title"])
        time.sleep(1.0)
    files = sorted({v["file"] for v in page_of.values()})
    info: dict[str, dict] = {}
    for host in ("commons.wikimedia.org", "en.wikipedia.org"):
        todo = [f for f in files if f not in info]
        for k in range(0, len(todo), 50):
            chunk = todo[k:k + 50]
            d = _wiki_api(host, {
                "action": "query", "prop": "imageinfo", "iiprop": "url|extmetadata", "iiurlwidth": "960",
                "iiextmetadatafilter": "LicenseShortName|Artist|Credit|NonFree|UsageTerms",
                "titles": "|".join("File:" + f for f in chunk)})
            q = d.get("query", {})
            norm = {n["to"]: n["from"] for n in q.get("normalized", [])}
            for p in q.get("pages", []):
                ii = (p.get("imageinfo") or [None])[0]
                if not ii:
                    continue
                title = norm.get(p["title"], p["title"])
                name = title.split(":", 1)[1].replace(" ", "_")
                ok = commons_license(ii.get("extmetadata") or {})
                if ok:
                    info[name] = dict(license=ok[0], author=ok[1], big=ii.get("thumburl") or ii.get("url"),
                                      page=ii.get("descriptionurl"))
            time.sleep(1.0)
    n = 0
    def pick(i):
        for t in cands[i]:
            pg = page_of.get(t)
            inf = pg and info.get(pg["file"].replace(" ", "_"))
            if inf and inf.get("big", "").startswith("https://") and pg["thumb"].startswith("https://"):
                return dict(photo_thumb=pg["thumb"], photo_url=inf["big"].split("?")[0], photo_author=inf["author"],
                            photo_license=inf["license"], photo_page=inf["page"])
        return None
    for i, r in enumerate(rows):
        got = pick(i)
        if got:
            r.update(got)
            n += 1
    # 2e passe : article trouvé mais image principale non libre ou sans auteur (ex. GFDL seule) -> autres
    # photos de l'article (fichiers JPEG), même contrôle de licence et d'auteur.
    missing_articles = sorted({article_of[t] for i, r in enumerate(rows) if not r.get("photo_thumb")
                               for t in cands[i][:3] if t in article_of})
    files_of: dict[str, list[str]] = defaultdict(list)
    for k in range(0, len(missing_articles), 10):
        chunk = missing_articles[k:k + 10]
        d = _wiki_api("en.wikipedia.org", {"action": "query", "prop": "images", "imlimit": "max",
                                           "titles": "|".join(chunk)})
        for p in d.get("query", {}).get("pages", []):
            for im in p.get("images", []) or []:
                f = im["title"].split(":", 1)[1]
                if re.search(r"\.jpe?g$", f, re.I) and not re.search(r"map|logo|flag|icon|distribution", f, re.I):
                    files_of[p["title"]].append(f)
        time.sleep(1.0)
    extra = sorted({f for lst in files_of.values() for f in lst[:25]})
    big_of: dict[str, dict] = {}
    for k in range(0, len(extra), 50):
        chunk = extra[k:k + 50]
        d = _wiki_api("commons.wikimedia.org", {
            "action": "query", "prop": "imageinfo", "iiprop": "url|extmetadata", "iiurlwidth": "960",
            "iiextmetadatafilter": "LicenseShortName|Artist|Credit|NonFree|UsageTerms",
            "titles": "|".join("File:" + f for f in chunk)})
        q = d.get("query", {})
        norm = {nn["to"]: nn["from"] for nn in q.get("normalized", [])}
        for p in q.get("pages", []):
            ii = (p.get("imageinfo") or [None])[0]
            if not ii:
                continue
            ok = commons_license(ii.get("extmetadata") or {})
            big = (ii.get("thumburl") or ii.get("url") or "").split("?")[0]
            if ok and big.startswith("https://"):
                name = norm.get(p["title"], p["title"]).split(":", 1)[1]
                thumb = big.replace("/960px-", "/330px-") if "/960px-" in big else big
                big_of[name] = dict(photo_thumb=thumb, photo_url=big, photo_author=ok[1], photo_license=ok[0],
                                    photo_page=ii.get("descriptionurl"))
        time.sleep(1.0)
    n2 = 0
    for i, r in enumerate(rows):
        if r.get("photo_thumb"):
            continue
        for t in cands[i][:3]:
            art = article_of.get(t)
            hit = None
            if art:
                stem = re.sub(r"[^a-z]", "", art.split()[-1].lower())[:5]
                dish = re.compile(r"jam|juice|dish|meal|recipe|cake|curry|chawal|soup|sauce|stew|market|festival|"
                                  r"portrait|statue|stamp|painting|label|museum", re.I)
                def score(f):
                    low = f.lower()
                    return (stem not in re.sub(r"[^a-z]", "", low), bool(dish.search(low)))
                ranked = sorted((f for f in files_of.get(art, []) if f in big_of), key=score)
                if ranked and not score(ranked[0])[1]:
                    hit = big_of[ranked[0]]
            if hit:
                r.update(hit); n2 += 1
                break
    print(f"  2e passe (autres photos de l'article) : +{n2}", flush=True)
    n += n2
    print(f"Vignettes Wikipédia : {n}/{len(rows)} aliments ({len(page_of)} articles illustrés, "
          f"{len(info)}/{len(files)} fichiers libres avec auteur)", flush=True)


def build_db(rows: list[dict], path: str, versions: dict[str, str]):
    if os.path.exists(path):
        os.remove(path)
    db = sqlite3.connect(path)
    cols = ", ".join(f"{k} REAL" for k in FIELDS)
    db.executescript(f"""
        PRAGMA page_size = 4096;
        CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE source(src TEXT PRIMARY KEY, title TEXT, url TEXT, license TEXT, license_url TEXT,
                            version TEXT, citation TEXT);
        CREATE TABLE food(
            id INTEGER PRIMARY KEY,
            src TEXT NOT NULL, code TEXT NOT NULL, ndb TEXT,
            name_fr TEXT, name_en TEXT,
            cat TEXT NOT NULL, etat TEXT NOT NULL, wiki TEXT,
            norm TEXT NOT NULL,
            photo_thumb TEXT, photo_url TEXT, photo_author TEXT, photo_license TEXT, photo_page TEXT,
            {cols}
        );
    """)
    rows.sort(key=lambda r: (norm(r["name_fr"] or r["name_en"] or ""), r["src"], r["code"]))
    for i, r in enumerate(rows, start=1):
        text = norm(" ".join(x for x in (r["name_fr"], r["name_en"]) if x))
        db.execute(
            f"INSERT INTO food(id, src, code, ndb, name_fr, name_en, cat, etat, wiki, norm, photo_thumb, photo_url, "
            f"photo_author, photo_license, photo_page, {', '.join(FIELDS)}) "
            f"VALUES ({', '.join(['?'] * (15 + len(FIELDS)))})",
            [i, r["src"], r["code"], r["ndb"], r["name_fr"], r["name_en"], r["cat"], r["etat"], r["wiki"], text,
             r.get("photo_thumb"), r.get("photo_url"), r.get("photo_author"), r.get("photo_license"), r.get("photo_page")]
            + [r[k] for k in FIELDS],
        )
    db.execute("CREATE INDEX food_norm ON food(norm)")
    db.execute("CREATE INDEX food_cat ON food(cat, etat)")
    for src, s in SOURCES.items():
        db.execute("INSERT INTO source VALUES (?,?,?,?,?,?,?)",
                   (src, s["title"], s["url"], s["license"], s["license_url"], versions.get(src, ""), s["citation"]))
    meta = dict(schema=str(SCHEMA_VERSION), built=time.strftime("%Y-%m-%d"), count=str(len(rows)),
                states=";".join(f"{k}={v[0]}|{v[1]}" for k, v in STATE_LABELS.items()))
    db.executemany("INSERT INTO meta VALUES (?,?)", meta.items())
    db.commit()
    db.execute("VACUUM")
    db.close()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--sr", required=True)
    ap.add_argument("--foundation", required=True)
    ap.add_argument("--ciqual", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--work", default="/tmp/aliments-work")
    ap.add_argument("--foundation-version", default="")
    ap.add_argument("--max-mb", type=float, default=15.0)
    ap.add_argument("--thumbs", action="store_true", help="précalculer les vignettes Wikipédia/Commons")
    a = ap.parse_args()

    t0 = time.time()
    sr = load_usda(a.sr, "usda-sr", "sr_legacy_food")
    print(f"USDA SR Legacy : {len(sr)} aliments végétaux", flush=True)
    fnd = load_usda(a.foundation, "usda-fnd", "foundation_food")
    print(f"USDA Foundation : {len(fnd)} aliments végétaux", flush=True)
    cq, cq_version = load_ciqual(a.ciqual)
    print(f"CIQUAL {cq_version} : {len(cq)} aliments végétaux", flush=True)
    rows = sr + fnd + cq
    if len(rows) < int(os.environ.get("WG_MIN_FOODS", "1000")):
        raise SystemExit(f"Trop peu d'aliments ({len(rows)}) : filtre ou fichiers à vérifier.")

    stats = Counter((r["src"], r["cat"]) for r in rows)
    for k in sorted(stats):
        print(f"  {k[0]:9s} {k[1]:12s} {stats[k]}")
    print("États :", dict(Counter(r["etat"] for r in rows)))

    if a.thumbs:
        fetch_thumbs(rows)
    with_photo = sum(1 for r in rows if r.get("photo_thumb"))
    os.makedirs(a.work, exist_ok=True)
    os.makedirs(a.out, exist_ok=True)
    db_path = os.path.join(a.work, "aliments.db")
    build_db(rows, db_path, {"usda-sr": "2018-04", "usda-fnd": a.foundation_version, "ciqual": cq_version})
    raw = os.path.getsize(db_path)
    for f in os.listdir(a.out):
        if f.startswith("aliments.db"):
            os.remove(os.path.join(a.out, f))
    gz_path = os.path.join(a.out, "aliments.db.gz")
    with open(db_path, "rb") as fi, gzip.GzipFile(gz_path, "wb", compresslevel=9, mtime=0) as fo:
        fo.write(fi.read())
    gz = os.path.getsize(gz_path)
    if gz > a.max_mb * 1024 * 1024:
        raise SystemExit(f"Base trop lourde : {gz} octets (> {a.max_mb} Mo)")
    version = f"{time.strftime('%Y-%m-%d')}-{len(rows)}-{gz}"
    with open(os.path.join(a.out, "aliments.properties"), "w", encoding="utf-8") as f:
        f.write(f"schema={SCHEMA_VERSION}\nversion={version}\ncount={len(rows)}\n"
                f"usda_sr={len(sr)}\nusda_foundation={len(fnd)}\nciqual={len(cq)}\nwith_photo={with_photo}\n"
                f"raw_bytes={raw}\ngz_bytes={gz}\nfile=aliments.db.gz\n")
    print(f"Base : {raw} octets, compressée {gz} octets, {len(rows)} fiches, {time.time() - t0:.0f} s")


if __name__ == "__main__":
    main()
