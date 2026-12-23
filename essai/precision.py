"""Mode précision sur émulateur : place, données mobiles, coupure, reprise après fermeture, analyse sans réseau, pack abîmé, suppression."""
from lib import *
import urllib.request
DIR = f'/data/data/{P}/no_backup/precision'; PREFS = f'/data/data/{P}/shared_prefs/worldgreen_precision.xml'
I = 'https://inaturalist-open-data.s3.amazonaws.com/photos/'
IMG = dict(gloriosa=I + '775871646/large.jpg', moringa=I + '763822327/large.jpg', nerium=I + '775478461/large.jpg', champignon=I + '462314170/medium.jpeg')
os.makedirs('/tmp/img', exist_ok=True)
for k, u in IMG.items(): open(f'/tmp/img/{k}.jpg', 'wb').write(urllib.request.urlopen(urllib.request.Request(u, headers={'User-Agent': 'WorldGreen/1.0'}), timeout=60).read())
rx = lambda k: re.escape(S[k][0]).replace(r'%1\$s', '.*').replace(r'%2\$s', '.*')
def wifi(on): sh('svc wifi ' + ('enable' if on else 'disable'))
def data(on): sh('svc data ' + ('enable' if on else 'disable'))
def recu(): return sum(int(x) for x in re.findall(r'^\S+\s+\d+\s+\S+\s+\S+\s+(\d+)', sh(f'ls -l {DIR} 2>/dev/null'), re.M))
def journal(): return [x[-170:] for x in adb('logcat', '-d', '-s', 'PrecisionStore:*', 'PrecisionClassifier:*', 'LocalClassifier:*').splitlines() if 'Precision' in x or 'analyse' in x]
def relance(): sh(f'am force-stop {P}'); time.sleep(2); lance(); time.sleep(12)
def profil(): onglet('tab_profile'); cherche_bas(rx('prc_text')[:60]); time.sleep(1)
def pick(k):
    onglet('tab_identify'); time.sleep(2)
    if find(K('idn_new_photo')) or cherche_bas(K('idn_new_photo'), 14): tap(K('idn_new_photo'))
    adb('push', f'/tmp/img/{k}.jpg', f'/sdcard/Pictures/{k}.jpg'); sh(f'touch /sdcard/Pictures/{k}.jpg; content call --uri content://media --method scan_volume --arg external_primary'); time.sleep(3)
    tap(K('idn_gallery')); time.sleep(3); tap(r'^Photo (taken|prise)|^Photo', pause=.3)
def resultat(k, precis=True):
    end = time.time() + 60; vu = False
    while time.time() < end:
        t = texts(); j = ' | '.join(t)
        if not vu and any(re.search(K('prc_checking'), x) for x in t): vu = True; shot(k + '-rapide'); log('   rapide :', j[:300])
        if any(re.search(K('prc_line_precise') if precis else K('prc_line_quick'), x) for x in t): break
        time.sleep(.4)
    shot(k + ('-precis' if precis else '-seul')); say(f'RÉSULTAT {k}, rapide vu : {vu}')
import traceback
A = {}
def debut():
    adb('root'); time.sleep(4); adb('wait-for-device'); depart()
    log('MÉMOIRE TÉLÉPHONE', sh('grep MemTotal /proc/meminfo').strip(), '| place', sh('df -h /data | tail -1').strip())
    profil(); shot('profil-absent'); say('profil, absent')
def etape1():
    # 1. Place : /data presque pleine
    libre = int(sh("df -k /data | tail -1").split()[3]) // 1024; sh(f'fallocate -l {libre - 330}M /data/local/tmp/plein', t=120); log('place laissée', sh('df -k /data | tail -1').strip())
    tap_bas(rx('prc_install')); time.sleep(3); shot('place'); say('manque de place'); sh('rm /data/local/tmp/plein')
def etape2():
    # 2. Données mobiles : accord demandé
    data(True); wifi(False); time.sleep(8); tap_bas(rx('prc_install')); time.sleep(2); shot('mobile'); say('sans Wi-Fi'); tap(K('prc_mobile_no')); time.sleep(3); log('reçu après refus :', recu())
def etape3():
    # 3. Wi-Fi, puis perte du Wi-Fi en cours : arrêt sans toucher au forfait
    wifi(True); time.sleep(12); tap_bas(rx('prc_install')); end = time.time() + 90
    while recu() < 40e6 and time.time() < end: time.sleep(.5)
    shot('telechargement'); wifi(False); time.sleep(20); a = A['a'] = recu(); shot('wifi-perdu'); say(f'Wi-Fi perdu à {a} octets'); time.sleep(4); log('toujours', recu())
def etape4():
    # 4. Coupure totale, appli tuée, reprise
    data(False); wifi(True); time.sleep(12); tap_bas(rx('prc_resume')); end = time.time() + 90
    while recu() < A.get('a', 0) + 60e6 and time.time() < end: time.sleep(.5)
    wifi(False); time.sleep(3); b = recu(); say(f'coupure totale à {b} octets'); time.sleep(25); shot('coupure'); say('coupure, après les reprises automatiques')
    relance(); profil(); shot('apres-fermeture'); say('après fermeture'); log('gardé :', recu())
    wifi(True); data(True); time.sleep(12); tap_bas(rx('prc_resume')); end = time.time() + 240
    while time.time() < end and not find(K('prc_on')): time.sleep(2)
    shot('pret'); say('installé'); log('fichiers', sh(f'ls -l {DIR}; sha256sum {DIR}/*')); log('\n  '.join(journal()))
