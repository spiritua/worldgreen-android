"""Essai rapide sur émulateur : ajout sans compte, connexion, lien de retour, plante interdite, espèce protégée."""
import subprocess, time, re, os, glob, sys
import xml.etree.ElementTree as ET
os.makedirs('essai/out', exist_ok=True)
S = {}
for lang in ('values', 'values-en'):
    for f in glob.glob(f'app/src/main/res/{lang}/strings*.xml'):
        for e in ET.parse(f).getroot().iter('string'): S.setdefault(e.get('name'), []).append((''.join(e.itertext())).replace("\\'", "'"))
def K(k): return '^(' + '|'.join(re.escape(x) for x in S[k]) + ')$'   # texte français ou anglais, selon la langue de l'appareil
def adb(*a, b=False):
    try: r = subprocess.run(['adb', *a], capture_output=True, timeout=60).stdout
    except subprocess.TimeoutExpired: print('adb bloqué', a, flush=True); r = b''
    return r if b else r.decode(errors='replace')
n = 0; manques = 0
def shot(name):
    global n; n += 1; open(f'essai/out/{n:02d}-{name}.png', 'wb').write(adb('exec-out', 'screencap', '-p', b=True))
def nodes():
    for _ in range(3):
        adb('shell', 'rm', '-f', '/sdcard/u.xml'); adb('shell', 'uiautomator', 'dump', '/sdcard/u.xml'); t = adb('shell', 'cat', '/sdcard/u.xml')
        try: return [x.attrib for x in ET.fromstring(t[t.index('<'):]).iter('node')]
        except Exception: time.sleep(2)
    return []
def texts(): return [x.get('text') or x.get('content-desc') for x in nodes() if x.get('text') or x.get('content-desc')]
def fin(code):
    log = adb('logcat', '-d'); crash = [l for l in log.splitlines() if 'FATAL EXCEPTION' in l or 'ANR in com.worldgreen' in l or 'E AndroidRuntime' in l]
    print('PLANTAGES :', len(crash)); print('\n'.join(crash[:60])); print('ÉTAPES MANQUÉES :', manques); sys.exit(1 if crash else code)
def tap(what, wait=30, nth=0, must=True):
    global manques
    end = time.time() + wait
    while time.time() < end:
        hit = [x for x in nodes() if re.search(what, x.get('text') or '') or re.search(what, x.get('content-desc') or '')]
        if len(hit) > nth:
            a, b, c, d = map(int, re.findall(r'\d+', hit[nth]['bounds'])); adb('shell', 'input', 'tap', str((a+c)//2), str((b+d)//2)); time.sleep(2); return True
        time.sleep(2)
    if must:
        manques += 1; print('INTROUVABLE :', what[:80], '\n  écran :', texts()[:30], flush=True); shot('introuvable')
        if manques > 4: fin(3)
    return False
def say(t): print('==', t, '\n  ', ' | '.join(texts())[:1500], flush=True)
def cherche(q, nom): adb('shell', 'input', 'text', q.replace(' ', '%s')); time.sleep(6); tap('^' + nom + '$', nth=1, wait=8, must=False) or tap('^' + nom + '$')
P = 'com.worldgreen.app'
adb('install', '-g', glob.glob('app/build/outputs/apk/debug/*.apk')[0]); adb('emu', 'geo', 'fix', '2.3522', '48.8566')
adb('shell', 'cmd', 'locale', 'set-app-locales', P, '--locales', 'fr')
adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1'); tap('^Wait$', wait=5, must=False); adb('logcat', '-c'); adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(60)
tap('^Wait$', wait=4, must=False)
tap(K('tab_map'), wait=90); time.sleep(8); shot('carte'); say('carte')
tap(K('communaute_add_here')); time.sleep(2); shot('recherche'); cherche('moringa oleifera', 'Moringa oleifera'); time.sleep(5)
tap(K('communaute_my_position')); time.sleep(8); shot('lieu'); say('lieu')
tap(K('communaute_approx')); time.sleep(2); shot('lieu-approx'); tap(K('communaute_approx'))
tap(K('communaute_next')); shot('details'); tap(K('communaute_next')); time.sleep(4); shot('relecture'); say('relecture')
for _ in range(2): adb('shell', 'input', 'swipe', '540', '2100', '540', '1500', '200'); time.sleep(1)
shot('relecture-bas'); tap(K('communaute_ack')); tap(K('communaute_publish')); time.sleep(5); shot('resultat'); say('résultat')
tap(K('communaute_sign_in')); time.sleep(3); shot('connexion'); tap(K('communaute_email_instead')); time.sleep(2); shot('connexion-email'); say('connexion')
adb('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', "com.worldgreen.app://login-callback?code=009e5066-fc11-4eca-8c8c-6fd82aa263f2"); time.sleep(4); shot('lien-non-demande'); say('lien reçu sans demande')
adb('shell', 'am', 'force-stop', P); adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(12)
tap(K('tab_profile')); time.sleep(2); shot('profil'); tap(K('communaute_mine_d')); time.sleep(4); shot('mes-observations'); say('mes observations après redémarrage')
tap(K('communaute_add_t')); time.sleep(2); cherche('cannabis sativa', 'Cannabis sativa'); time.sleep(4); shot('interdite'); say('interdite')
tap(K('communaute_close')); adb('shell', 'cmd', 'uimode', 'night', 'yes'); time.sleep(4); tap(K('communaute_add_t')); time.sleep(2)
cherche('ophrys apifera', 'Ophrys apifera'); time.sleep(5); tap(K('communaute_my_position')); time.sleep(8); shot('protegee-lieu-nuit')
tap(K('communaute_next')); tap(K('communaute_next')); time.sleep(4); shot('protegee-relecture-nuit'); say('protégée')
fin(0)
