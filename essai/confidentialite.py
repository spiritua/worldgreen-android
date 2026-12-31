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
    l = [x[-130:] for x in adb('logcat', '-d', '-s', 'Ads:*').splitlines() if 'annonces' in x or 'accord' in x][-3:]
    web = [x['bounds'] for x in nodes() if x.get('class') == 'android.webkit.WebView']
    log(f'PUBLICITÉ {t} : WebView à l\'écran', web or 'aucune', '\n   ', '\n    '.join(l))
def profil(): onglet('tab_profile'); haut()
def choix(): profil(); tap_bas(K('confid_ads'), 25); time.sleep(12)
def bouton(refus):
    """Le formulaire de Google est une page web : boutons trouvés par leur texte, sinon par leur place sur l'écran."""
    m = REFUS if refus else ACCORD
    h = [x for x in find(m.replace('^', '^\\s*').replace('$', '\\s*$'))]
    if h: log('bouton trouvé', label(h[0]), h[0]['bounds']); tapxy(*centre(h[0]))
    else:
        swipe(.5, .6, .5, .3); time.sleep(1); h = [x for x in nodes() if label(x).strip() == ('Do not consent' if refus else 'Consent')]
        log('bouton cherché en défilant', [x['bounds'] for x in h]); tapxy(*(centre(h[-1]) if h and box(h[-1])[2] > 0 else (W * .5, H * (.75 if refus else .69))))
    time.sleep(6)
def ouvert(): return any(x.get('class') == 'android.webkit.WebView' and box(x)[3] - box(x)[1] > H * .5 for x in nodes())
def accord():
    lance(); pret(); pub('avant 30 s'); time.sleep(45); vue('accueil-apres-30s'); pub('après 30 s')
    if 'release' in CONF:
        choix(); vue('choix-publicitaires'); tap('^Save and close$', 10); time.sleep(4); vue('choix-ferme'); return
    log('FORMULAIRE DE GOOGLE AFFICHÉ :', ouvert()); bouton(True); time.sleep(8); vue('apres-refus'); log('formulaire fermé :', not ouvert()); pub('après refus')
    choix(); vue('choix-publicitaires'); bouton(False); vue('apres-accord-profil'); onglet('tab_home'); time.sleep(20); vue('accueil-accord'); pub('après accord')
    choix(); bouton(True); onglet('tab_home'); time.sleep(8); vue('accueil-retrait'); pub('après retrait')
def pages_info():
    profil(); cherche_bas(K('confid_about'), 25); vue('profil-confidentialite')
    for k in ('confid_policy', 'confid_delete', 'confid_about'):
        profil(); tap_bas(K(k), 25); time.sleep(4); t = vue('page-' + k); log('PAGE', k, 'texte affiché :', len(t)); bas(); shot('page-' + k + '-bas'); tap(K('cd_back'), 5); time.sleep(1)
def photos():
    profil(); tap_bas('(?i)' + K('communaute_mine'), 12); time.sleep(3); tap_bas(K('communaute_sign_in'), 6); time.sleep(3); vue('connexion'); bas(.2); vue('connexion-bas')
    tap(K('communaute_email_instead')); tap(K('communaute_email')); ecrit('ana@exemple.org'); time.sleep(2); tap(K('communaute_send_code')); time.sleep(3)
    tap(K('communaute_code')); ecrit('123456'); time.sleep(2); shot('code'); tap(K('communaute_verify')); time.sleep(6); haut(); vue('mes-observations')
    if not find('Botaniste ana'):
        log('PSEUDONYME ABSENT après connexion'); sh('am force-stop ' + P); lance(); pret(); time.sleep(8); profil(); tap_bas('(?i)' + K('communaute_mine'), 12); time.sleep(6); vue('mes-observations-2'); log('PSEUDONYME après réouverture :', bool(find('Botaniste ana')))
    log('photos avant :', sql('select string_agg(name, \' \' order by name) from storage.objects'))
    tap_bas(K('communaute_delete'), 5); time.sleep(2); vue('supprimer'); h = find(K('communaute_delete')); tapxy(*centre(h[-1])); time.sleep(8); vue('supprimee')
    log('après suppression, premier effacement en panne : observations', sql('select count(*) from wg.observations'), '· photos', sql('select string_agg(name, \' \') from storage.objects'))
    sh('am force-stop ' + P); time.sleep(2); lance(); pret(); time.sleep(30)
    log('après réouverture : observations', sql('select count(*) from wg.observations'), '· photos', sql('select string_agg(name, \' \') from storage.objects'))
    pret(); profil(); tap_bas('(?i)' + K('communaute_mine'), 12); time.sleep(4); cherche_bas(K('confid_policy'), 8); vue('compte-politique'); back()
def plantnet():
    im = Image.open('app/src/main/assets/photos/iboga.jpg').convert('RGB'); im.save('/tmp/feuille.jpg', quality=95); adb('push', '/tmp/feuille.jpg', '/sdcard/Pictures/feuille.jpg'); sh('content call --uri content://media --method scan_volume --arg external_primary'); time.sleep(4)
    onglet('tab_identify'); time.sleep(4); tap(K('idn_gallery')); time.sleep(5); tap(r'^Photo (taken|prise)|^Photo'); time.sleep(25); cherche_bas(K('idn_pn_title'), 8); bas(.2); vue('plantnet')
def tout():
    installe(); sh('setprop persist.sys.timezone Europe/Paris') or adb('root'); sh('setprop persist.sys.timezone Europe/Paris; cmd alarm set-timezone Europe/Paris'); time.sleep(2)
    global_ok = True
    for f in (photos,):
        if f is not accord: sh('am force-stop ' + P); lance(); pret(); time.sleep(3)
        try: f()
        except Exception as e:
            log('ERREUR', f.__name__, repr(e)); lib.manques += 1; shot('erreur'); lance()
    log('SERVEUR', open('/tmp/serveur.log').read()[-1500:].count('STORAGE'), [x for x in open('/tmp/serveur.log') if 'STORAGE' in x])
joue(tout)
