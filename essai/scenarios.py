import sys, time, re, os, subprocess, urllib.request
sys.path.insert(0, 'essai')
import lib; from lib import *

def demarrage():
    installe(); t0 = time.time(); r = lance(); log('PREMIER LANCEMENT\n', r); shot('t0'); vus = set(); fin = None
    while time.time() - t0 < 300:
        t = texts(); e = round(time.time() - t0)
        pr = [x for x in t if 'Préparation' in x]
        k = pr[0] if pr else ('prêt' if any('espèces ·' in x for x in t) else 'autre')
        if k not in vus: vus.add(k); log(f'  {e} s : {k}'); shot(f'attente-{e}s')
        if k == 'prêt': fin = e; break
    log('MESURE catalogue prêt (s) :', fin); mem('accueil, 1er lancement')
    for i in range(12):
        s = sh(f'ls -l /data/data/{P}/files/* /data/data/{P}/databases 2>/dev/null | grep -E "db|tsv" ; df -h /data | tail -1'); time.sleep(10)
        if i in (0, 11): log('fichiers', i*10, 's\n', s)
    mem('accueil, 2 min'); incidents('premier')
    sh(f'am force-stop {P}'); time.sleep(2); t0 = time.time(); log('DEUXIÈME LANCEMENT', re.findall(r'TotalTime: \d+', lance())); attend('espèces ·', 60); log('MESURE 2e lancement, liste affichée (s) :', round(time.time()-t0, 1)); shot('deuxieme'); mem('2e lancement')
    adb('logcat', '-c'); ko = 0
    for i in range(12):   # démarrages à froid ; un sur trois après effacement des données (vrai premier lancement)
        sh(f'am force-stop {P}'); neuf = i % 3 == 2
        if neuf: sh(f'pm clear {P}'); [sh(f'pm grant {P} android.permission.{x}') for x in ('CAMERA', 'ACCESS_FINE_LOCATION')]
        if i >= 9: sh('settings put global hide_error_dialogs 1')
        time.sleep(1); r = lance(); time.sleep(4)
        if i % 2: tap(K('tab_identify'), wait=10, must=False)
        time.sleep(8); ok = devant() and bool(pid()); ko += not ok
        log(f'DÉMARRAGE {i+1} {"neuf" if neuf else "froid"} {re.findall(r"TotalTime: \d+", r)} devant={ok} pid={pid()}')
        if not ok: shot(f'ferme-{i}')
    log('DÉMARRAGES RATÉS :', ko); incidents('froids')
    adb('logcat', '-c'); sh(f'pm clear {P}'); lance(); time.sleep(3); sh(f'am force-stop {P}'); log('préparation interrompue à 3 s'); lance(); log('reprise :', pret(240)); shot('reprise')
    log(sh('ls -t /data/anr /data/tombstones 2>/dev/null | head')); a = sh('ls -t /data/anr | head -1').strip()
    if a: open(f'{OUT}/anr.txt', 'w').write(sh(f'cat /data/anr/{a}')[:60000])

def chevauche(nom):
    """Le bouton de défilement ne doit toucher aucun élément cliquable."""
    ns = nodes(); b = [x for x in ns if (x.get('content-desc') or '').startswith('Bouton de défilement')]
    if not b: log('PLACE', nom, 'pas de bouton'); return
    B = box(b[0]); mal = []
    for x in ns:
        if x is b[0] or x.get('clickable') != 'true' or x.get('package') != P: continue
        q = box(x)
        if min(q[2], B[2]) - max(q[0], B[0]) > 1 and min(q[3], B[3]) - max(q[1], B[1]) > 1 and not 'Herbier :' in label(x): mal.append((label(x)[:40], q))
    log('PLACE', nom, 'rangé' if B[2] - B[0] < W * .08 else 'entier', B, 'CHEVAUCHE ' + str(mal) if mal else 'libre')
def places():
    depart()
    def tour(nom, n=3):
        for i in range(n): time.sleep(1.5); chevauche(f'{nom}-{i}'); shot(f'{nom}-{i}'); bas(.33)
    tour('plantes'); haut(); tap(K('home_tab_foods')); tour('aliments', 2); haut(); tap(K('home_tab_plants')); time.sleep(2)
    if ouvre('mangifera indica', 'Mangifera indica'):
        tour('fiche', 4); raz()
    if ouvre('moringa oleifera', 'Moringa oleifera'): tour('moringa', 5); raz()
    tap('^Filtres'); time.sleep(5); tour('filtres', 2); raz()
    onglet('tab_map'); time.sleep(5); carte_cherche('zzz', 'zzz'); chevauche('recherche-carte'); shot('recherche-carte'); back(); time.sleep(1); back(); raz()
    b = bouton(); log('BOUTON', b); bas(.33); time.sleep(2); b = bouton()
    if b: tapxy(*b); time.sleep(1); shot('sorti'); log('sorti', bouton()); time.sleep(5); log('rentré', bouton())