def etape5():
    # 5. Analyse sans aucun réseau
    wifi(False); data(False); sh('cmd connectivity airplane-mode enable'); time.sleep(4); adb('logcat', '-c'); mem('avant analyse')
    for k in ('gloriosa', 'moringa'): pick(k); resultat(k)
    mem('modèle chargé'); pick('nerium'); resultat('nerium'); pick('champignon'); resultat('champignon'); [bas() for _ in range(4)]; shot('bas'); say('bas de page')
    time.sleep(50); mem('après repos'); log('\n  '.join(journal())); profil(); shot('profil-temps'); say('profil, temps')
def etape6():
    # 6. Arrêt brutal simulé pendant un calcul : mode coupé, message, réactivation
    sh(f'am force-stop {P}'); sh(f"sed -i 's/<boolean name=\"running\" value=\"false\"/<boolean name=\"running\" value=\"true\"/' {PREFS}"); log(sh(f'cat {PREFS}')); lance(); time.sleep(12); pick('gloriosa'); resultat('gloriosa-coupe', precis=False); profil(); shot('arrete'); say('après arrêt brutal'); tap_bas(K('prc_off')); say('réactivé')
def etape7():
    # 7. Modèle abîmé après l'installation : retour au résultat rapide
    sh(f'am force-stop {P}; cp {DIR}/tour.tflite /data/local/tmp/t; dd if=/dev/zero of={DIR}/tour.tflite bs=4096 count=1 conv=notrunc'); lance(); time.sleep(12); pick('gloriosa'); resultat('gloriosa-abime', precis=False); log('\n  '.join(journal()[-4:]))
def etape8():
    # 8. Anglais, suppression, relance
    sh(f'cmd locale set-app-locales {P} --locales en'); time.sleep(6); onglet('tab_profile'); cherche_bas(re.escape(S['prc_text'][1][:50])); shot('anglais'); sh(f'cmd locale set-app-locales {P} --locales fr'); time.sleep(6)
    profil(); tap_bas(rx('prc_delete')); shot('suppression'); tap(K('prc_delete_yes')); time.sleep(4); say('supprimé'); log('reste :', sh(f'ls -l {DIR} 2>&1')); relance(); pick('gloriosa'); resultat('gloriosa-supprime', precis=False); profil(); shot('fin'); say('relancé')

def vitesse():
    """Pack posé directement ; même photo avec puis sans animations, et sans lecture d'écran pendant le calcul."""
    adb('root'); time.sleep(4); adb('wait-for-device'); os.makedirs('/tmp/pack', exist_ok=True); sha = []
    for l in open('app/src/main/assets/precision/pack.tsv'):
        if l.count('\t') == 3: n_, _, h, u = l.strip().split('\t'); sha.append(h); subprocess.run(['curl', '-sfL', '-o', f'/tmp/pack/{n_}', u], check=True)
    depart(); sh(f'am force-stop {P}; mkdir -p {DIR}'); [adb('push', f'/tmp/pack/{x}', DIR + '/', t=300) for x in os.listdir('/tmp/pack')]
    open('/tmp/p.xml', 'w').write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map><string name=\"verified\">" + ','.join(sha) + '</string></map>'); adb('push', '/tmp/p.xml', PREFS)
    u = sh(f'stat -c %u /data/data/{P}').strip(); sh(f'chown -R {u}:{u} /data/data/{P}/no_backup /data/data/{P}/shared_prefs; restorecon -R /data/data/{P}'); log(sh('nproc; grep -m1 flags /proc/cpuinfo')[:900]); open('/tmp/hote', 'w').write(open('/proc/cpuinfo').read()[:1500]); log(open('/tmp/hote').read()[:400])
    for anim in (1, 0):
        sh(f'am force-stop {P}'); [sh(f'settings put global {x} {anim}') for x in ('animator_duration_scale', 'transition_animation_scale', 'window_animation_scale')]; lance(); time.sleep(15); adb('logcat', '-c')
        for k in ('gloriosa', 'moringa', 'nerium'): pick(k); time.sleep(45); shot(f'vitesse-{anim}-{k}')
        log(f'ANIMATIONS {anim}', '\n  '.join(journal())); log(sh('top -b -n 1 -m 6')[:900])
    pick('nerium'); resultat('nerium'); [bas() for _ in range(3)]; shot('bas'); profil(); shot('profil-temps'); say('profil, temps')
def scenario():
    debut()
    for f in (etape1, etape2, etape3, etape4, etape5, etape6, etape7, etape8):
        try: f()
        except Exception: log('ERREUR', f.__name__, traceback.format_exc()[-600:]); shot('erreur')
joue(vitesse if os.environ.get('QUOI') == 'vitesse' else scenario)
sys.exit(1 if manques or any('FATAL' in x or 'Fatal signal' in x for x in incidents('bilan')) else 0)
