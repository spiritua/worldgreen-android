package com.worldgreen.app.ui.motion

/*
 * Shaders AGSL (Android 13+, API 33) des signatures de mouvement.
 * AGSL ≈ GLSL ES : point d'entrée `half4 main(float2 fragCoord)`, entrée de RenderEffect `uniform shader content;`
 * échantillonnée par `content.eval(coord)` (couleurs prémultipliées). Tous les littéraux sont flottants (1.0, pas 1),
 * pas de tableaux d'uniformes (uniformes individuels), boucles à bornes constantes uniquement.
 */

/** Bruit de valeur 3D lissé, résultat dans [-1, 1]. Léger : 8 hachages par appel. */
private const val NOISE = """
float wgHash(float3 p) {
    p = fract(p * 0.3183099 + float3(0.11, 0.17, 0.13));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}
float wgNoise(float3 x) {
    float3 i = floor(x);
    float3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    float n000 = wgHash(i);
    float n100 = wgHash(i + float3(1.0, 0.0, 0.0));
    float n010 = wgHash(i + float3(0.0, 1.0, 0.0));
    float n110 = wgHash(i + float3(1.0, 1.0, 0.0));
    float n001 = wgHash(i + float3(0.0, 0.0, 1.0));
    float n101 = wgHash(i + float3(1.0, 0.0, 1.0));
    float n011 = wgHash(i + float3(0.0, 1.0, 1.0));
    float n111 = wgHash(i + float3(1.0, 1.0, 1.0));
    float nx00 = mix(n000, n100, f.x);
    float nx10 = mix(n010, n110, f.x);
    float nx01 = mix(n001, n101, f.x);
    float nx11 = mix(n011, n111, f.x);
    return mix(mix(nx00, nx10, f.y), mix(nx01, nx11, f.y), f.z) * 2.0 - 1.0;
}
"""

/**
 * Signature 2 — liquéfaction / réfraction de la photo pendant qu'elle s'étire en en-tête.
 * RenderEffect posé sur la photo (élément partagé). uAmt = intensité (0 = image intacte).
 */
const val AGSL_LIQUID = """
uniform shader content;
uniform float2 uSize;
uniform float uT;
uniform float uAmt;
uniform float uChroma;
uniform float uDp;
""" + NOISE + """
half4 main(float2 p) {
    float2 uv = p / uSize;
    float3 q = float3(uv * float2(1.6, 2.2), uT * 0.7);
    float e = 0.03;
    float h = wgNoise(q);
    float hx = wgNoise(q + float3(e, 0.0, 0.0));
    float hy = wgNoise(q + float3(0.0, e, 0.0));
    float2 gr = float2(hx - h, hy - h) / e;
    float2 du = gr * uAmt * 0.0038 + float2(sin(uv.y * 9.0 - uT * 6.0) * 0.003, sin(uv.x * 6.0 + uT * 5.0) * 0.006) * uAmt;
    float2 s = clamp(uv + du, 0.0, 1.0) * uSize;
    float2 ca = (gr * 0.0006 + du * 0.25) * uChroma * uSize;
    float4 mid = float4(content.eval(s));
    float r = float(content.eval(s + ca).r);
    float b = float(content.eval(s - ca).b);
    float3 col = float3(r, mid.g, b);
    col += pow(max(0.0, h), 4.0) * uAmt * 0.12;
    float edge = min(min(uv.x, 1.0 - uv.x) * uSize.x, min(uv.y, 1.0 - uv.y) * uSize.y);
    float nb = wgNoise(float3(p * 0.012 / uDp, uT * 1.1)) * 0.5 + 0.5;
    float d = edge - nb * uAmt * 16.0 * uDp;
    float a = smoothstep(-1.0, 1.0, d);
    col += float3(0.75, 1.0, 0.82) * exp(-abs(d - 2.0 * uDp) * 0.3 / uDp) * uAmt * 0.32 * mid.a;
    return half4(col * a, mid.a * a);
}
"""

/**
 * Signature 4 — onde de scan organique (pinceau dessiné PAR-DESSUS l'aperçu caméra, qui est une SurfaceView :
 * un RenderEffect ne pourrait pas la déformer). Front bruité + lignes de niveau lumineuses.
 */
const val AGSL_SCAN = """
uniform float2 uSize;
uniform float uT;
uniform float uScan;
uniform float uAmt;
uniform float4 uColor;
""" + NOISE + """
half4 main(float2 p) {
    float2 uv = p / uSize;
    float yb = 1.0 - uv.y;
    float fn = wgNoise(float3(uv.x * 2.4, yb * 1.4, uT * 0.55)) * 0.075 + wgNoise(float3(uv.x * 7.0, yb * 3.0, uT * 1.2)) * 0.028;
    float front = uScan * 1.3 - 0.14 + fn;
    float dist = yb - front;
    float band = exp(-dist * dist / 0.0035) * step(0.001, uScan) * step(uScan, 1.25);
    float3 q = float3(uv * float2(3.0, 5.4) + float2(0.0, uT * 0.12), uT * 0.22);
    float h = wgNoise(q) + 0.45 * wgNoise(q * 2.3);
    float iso = abs(fract(h * 4.2) - 0.5);
    float line = 1.0 - smoothstep(0.0, 0.05, iso);
    float iso2 = abs(fract(h * 12.0) - 0.5);
    float fine = 1.0 - smoothstep(0.0, 0.07, iso2);
    float scanned = 1.0 - smoothstep(-0.03, 0.02, dist);
    float lv = (line * (band * 1.15 + scanned * 0.16) + fine * band * 0.35) * uAmt;
    float a = clamp(lv * 0.85 + band * 0.22 * uAmt + scanned * 0.08 * uAmt, 0.0, 1.0);
    return half4(uColor.rgb * a, a);
}
"""

