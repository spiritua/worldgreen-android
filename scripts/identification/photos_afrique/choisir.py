"""Listes candidates -> liste à lire (lecture_1.json.gz) : licences admises, sources admises, plafonds, plus les photos déjà utilisées (pour les empreintes).
  choisir.py <dossier des branches camera-ml-*> <sortie>"""
import collections, gzip, json, glob, os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); from cibles import SP, PROD
P, OUT = sys.argv[1], sys.argv[2]; J = lambda f: json.load(gzip.open(f, "rt"))
FREE = {"cc0", "cc-by", "cc-by-sa"}; NC = {"cc-by-nc", "cc-by-nc-sa"}
PMC_OK = {"PMC6454915/AYU-39-132-g001.jpg", "PMC8276704/pnfs-26-2-219-f1.jpg", "PMC10686711/JDR2023-3159352.001.jpg", "PMC13014730/12906_2026_5287_Fig1_HTML.jpg", "PMC3689184/plt02702.jpg", "PMC3413980/ISRN.PHARMACOLOGY2012-587160.001.jpg", "PMC13400779/gr1.jpg"}   # légendes lues une par une : une seule espèce, plante ou graine visible
NOMS = set(SP) | set(PROD); PLAT = re.compile(r"soup|stew|sauce|dish|\bplat\b|fufu|foufou|garri|\bgari\b|meal|restaurant|cooked|cuisin|cooking|recipe|recette|fried|frites?\b|frit[eo]s?|chips|flour|farine|starch|tapioca pearl|bread|bobolo|miondo|bâton|chikwang|attiéké|juice|powder|poudre|\boil\b|huile|soap|savon|herbar|specimen|holotype|illustration|drawing|dessin|köhler|engraving|\bmap\b|distribution|stamp|coin|logo|poster|book|sculpture|statue|\bpdf\b|festival|portrait|puppet|toothbrush|chewing stick|caterpillar|insect|beetle|weevil|virus|mosaic|bird|monkey|church|village of|airport|school|street|station|\b1[5-9]\d\d\b", re.I)
deja = {}
for f in ["b_inat/vmeta_inat", "b_gbif/vmeta_gbif", "b_commons/vmeta_commons", "b_flickr/vmeta_flickr", "b_produits/vmeta_produits", "b_oiflickr/vmeta_oiflickr", "v_produce/meta_produce", "v_plants/meta_plants", "v_old/meta_old", "v_old2/meta_old2", "b_banc/liste_banc"]:
    for m in J(f"{P}/{f}.json.gz"):
        n = {"Gymnanthemum amygdalinum": "ndole", "Manihot esculenta": "manioc", "Colocasia esculenta": "taro"}.get(m["name"], m["name"])
        if n in NOMS: deja[str(m["id"])] = dict(name=n, url=m["url"], src=m["src"], id=str(m["id"]), lic=m["lic"], by=m["by"], lot="deja", k="deja/" + str(m["id"]))
L, rej, vu = list(deja.values()), collections.Counter(), set(); par = collections.Counter(); ob = collections.Counter()
for f in sorted(glob.glob(HERE + "/listes/cand_*.json.gz")):
    for x in J(f):
        n = x["name"]; t = f"{x['id'] if x['src'] == 'commons' else ''} {x['desc'] if x['src'] != 'inat' else ''}"
        r = None
        if x["lic"] not in FREE | NC | {"sans-licence-libre"}: r = "licence " + x["lic"]
        elif "plantnet" in (x["url"] or ""): r = "Pl@ntNet (consigne)"
        elif "senckenberg" in (x["url"] or ""): r = "Senckenberg (opposition IA)"
        elif re.search(r"boldsystems|oxalis|nmnh", x["url"] or ""): r = "herbier"
        elif x["src"] == "pmc" and x["id"] not in PMC_OK: r = "figure sans plante"
        elif "openverse/" in x["src"]: r = "herbier"
        elif x["q"] == "article wikipédia" and not any(m.lower() in (x["id"] + x["desc"] + x["cats"]).lower() for m in ([n, n.split()[-1]] + SP[n][0] + SP[n][1])): r = "article : autre sujet"
        elif str(x["id"]) in deja and deja[str(x["id"])]["name"] == n: r = "déjà utilisée"
        elif x["src"] != "pmc" and PLAT.search(t): r = "titre"
        elif x["src"] == "inat" and ((x["name"] == "ndole") and (x["q"] != "research")): r = "ndolé : assez de photos confirmées"
        if r: rej[n, r] += 1; continue
        cle = (n, x["src"] + str(x["id"])); g = (n, x["by"])
        if cle in vu: continue
        lim = 25 if n in ("Prunus africana", "ndole") else 45
        if par[g] >= lim or ob[n, x.get("obs")] >= 12 and x["src"] == "inat": rej[n, "plafond auteur"] += 1; continue
        tot = {"Prunus africana": 260, "ndole": 160}.get(n, 999)
        if par[n] >= tot: rej[n, "plafond plante"] += 1; continue
        if str(x["id"]) in deja: x["deja_sous"] = deja[str(x["id"])]["name"]
        par[n] += 1; vu.add(cle); par[g] += 1; ob[n, x.get("obs")] += 1; L.append(dict(x, lot="nouveau", k=f"{n}/{x['src']}/{x['id']}"))
avant = {x["k"] for f in glob.glob(HERE + "/listes/lecture_*.json.gz") if os.path.abspath(f) != os.path.abspath(OUT) for x in J(f)}
L = [x for x in L if x["k"] not in avant]
with gzip.open(OUT, "wt") as f: json.dump(L, f, ensure_ascii=False)
c = collections.Counter((x["name"], x["lot"]) for x in L); print(len(L), len(deja))
for n in list(SP) + list(PROD): print(f"{n:28} déjà {c[n, 'deja']:4} nouveau {c[n, 'nouveau']:4}", {r: v for (m, r), v in rej.items() if m == n})
