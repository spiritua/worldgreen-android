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
- niveau « courant » : partie mangée confirmée par une source qui ne signale rien d'autre ; pas d'alerte en tête, l'usage rapporté reste
  dans la rubrique santé. Interdit si la base rapporte un signal grave (mortel, poison de flèche) ;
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
 'nc-lactuca-sativa': ("NC State Extension : Lactuca sativa", "https://plants.ces.ncsu.edu/plants/lactuca-sativa/"),
 'nc-ananas-comosus': ("NC State Extension : Ananas comosus", "https://plants.ces.ncsu.edu/plants/ananas-comosus/"),
 'nc-daucus-carota': ("NC State Extension : Daucus carota", "https://plants.ces.ncsu.edu/plants/daucus-carota/"),
 'nc-abelmoschus-esculentus': ("NC State Extension : Abelmoschus esculentus", "https://plants.ces.ncsu.edu/plants/abelmoschus-esculentus/"),
 'nc-vigna-unguiculata': ("NC State Extension : Vigna unguiculata", "https://plants.ces.ncsu.edu/plants/vigna-unguiculata/"),
 'nc-citrullus-lanatus': ("NC State Extension : Citrullus lanatus", "https://plants.ces.ncsu.edu/plants/citrullus-lanatus/"),
 'nc-allium-cepa': ("NC State Extension : Allium cepa", "https://plants.ces.ncsu.edu/plants/allium-cepa/"),
 'nc-arachis-hypogaea': ("NC State Extension : Arachis hypogaea", "https://plants.ces.ncsu.edu/plants/arachis-hypogaea/"),
 'nc-zea-mays': ("NC State Extension : Zea mays", "https://plants.ces.ncsu.edu/plants/zea-mays/"),
 'nc-brassica-oleracea': ("NC State Extension : Brassica oleracea", "https://plants.ces.ncsu.edu/plants/brassica-oleracea/"),
 'nc-petroselinum-crispum': ("NC State Extension : Petroselinum crispum", "https://plants.ces.ncsu.edu/plants/petroselinum-crispum/"),
 'nc-ocimum-basilicum': ("NC State Extension : Ocimum basilicum", "https://plants.ces.ncsu.edu/plants/ocimum-basilicum/"),
 'nc-foeniculum-vulgare': ("NC State Extension : Foeniculum vulgare", "https://plants.ces.ncsu.edu/plants/foeniculum-vulgare/"),
 'nc-glycine-max': ("NC State Extension : Glycine max", "https://plants.ces.ncsu.edu/plants/glycine-max/"),
 'nc-vitis-vinifera': ("NC State Extension : Vitis vinifera", "https://plants.ces.ncsu.edu/plants/vitis-vinifera/"),
 'nc-portulaca-oleracea': ("NC State Extension : Portulaca oleracea", "https://plants.ces.ncsu.edu/plants/portulaca-oleracea/"),
 'nc-musa-x-paradisiaca': ("NC State Extension : Musa × paradisiaca", "https://plants.ces.ncsu.edu/plants/musa-x-paradisiaca/"),
 'nc-triticum-aestivum': ("NC State Extension : Triticum aestivum", "https://plants.ces.ncsu.edu/plants/triticum-aestivum/"),
 'nc-avena-sativa': ("NC State Extension : Avena sativa", "https://plants.ces.ncsu.edu/plants/avena-sativa/"),
 'nc-salvia-rosmarinus': ("NC State Extension : Salvia rosmarinus", "https://plants.ces.ncsu.edu/plants/salvia-rosmarinus/"),
 'nc-lathyrus-oleraceus': ("NC State Extension : Lathyrus oleraceus", "https://plants.ces.ncsu.edu/plants/lathyrus-oleraceus/"),
 'nc-zingiber-officinale': ("NC State Extension : Zingiber officinale", "https://plants.ces.ncsu.edu/plants/zingiber-officinale/common-name/ginger/"),
 'ue-allergenes': ("Union européenne : règlement (UE) 1169/2011, annexe II", "https://eur-lex.europa.eu/legal-content/FR/TXT/HTML/?uri=CELEX:02011R1169-20180101"),
 'fda-coques': ("FDA (États-Unis), liste des fruits à coque de janvier 2025 : Michigan State University Extension", "https://www.canr.msu.edu/news/fda_food_allergen_guidance"),
 'fda-allergies': ("FDA (États-Unis) : Food Allergies", "https://www.fda.gov/food/nutrition-food-labeling-and-critical-foods/food-allergies"),
 'nap-moringa': ("National Academies (États-Unis) : Lost Crops of Africa II, Moringa", "https://www.nationalacademies.org/read/11763/chapter/16"),
 'msk-moringa': ("Memorial Sloan Kettering : Moringa oleifera", "https://www.mskcc.org/cancer-care/integrative-medicine/herbs/moringa-oleifera"),
 'ha-bulbifera': ("Hospital Authority Toxicology Reference Laboratory (Hong Kong) : Dioscorea bulbifera", "https://www3.ha.org.hk/toxicplant/en/dioscorea_bulbifera.html"),
 'revue-bulbifera': ("Bioactivity, toxicity and detoxification assessment of Dioscorea bulbifera L., revue (AGRIS, FAO)", "https://agris.fao.org/search/en/records/65dec2e27c7033e84bebb174"),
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
 'Dioscorea bulbifera': ('fort', None, ("Tubercules et bulbilles : toxiques pour le foie et les reins ; coma et décès possibles.", "Tubers and bulbils: toxic to the liver and kidneys; coma and death possible."), None, None, ['ha-bulbifera', 'revue-bulbifera']),
 'Dioscorea hispida': ('fort', None, ("Tubercule cru ou mal préparé : toxique (cyanure et dioscorine), paralysie possible.", "Raw or poorly prepared tuber: toxic (cyanide and dioscorine), paralysis possible."), None, None, ['gadung', 'revue-ignames']),
 'Canavalia ensiformis': ('fort', None, ("Graines : toxiques sans une préparation qui retire leurs toxines.", "Seeds: toxic unless prepared to remove their toxins."), None, None, ['purdue-canavalia']),
 'Pangium edule': ('fort', ("Amande longuement bouillie, trempée ou fermentée : aliment courant.", "Kernel boiled at length, soaked or fermented: common food."), ("Graine crue ou mal préparée : toxique (cyanure).", "Raw or poorly prepared seed: toxic (cyanide)."), None, None, ['nparks-pangium']),
 'Lupinus albus': ('fort', ("Graines douces ou désamérisées : aliment courant.", "Sweet or debittered seeds: common food."), ("Graines amères : toxiques (alcaloïdes), atteinte du système nerveux, du cœur et de la digestion.", "Bitter seeds: toxic (alkaloids), affect the nervous system, circulation and digestion."), ("Allergie : le lupin fait partie des 14 allergènes à signaler dans l'Union européenne.", "Allergy: lupin is one of the 14 allergens that must be declared in the European Union."), None, ['bfr-lupin', 'ue-allergenes']),
 'Lupinus luteus': ('fort', ("Graines douces ou désamérisées : aliment courant.", "Sweet or debittered seeds: common food."), ("Graines amères : toxiques (alcaloïdes), atteinte du système nerveux, du cœur et de la digestion.", "Bitter seeds: toxic (alkaloids), affect the nervous system, circulation and digestion."), ("Allergie : le lupin fait partie des 14 allergènes à signaler dans l'Union européenne.", "Allergy: lupin is one of the 14 allergens that must be declared in the European Union."), None, ['bfr-lupin', 'ue-allergenes']),
 'Ginkgo biloba': ('fort', ("Quelques graines cuites, jamais pour les enfants : aliment courant.", "A few cooked seeds, never for children: common food."), ("Graines crues, ou cuites en quantité : vomissements, convulsions, décès possible.", "Raw seeds, or cooked in quantity: vomiting, convulsions, death possible."), None, None, ['cfs-toxines']),
 'Phytolacca americana': ('fort', None, ("Toute la plante est toxique, surtout racine, feuilles et tiges ; même cuite, elle reste déconseillée.", "The whole plant is toxic, especially root, leaves and stems; not recommended even cooked."), None, None, ['ml-phytolaque']),
 'Lagenaria siceraria': ('fort', ("Fruit non amer : aliment courant.", "Non-bitter fruit: common food."), ("Fruit amer, même cuit : toxique (cucurbitacines), vomissements, saignements digestifs. Goût amer : recracher.", "Bitter fruit, even cooked: toxic (cucurbitacins), vomiting, digestive bleeding. If it tastes bitter, spit it out."), None, None, ['pubmed-calebasse', 'anses-courges']),
 'Prunus amygdalus': ('fort', ("Amande douce : aliment courant.", "Sweet almond: common food."), ("Amande amère : très toxique (cyanure) ; quelques-unes peuvent tuer un enfant.", "Bitter almond: very toxic (cyanide); a few can kill a child."), ("Allergie parfois grave (anaphylaxie) : l'amande fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): almond is a major food allergen."), None, ['jecfa', 'mpi-cyano', 'ue-allergenes', 'fda-allergies']),
 'Vicia faba': ('fort', ("Graines : aliment courant.", "Beans: common food."), ("Déficit en G6PD (favisme) : à éviter sous toutes les formes, anémie brutale parfois mortelle.", "G6PD deficiency (favism): avoid in any form, sudden and sometimes fatal anaemia."), None, None, ['anses-favisme']),
 'Momordica charantia': ('fort', ("Fruit cuisiné : aliment courant.", "Cooked fruit: common food."), ("Graines : toxiques (maux de tête, fièvre, coma). Grossesse : à éviter.", "Seeds: toxic (headache, fever, coma). Pregnancy: avoid."), None, None, ['msk-margose']),

 # Étape 2 : les plus courantes de la liste générale.
 'Lactuca sativa': ('partie', ("Feuilles : aliment courant.", "Leaves: common food."), ("Sève (latex blanc) : peut irriter la peau.", "Sap (white latex): can irritate the skin."), None, None, ['nc-lactuca-sativa']),
 'Ananas comosus': ('partie', ("Fruit mûr : aliment courant.", "Ripe fruit: common food."), ("Feuilles, sève et fruit cru en grande quantité : irritent la bouche, la gorge et la peau ; effet laxatif.", "Leaves, sap and large amounts of raw fruit: irritate the mouth, throat and skin; laxative effect."), None, None, ['nc-ananas-comosus']),
 'Daucus carota': ('partie', ("Racine : aliment courant.", "Root: common food."), ("Feuilles et sève : peuvent irriter la peau, surtout au soleil.", "Leaves and sap: can irritate the skin, especially in sunlight."), None, None, ['nc-daucus-carota']),
 'Abelmoschus esculentus': ('partie', ("Fruit (gombo), cru ou cuit : aliment courant.", "Pods (okra), raw or cooked: common food."), ("Poils des fruits : peuvent irriter la peau ; ils partent au lavage.", "Hairs on the pods: can irritate the skin; they wash off."), None, None, ['nc-abelmoschus-esculentus']),
 'Moringa oleifera': ('partie', ("Feuilles et gousses : aliment courant.", "Leaves and pods: common food."), ("Racine et son écorce : à éviter (alcaloïdes qui agissent sur les nerfs). Grossesse et allaitement : moringa à éviter.", "Root and root bark: avoid (alkaloids that act on the nervous system). Pregnancy and breastfeeding: avoid moringa."), None, None, ['nap-moringa', 'msk-moringa']),
 'Petroselinum crispum': ('partie', ("Feuilles, comme aromate : aliment courant.", "Leaves, as a herb: common food."), ("En grande quantité : peau sensible au soleil (brûlures).", "In large amounts: skin becomes sensitive to sunlight (burns)."), None, None, ['nc-petroselinum-crispum']),
 'Portulaca oleracea': ('partie', ("Tiges et feuilles : aliment courant.", "Stems and leaves: common food."), ("En grande quantité : risque pour les reins (oxalates).", "In large amounts: risk for the kidneys (oxalates)."), None, None, ['nc-portulaca-oleracea']),
 'Vigna unguiculata': ('courant', ("Jeunes gousses et grains : aliment courant.", "Young pods and beans: common food."), None, None, None, ['nc-vigna-unguiculata']),
 'Citrullus lanatus': ('courant', ("Fruit : aliment courant.", "Fruit: common food."), None, None, None, ['nc-citrullus-lanatus']),
 'Zea mays': ('courant', ("Grains : aliment courant.", "Kernels: common food."), None, None, None, ['nc-zea-mays']),
 'Brassica oleracea': ('courant', ("Feuilles et fleurs, crues ou cuites : aliment courant.", "Leaves and flowers, raw or cooked: common food."), None, None, None, ['nc-brassica-oleracea']),
 'Ocimum basilicum': ('courant', ("Feuilles et fleurs, comme aromate : aliment courant.", "Leaves and flowers, as a herb: common food."), None, None, None, ['nc-ocimum-basilicum']),
 'Foeniculum vulgare': ('courant', ("Feuilles, fleurs et graines : aliment courant.", "Leaves, flowers and seeds: common food."), None, None, None, ['nc-foeniculum-vulgare']),
 'Avena sativa': ('courant', ("Grain cuit : aliment courant.", "Cooked grain: common food."), None, ("Contient du gluten, l'un des 14 allergènes à signaler dans l'Union européenne.", "Contains gluten, one of the 14 allergens that must be declared in the European Union."), None, ['nc-avena-sativa', 'ue-allergenes']),
 'Salvia rosmarinus': ('courant', ("Feuilles et fleurs, comme aromate : aliment courant.", "Leaves and flowers, as a herb: common food."), None, None, None, ['nc-salvia-rosmarinus']),
 'Lathyrus oleraceus': ('courant', ("Grains, gousses et jeunes pousses : aliment courant.", "Peas, pods and young shoots: common food."), None, None, None, ['nc-lathyrus-oleraceus']),
 'Zingiber officinale': ('courant', ("Rhizome : aliment courant.", "Rhizome: common food."), None, None, None, ['nc-zingiber-officinale']),
 'Vitis vinifera': ('courant', ("Fruit : aliment courant.", "Fruit: common food."), None, None, ("Raisins frais et secs dangereux pour les chiens (reins).", "Grapes and raisins are dangerous for dogs (kidneys)."), ['nc-vitis-vinifera', 'aspca']),
 'Arachis hypogaea': ('courant', ("Graines : aliment courant.", "Seeds: common food."), None, ("Allergie parfois grave (anaphylaxie) : l'arachide fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): peanut is a major food allergen."), None, ['nc-arachis-hypogaea', 'fda-allergies']),
 'Glycine max': ('courant', ("Graines : aliment courant.", "Seeds: common food."), None, ("Allergie parfois grave (anaphylaxie) : le soja fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): soy is a major food allergen."), None, ['nc-glycine-max', 'fda-allergies']),
 'Triticum aestivum': ('courant', ("Grain cuit : aliment courant.", "Cooked grain: common food."), None, ("Allergie parfois grave (anaphylaxie) : le blé fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): wheat is a major food allergen."), None, ['nc-triticum-aestivum', 'fda-allergies']),
 'Sesamum indicum': ('courant', ("Graines : aliment courant.", "Seeds: common food."), None, ("Allergie parfois grave (anaphylaxie) : le sésame fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): sesame is a major food allergen."), None, ['fda-allergies']),
 # Signal grave rapporté (poison de flèche) : l'alerte reste en tête, la partie mangée est précisée.
 'Musa × paradisiaca': ('general', ("Fruit, cru ou cuit : aliment courant.", "Fruit, raw or cooked: common food."), None, None, None, ['nc-musa-x-paradisiaca']),

 # Allergènes majeurs sans alerte de toxicité : seule l'allergie est indiquée.
 'Juglans regia': ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : la noix fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): walnut is a major food allergen."), None, ['ue-allergenes', 'fda-allergies']),
 'Corylus avellana': ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : la noisette fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): hazelnut is a major food allergen."), None, ['ue-allergenes', 'fda-allergies']),
 'Pistacia vera': ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : la pistache fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): pistachio is a major food allergen."), None, ['ue-allergenes', 'fda-allergies']),
 'Carya illinoinensis': ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : la noix de pécan fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): pecan is a major food allergen."), None, ['ue-allergenes', 'fda-allergies']),
 'Bertholletia excelsa': ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : la noix du Brésil fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): Brazil nut is a major food allergen."), None, ['ue-allergenes', 'fda-allergies']),
 'Macadamia integrifolia': ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : la noix de macadamia fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): macadamia nut is a major food allergen."), None, ['ue-allergenes', 'fda-allergies']),
 'Macadamia tetraphylla': ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : la noix de macadamia fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): macadamia nut is a major food allergen."), None, ['ue-allergenes', 'fda-allergies']),
 'Triticum turgidum': ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : le blé fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): wheat is a major food allergen."), None, ['ue-allergenes', 'fda-allergies']),
 'Macadamia ternifolia': ('general', None, None, ("Allergie parfois grave (anaphylaxie) : la noix de macadamia fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): macadamia nut is a major food allergen."), None, ['ue-allergenes', 'fda-allergies']),
 'Apium graveolens': ('courant', None, None, ("Allergie : le céleri fait partie des 14 allergènes à signaler dans l'Union européenne.", "Allergy: celery is one of the 14 allergens that must be declared in the European Union."), None, ['ue-allergenes']),
 'Lupinus angustifolius': ('courant', None, None, ("Allergie : le lupin fait partie des 14 allergènes à signaler dans l'Union européenne.", "Allergy: lupin is one of the 14 allergens that must be declared in the European Union."), None, ['ue-allergenes']),
 'Lupinus mutabilis': ('courant', None, None, ("Allergie : le lupin fait partie des 14 allergènes à signaler dans l'Union européenne.", "Allergy: lupin is one of the 14 allergens that must be declared in the European Union."), None, ['ue-allergenes']),
 'Castanea sativa': ('courant', None, None, LATEX, None, ['manchester-latex']),
 # Liste FDA (5e édition, janvier 2025), noms scientifiques repris par la Michigan State University : Juglans nigra, californica, ailantifolia,
 # Corylus spp., Pinus spp. Tous les noisetiers ont des fruits comestibles (treesandshrubsonline.org/articles/corylus/). Pins : seulement ceux dont la
 # graine est mangée (doi 10.3390/f8100367, tableau 1 et texte ; P. cembroides et P. quadrifolia au titre des pins à pignons « piñon »).
 **{sp: ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : la noix fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): walnut is a major food allergen."), None, ['fda-coques', 'fda-allergies']) for sp in ('Juglans nigra', 'Juglans californica', 'Juglans ailantifolia')},
 **{sp: ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : la noisette fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): hazelnut is a major food allergen."), None, ['fda-coques', 'fda-allergies']) for sp in ('Corylus americana', 'Corylus chinensis', 'Corylus colchica', 'Corylus colurna', 'Corylus cornuta', 'Corylus fargesii', 'Corylus ferox', 'Corylus heterophylla', 'Corylus jacquemontii', 'Corylus maxima', 'Corylus potaninii', 'Corylus sieboldiana', 'Corylus wangii', 'Corylus wulingensis', 'Corylus yunnanensis', 'Corylus × colurnoides')},
 **{sp: ('courant', None, None, ("Allergie parfois grave (anaphylaxie) : le pignon de pin fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): pine nut is a major food allergen."), None, ['fda-coques', 'fda-allergies']) for sp in ('Pinus pinea', 'Pinus koraiensis', 'Pinus gerardiana', 'Pinus armandi', 'Pinus tabuliformis', 'Pinus yunnanensis', 'Pinus massoniana', 'Pinus edulis', 'Pinus monophylla', 'Pinus cembroides', 'Pinus quadrifolia', 'Pinus pumila', 'Pinus sibirica', 'Pinus wallichiana', 'Pinus ayacahuite', 'Pinus albicaulis', 'Pinus cembra', 'Pinus flexilis', 'Pinus lambertiana', 'Pinus monticola', 'Pinus strobiformis', 'Pinus coulteri', 'Pinus sabiniana', 'Pinus roxburghii', 'Pinus torreyana')},
 'Pinus ponderosa': ('general', None, None, ("Allergie parfois grave (anaphylaxie) : le pignon de pin fait partie des grands allergènes alimentaires.", "Allergy can be severe (anaphylaxis): pine nut is a major food allergen."), None, ['fda-coques', 'fda-allergies']),
 # Allergènes majeurs dont l'alerte générale reste.
 'Sinapis alba': ('general', None, None, ("Allergie : la moutarde fait partie des 14 allergènes à signaler dans l'Union européenne.", "Allergy: mustard is one of the 14 allergens that must be declared in the European Union."), None, ['ue-allergenes']),
 'Mutarda nigra': ('general', None, None, ("Allergie : la moutarde fait partie des 14 allergènes à signaler dans l'Union européenne.", "Allergy: mustard is one of the 14 allergens that must be declared in the European Union."), None, ['ue-allergenes']),
 '× Brassarda juncea': ('general', None, None, ("Allergie : la moutarde fait partie des 14 allergènes à signaler dans l'Union européenne.", "Allergy: mustard is one of the 14 allergens that must be declared in the European Union."), None, ['ue-allergenes']),
 'Secale cereale': ('general', None, None, ("Contient du gluten, l'un des 14 allergènes à signaler dans l'Union européenne.", "Contains gluten, one of the 14 allergens that must be declared in the European Union."), None, ['ue-allergenes']),
 'Hordeum vulgare': ('general', None, None, ("Contient du gluten, l'un des 14 allergènes à signaler dans l'Union européenne.", "Contains gluten, one of the 14 allergens that must be declared in the European Union."), None, ['ue-allergenes']),

 # Signal humain rapporté sans partie connue, mais mise en garde sourcée pour les animaux.
 'Allium cepa': ('general', ("Bulbe et feuilles, crus ou cuits : aliment courant.", "Bulb and leaves, raw or cooked: common food."), None, None, ("Toxique pour les chats et les chiens.", "Toxic to cats and dogs."), ['aspca', 'nc-allium-cepa']),
 'Theobroma cacao': ('general', None, None, None, ("Cacao et chocolat toxiques pour les animaux de compagnie.", "Cocoa and chocolate are toxic to pets."), ['aspca']),
}
# Plantes liées à un aliment, mais dont l'alerte d'origine ne change pas du tout.
INCHANGEES = {'Cannabis sativa', 'Papaver somniferum'}

