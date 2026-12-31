"""Parcours complet des signalements sur émulateur, avec une vraie base jetable : fermé, brouillon, envoi, vérification, coordonnées tracées."""
import sys, time, re, os, subprocess, io
sys.path.insert(0, 'essai')
import lib; from lib import *
from PIL import Image
def sql(q, f=None):
    r = subprocess.run(['psql', 'postgresql://postgres:local@localhost:5432/essai', '-X', '-At', '-v', 'ON_ERROR_STOP=1'] + (['-1', '-f', f] if f else ['-c', q]), capture_output=True, text=True)
    log('SQL', (q or f)[:110], '→', (r.stdout.strip()[:300] or r.stderr.strip()[-300:])); return r.stdout.strip()
def pub():   # la section ne doit contenir ni publicité, ni bouton flottant par-dessus un élément
    ns = nodes(); b = [x for x in ns if (x.get('content-desc') or '').startswith(('Bouton de défilement', 'Scroll'))]; a = [x for x in ns if 'ads' in (x.get('resource-id') or '') or x.get('class') == 'android.webkit.WebView']
    log('CONTRÔLE bouton flottant :', [x['bounds'] for x in b] or 'absent', '· publicité :', len(a))
def vue(nom): time.sleep(1.2); shot(nom); say(nom); pub()
def clavier():   # ferme le clavier s'il est ouvert, sans fermer la feuille ni le dialogue
    if 'mInputShown=true' in sh('dumpsys input_method'): sh('input keyevent 4'); time.sleep(1.5)
def anglais():
    if 'anglais' in CONF: sh(f'cmd locale set-app-locales {P} --locales en'); time.sleep(12); log('langue', sh(f'cmd locale get-app-locales {P}').strip())
def va(what, m=12):   # touche un élément visible au-dessus de la barre du bas, sinon défile
    for _ in range(m):
        h = [x for x in find(what) if box(x)[1] > H * .09 and box(x)[3] < H * .955]
        if h: tapxy(*centre(h[-1])); time.sleep(2); return True
        bas(.22)
    return tap(what, wait=1)
def saisir(champ, texte):
    tap_bas(champ, 6); time.sleep(1); ecrit(texte); time.sleep(1); clavier()
def mes(): onglet('tab_profile'); time.sleep(1); haut(); tap_bas(K('sig_mine_d'), 8); time.sleep(4)
def connecte(mail):
    onglet('tab_profile'); haut(); tap_bas(K('communaute_mine_d'), 8); time.sleep(3)
    if find(K('communaute_sign_out')) or cherche_bas(K('communaute_sign_out'), 4): tap(K('communaute_sign_out')); time.sleep(3)
    va(K('communaute_sign_in')); time.sleep(3); tap(K('communaute_email_instead')); time.sleep(1); tap(K('communaute_email')); ecrit(mail); time.sleep(1); clavier()
    va(K('communaute_send_code')); time.sleep(3); tap(K('communaute_code')); ecrit('123456'); time.sleep(1); clavier(); va(K('communaute_verify')); time.sleep(5); shot('connecte'); back(); time.sleep(1); back(); time.sleep(2)
def photo_exif():
    im = Image.new('RGB', (2400, 1800), (70, 120, 60))
    for i in range(0, 2400, 80): im.paste((110, 80, 50), (i, 300 + i % 500, i + 26, 1800))
    e = im.getexif(); e[0x010F] = 'Marque'; e[0x0110] = 'ModeleSecret'; g = e.get_ifd(0x8825); g[1] = 'N'; g[2] = (5.0, 25.0, 55.0); g[3] = 'E'; g[4] = (10.0, 7.0, 24.0)
    im.save('/tmp/arbre.jpg', exif=e, quality=92); log('photo d\'origine : EXIF', b'Exif' in open('/tmp/arbre.jpg', 'rb').read())
    adb('push', '/tmp/arbre.jpg', '/sdcard/Pictures/arbre.jpg'); sh('touch /sdcard/Pictures/arbre.jpg; content call --uri content://media --method scan_volume --arg external_primary'); time.sleep(4)
