"""Nouveaux écrans de confidentialité, accord publicitaire et effacement des photos, sur émulateur."""
import sys, time, re, subprocess
sys.path.insert(0, 'essai')
import lib; from lib import *
from PIL import Image
REFUS = r'^(Do not consent|Ne pas autoriser|Ne pas consentir|Refuser|Reject all|Tout refuser)$'; ACCORD = r'^(Consent|Autoriser|Accept all|Tout accepter|J.accepte|Accepter)$'
def sql(q):
    r = subprocess.run(['psql', 'postgresql://postgres:local@localhost:5432/essai', '-X', '-At', '-c', q], capture_output=True, text=True); return (r.stdout or r.stderr).strip()
def vue(nom): time.sleep(1.2); shot(nom); return say(nom)
def pub(t):
    l = [x[-130:] for x in adb('logcat', '-d', '-s', 'Ads:*').splitlines() if 'Ads' in x][-3:]
    web = [x['bounds'] for x in nodes() if x.get('class') == 'android.webkit.WebView']
    log(f'PUBLICITÉ {t} : WebView à l\'écran', web or 'aucune', '\n   ', '\n    '.join(l))
def profil(): onglet('tab_profile'); haut()
def choix(): profil(); tap_bas(K('confid_ads'), 25); time.sleep(12)
def accord():
    lance(); pret(); pub('avant 30 s'); time.sleep(45); vue('accueil-apres-30s'); pub('après 30 s')
    form = bool(find(REFUS) or find(ACCORD)); log('FORMULAIRE DE GOOGLE AFFICHÉ :', form)
    if form:
        if tap(REFUS, 5, must=False): time.sleep(15); vue('apres-refus'); pub('après refus')
        choix(); vue('choix-publicitaires'); tap(ACCORD, 10); time.sleep(6); vue('apres-accord-profil'); onglet('tab_home'); time.sleep(20); vue('accueil-accord'); pub('après accord')
        choix(); tap(REFUS, 10, must=False) ; time.sleep(6); onglet('tab_home'); time.sleep(8); vue('accueil-retrait'); pub('après retrait')
    else:
        choix(); vue('choix-publicitaires')
def pages_info():
    profil(); cherche_bas(K('confid_about'), 25); vue('profil-confidentialite')
    for k in ('confid_policy', 'confid_delete', 'confid_about'):
        profil(); tap_bas(K(k), 25); time.sleep(4); t = vue('page-' + k); log('PAGE', k, 'texte affiché :', len(t)); bas(); shot('page-' + k + '-bas'); tap(K('cd_back'), 5); time.sleep(1)
def photos():
    profil(); tap_bas(K('communaute_mine'), 8); time.sleep(3); tap_bas(K('communaute_sign_in'), 6); time.sleep(3); vue('connexion'); bas(.2); vue('connexion-bas')
    tap(K('communaute_email_instead')); tap(K('communaute_email')); ecrit('ana@exemple.org'); time.sleep(1); sh('input keyevent 111'); time.sleep(1); tap_bas(K('communaute_send_code'), 4); time.sleep(3)
    tap(K('communaute_code')); ecrit('123456'); time.sleep(1); sh('input keyevent 111'); time.sleep(1); tap_bas(K('communaute_verify'), 4); time.sleep(6); haut(); vue('mes-observations')
    log('photos avant :', sql('select string_agg(name, \' \' order by name) from storage.objects'))
    tap_bas(K('communaute_delete'), 5); time.sleep(2); vue('supprimer'); h = find(K('communaute_delete')); tapxy(*centre(h[-1])); time.sleep(8); vue('supprimee')
    log('après suppression, premier effacement en panne : observations', sql('select count(*) from wg.observations'), '· photos', sql('select string_agg(name, \' \') from storage.objects'))
    sh('am force-stop ' + P); time.sleep(2); lance(); time.sleep(20)
    log('après réouverture : observations', sql('select count(*) from wg.observations'), '· photos', sql('select string_agg(name, \' \') from storage.objects'))
    pret(); profil(); tap_bas(K('communaute_mine'), 8); time.sleep(4); cherche_bas(K('confid_policy'), 8); vue('compte-politique'); back()
def plantnet():
    im = Image.new('RGB', (1600, 1200), (60, 130, 60)); im.save('/tmp/feuille.jpg'); adb('push', '/tmp/feuille.jpg', '/sdcard/Pictures/feuille.jpg'); sh('content call --uri content://media --method scan_volume --arg external_primary'); time.sleep(4)
    onglet('tab_identify'); time.sleep(4); tap(K('idn_gallery')); time.sleep(5); tap(r'^Photo (taken|prise)|^Photo'); time.sleep(25); cherche_bas(K('idn_pn_title'), 8); bas(.2); vue('plantnet')
def tout():
    installe(); sh('setprop persist.sys.timezone Europe/Paris') or adb('root'); sh('setprop persist.sys.timezone Europe/Paris; cmd alarm set-timezone Europe/Paris'); time.sleep(2)
    for f in (accord, pages_info, photos, plantnet):
        try: f()
        except Exception as e: log('ERREUR', f.__name__, repr(e)); lib.manques += 1; shot('erreur'); lance()
    log('SERVEUR', open('/tmp/serveur.log').read()[-1500:].count('STORAGE'), [x for x in open('/tmp/serveur.log') if 'STORAGE' in x])
joue(tout)