# Noms de sources en anglais : seuls le pays et l'organisme changent, le titre de la page reste dans sa langue.
EN = [("liste des fruits à coque de janvier 2025", "tree nut list of January 2025"), ("Union européenne : règlement (UE) 1169/2011, annexe II", "European Union : Regulation (EU) 1169/2011, Annex II"), ("États-Unis", "United States"), ("Allemagne", "Germany"), ("Singapour", "Singapore"), ("FAO/OMS", "FAO/WHO"), ("OMS :", "WHO :"),
      ("Agence canadienne d'inspection des aliments", "Canadian Food Inspection Agency"), ("Santé Canada", "Health Canada"),
      ("Revue sur les ignames", "Review of yams"), (", revue (", ", review ("), (" : ", ": ")]
def titre_en(t):
    for a, b in EN: t = t.replace(a, b)
    return t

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
        # Absent du catalogue WCVP de l'appli, mais Pl@ntNet peut rendre ce nom.
        assert sp == 'Juglans ailantifolia' or c.execute('SELECT 1 FROM k.species WHERE name = ?', (sp,)).fetchone(), f'nom non accepté : {sp}'
        assert all(s in S for s in src) and src, sp
        assert (niv in ('general', 'courant')) == (risque is None) and (niv != 'courant' or mange or al), sp
        e = {'niveau': niv}
        for k, v in (('mange', mange), ('risque', risque), ('allergie', al), ('animaux', an)):
            if v: e[k] = {'fr': v[0], 'en': v[1]}
        e['sources'] = [{'titre': S[s][0], 'titre_en': titre_en(S[s][0]), 'url': S[s][1]} for s in src]
        assert 'sans danger' not in json.dumps(e, ensure_ascii=False) and ' is safe' not in json.dumps([mange, risque])
        out[sp] = e
    touched = {s for s in signal if s in food}
    for sp in sorted(touched - set(out) - INCHANGEES): out[sp] = {'niveau': 'general'}
    import re
    grave = re.compile('fatal|homicide|suicide|arrow|criminal|mortel', re.I)
    for sp, e in out.items():
        assert e['niveau'] != 'general' or sp in signal, f'alerte ajoutée sans signal : {sp}'
        assert not (e['niveau'] == 'courant' and sp in signal and 'mange' not in e), f'signal retiré sans source : {sp}'
        if e['niveau'] in ('partie', 'courant'): assert not any(grave.search(t) for t in signal.get(sp, ())), f'signal grave adouci : {sp}'
    os.makedirs(f'{root}/securite', exist_ok=True)
    with open(f'{root}/securite/parties.json', 'w') as f: json.dump(dict(sorted(out.items())), f, ensure_ascii=False, indent=1); f.write('\n')
    n = lambda k: [s for s, e in out.items() if e['niveau'] == k]
    print('plantes alimentaires avec signal Duke :', len(touched)); [print(k, len(n(k)), n(k)) for k in ('fort', 'partie', 'courant', 'general')]
    print('ajoutées sans signal Duke :', sorted(set(R) - set(signal)))
    print('hors aliments liés :', sorted(set(R) - food))
main()