/**
 * Signature 8 — ride ondulante depuis le point de contact (4 rides au plus, uniformes individuels).
 * uRi = (x, y, instant de départ, force) ; force 0 = inactive.
 */
const val AGSL_RIPPLE = """
uniform shader content;
uniform float uT;
uniform float uIx;
uniform float uDp;
uniform float4 uR0;
uniform float4 uR1;
uniform float4 uR2;
uniform float4 uR3;

float4 rip(float2 p, float4 r) {
    if (r.w <= 0.0) { return float4(0.0); }
    float age = uT - r.z;
    if (age < 0.0 || age > 1.0) { return float4(0.0); }
    float2 d = p - r.xy;
    float L = length(d) + 0.001;
    float2 dir = d / L;
    float R = 340.0 * uDp * (1.0 - exp(-age * 3.4));
    float w = (10.0 + age * 34.0) * uDp;
    float b = L - R;
    float env = exp(-b * b / (2.0 * w * w));
    float wave = sin(b * 0.19 / uDp - age * 3.0) * env;
    float amp = r.w * uIx * exp(-age * 3.2);
    float dent = exp(-L * L / (900.0 * uDp * uDp)) * exp(-age * 10.0) * r.w;
    float2 disp = dir * (wave * amp * 6.0 - dent * 8.0 * uIx) * uDp;
    return float4(disp, abs(wave) * amp * exp(-age * 4.0) * 1.6 * uDp, wave * amp * 0.06);
}

half4 main(float2 p) {
    float4 a = rip(p, uR0) + rip(p, uR1) + rip(p, uR2) + rip(p, uR3);
    float2 sp = p + a.xy;
    float2 cd = float2(0.0);
    if (length(a.xy) > 0.01) { cd = normalize(a.xy) * a.z; }
    float4 c = float4(content.eval(sp));
    float r = float(content.eval(sp + cd).r);
    float b = float(content.eval(sp - cd).b);
    float3 col = float3(r, c.g, b) + a.w * c.a;
    return half4(col, c.a);
}
"""

/**
 * Signature 5 — goutte visqueuse : metaballs (union lisse) + capsule de la barre de recherche.
 * Pinceau (ShaderBrush) sans entrée : dessine la forme, son reflet et son ombre douce.
 * uBi = (x, y, rayon) ; rayon < 0.3 = absent. uH = demi-hauteur de la capsule (0 = pas de barre).
 */
const val AGSL_GOO = """
uniform float uT;
uniform float uAmt;
uniform float uK;
uniform float uDp;
uniform float3 uB0;
uniform float3 uB1;
uniform float3 uB2;
uniform float3 uB3;
uniform float3 uB4;
uniform float3 uB5;
uniform float3 uB6;
uniform float2 uA;
uniform float2 uZ;
uniform float uH;
uniform float4 uColorBlob;
uniform float4 uColorBar;
uniform float uShadow;
""" + NOISE + """
float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}
float cap(float2 p, float2 a, float2 b, float r) {
    float2 pa = p - a;
    float2 ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.0001), 0.0, 1.0);
    return length(pa - ba * h) - r;
}
float blob(float2 p, float3 b) {
    if (b.z < 0.3) { return 100000.0; }
    return length(p - b.xy) - b.z;
}
float blobs(float2 p) {
    float d = blob(p, uB0);
    d = smin(d, blob(p, uB1), uK);
    d = smin(d, blob(p, uB2), uK);
    d = smin(d, blob(p, uB3), uK);
    d = smin(d, blob(p, uB4), uK);
    d = smin(d, blob(p, uB5), uK);
    d = smin(d, blob(p, uB6), uK);
    return d;
}
float bar(float2 p) {
    if (uH < 0.5) { return 100000.0; }
    float hh = uH + wgNoise(float3(p.x * 0.022 / uDp, uT * 1.4, 0.0)) * 3.2 * uDp * uAmt;
    return cap(p, uA, uZ, hh);
}
float map(float2 p) {
    return smin(bar(p), blobs(p), uK);
}
half4 main(float2 p) {
    float d = map(p);
    if (d > 1.0) {
        float sh = exp(-d / (9.0 * uDp)) * 0.26 * uShadow;
        return half4(0.0, 0.0, 0.0, sh);
    }
    float e = 1.2;
    float2 g = float2(map(p + float2(e, 0.0)) - map(p - float2(e, 0.0)), map(p + float2(0.0, e)) - map(p - float2(0.0, e))) / (2.0 * e);
    float t = clamp(-d / (20.0 * uDp), 0.0, 1.0);
    float edge = 1.0 - t;
    float3 n = normalize(float3(-g * edge * 1.6, 1.0));
    float spec = pow(max(0.0, dot(n, normalize(float3(-0.45, -0.6, 1.0)))), 46.0);
    float rim = smoothstep(0.35, 1.0, edge) * 0.18;
    float wb = clamp(0.5 + (bar(p) - blobs(p)) / (2.0 * uK), 0.0, 1.0);
    float3 base = mix(uColorBar.rgb, uColorBlob.rgb, wb);
    float3 col = base * (1.0 - 0.06 * edge) + float3(spec * 0.5 * uAmt) + float3(rim * uAmt);
    float a = 1.0 - smoothstep(-1.0, 1.0, d);
    return half4(col * a, a);
}
"""