def remplir(photo=True):
    vue('1-faits'); tap_bas(K('sig_kind_destruction'), 5); saisir(K('sig_species'), 'prunus africana'); time.sleep(3); bas(.25); vue('1-faits-suggestions'); tap_bas('^Prunus africana', 4, must=False); time.sleep(1); shot('1-faits-choisie')
    tap(K('communaute_next')); time.sleep(5); vue('2-lieu-carte'); tapxy(W * .5, H * .4); time.sleep(3); vue('2-lieu-repere'); tap(K('sig_place_words')); time.sleep(1); saisir(K('sig_place_label'), 'Foret au nord du village, bord de piste'); vue('2-lieu-mots')
    tap(K('communaute_next')); time.sleep(2); vue('3-details'); saisir(K('sig_description'), 'Trois grands arbres abattus et ecorces, vus le 12/12/2026')
    if photo:
        tap_bas(K('communaute_photo_pick'), 5); time.sleep(5); tap(r'^Photo (taken|prise)|^Photo'); time.sleep(6)
    vue('3-details-remplis'); tap(K('communaute_next')); time.sleep(3)
def ferme():
    mes(); vue('ferme-mes-signalements'); tap(K('sig_new')); time.sleep(3); photo_exif(); remplir(); vue('4-relecture-fermee'); bas(); vue('4-relecture-fermee-bas'); tap(K('sig_keep_draft')); time.sleep(3); vue('ferme-brouillon')
def examine():
    connecte('eve@exemple.org'); mes(); vue('admin-entree'); tap_bas(K('sig_admin_t'), 4); time.sleep(4); vue('admin-liste'); tap(K('sig_kind_destruction')); time.sleep(6); vue('admin-detail'); bas(); time.sleep(3); vue('admin-detail-2'); bas(); vue('admin-detail-3')
    va(K('sig_contact_show')); time.sleep(2); vue('admin-coordonnees-demande'); log('journal avant :', sql('select count(*) from wg.sig_journal')); tap(K('sig_ar_authority')); tap(K('sig_why')); ecrit('Courrier du parquet n 12'); time.sleep(1); clavier(); shot('admin-coordonnees-remplie'); tap(K('sig_contact_ok')); time.sleep(4); vue('admin-coordonnees'); sql('select action, raison, precision from wg.sig_journal'); bas(); vue('admin-journal')
    haut(); va(K('sig_reject')); time.sleep(2); vue('admin-rejet'); tap('^(Annuler|Cancel)$'); va(K('sig_verify')); time.sleep(2); vue('admin-validation'); h = find(K('sig_verify')); tapxy(*centre(h[-1])); time.sleep(4); haut(); vue('admin-valide'); back(); time.sleep(2); vue('admin-liste-apres'); back(); time.sleep(1); back()
def migration():
    subprocess.run(['psql', 'postgresql://admin_projet:local@localhost:5432/essai', '-X', '-q', '-1', '-v', 'ON_ERROR_STOP=1', '-o', '/dev/null', '-f', '/tmp/migration/20261231120000_signalements.sql'], check=True); sql("notify pgrst, 'reload schema'")
