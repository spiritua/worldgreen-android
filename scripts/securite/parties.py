#!/usr/bin/env python3
"""
Alertes de toxicité des plantes alimentaires : partie mangée, partie ou état à risque, risque, source.
Écrit app/src/main/assets/securite/parties.json. Usage : python3 scripts/securite/parties.py [dossier des bases décompressées]
(medecine.db, nutrition.db, catalogue.db : la liste « general » en est tirée et les noms sont vérifiés).

Règles de rédaction :
- chaque fait vient de la page citée, lue le 23/12/2026 ; rien n'est déduit ;
- jamais « sans danger » : « aliment courant » ;
- niveau « fort » : aliment toxique cru, pas mûr, amer ou mal préparé, ou dangereux pour certaines personnes ; alerte rouge, en premier ;
- niveau « partie » : une partie qu'on ne mange pas d'habitude ;
- niveau « general » : la base Duke rapporte un signal, aucune source fiable retenue ne dit quelle partie. L'alerte reste.
"""
import json, os, sqlite3, sys

S = {
 'poison-avocat': ("Poison Control (NCPC, États-Unis) : Are avocado pits safe to eat?", "https://www.poison.org/articles/are-avocado-pits-safe-to-eat"),
 'msdvet-avocat': ("MSD Veterinary Manual : Avocado (Persea spp) Toxicosis", "https://www.msdvetmanual.com/toxicology/food-hazards/avocado"),
 'aspca': ("ASPCA Animal Poison Control : People Foods to Avoid Feeding Your Pets", "https://www.aspca.org/pet-care/aspca-poison-control/people-foods-avoid-feeding-your-pets"),
 'dermnet-mangue': ("DermNet : Mango", "https://dermnetnz.org/topics/mango"),
 'dermnet-cajou': ("DermNet : Cashew nut", "https://dermnetnz.org/topics/cashew-nut"),
 'cfs-toxines': ("Centre for Food Safety (Hong Kong) : Naturally Occurring Toxins in Vegetables and Fruits", "https://www.cfs.gov.hk/english/programme/programme_rafs/programme_rafs_fc_02_05.html"),
 'mpi-cyano': ("New Zealand Food Safety (MPI) : Cyanogenic glycosides in plant-based foods", "https://www.mpi.govt.nz/dmsdocument/54547/direct"),
 'acia': ("Agence canadienne d'inspection des aliments : Toxines naturelles dans les fruits et légumes frais", "https://inspection.canada.ca/fr/salubrite-alimentaire-consommateurs/fiches-renseignements/produits-risques/fruits-legumes/toxines-naturelles"),
 'anses-abricot': ("Anses : Amandes d'abricots, un risque d'intoxication au cyanure", "https://www.anses.fr/fr/content/amandes-dabricots-un-risque-dintoxication-au-cyanure"),
 'fda': ("FDA (États-Unis) : Natural Toxins in Food", "https://www.fda.gov/food/chemical-contaminants-metals-pesticides-food/natural-toxins-food"),
 'oms': ("OMS : Natural toxins in food", "https://www.who.int/news-room/fact-sheets/detail/natural-toxins-in-food"),
 'jecfa': ("JECFA (FAO/OMS) : Cyanogenic glycosides, WHO Food Additives Series 30", "https://inchem.org/documents/jecfa/jecmono/v30je18.htm"),
 'ncsu-taro': ("NC State Extension : Colocasia esculenta", "https://plants.ces.ncsu.edu/plants/all/colocasia-esculenta/"),
 'qld-taro': ("Queensland Poisons Information Centre : Taro (Colocasia)", "https://www.poisonsinfo.health.qld.gov.au/plants-and-mushrooms/taro-colocasia"),
 'osu-lima': ("Oregon State University Extension : Is there cyanide in lima beans?", "https://extension.oregonstate.edu/ask-extension/featured/there-cyanide-lima-beans"),
 'ncsu-lablab': ("NC State Extension : Lablab purpureus", "https://plants.ces.ncsu.edu/plants/dolichos-lablab/"),
 'purdue-dumetorum': ("Purdue University, Famine Foods : Dioscorea dumetorum", "https://www.purdue.edu/hla/sites/famine-foods/famine_food/dioscorea-dumetorum/"),
 'revue-ignames': ("Revue sur les ignames (Dioscorea), PMC7555206", "https://pmc.ncbi.nlm.nih.gov/articles/PMC7555206"),
 'gadung': ("Traditional detoxification of wild yam (Dioscorea hispida), PMC9761636", "https://pmc.ncbi.nlm.nih.gov/articles/PMC9761636"),
 'purdue-canavalia': ("Purdue University, Famine Foods : Canavalia ensiformis", "https://www.purdue.edu/hla/sites/famine-foods/?p=4035"),
 'nparks-pangium': ("National Parks Board (Singapour) : Pangium edule", "https://www.nparks.gov.sg/florafaunaweb/flora/3/0/3050"),
 'bfr-lupin': ("BfR (Allemagne) : Lupin seeds, health impairments possible with bitter taste", "https://www.bfr.bund.de/en/press-release/lupin-seeds-health-impairments-possible-with-bitter-taste/"),
 'bfr-lin': ("BfR (Allemagne) : Hydrocyanic acid and cadmium in linseeds", "https://www.bfr.bund.de/en/notification/hydrocyanic-acid-and-cadmium-in-linseeds"),
 'ml-phytolaque': ("MedlinePlus (NIH) : Pokeweed poisoning", "https://medlineplus.gov/ency/article/002874.htm"),
 'ml-muscade': ("MedlinePlus (NIH) : Myristica oil poisoning", "https://medlineplus.gov/ency/article/002899.htm"),
 'ml-papaye': ("MedlinePlus (NIH) : Papaya", "https://medlineplus.gov/druginfo/natural/488.html"),
 'anses-courges': ("Anses : Attention aux courges amères !", "https://www.anses.fr/fr/content/attention-aux-courges-ameres"),
 'pubmed-calebasse': ("Bitter bottle gourd (Lagenaria siceraria) toxicity, PubMed 24360122", "https://pubmed.ncbi.nlm.nih.gov/24360122/"),
 'anses-favisme': ("Anses : Favisme", "https://www.anses.fr/fr/content/favisme"),
 'sc-glyco': ("Santé Canada : Les glyco-alcaloïdes dans les aliments", "https://www.canada.ca/fr/sante-canada/services/aliments-nutrition/rapports-publications/salubrite-aliments/glyco-alcaloides-aliments.html"),
 'nccih-grenade': ("NCCIH (NIH) : Pomegranate", "https://www.nccih.nih.gov/health/pomegranate"),
 'msk-grenade': ("Memorial Sloan Kettering : Pomegranate", "https://www.mskcc.org/cancer-care/integrative-medicine/herbs/pomegranate"),
 'msk-margose': ("Memorial Sloan Kettering : Bitter Melon", "https://www.mskcc.org/cancer-care/integrative-medicine/herbs/bitter-melon"),
 'ifas-annona': ("University of Florida IFAS : Sweetsop, Soursop, and Atemoya", "https://gardeningsolutions.ifas.ufl.edu/home/plants/edible-plants/fruits/atemoya"),
 'fda-corossol': ("FDA (États-Unis) : Import Alert, soursop", "https://www.accessdata.fda.gov/CMS_IA/importalert_1190.html"),
 'tokyo-nefle': ("Tokyo Metropolitan Government : Loquat (biwa) seeds", "https://www.fukushihoken.metro.tokyo.lg.jp/shokuhin/eng/faq/category06/108.html"),
 'poison-piment': ("Poison Control (NCPC, États-Unis) : Capsaicin, when the chili is too hot", "https://www.poison.org/articles/capsaicin-when-the-chili-is-too-hot"),
 'manchester-latex': ("University of Manchester : Latex and food allergens", "https://sites.manchester.ac.uk/foodallergens/allergy-facts/latex-and-food-allergens/"),
}