def autour():
    installe(); position(); lance(); pret(); time.sleep(12); onglet('tab_map'); time.sleep(6); shot('carte'); tap(K('carte_near')); tap(K('carte_continue'), must=False, wait=3); time.sleep(25); shot('autour'); say('autour'); chevauche('autour'); swipe(.5, .8, .5, .7); time.sleep(2); shot('autour-2'); chevauche('autour-2'); carte_cherche('zamioculcas', 'Zamioculcas'); shot('zz')
def tablette():
    """Sans défilement au doigt avant les onglets : sur l'émulateur lent, un glissement est parfois pris pour un toucher et ouvre une fiche."""
    depart(); shot('plantes'); a = lib.W, lib.H; on = (('identifier', 'tab_identify'), ('carte', 'tab_map'), ('profil', 'tab_profile'), ('accueil', 'tab_home'))
    tap(K('home_tab_foods')); time.sleep(4); shot('aliments'); tap(K('home_tab_plants')); time.sleep(2)
    for nom, k in on: onglet(k); time.sleep(4); shot(nom)
    time.sleep(15); shot('accueil-15s'); tourne(1); lib.W, lib.H = a[1], a[0]; time.sleep(15); shot('paysage-accueil')
    tap(K('home_tab_foods')); time.sleep(4); shot('paysage-aliments'); tap(K('home_tab_plants')); time.sleep(2)
    for nom, k in on: onglet(k); time.sleep(4); shot('paysage-' + nom)
    if ouvre('mangifera indica', 'Mangifera indica'): time.sleep(3); shot('paysage-fiche'); bas(); shot('paysage-fiche-bas')
def toxicite():
    """Alertes des plantes alimentaires : fiches plante, fiche aliment, identification."""
    depart(); mots = 'Mort-aux-rats|Raticide|Parties à éviter|aliment à risque|Signal de toxicité|dangereuse possible|partie non précisée|aliment courant'
    def bilan(nom): log('ALERTE', nom, [x[:230] for x in texts() if re.search(mots, x)])
    for q, nom in (('manihot esculenta', 'Manihot esculenta'), ('persea americana', 'Persea americana'), ('blighia sapida', 'Blighia sapida'), ('lactuca sativa', 'Lactuca sativa'), ('conium maculatum', 'Conium maculatum')):
        if ouvre(q, nom): time.sleep(2); shot('fiche-' + q.split()[0]); bilan(q); bas(.3); shot('fiche-' + q.split()[0] + '-2'); bilan(q + ' 2'); back(); time.sleep(3)
    onglet('tab_identify'); time.sleep(4); tap(K('idn_mode_produce')); galerie('mangue'); time.sleep(12); shot('mangue'); bilan('mangue')
    tap('^Afficher$|^Voir$|Parties à éviter|Signal de toxicité', must=False, wait=3); time.sleep(2); shot('mangue-ouverte'); bilan('mangue ouverte')
    tap_bas(K('idn_open_food'), 6, must=False); time.sleep(6); shot('aliment'); bilan('aliment'); bas(.3); shot('aliment-2'); bilan('aliment 2')
def controle():
    """Pomme, niébé, igname bulbifère en français, puis pomme et Identifier en anglais."""
    depart(); mots = 'Parties à éviter|aliment à risque|Signal|dangereuse|aliment courant|Parts to avoid|known risk|common food|Toxicity|foie|Seeds|Pépins'
    def bilan(nom): log('ALERTE', nom, [x[:230] for x in texts() if re.search(mots, x)])
    for q, nom in (('malus domestica', 'Malus domestica'), ('vigna unguiculata', 'Vigna unguiculata'), ('dioscorea bulbifera', 'Dioscorea bulbifera')):
        if ouvre(q, nom): bas(.3); time.sleep(2); shot('fr-' + q.split()[0]); bilan(q); back(); time.sleep(3)
    sh(f'cmd locale set-app-locales {P} --locales en'); time.sleep(12); shot('en-accueil')
    onglet('tab_identify'); time.sleep(4); tap(K('idn_mode_produce')); galerie('mangue'); time.sleep(12); shot('en-mangue'); bilan('EN mangue')
    tap('^Parts to avoid', must=False, wait=3); time.sleep(2); shot('en-mangue-ouverte'); bilan('EN mangue ouverte')
def allergie():
    depart()
    if ouvre('arachis hypogaea', 'Arachis hypogaea'): bas(.3); time.sleep(2); shot('fiche-arachide'); log('ALLERGIE', [x[:200] for x in texts() if 'llerg' in x]); back(); time.sleep(3)
    onglet('tab_identify'); time.sleep(4); tap(K('idn_mode_produce')); galerie('mangue'); time.sleep(12); shot('identifier'); bas(.35); time.sleep(1); shot('identifier-2'); log('ALLERGIE', [x[:200] for x in texts() if 'llerg' in x])
    sh(f'cmd locale set-app-locales {P} --locales en'); time.sleep(12); shot('en'); log('EN', [x[:200] for x in texts() if 'llerg' in x or 'Source' in x])
