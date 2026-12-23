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
    mort = [l for l in log.splitlines() if 'com.worldgreen' in l and re.search(r'has died|Killing|Fatal signal|am_kill|am_proc_died|lowmemorykiller|Force finishing|Displayed|START u0', l)]
    print('PROCESSUS :', *mort[:30], sep='\n  ')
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

import urllib.request
P = 'com.worldgreen.app'
I = "https://inaturalist-open-data.s3.amazonaws.com/photos/"; O = "https://open-images-dataset.s3.amazonaws.com/"
IMG = dict(gloriosa=I+"775871646/large.jpg", moringa=I+"763822327/large.jpg", mangue=O+"validation/521d40004c99ac64.jpg", papaye=O+"validation/6a31b50e248ad2ec.jpg", nerium=I+"775478461/large.jpg", champignon=I+"462314170/medium.jpeg")
os.makedirs('/tmp/img', exist_ok=True)
for k, u in IMG.items(): open(f'/tmp/img/{k}.jpg', 'wb').write(urllib.request.urlopen(urllib.request.Request(u, headers={'User-Agent': 'WorldGreen/1.0'}), timeout=60).read())
from PIL import Image, ImageFilter
_g = Image.open('/tmp/img/gloriosa.jpg').convert('RGB'); _g.filter(ImageFilter.GaussianBlur(min(_g.size) / 320 * 6)).save('/tmp/img/flou.jpg'); _g.point(lambda v: int(v * .06)).save('/tmp/img/noir.jpg')
IMG['flou'] = IMG['noir'] = ''
# Réponse attendue : même modèle, calculé en Python.
sys.path.insert(0, 'essai')
import attendu
for k in IMG: print('PYTHON', k, attendu.run(f'/tmp/img/{k}.jpg'), '| CM', attendu.run(f'/tmp/img/{k}.jpg', 'CM')[0], '| FR', attendu.run(f'/tmp/img/{k}.jpg', 'FR')[0], flush=True)
adb('install', '-g', glob.glob('app/build/outputs/apk/release/*.apk')[0])
adb('shell', 'cmd', 'locale', 'set-app-locales', P, '--locales', 'fr')
adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1'); adb('logcat', '-c'); adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(90)
for _ in range(4):
    if not tap('^Wait$', wait=6, must=False): break
adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(10); tap('^Wait$', wait=4, must=False)
def devant():
    """Le système tue l'appli quand les services Google de l'émulateur redémarrent (fournisseur de polices) : on la relance, et on le dit."""
    if P in adb('shell', 'dumpsys', 'activity', 'activities').split('topResumedActivity')[-1][:300]: return
    print('RELANCE, pid', adb('shell', 'pidof', P).strip() or 'aucun', flush=True); adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(15); tap(K('tab_identify'), wait=60); time.sleep(5)
def pick(k):
    devant()
    adb('push', f'/tmp/img/{k}.jpg', f'/sdcard/Pictures/{k}.jpg'); adb('shell', 'touch', f'/sdcard/Pictures/{k}.jpg')
    adb('shell', 'am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', f'file:///sdcard/Pictures/{k}.jpg'); adb('shell', 'content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary'); time.sleep(4)
    tap(K('idn_gallery')); time.sleep(4)
    if k == 'gloriosa': shot('selecteur')
    tap(r'^Photo (taken|prise)|^Photo'); time.sleep(9)
for i in range(3):
    if P in adb('shell', 'dumpsys', 'activity', 'activities').split('topResumedActivity')[-1][:300]: break
    print('RELANCE', i, 'pid', adb('shell', 'pidof', P).strip() or 'aucun', flush=True); adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(20)
LIEU = '^(Lieu : |Place: )'
def retour(): adb('shell', 'input', 'keyevent', '4'); time.sleep(2)
def lieu(q=None, choix=None):
    tap(LIEU); time.sleep(2)
    if q: tap(K('idn_place_search')); adb('shell', 'input', 'text', q); time.sleep(2); adb('shell', 'input', 'keyevent', '111'); time.sleep(1)
    shot('lieu-' + (q or 'liste')); say('réglage du lieu'); tap(choix); time.sleep(4)
adb('emu', 'geo', 'fix', '9.9', '4.05')
tap(K('tab_identify'), wait=60); time.sleep(6); devant(); shot('camera'); say('caméra')
pick('gloriosa'); shot('gloriosa'); say('APPLI gloriosa, sans lieu')
lieu('Fran', '^France$'); shot('gloriosa-france'); say('APPLI gloriosa, France')
for i in range(3): adb('shell', 'input', 'swipe', '540', '1900', '540', '700', '300'); time.sleep(1.5); shot(f'gloriosa-{i}')
say('bas de page'); retour()
pick('nerium'); shot('nerium-france'); say('APPLI nerium, France')
lieu('Cam', '^(Cameroun|Cameroon)$'); shot('nerium-cameroun'); say('APPLI nerium, Cameroun'); adb('shell', 'input', 'swipe', '540', '1900', '540', '900', '300'); time.sleep(1.5); shot('nerium-bas'); say('nerium bas'); retour()
shot('camera-lieu'); pick('moringa'); shot('moringa-cameroun'); say('APPLI moringa, Cameroun')
lieu(None, K('idn_place_use_position')); time.sleep(4); shot('moringa-position'); say('APPLI moringa, position (Douala simulé)')
lieu(None, K('idn_place_none')); say('APPLI moringa, sans lieu'); [adb('shell', 'input', 'swipe', '540', '1900', '540', '700', '300') for _ in range(2)]; tap('^(Voir |Show )', must=False, wait=6); shot('liste-longue'); say('liste longue'); [adb('shell', 'input', 'swipe', '540', '700', '540', '1900', '200') for _ in range(5)]
tap(K('idn_add_photo'), must=False, wait=5); time.sleep(3); pick('gloriosa'); shot('deux-photos'); say('deux photos'); retour()
for k in ('flou', 'noir'): pick(k); shot(k); say('APPLI ' + k); retour()
pick('champignon'); shot('champignon'); say('APPLI champignon'); retour()
tap(K('idn_mode_produce')); pick('mangue'); shot('mangue'); say('APPLI mangue'); retour()
pick('papaye'); say('APPLI papaye'); adb('shell', 'cmd', 'uimode', 'night', 'yes'); time.sleep(4); shot('papaye-nuit'); retour()
tap(K('idn_mode_plant')); lieu('Cam', '^(Cameroun|Cameroon)$'); shot('camera-lieu-nuit')
adb('shell', 'wm', 'density', '560'); adb('shell', 'settings', 'put', 'system', 'font_scale', '1.3'); time.sleep(6); shot('grande-police'); say('grande police')
pick('nerium'); shot('grande-police-resultat'); say('grande police, résultat')
print('TEMPS'); print('\n'.join(l[-150:] for l in adb('logcat', '-d', '-s', 'LocalClassifier:I').splitlines() if 'analyse' in l), flush=True)
fin(0)