LATEX = ("Allergie au latex : réaction croisée possible.", "Latex allergy: cross-reaction possible.")
NOYAU = ("Amande du noyau : à ne pas manger (libère du cyanure quand on la croque).", "Kernel inside the pit: do not eat (releases cyanide when chewed).")
CHAIR = ("Chair : aliment courant.", "Flesh: common food.")
MURE = ("Chair mûre : aliment courant.", "Ripe flesh: common food.")

# nom accepté : (niveau, partie mangée, risque, allergie, animaux, sources)
R = {
 'Persea americana': ('partie', MURE, ("Noyau : déconseillé, même moulu (troubles digestifs, étouffement, innocuité non établie).", "Pit: not recommended, even ground (stomach upset, choking, safety not established)."),
    LATEX, ("Feuilles, noyau et fruit toxiques pour les oiseaux, lapins, chevaux, chèvres, moutons et vaches.", "Leaves, pit and fruit are toxic to birds, rabbits, horses, goats, sheep, cattle."), ['poison-avocat', 'msdvet-avocat', 'manchester-latex']),
 'Mangifera indica': ('partie', CHAIR, ("Peau du fruit et sève : peuvent provoquer une réaction de la peau (eczéma de contact).", "Fruit skin and sap: can cause a skin reaction (contact dermatitis)."),
    ("Allergie alimentaire à la mangue connue ; réaction croisée possible avec la noix de cajou et le sumac vénéneux.", "Mango food allergy is known; cross-reaction possible with cashew and poison ivy."), None, ['dermnet-mangue']),
 'Pyrus communis': ('partie', CHAIR, ("Pépins : à ne pas croquer (ils libèrent du cyanure).", "Seeds: do not chew them (they release cyanide)."), None, None, ['cfs-toxines', 'mpi-cyano']),
 'Malus domestica': ('partie', CHAIR, ("Pépins : à ne pas croquer (ils libèrent du cyanure).", "Seeds: do not chew them (they release cyanide)."), None, None, ['cfs-toxines', 'mpi-cyano', 'fda']),
 'Prunus armeniaca': ('partie', CHAIR, NOYAU, None, None, ['anses-abricot', 'acia', 'cfs-toxines']),
 'Prunus avium': ('partie', CHAIR, NOYAU, None, None, ['acia', 'cfs-toxines']),
 'Prunus cerasus': ('partie', CHAIR, NOYAU, None, None, ['acia', 'cfs-toxines']),
 'Prunus domestica': ('partie', CHAIR, NOYAU, None, None, ['acia', 'cfs-toxines']),
 'Prunus persica': ('partie', CHAIR, NOYAU, None, None, ['acia', 'cfs-toxines']),
 'Eriobotrya japonica': ('partie', MURE, ("Graines, même en poudre : à ne pas manger (libèrent du cyanure).", "Seeds, even powdered: do not eat (they release cyanide)."), None, None, ['tokyo-nefle', 'mpi-cyano']),
 'Solanum tuberosum': ('partie', ("Tubercule cuit, ni vert ni germé : aliment courant.", "Cooked tuber, neither green nor sprouted: common food."), ("Parties vertes, germes, feuilles, tiges et baies : toxiques, même cuits (solanine).", "Green parts, sprouts, leaves, stems and berries: toxic, even cooked (solanine)."), LATEX, None, ['sc-glyco', 'oms', 'manchester-latex']),
 'Solanum lycopersicum': ('partie', ("Fruit mûr : aliment courant.", "Ripe fruit: common food."), ("Tiges et feuilles : à ne pas manger. Tomates vertes : avec modération (glycoalcaloïdes).", "Stems and leaves: do not eat. Green tomatoes: in moderation (glycoalkaloids)."), LATEX, None, ['sc-glyco', 'oms', 'manchester-latex']),
 'Solanum melongena': ('partie', ("Fruit : aliment courant.", "Fruit: common food."), ("Parties vertes : à éviter (solanine).", "Green parts: avoid (solanine)."), None, None, ['oms']),
 'Carica papaya': ('partie', MURE, ("Fruit vert (latex) : déconseillé, surtout pendant la grossesse ; irrite la peau, et l'œsophage en grande quantité.", "Unripe fruit (latex): not advised, especially in pregnancy; irritates the skin, and the oesophagus in large amounts."), LATEX, None, ['ml-papaye', 'manchester-latex']),
 'Punica granatum': ('partie', ("Grains et jus : aliment courant.", "Seeds and juice: common food."), ("Racine, tige et écorce du fruit : à ne pas manger (substances nocives).", "Root, stem and fruit peel: do not eat (harmful substances)."), None, None, ['msk-grenade', 'nccih-grenade']),
 'Annona muricata': ('partie', ("Pulpe sans graines : aliment courant.", "Pulp without seeds: common food."), ("Graines et écorce : toxiques. Fruit, feuilles et écorce contiennent aussi des substances toxiques pour les nerfs (acétogénines).", "Seeds and bark: toxic. Fruit, leaves and bark also contain nerve toxins (acetogenins)."), None, None, ['fda-corossol', 'ifas-annona']),
 'Annona squamosa': ('partie', ("Pulpe sans graines : aliment courant.", "Pulp without seeds: common food."), ("Graines et écorce : toxiques.", "Seeds and bark: toxic."), None, None, ['ifas-annona']),
 'Myristica fragrans': ('partie', ("Petite quantité comme épice : aliment courant.", "Small amounts as a spice: common food."), ("Noix, macis et huile en grande quantité : intoxication (hallucinations, convulsions).", "Nutmeg, mace and oil in large amounts: poisoning (hallucinations, seizures)."), None, None, ['ml-muscade']),
 'Linum usitatissimum': ('partie', ("Graines cuites, ou en petite quantité : aliment courant.", "Seeds cooked, or in small amounts: common food."), ("Graines crues moulues : à éviter chez les jeunes enfants, quantité limitée chez l'adulte (cyanure).", "Raw ground seeds: avoid for young children, limited amounts for adults (cyanide)."), None, None, ['bfr-lin']),
 'Capsicum frutescens': ('partie', ("Fruit, comme épice : aliment courant.", "Fruit, as a spice: common food."), ("Jus et huile du fruit : brûlent la peau et les yeux.", "Juice and oil of the fruit: burn the skin and eyes."), None, None, ['poison-piment']),
 'Sorghum bicolor': ('partie', ("Grain : aliment courant.", "Grain: common food."), ("Feuilles et jeune plante : à ne pas manger (cyanure).", "Leaves and young plant: do not eat (cyanide)."), None, None, ['mpi-cyano', 'jecfa']),

 'Manihot esculenta': ('fort', ("Racine bien préparée et cuite : aliment courant.", "Properly prepared, cooked root: common food."), ("Racine et feuilles crues ou mal préparées, surtout le manioc amer : intoxication au cyanure, parfois mortelle.", "Raw or poorly prepared root and leaves, especially bitter cassava: cyanide poisoning, sometimes fatal."), None, None, ['cfs-toxines', 'acia', 'mpi-cyano']),
 'Blighia sapida': ('fort', ("Arille mûr d'un fruit ouvert tout seul sur l'arbre : aliment courant.", "Ripe aril of a fruit that opened by itself on the tree: common food."), ("Fruit pas mûr, graines et enveloppe : très toxiques (hypoglycine), coma et décès possibles.", "Unripe fruit, seeds and rind: very toxic (hypoglycin), coma and death possible."), None, None, ['acia', 'fda']),
 'Colocasia esculenta': ('fort', ("Tubercule bien cuit : aliment courant.", "Thoroughly cooked corm: common food."), ("Toute la plante crue : toxique (oxalate de calcium), douleur et gonflement de la bouche et de la gorge.", "The whole raw plant: toxic (calcium oxalate), pain and swelling of the mouth and throat."), None, None, ['ncsu-taro', 'qld-taro']),
 'Phaseolus vulgaris': ('fort', ("Haricots bien cuits à l'eau bouillante : aliment courant.", "Beans thoroughly boiled: common food."), ("Haricots crus ou pas assez cuits : toxiques (lectine), vomissements et diarrhée.", "Raw or undercooked beans: toxic (lectin), vomiting and diarrhoea."), None, None, ['oms', 'cfs-toxines', 'fda']),
 'Phaseolus lunatus': ('fort', ("Grains longuement bouillis, eau jetée : aliment courant.", "Beans boiled for a long time, water discarded: common food."), ("Grains crus ou mal cuits : libèrent du cyanure.", "Raw or poorly cooked beans: release cyanide."), None, None, ['osu-lima', 'jecfa']),
 'Lablab purpureus': ('fort', ("Jeunes gousses cuites, grains secs longuement bouillis en changeant l'eau : aliment courant.", "Cooked young pods, dry beans boiled with several changes of water: common food."), ("Grains secs mal cuits, en quantité : toxiques (cyanure), vomissements, convulsions.", "Poorly cooked dry beans, in quantity: toxic (cyanide), vomiting, convulsions."), None, None, ['ncsu-lablab']),
 'Anacardium occidentale': ('fort', ("Amande décortiquée et bien grillée : aliment courant.", "Shelled, fully roasted kernel: common food."), ("Coque et noix brute : huile très irritante, réaction de la peau, y compris si la noix en est souillée.", "Shell and raw nut: strongly irritant oil, skin reaction, including from contaminated nuts."), ("Allergie à la noix de cajou parfois grave (anaphylaxie) ; réaction croisée avec la pistache.", "Cashew allergy can be severe (anaphylaxis); cross-reaction with pistachio."), None, ['dermnet-cajou']),
 'Dioscorea dumetorum': ('fort', ("Tubercule longuement trempé, lavé et cuit : aliment courant.", "Tuber soaked at length, washed and cooked: common food."), ("Tubercule cru ou mal préparé : toxique (dioscorine), paralysie possible.", "Raw or poorly prepared tuber: toxic (dioscorine), paralysis possible."), None, None, ['purdue-dumetorum', 'revue-ignames']),
 'Dioscorea bulbifera': ('fort', None, ("Tubercule cru ou mal préparé : toxique (diosbulbine), paralysie possible.", "Raw or poorly prepared tuber: toxic (diosbulbin), paralysis possible."), None, None, ['revue-ignames']),
 'Dioscorea hispida': ('fort', None, ("Tubercule cru ou mal préparé : intoxication au cyanure.", "Raw or poorly prepared tuber: cyanide poisoning."), None, None, ['gadung']),
 'Canavalia ensiformis': ('fort', None, ("Graines : toxiques sans une préparation qui retire leurs toxines.", "Seeds: toxic unless prepared to remove their toxins."), None, None, ['purdue-canavalia']),
 'Pangium edule': ('fort', ("Amande longuement bouillie, trempée ou fermentée : aliment courant.", "Kernel boiled at length, soaked or fermented: common food."), ("Graine crue ou mal préparée : toxique (cyanure).", "Raw or poorly prepared seed: toxic (cyanide)."), None, None, ['nparks-pangium']),
 'Lupinus albus': ('fort', ("Graines douces ou désamérisées : aliment courant.", "Sweet or debittered seeds: common food."), ("Graines amères : toxiques (alcaloïdes), atteinte du système nerveux, du cœur et de la digestion.", "Bitter seeds: toxic (alkaloids), affect the nervous system, circulation and digestion."), None, None, ['bfr-lupin']),
 'Ginkgo biloba': ('fort', ("Quelques graines cuites, jamais pour les enfants : aliment courant.", "A few cooked seeds, never for children: common food."), ("Graines crues, ou cuites en quantité : vomissements, convulsions, décès possible.", "Raw seeds, or cooked in quantity: vomiting, convulsions, death possible."), None, None, ['cfs-toxines']),
 'Phytolacca americana': ('fort', None, ("Toute la plante est toxique, surtout racine, feuilles et tiges ; même cuite, elle reste déconseillée.", "The whole plant is toxic, especially root, leaves and stems; not recommended even cooked."), None, None, ['ml-phytolaque']),
 'Lagenaria siceraria': ('fort', ("Fruit non amer : aliment courant.", "Non-bitter fruit: common food."), ("Fruit amer, même cuit : toxique (cucurbitacines), vomissements, saignements digestifs. Goût amer : recracher.", "Bitter fruit, even cooked: toxic (cucurbitacins), vomiting, digestive bleeding. If it tastes bitter, spit it out."), None, None, ['pubmed-calebasse', 'anses-courges']),
 'Prunus amygdalus': ('fort', ("Amande douce : aliment courant.", "Sweet almond: common food."), ("Amande amère : très toxique (cyanure) ; quelques-unes peuvent tuer un enfant.", "Bitter almond: very toxic (cyanide); a few can kill a child."), None, None, ['jecfa', 'mpi-cyano']),
 'Vicia faba': ('fort', ("Graines : aliment courant.", "Beans: common food."), ("Déficit en G6PD (favisme) : à éviter sous toutes les formes, anémie brutale parfois mortelle.", "G6PD deficiency (favism): avoid in any form, sudden and sometimes fatal anaemia."), None, None, ['anses-favisme']),
 'Momordica charantia': ('fort', ("Fruit cuisiné : aliment courant.", "Cooked fruit: common food."), ("Graines : toxiques (maux de tête, fièvre, coma). Grossesse : à éviter.", "Seeds: toxic (headache, fever, coma). Pregnancy: avoid."), None, None, ['msk-margose']),

 # Signal humain rapporté sans partie connue, mais mise en garde sourcée pour les animaux.
 'Allium cepa': ('general', None, None, None, ("Toxique pour les chats et les chiens.", "Toxic to cats and dogs."), ['aspca']),
 'Vitis vinifera': ('general', None, None, None, ("Raisins frais et secs dangereux pour les chiens (reins).", "Grapes and raisins are dangerous for dogs (kidneys)."), ['aspca']),
 'Theobroma cacao': ('general', None, None, None, ("Cacao et chocolat toxiques pour les animaux de compagnie.", "Cocoa and chocolate are toxic to pets."), ['aspca']),
}
# Plantes liées à un aliment, mais dont l'alerte d'origine ne change pas du tout.
INCHANGEES = {'Cannabis sativa', 'Papaver somniferum'}

