"""Essai rapide sur émulateur : parcours d'ajout sans compte, connexion, liens. Écrit des captures et le journal."""
import subprocess, time, re, os, glob, sys
import xml.etree.ElementTree as ET
os.makedirs('essai/out', exist_ok=True)
def adb(*a, b=False):
    r = subprocess.run(['adb', *a], capture_output=True, timeout=120); return r.stdout if b else r.stdout.decode(errors='replace')
n = 0; manques = 0
def shot(name):
    global n; n += 1; open(f'essai/out/{n:02d}-{name}.png', 'wb').write(adb('exec-out', 'screencap', '-p', b=True))
def nodes():
    for _ in range(3):
        adb('shell', 'uiautomator', 'dump', '/sdcard/u.xml'); t = adb('shell', 'cat', '/sdcard/u.xml')
        try: return [x.attrib for x in ET.fromstring(t[t.index('<'):]).iter('node')]
        except Exception: time.sleep(2)
    return []
def texts(): return [x.get('text') or x.get('content-desc') for x in nodes() if x.get('text') or x.get('content-desc')]
def tap(what, wait=30, nth=0):
    end = time.time() + wait
    while time.time() < end:
        hit = [x for x in nodes() if re.search(what, (x.get('text') or '') + '|' + (x.get('content-desc') or ''))]
        if len(hit) > nth:
            a, b, c, d = map(int, re.findall(r'\d+', hit[nth]['bounds'])); adb('shell', 'input', 'tap', str((a+c)//2), str((b+d)//2)); time.sleep(2); return True
        time.sleep(2)
    print('INTROUVABLE :', what, '\n  écran :', texts()[:40]); shot('introuvable')
    global manques; manques += 1
    if manques > 4: sys.exit(3)
    return False
def say(t): print('==', t, '\n  ', ' | '.join(texts())[:1500], flush=True)
P = 'com.worldgreen.app'
adb('install', '-g', glob.glob('app/build/outputs/apk/debug/*.apk')[0])
adb('shell', 'cmd', 'locale', 'set-app-locales', P, '--locales', 'fr'); adb('emu', 'geo', 'fix', '2.3522', '48.8566')
adb('logcat', '-c'); adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(70)
for _ in range(4):
    if 'Accueil' in texts(): break
    adb('shell', 'cmd', 'locale', 'set-app-locales', P, '--locales', 'fr'); time.sleep(8)
else: print('langue non appliquée', adb('shell', 'cmd', 'locale', 'get-app-locales', P)); sys.exit(2)
shot('accueil')
tap('^Carte|Carte$'); time.sleep(8); shot('carte'); say('carte')
tap('Ajouter une plante ici'); time.sleep(3); shot('recherche')
adb('shell', 'input', 'text', 'moringa%soleifera'); time.sleep(6); shot('resultats'); say('recherche')
tap('Moringa oleifera', nth=1) or tap('Moringa oleifera'); time.sleep(6); shot('lieu')
tap('Ma position'); time.sleep(8); shot('lieu-gps'); say('lieu')
tap('Position approximative'); time.sleep(2); shot('lieu-approx'); tap('Position approximative')
tap('Suivant'); time.sleep(2); shot('details'); say('détails')
tap('Suivant'); time.sleep(4); shot('relecture'); say('relecture')
adb('shell', 'input', 'swipe', '540', '2000', '540', '500', '300'); time.sleep(1); adb('shell', 'input', 'swipe', '540', '2000', '540', '500', '300'); time.sleep(1); shot('relecture-bas')
tap('Ce n’est ni un domicile'); tap('^Publier'); time.sleep(5); shot('resultat'); say('résultat')
tap('Se connecter'); time.sleep(3); shot('connexion'); say('connexion')
tap('Continuer avec Google'); time.sleep(6); shot('google'); say('google')
adb('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'com.worldgreen.app://login-callback?code=009e5066-fc11-4eca-8c8c-6fd82aa263f2'); time.sleep(4); shot('lien-non-demande'); say('lien non demandé')
adb('shell', 'am', 'force-stop', P); adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(12)
tap('Profil'); time.sleep(3); tap('Plantes que vous avez ajoutées|Mes observations'); time.sleep(4); shot('mes-observations'); say('mes observations après redémarrage')
adb('shell', 'input', 'keyevent', '4'); time.sleep(2); tap('^Carte|Carte$'); tap('Ajouter une plante ici'); time.sleep(2)
adb('shell', 'input', 'text', 'cannabis%ssativa'); time.sleep(5); shot('interdite-recherche'); tap('Cannabis sativa', nth=1) or tap('Cannabis sativa'); time.sleep(4); shot('interdite'); say('interdite')
adb('shell', 'input', 'keyevent', '4'); time.sleep(2); adb('shell', 'input', 'keyevent', '4'); time.sleep(2)
adb('shell', 'cmd', 'uimode', 'night', 'yes'); time.sleep(3); tap('Ajouter une plante ici'); time.sleep(2)
adb('shell', 'input', 'text', 'ophrys%sapifera'); time.sleep(5); tap('Ophrys apifera', nth=1) or tap('Ophrys apifera'); time.sleep(5); tap('Ma position'); time.sleep(6); shot('protegee-lieu-nuit')
tap('Suivant'); tap('Suivant'); time.sleep(4); shot('protegee-relecture-nuit'); say('protégée')
log = adb('logcat', '-d'); open('essai/out/logcat.txt', 'w').write(log)
crash = [l for l in log.splitlines() if 'FATAL EXCEPTION' in l or 'ANR in ' + P in l or 'E AndroidRuntime' in l]
print('PLANTAGES :', len(crash)); print('\n'.join(crash[:60]))
sys.exit(1 if crash else 0)