def tout():
    installe(); lance(); pret(); time.sleep(12); anglais(); ferme()
    migration(); time.sleep(4); back(); mes(); vue('sans-administrateur')
    sql("insert into wg.sig_admins (compte) select id from auth.users where email = 'eve@exemple.org'"); back(); mes(); vue('ouvert-non-connecte')
    va(K('sig_resume')); time.sleep(3); [(tap(K('communaute_next')), time.sleep(3)) for _ in range(3)]; vue('4-relecture'); bas(); vue('4-relecture-2'); bas(); vue('4-relecture-3')
    tap(K('communaute_sign_in')); time.sleep(3); vue('connexion-google'); back(); time.sleep(1); tap(K('sig_keep_draft')); time.sleep(2); back(); time.sleep(1)
    connecte('ana@exemple.org'); mes(); va(K('sig_resume')); time.sleep(3); [(tap(K('communaute_next')), time.sleep(3)) for _ in range(3)]
    sh('cmd connectivity airplane-mode enable'); time.sleep(5); va(K('sig_consent')); va(K('sig_sincere')); vue('4-accord'); tap(K('sig_send')); time.sleep(4); bas(); bas(); vue('4-hors-reseau'); log('hors réseau, rien reçu :', sql('select count(*) from wg.sig_dossiers'))
    sh('cmd connectivity airplane-mode disable'); time.sleep(15); tap(K('sig_keep_draft'), must=False, wait=3); time.sleep(12); log('réseau revenu, toujours rien envoyé tout seul :', sql('select count(*) from wg.sig_dossiers'))
    lance(); time.sleep(3); back(); mes(); vue('brouillon-attend'); va(K('sig_resume')); time.sleep(3); [(tap(K('communaute_next')), time.sleep(3)) for _ in range(3)]; va(K('sig_consent')); va(K('sig_sincere')); tap(K('sig_send')); time.sleep(6); vue('5-recu')
    sql('select type, espece, lat is not null, lieu, etat from wg.sig_dossiers'); sql('select email, accord_version from wg.sig_contacts'); sql("select octet_length(jpeg), position('\\x457869660000'::bytea in jpeg) as exif, position('ModeleSecret'::bytea in jpeg) as modele from wg.sig_photos")
    tap(K('sig_mine')); time.sleep(4); vue('mes-recu'); log('ana voit l\'administration :', bool(cherche_bas(K('sig_admin_t'), 2))); back()
    examine()
    connecte('ana@exemple.org'); mes(); vue('mes-verifie'); va(K('sig_withdraw')); time.sleep(2); vue('suppression-demande'); tap(K('sig_withdraw_ok')); time.sleep(4); vue('suppression-faite'); sql('select etat, suppression_demandee_le is not null from wg.sig_dossiers')
    back(); onglet('tab_home'); time.sleep(3)
def entrees():
    """Boutons des fiches : type et plante déjà remplis. Service fermé, comme aujourd'hui."""
    installe(); lance(); pret(); time.sleep(12)
    for plante, onglet_fiche, bouton in (('Iboga', 'tab_legal', 'law_report'), ('Okok / Eru', 'tab_identity', 'harm_button')):
        sh(f'am force-stop {P}'); lance(); time.sleep(12)
        if not tap_bas('^' + re.escape(plante) + '$', 12): continue
        time.sleep(4); tap(K(onglet_fiche), must=False, wait=5); time.sleep(2)
        if va(K(bouton), 14): time.sleep(3); vue('depuis-' + onglet_fiche); bas(.2); vue('depuis-' + onglet_fiche + '-2')
    onglet('tab_profile') if find(K('tab_profile')) else (back(), back(), onglet('tab_profile')); haut(); bas(.2); vue('profil')
def admin():
    import base64
    migration(); sql("insert into wg.sig_admins (compte) select id from auth.users where email = 'eve@exemple.org'")
    im = Image.new('RGB', (900, 700), (70, 120, 60)); [im.paste((110, 80, 50), (i, 200 + i % 300, i + 18, 700)) for i in range(0, 900, 60)]; b = io.BytesIO(); im.save(b, 'JPEG', quality=70)
    for k, (t, e, r) in enumerate((('plante_interdite', 'Cannabis sativa', "p_lieu => 'Lisière du bois, route de Villebrune'"), ('espece_protegee', 'Prunus africana', "p_lat => 5.43217, p_lon => 10.12346, p_precision_m => 12, p_photo => '%s'" % base64.b64encode(b.getvalue()).decode()))):
        q = "begin; select set_config('request.jwt.claims', '{\"sub\": \"00000000-0000-4000-8000-00000000000a\", \"role\": \"authenticated\"}', true); set local role authenticated; select public.wg_sig_envoyer(gen_random_uuid(), '%s', '2026-12-2%d', 'Trois grands arbres abattus et écorcés le long de la piste, souches fraîches.', 1, p_espece => '%s', %s); commit;" % (t, k, e, r)
        x = subprocess.run(['psql', 'postgresql://postgres:local@localhost:5432/essai', '-X', '-At', '-v', 'ON_ERROR_STOP=1'], input=q, capture_output=True, text=True); log('envoi', x.returncode, x.stderr[-300:])
    installe(); lance(); pret(); time.sleep(12); anglais(); examine()
joue(globals()[sys.argv[1]])