def main():
    d = sys.argv[1] if len(sys.argv) > 1 else '/tmp/db'
    root = os.path.join(os.path.dirname(__file__), '..', '..', 'app/src/main/assets')
    c = sqlite3.connect(f'{d}/medecine.db'); c.execute(f"ATTACH '{d}/nutrition.db' AS n"); c.execute(f"ATTACH '{d}/catalogue.db' AS k")
    food = {r[0] for r in c.execute('SELECT DISTINCT sp FROM n.link')}
    with open(f'{root}/identification/aliments.tsv') as f: food |= {l.split('\t')[3].strip() for l in f if l.count('\t') >= 3} - {''}
    signal = {}
    for sp, t in c.execute('SELECT s.name, g.text FROM guard g JOIN species s ON s.id = g.species_id WHERE g.kind = 1'): signal.setdefault(sp, set()).add(t)
    out = {}
    for sp, (niv, mange, risque, al, an, src) in R.items():
        assert c.execute('SELECT 1 FROM k.species WHERE name = ?', (sp,)).fetchone(), f'nom non accepté : {sp}'
        assert all(s in S for s in src) and src, sp
        assert niv == 'general' or risque, sp
        e = {'niveau': niv}
        for k, v in (('mange', mange), ('risque', risque), ('allergie', al), ('animaux', an)):
            if v: e[k] = {'fr': v[0], 'en': v[1]}
        e['sources'] = [{'titre': S[s][0], 'url': S[s][1]} for s in src]
        assert 'sans danger' not in json.dumps(e, ensure_ascii=False) and ' is safe' not in json.dumps([mange, risque])
        out[sp] = e
    touched = {s for s in signal if s in food}
    for sp in sorted(touched - set(out) - INCHANGEES): out[sp] = {'niveau': 'general'}
    import re
    grave = re.compile('fatal|homicide|suicide|arrow|criminal|mortel', re.I)
    for sp, e in out.items():
        if e['niveau'] == 'partie': assert not any(grave.search(t) for t in signal.get(sp, ())), f'signal grave adouci : {sp}'
    os.makedirs(f'{root}/securite', exist_ok=True)
    with open(f'{root}/securite/parties.json', 'w') as f: json.dump(dict(sorted(out.items())), f, ensure_ascii=False, indent=1); f.write('\n')
    n = lambda k: [s for s, e in out.items() if e['niveau'] == k]
    print('plantes alimentaires avec signal Duke :', len(touched)); [print(k, len(n(k)), n(k)) for k in ('fort', 'partie', 'general')]
    print('ajoutées sans signal Duke :', sorted(set(R) - set(signal)))
    print('hors aliments liés :', sorted(set(R) - food))
main()