def temps():
    return dict(re.findall(r'WgDemarrage: (\w+) (\d+) ms', adb('logcat', '-d', '-s', 'WgDemarrage')))
def vitesse():
    """Durées mesurées par l'appli elle-même (uiautomator attend l'immobilité et fausse la mesure)."""
    installe(); adb('root'); time.sleep(4); adb('wait-for-device'); lance(); time.sleep(75); log('PREMIER', temps()); r = []
    for i in range(12):
        sh(f'am force-stop {P}'); time.sleep(3)
        if i % 2: sh('sync; echo 3 > /proc/sys/vm/drop_caches')
        adb('logcat', '-c'); lance(); time.sleep(14); t = temps(); r.append(t); log('OUVERTURE', i + 1, 'cache vidé' if i % 2 else 'cache chaud', t); i or shot('ouverture')
    for k in ('liste', 'fiches', 'catalogue', 'ouverture'):
        for n, q in (('chaud', r[::2]), ('froid', r[1::2])):
            v = sorted(int(x[k]) for x in q if k in x); log('MÉDIANE', k, n, v[len(v)//2] if v else None, v)
    sh(f'am force-stop {P}'); time.sleep(2); sh(f'am start -W -S --start-profiler /data/local/tmp/p.trace --sampling 1000 -n {P}/.MainActivity', t=60); time.sleep(9); sh(f'am profile stop {P}'); time.sleep(6)
    sh('gzip -f /data/local/tmp/p.trace'); adb('pull', '/data/local/tmp/p.trace.gz', f'{OUT}/p.trace.gz')
def services():
    """Redémarrage provoqué des services Google Play t secondes après l'ouverture : l'appli survit-elle ?"""
    installe(); adb('root'); time.sleep(4); adb('wait-for-device'); lance(); time.sleep(60); bilan = {}
    for tour in range(6):
        for t in (6, 12, 18, 25, 45):
            sh(f'am force-stop {P}'); time.sleep(2); lance(); time.sleep(t); a = pid()
            lien = 'FontsProvider' in sh(f'dumpsys activity providers com.google.android.gms | grep -E "FontsProvider|{P}" | grep -B1 {P}')
            sh('kill -9 $(pidof com.google.android.gms.persistent)'); time.sleep(3); vit = bool(a) and pid() == a
            bilan.setdefault(t, []).append(vit); log('SERVICES', t, 's', 'vivante' if vit else 'FERMÉE', 'lien' if lien else ''); time.sleep(6)
    log('BILAN', {t: f'{v.count(False)}/{len(v)}' for t, v in bilan.items()}); [log(x[-240:]) for x in incidents('services') if 'depends on' in x][:4]
def anciens():
    """Conditions exactes du run où l'appli avait disparu : dialogues d'erreur cachés, premier lancement juste après le démarrage de l'émulateur."""
    adb('logcat', '-G', '16M'); adb('install', '-g', lib.APK, t=240); 'anglais' in CONF or sh(f'cmd locale set-app-locales {P} --locales fr')
    sh('settings put global hide_error_dialogs 1'); adb('logcat', '-c'); sh(f'am start -n {P}/.MainActivity')
    for i in range(12): time.sleep(5); log(5*(i+1), 's devant', devant(), 'pid', pid(), sh('cat /proc/loadavg').strip())
    shot('apres-60s'); log(say('langue affichée')[:200]); incidents('premier')

def relances():
    """Écran recréé (rotation, langue, thème) pendant les premières secondes : la bannière est détruite pendant l'ouverture de sa WebView."""
    installe(); lance(); pret(); time.sleep(10); incidents('avant'); adb('logcat', '-c'); ko = 0
    for i in range(16):
        sh(f'am force-stop {P}'); sh(f'settings put system accelerometer_rotation 0; settings put system user_rotation 0'); time.sleep(1); sh(f'am start -n {P}/.MainActivity'); d = [.6, 1.2, 1.8, 2.4, 3, 3.6, 4.5, 6][i % 8]; time.sleep(d)
        if i < 8: sh('settings put system user_rotation 1')
        else: sh(f'cmd locale set-app-locales {P} --locales ' + ('en' if i % 2 else 'fr'))
        time.sleep(9); ok = bool(pid()); ko += not ok; log(f'RELANCE {i+1} après {d} s :', 'vivante' if ok else 'FERMÉE')
    log('RELANCES RATÉES :', ko); sh('settings put system user_rotation 0'); incidents('relances')
def lang_mixte():
    """Téléphone réglé en français PUIS anglais ; puis téléphone en anglais avec français choisi dans l'appli."""
    depart('fr-FR,en-US'); shot('telephone-fr-en'); log('LOCALES', sh('settings get system system_locales')); say('téléphone fr,en')
    onglet('tab_map'); shot('carte-fr-en'); say('carte fr,en')
    adb('logcat', '-c'); langue('en-US'); regle(); lance(); time.sleep(12); shot('telephone-en'); onglet('tab_profile')
    tap_bas('^Français$', 8); time.sleep(4); shot('francais-choisi'); say('français choisi dans l’appli'); haut(); shot('profil-fr'); onglet('tab_home'); time.sleep(3); shot('accueil-fr-choisi'); say('accueil, français choisi'); sh(f'am force-stop {P}'); lance(); time.sleep(12); shot('relance-fr'); say('RELANCE avec français choisi')

def loupe_ouvre(): tap(r'^Rechercher —|^Recherche :|^Search', wait=10)
def cherche(q, nom, m=2):
    if not find('^Fermer la recherche$'): loupe_ouvre()
    time.sleep(1); efface(); ecrit(q); time.sleep(5); shot(nom + '-barre'); tap('^Fermer la recherche$', must=False); time.sleep(2)
    for i in range(m): shot(f'{nom}-{i}'); say(f'RECHERCHE {q} ({i})'); bas()
    haut()
def accueil():
    depart(); shot('plantes'); say('accueil plantes'); bas(); shot('plantes-1'); say('accueil 1'); bas(); shot('plantes-2'); bas(); bas(); shot('plantes-3'); haut()
    for q, nom in (('moringa oleifera', 'scientifique'), ('ndole', 'local'), ('dacryodes edulis', 'ancien'), ('quercetin', 'molecule'), ('toux', 'usage'), ('riche en fer', 'fer'), ('zzzzqq', 'rien')): cherche(q, nom)
    loupe_ouvre(); time.sleep(1); efface(); ecrit('moringa'); time.sleep(4); tap('^Fermer la recherche$', must=False)
    h = find('^Recherche :|^Rechercher —')
    if h:
        x, y = centre(h[0]); sh(f'input swipe {x} {y} {x} {y} 900'); time.sleep(2); shot('loupe-appui-long'); say('après appui long')
    h = find('^Rechercher —|^Recherche :')
    if h: x, y = centre(h[0]); sh(f'input swipe {x} {y} {int(W*.2)} {int(H*.35)} 700'); time.sleep(2); shot('loupe-a-gauche')
    loupe_ouvre(); shot('loupe-ouverte-haut'); back(); time.sleep(1)
    tap('^Fiches complètes$', must=False); time.sleep(2); shot('fiches-completes'); tap('^Toxique$', must=False); shot('toxique'); tap('^Toxique$', must=False); tap('^Toutes les espèces$', must=False)
    tap('Parcourir par famille', wait=3, must=False) or tap_bas('Parcourir par famille', 12); time.sleep(2); shot('familles'); ecrit(''); tap('^Acanthaceae', must=False, wait=5); time.sleep(3); shot('famille'); back(); back(); haut()
    tap(K('home_tab_foods')); time.sleep(3); shot('aliments'); say('aliments'); bas(); shot('aliments-1'); haut()
    cherche('mangue', 'aliment-mangue'); mem('accueil après recherches')
    tap(K('food_tool_compare'), must=False); time.sleep(3); shot('comparer'); say('comparer'); back(); tap(K('food_tool_rank'), must=False); time.sleep(3); shot('classer'); say('classer'); back()

def ouvre(q, nom):
    haut() if False else None
    if not find('^Fermer la recherche$'): loupe_ouvre()
    time.sleep(1); efface(); ecrit(q); time.sleep(6); tap('^Fermer la recherche$'); time.sleep(1)
    h = cherche_bas(nom, 8)
    if h: tapxy(*centre(h)); time.sleep(8); return True
    log('FICHE INTROUVABLE', q, nom); shot('fiche-introuvable'); return False
def fiches():
    depart()
    # espèce du catalogue avec beaucoup de données, sans fiche complète
    if ouvre('mangifera indica', 'Mangifera indica'):
        shot('manguier-haut'); g = say('manguier'); pages('manguier', 34, .55); mem('fiche manguier'); back(); haut()
    if ouvre('moringa oleifera', 'Moringa oleifera'):
        pages('moringa', 6)
        for k in ('tab_nutrition', 'tab_chemistry', 'tab_medicine', 'tab_legal', 'tab_sources'):
            if tap(K(k), wait=6): time.sleep(1.5); pages(k, 9, .55)
        back(); time.sleep(2); ouvre('moringa oleifera', 'Moringa oleifera')
        if tap(K('m3d_open'), wait=5, must=False): time.sleep(15); shot('3d'); say('3D'); swipe(.3, .4, .7, .4); time.sleep(2); shot('3d-tournee'); back()
        back(); haut()
def fiches2():
    depart()
    if ouvre('dacryodes edulis', 'edulis'): pages('safoutier', 5); back(); haut()
    if ouvre('ocimum gratissimum', 'Ocimum gratissimum'):
        pages('ocimum', 26, .55)
        haut()
        if tap_bas('Afficher \\d+ de plus', 25, must=False): shot('chimie-plus')
        back(); haut()
    if ouvre('acalypha abingdonii', 'Acalypha abingdonii'): time.sleep(6); pages('sans-photo', 8); back(); haut()
    if ouvre('quercetin', '(?i)^quercetin'): time.sleep(8); pages('molecule', 6); back(); haut()
    if ouvre('toux', 'Usages traditionnels'): time.sleep(3); pages('usage-toux', 3); back(); haut()
    if ouvre('riche en fer', 'Plantes riches en'): time.sleep(3); pages('riches-fer', 3); back(); haut()
    tap(K('home_tab_foods')); time.sleep(3)
    if ouvre('mangue', '(?i)^mangue'): pages('aliment-mangue', 16, .55); back()
    if ouvre('epinard', '(?i)épinard'): pages('aliment-epinard', 14, .55)

def raz():   # retour à un Accueil propre, sans gestes hasardeux
    sh(f'am force-stop {P}'); lance(); time.sleep(12)
def reste():
    """Écrans pas encore vus : 3D, sources, aliments, comparer, classer, molécule, usage, riches en fer, espèce sans photo."""
    depart()
    if '3d' in CONF and ouvre('moringa oleifera', 'Moringa oleifera'):   # la vue 3D arrête l'émulateur : à essayer sur un vrai téléphone
        tap(K('m3d_open'), must=False); time.sleep(20); shot('3d'); say('3D'); swipe(.3, .4, .7, .4); time.sleep(3); shot('3d-tournee'); back(); time.sleep(2); shot('retour-3d')
        for _ in range(3): swipe(.8, .47 if H > 2000 else .72, .2, .47 if H > 2000 else .72, 500)
        tap(K('tab_sources'), must=False, wait=5); shot('sources'); say('sources')
    raz()
    if ouvre('quercetin', '(?i)^quercetin$'): time.sleep(10); pages('molecule', 3)
    raz()
    if ouvre('toux', 'Usages traditionnels'): time.sleep(4); pages('usage', 2)
    raz()
    if ouvre('riche en fer', 'Plantes riches en'): time.sleep(4); pages('riches', 2)
    raz()
    if ouvre('zamioculcas zamiifolia', 'Zamioculcas'): time.sleep(5); shot('zamioculcas')
    raz()
    if ouvre('dichapetalum gelonioides', 'Dichapetalum gelonioides'): time.sleep(8); shot('peu-connue')
    raz(); tap(K('home_tab_foods')); time.sleep(3); shot('aliments')
    tap(K('food_tool_compare')); time.sleep(3); shot('comparer'); say('comparer'); back(); time.sleep(1); tap(K('food_tool_rank')); time.sleep(3); shot('classer'); say('classer'); back()
    if ouvre('mangue', '(?i)^mangue'): pages('mangue', 12, .5)
    mem('fiche aliment')
def bouton(): h = find('^Bouton de défilement'); return centre(h[0]) if h else None
def soleil():
    """Double tap propre, puis taps isolés à plusieurs endroits."""
    depart(); time.sleep(15); b = bouton(); shot('depart'); log('BOUTON', b)
    for nom, c in (('suite', 'input tap {0} {1}; input tap {0} {1}'), ('parallele', '(input tap {0} {1} &) ; sleep 0.11; input tap {0} {1}')):
        for cote, pts in (('gauche', ((.2, None), (.08, .06), (.05, .3))), ('droite', ((.8, None), (.7, .06), (.95, .13)))):
            b = bouton()
            if not b: log('pas de bouton'); lance(); break
            sh(c.format(*b)); time.sleep(3); log(nom, cote, 'masqué :', bouton() is None)
            for x, y in pts:
                if y is None: libre(x)
                else: tapxy(W*x, H*y)
                time.sleep(2.5); b = bouton(); log('   tap', x, y, '→ bouton', b); b or shot(f'sans-{x}')
                if b: shot(f'{nom}-{cote}'); break
def loupe():
    """La loupe reste visible quand la bannière arrive : premiers lancements et rotations."""
    installe(); ko = 0
    for i in range(6):
        sh(f'pm clear {P}'); lance(); time.sleep(22); v = bool(find('^Rechercher —')); pub = bool(find('AdMob|Annonce')); ko += not v; log(f'LANCEMENT {i+1} loupe={v} pub={pub}'); v or shot(f'sans-loupe-{i}')
    for i in range(5):
        tourne(1); time.sleep(6); tourne(0); time.sleep(8); v = bool(find('^Rechercher —')); ko += not v; log(f'ROTATION {i+1} loupe={v}'); v or shot(f'rotation-{i}')
    shot('fin'); log('LOUPE ABSENTE :', ko)
def libre(x):   # tap sur une zone sans action (ligne « n espèces »)
    h = find('espèces ·'); tapxy(W*x, centre(h[0])[1] if h else H*.5)
def retours():
    """Doubles retours : flèche touchée deux fois, fiche tirée deux fois vers le bas, retour système répété."""
    depart()
    if ouvre('mangifera indica', 'Mangifera indica'):
        x, y = centre(find('^Retour$')[0]); sh(f'input tap {x} {y} & input tap {x} {y}; wait'); time.sleep(3); shot('double-fleche'); log('double flèche :', say('après double flèche')[:120])
    if ouvre('moringa oleifera', 'Moringa oleifera'):
        for _ in range(3): swipe(.5, .3, .5, .85, 120)
        time.sleep(3); shot('fiche-tiree'); log('fiche tirée :', say('après fiche tirée')[:120])
    tap(K('tab_home')); time.sleep(2); shot('accueil'); say('accueil')
def defilement():
    depart(); shot('accueil'); b = bouton(); log('BOUTON', b, 'LOUPE', [box(x) for x in find('^Rechercher —')])
    if not b: return
    d = W * .13
    def g(dx, ms=250):
        x, y = b; sh(f'input swipe {x} {y} {int(x+dx)} {y} {ms}'); time.sleep(1.5)
    g(-d); shot('gauche-1'); g(d); shot('droite-1'); say('après droite'); g(d); shot('droite-2'); say('après droite 2')
    def maintenir():
        x, y = b; sh(f'input motionevent DOWN {x} {y}'); [sh(f'input motionevent MOVE {int(x+d*i/4)} {y}') for i in range(1, 5)]; time.sleep(3); shot('maintenu'); sh(f'input motionevent UP {int(x+d)} {y}'); time.sleep(1)
    video('maintien', 9, maintenir); shot('apres-maintien'); say('après maintien')
    def dbl(): x, y = b; sh(f'input tap {x} {y} & input tap {x} {y}; wait')
    def gouttes():
        dbl(); time.sleep(3); log('après double tap, bouton :', bouton()); libre(.2); time.sleep(3)
    haut(); video('goutte-soleil-gauche', 14, gouttes); log('après tap à gauche :', bouton()); shot('soleil-gauche')
    b2 = bouton()
    if b2:
        b = b2; dbl(); time.sleep(3); log('masqué de nouveau :', bouton() is None); shot('masque'); libre(.8); time.sleep(3); log('après tap à droite :', bouton()); shot('soleil-droite')
    b = bouton() or b
    log('sur les autres écrans :')
    tap(K('home_tab_foods')); time.sleep(2); shot('aliments'); log(' aliments', bouton()); tap(K('home_tab_plants')); time.sleep(2)
    if ouvre('mangifera indica', 'Mangifera indica'):
        shot('fiche'); log(' fiche', bouton()); b = bouton()
        if b: g(d); shot('fiche-photo-2'); g(d); shot('fiche-photo-3'); g(-d); shot('fiche-retour'); bas(); shot('fiche-bas'); log(' fiche plus bas', bouton())
        back()
    loupe_ouvre(); time.sleep(1); shot('recherche-ouverte'); log(' recherche ouverte', bouton()); back()
    onglet('tab_map'); time.sleep(4); shot('carte'); log(' carte', bouton()); onglet('tab_identify'); time.sleep(3); shot('identifier'); log(' identifier', bouton()); onglet('tab_profile'); shot('profil'); log(' profil', bouton())

def filtres():
    depart(); tap('^Filtres', nth=0); time.sleep(5); shot('plantes'); say('filtres plantes'); tap(K('home_tab_foods')); time.sleep(3); shot('aliments'); say('filtres aliments')
    tap('^Modifier les filtres', must=False); time.sleep(2); shot('panneau'); say('panneau aliments')
    tap(K('flt_add_nutrient'), must=False); time.sleep(2); shot('nutriment-choix'); say('choix nutriment'); ecrit('fer'); time.sleep(2); shot('nutriment-fer'); say('fer'); h = find(K('flt_most')); h and tapxy(*centre(h[-1])); time.sleep(2); shot('fer'); say('fer choisi')
    tap(K('flt_add_nutrient'), must=False); time.sleep(1); ecrit('sucre'); time.sleep(2); say('sucres'); h = find(K('flt_least'))
    if h: tapxy(*centre(h[-1])); time.sleep(2)
    shot('fer-sucres'); say('fer et sucres'); tap_bas(K('flt_form_fresh'), 8, must=False); shot('frais'); say('frais')
    pages('panneau-suite', 7); tap('^Voir .* aliment', must=False); time.sleep(3); shot('resultat'); say('RÉSULTAT fer+ sucres- frais'); bas(); shot('resultat-1')
    haut(); tap('^Modifier les filtres', must=False); time.sleep(2); tap_bas('^(Haut|Élevé) \\(70', 10, must=False); say('IG élevé'); tap('^Voir .* aliment', must=False); time.sleep(2); shot('vide'); say('état vide'); tap(K('flt_clear'), must=False); time.sleep(3); shot('efface'); say('tout effacé')
    tap(K('home_tab_plants')); time.sleep(3); tap('^Modifier les filtres', must=False); time.sleep(2); shot('panneau-plantes'); say('panneau plantes'); tap(K('flt_add_zone'), must=False); time.sleep(2); ecrit('afrique centrale'); time.sleep(3); shot('zone'); say('zone'); tap('^Afrique centrale', nth=0, must=False); time.sleep(3); shot('zone-choisie'); say('zone choisie')
    pages('panneau-plantes', 8); tap('^Voir .* plante', must=False); time.sleep(4); shot('afrique-centrale'); say('RÉSULTAT Afrique centrale'); bas(); shot('afrique-centrale-1'); mem('filtres')
    haut(); tap(K('flt_clear'), must=False); time.sleep(3); shot('plantes-efface'); back(); shot('retour'); say('retour accueil')

def carte_cherche(q, nom):
    tap(K('carte_search_open'), must=False, wait=10) or tap(K('carte_search_hint')); time.sleep(1.5); efface(); ecrit(q); time.sleep(4); shot('recherche-' + q.split()[0]); h = find(nom)
    h = [x for x in h if 'EditText' not in x.get('class', '')]
    if h: tapxy(*centre(h[0])); time.sleep(10); return True
    log('carte : introuvable', q, texts()[:30]); return False
def pince(cx=.5, cy=.45):   # zoom : double tap
    x, y = int(W*cx), int(H*cy); sh(f'(input tap {x} {y} &) ; sleep 0.11; input tap {x} {y}'); time.sleep(4)
def position():   # Douala, répétée : le GPS simulé ne garde pas sa dernière position
    import threading
    def f():
        while True: subprocess.run(['adb', 'emu', 'geo', 'fix', '9.7085', '4.0483'], capture_output=True); time.sleep(2)
    threading.Thread(target=f, daemon=True).start()
def carte():
    installe(); position(); lance(); pret(); time.sleep(15); onglet('tab_map'); time.sleep(8); shot('vide'); say('carte vide')
    if carte_cherche('moringa', 'Moringa oleifera'):
        shot('moringa-zones'); say('moringa'); [pince() for _ in range(2)]; time.sleep(5); shot('moringa-densite')
    if carte_cherche('mangue', '(?i)mangue|Mangifera'): shot('mangue'); say('mangue')
    tap(K('carte_near'), must=False); time.sleep(3); shot('autour-demande'); tap(K('carte_continue'), must=False, wait=3); time.sleep(15); shot('autour'); say('Autour de moi Douala'); time.sleep(10); shot('autour-2'); tap(K('carte_near_expand'), must=False, wait=5); time.sleep(2); shot('autour-liste'); say('liste'); tap(K('carte_near_close'), must=False, wait=5) or tap(K('cd_close'), must=False, wait=3); time.sleep(3)
    if carte_cherche('mangue', '(?i)mangue|Mangifera'): time.sleep(6); shot('mangue-cameroun-0'); [pince() for _ in range(3)]; time.sleep(6); shot('mangue-zoom'); say('mangue zoom')
    if carte_cherche('prunus africana', 'Prunus africana'): shot('protegee'); say('protégée')
    if carte_cherche('cannabis sativa', 'Cannabis'): shot('interdite'); say('interdite')
    if carte_cherche('tabernanthe iboga', 'Tabernanthe iboga'): shot('iboga'); say('iboga')
    if carte_cherche('moringa', 'Moringa oleifera'):
        tap(K('communaute_filter_gbif')); time.sleep(3); shot('sans-gbif'); say('sans GBIF'); tap(K('communaute_filter_gbif')); tap(K('communaute_filter_shared')); time.sleep(2); shot('sans-worldgreen'); tap(K('communaute_filter_shared'))
    tap(K('map_rules_title')); time.sleep(2); shot('regles'); back()
    tap(K('communaute_add_here')); time.sleep(5); shot('ajout'); say('ajout'); tap(K('communaute_my_position'), must=False); time.sleep(6); shot('ajout-position'); tap(K('communaute_next')); time.sleep(2); shot('ajout-details'); say('détails'); tap(K('communaute_next')); time.sleep(4); shot('ajout-relecture'); say('relecture')
    tap_bas = lambda w, m=5: (lambda h: h and (tapxy(*centre(h[-1])), time.sleep(2)))(find(w) or (bas(.3), find(w))[1])
    # Arrêt à l'écran de connexion : sans compte, « Publier » garde seulement un brouillon sur l'émulateur.
    if '1.3' in CONF: bas()
    tap_bas(K('communaute_ack'), 5); tap_bas(K('communaute_publish'), 5); time.sleep(4); shot('ajout-resultat'); say('résultat'); tap(K('communaute_sign_in'), must=False); time.sleep(3); shot('connexion'); say('connexion'); back(); back(); mem('carte')

I = "https://inaturalist-open-data.s3.amazonaws.com/photos/"; O = "https://open-images-dataset.s3.amazonaws.com/"
IMG = dict(moringa=I+"763822327/large.jpg", mangue=O+"validation/521d40004c99ac64.jpg", papaye=O+"validation/6a31b50e248ad2ec.jpg")
def galerie(k):
    os.makedirs('/tmp/img', exist_ok=True); open(f'/tmp/img/{k}.jpg', 'wb').write(urllib.request.urlopen(urllib.request.Request(IMG[k], headers={'User-Agent': 'WorldGreen/1.0'}), timeout=60).read())
    adb('push', f'/tmp/img/{k}.jpg', f'/sdcard/Pictures/{k}.jpg'); sh(f'touch /sdcard/Pictures/{k}.jpg; content call --uri content://media --method scan_volume --arg external_primary'); time.sleep(4)
    tap(K('idn_gallery')); time.sleep(4); tap(r'^Photo (taken|prise)|^Photo'); time.sleep(10)
def camera():
    depart(); onglet('tab_identify'); time.sleep(5); shot('viseur'); say('viseur')
    galerie('moringa'); shot('moringa'); say('moringa'); pages('moringa', 5); back(); time.sleep(2)
    tap(K('idn_mode_produce')); shot('mode-fruit'); galerie('mangue'); shot('mangue'); say('MANGUE'); pages('mangue', 5); back(); time.sleep(2); galerie('papaye'); pages('papaye', 4); mem('identifier')
    tap(K('idn_open_food'), must=False, wait=4); time.sleep(4); shot('fiche-depuis-id'); onglet('tab_identify'); time.sleep(2); tap(K('idn_history'), must=False); time.sleep(2); shot('historique'); say('historique'); back(); tap(K('idn_shutter')); time.sleep(9); shot('declencheur'); say('déclencheur')

def tourne(v): sh(f'settings put system accelerometer_rotation 0; settings put system user_rotation {v}'); time.sleep(5)
def profil():
    depart(); onglet('tab_profile'); pages('profil', 7); haut()
    tap_bas(K('communaute_mine_d'), 5, must=False); time.sleep(3); shot('mes-observations'); say('mes observations'); back(); haut()
    tap_bas(K('new_plant_button'), 5, must=False); time.sleep(2); shot('nouvelle-plante'); back(); haut()
    tap_bas('^English$', 10); time.sleep(5); shot('anglais-profil'); say('anglais'); onglet('tab_home'); time.sleep(4); shot('anglais-accueil'); say('accueil anglais'); tap(K('home_tab_foods')); time.sleep(3); shot('anglais-aliments'); say('aliments anglais'); tap(K('home_tab_plants')); onglet('tab_map'); time.sleep(3); shot('anglais-carte'); say('carte anglais'); onglet('tab_identify'); time.sleep(2); shot('anglais-identifier')
    onglet('tab_profile'); tap_bas('^Français$', 10); time.sleep(4); shot('retour-francais')
    onglet('tab_home'); time.sleep(3); cherche('moringa', 'avant-rotation', 1); sizes = lib.W, lib.H
    for nom, k in (('accueil', 'tab_home'), ('identifier', 'tab_identify'), ('carte', 'tab_map'), ('profil', 'tab_profile')):
        onglet(k); time.sleep(3); tourne(1); lib.W, lib.H = sizes[1], sizes[0]; shot('paysage-' + nom); say('paysage ' + nom); tourne(0); lib.W, lib.H = sizes; shot('portrait-' + nom)
    onglet('tab_home'); time.sleep(2)
    if ouvre('mangifera indica', 'Mangifera indica'):
        tourne(1); lib.W, lib.H = sizes[1], sizes[0]; shot('paysage-fiche'); tourne(0); lib.W, lib.H = sizes; shot('portrait-fiche'); say('fiche après rotation'); back(); say('retour système')
    onglet('tab_profile'); back(); log('retour depuis Profil →', texts()[:6]); back(); time.sleep(1); log('retour depuis Accueil : appli devant =', devant()); lance(); time.sleep(4); shot('reouverte')

def avion():
    installe(); sh('cmd connectivity airplane-mode enable; svc wifi disable; svc data disable'); time.sleep(4); t = time.time(); lance(); pret(); log(f'premier lancement hors ligne : {time.time()-t:.0f} s'); time.sleep(15); shot('accueil'); say('hors ligne')
    if ouvre('mangifera indica', 'Mangifera indica'): time.sleep(5); pages('fiche', 6); back(); haut()
    if ouvre('quercetin', '(?i)^quercetin'): time.sleep(5); pages('molecule', 2); back()
    tap(K('home_tab_foods')); time.sleep(2); shot('aliments'); onglet('tab_map'); time.sleep(6); shot('carte'); say('carte hors ligne')
    if carte_cherche('moringa', 'Moringa oleifera'): shot('carte-moringa'); say('moringa hors ligne')
    tap(K('carte_near'), must=False); time.sleep(12); shot('autour'); say('autour hors ligne'); tap(K('carte_near_close'), must=False, wait=3)
    tap(K('communaute_add_here'), must=False); time.sleep(4); shot('ajout'); say('ajout hors ligne'); back(); back() if find(K('communaute_add_t')) else None; onglet('tab_identify'); time.sleep(3); shot('identifier'); say('identifier hors ligne'); tap(K('idn_shutter')); time.sleep(8); shot('identifie'); onglet('tab_profile'); shot('profil')
    sh('cmd connectivity airplane-mode disable; svc wifi enable; svc data enable'); time.sleep(20); onglet('tab_map'); time.sleep(8); shot('reseau-revenu'); say('réseau revenu')

joue(globals()[sys.argv[1]])
