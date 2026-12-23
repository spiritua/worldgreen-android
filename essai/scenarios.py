import sys, time
sys.path.insert(0, 'essai')
from lib import *

def loupe_ouvre(): tap(r'^Rechercher —|^Recherche :|^Search', wait=10)
def cherche(q, nom, m=1):
    if not find('^Fermer la recherche$'): loupe_ouvre()
    time.sleep(1); efface(); ecrit(q); time.sleep(5); tap('^Fermer la recherche$', must=False); time.sleep(2)
    for i in range(m): shot(f'{nom}-{i}'); say(f'RECHERCHE {q} ({i})'); bas()
    haut()
def ouvre(q, nom):
    cherche(q, 'liste-' + q.replace(' ', '-'))
    h = cherche_bas(nom, 6)
    if h: tapxy(*centre(h)); time.sleep(6); return True
    log('FICHE INTROUVABLE', q, nom); shot('fiche-introuvable'); return False
def raz(): sh(f'am force-stop {P}'); lance(); time.sleep(12)
def aliments():
    depart(); tap(K('home_tab_foods')); time.sleep(3); shot('aliments'); say('aliments'); bas(); shot('aliments-1'); say('suite'); haut()
    for q in ('kidney beans boiled', 'coeur de palmier', 'plantain', 'igname', 'riz blanc cuit'): cherche(q, q.replace(' ', '-'), 2)
    if ouvre('broccoli raw', '(?i)^brocoli, cru'):
        shot('brocoli'); say('BROCOLI'); tap('^USDA SR Legacy$', must=True); time.sleep(2); shot('brocoli-sr'); say('BROCOLI SR'); pages('brocoli', 8, .55); back(); haut()
    if ouvre('haricot rouge sec', '(?i)^haricot rouge'):
        shot('haricot'); say('HARICOT'); tap('^Ciqual$', must=False); time.sleep(2); shot('haricot-ciqual'); say('HARICOT CIQUAL'); back(); haut()
    if ouvre('igname', '(?i)^igname, boui'): time.sleep(2); shot('igname'); pages('igname', 12, .55); back(); haut()
def classements():
    depart(); tap(K('home_tab_foods')); time.sleep(3)
    tap(K('food_tool_rank')); time.sleep(3); shot('classer'); say('classer'); bas(); shot('classer-1'); say('classer suite'); back(); time.sleep(1)
    tap(K('food_tool_compare')); time.sleep(3); shot('comparer'); say('comparer'); back(); time.sleep(1)
    tap('^Filtres|^Filtrer', must=False); time.sleep(4); shot('filtres'); say('filtres'); tap(K('flt_p_iron'), must=False); time.sleep(4); shot('fer'); say('riches en fer'); bas(); shot('fer-1'); say('fer suite')
def plantes():
    depart()
    for q, nom in (('mangifera indica', 'Mangifera indica'), ('acalypha abingdonii', 'Acalypha abingdonii'), ('brassica oleracea', 'Brassica oleracea'), ('zamioculcas zamiifolia', 'Zamioculcas')):
        if ouvre(q, nom): time.sleep(8); shot('haut-' + q.split()[0]); say(q); bas(.3); shot('suite-' + q.split()[0]); say(q + ' suite')
        raz()
    if ouvre('brassica oleracea', 'Brassica oleracea'): cherche_bas('Nutrition', 20); shot('nutrition'); say('nutrition')
joue({'aliments': aliments, 'classements': classements, 'plantes': plantes}[sys.argv[1]])
