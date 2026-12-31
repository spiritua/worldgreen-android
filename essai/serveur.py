"""Faux « Supabase » de l'essai : connexion simulée, et /rest/v1 relayé vers un vrai PostgREST sur une base jetable. Aucun compte réel."""
import base64, hashlib, hmac, http.server, json, subprocess, time, urllib.request, urllib.error
PANNES = [1]   # le premier effacement de photo échoue
def sql(q): return subprocess.run(['psql', 'postgresql://postgres:local@localhost:5432/essai', '-X', '-At', '-c', q], capture_output=True, text=True)
SECRET = b'secret-jetable-de-l-essai-sur-emulateur-0123456789'
COMPTES = {'ana@exemple.org': '00000000-0000-4000-8000-00000000000a', 'eve@exemple.org': '00000000-0000-4000-8000-00000000000e'}
b64 = lambda b: base64.urlsafe_b64encode(b).rstrip(b'=').decode()
def jeton(uid):
    t = b64(b'{"alg":"HS256","typ":"JWT"}') + '.' + b64(json.dumps({'sub': uid, 'role': 'authenticated', 'exp': int(time.time()) + 3600}).encode())
    return t + '.' + b64(hmac.new(SECRET, t.encode(), hashlib.sha256).digest())
class H(http.server.BaseHTTPRequestHandler):
    def rep(self, code, corps=b'', typ='application/json'):
        corps = corps if isinstance(corps, bytes) else json.dumps(corps).encode()
        self.send_response(code); self.send_header('Content-Type', typ); self.send_header('Content-Length', str(len(corps))); self.end_headers(); self.wfile.write(corps)
    def session(self, mail):
        self.rep(200, {'access_token': jeton(COMPTES[mail]), 'refresh_token': mail, 'expires_in': 3600, 'user': {'id': COMPTES[mail], 'email': mail}})
    def fait(self):
        d = self.rfile.read(int(self.headers.get('Content-Length') or 0)); p = self.path
        if p.startswith('/auth/v1/settings'): return self.rep(200, {'external': {'google': True, 'email': True}})
        if p.startswith('/auth/v1/otp'): return self.rep(200, {})
        if p.startswith('/auth/v1/verify'): return self.session(json.loads(d)['email'])
        if p.startswith('/auth/v1/token'): return self.session(json.loads(d)['refresh_token'])
        if p.startswith('/auth/v1/logout'): return self.rep(204)
        if p.startswith('/storage/v1/object/observations') and self.command == 'DELETE':
            noms = json.loads(d)['prefixes']
            if PANNES[0] > 0: PANNES[0] -= 1; print('STORAGE panne simulée', noms, flush=True); return self.rep(503, {'message': 'panne'})
            assert all(n.replace('-', '').replace('.jpg', '').isalnum() for n in noms)
            print("SQL", sql("delete from storage.objects where name in (" + ','.join("'%s'" % n for n in noms) + ")"), flush=True); print('STORAGE effacé', noms, flush=True); return self.rep(200, [{'name': n} for n in noms])
        if p.startswith('/v2/identify'): return self.rep(200, {'results': [], 'remainingIdentificationRequests': 9})
        if p.startswith('/rest/v1/'):
            h = {k: v for k, v in self.headers.items() if k.lower() in ('authorization', 'content-type', 'accept')}
            try: r = urllib.request.urlopen(urllib.request.Request('http://127.0.0.1:3000' + p[8:], data=d or None, headers=h, method=self.command), timeout=30); c = r.read(); 'wg_profil' in p and print('PROFIL', c, flush=True); return self.rep(r.status, c)
            except urllib.error.HTTPError as e: return self.rep(e.code, e.read())
        self.rep(404, {'message': 'inconnu'})
    do_GET = do_POST = do_DELETE = fait
http.server.ThreadingHTTPServer(('0.0.0.0', 8000), H).serve_forever()
