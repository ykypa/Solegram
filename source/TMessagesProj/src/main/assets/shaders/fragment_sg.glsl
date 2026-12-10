precision highp float;

// Solegram's 3D logo on the intro screen: matte, a soft clear coat, the colours of the flat logo.
// vUV.x = the part (0.1 sun, 0.5 upper stripe, 0.9 lower stripe), vUV.y = 0 at the part's top, 1 at its bottom.
uniform float f_alpha;
uniform mat4 world;
uniform float white;
uniform float time;
// 1: the colours come from the app (the launcher icon's logo: gradientColor1 = sun, gradientColor2 = lines)
uniform float sgCustom;
uniform vec3 gradientColor1;
uniform vec3 gradientColor2;
// 1: New Year — snow lies on the faces that look up
uniform float sgSnow;

varying vec3 vNormal;
varying vec2 vUV;
varying vec3 modelViewVertex;

vec3 partColor(float part, float t) {
    if (sgCustom > 0.5) {
        // a light logo: a slight shade from top to bottom keeps its form readable
        vec3 c = part < 0.3 ? gradientColor1 : gradientColor2;
        return mix(c, c * 0.88, t);
    }
    if (part < 0.3) return mix(RGB#FFB52E, RGB#FF6A2F, t);
    if (part < 0.7) return mix(RGB#FF7A3A, RGB#F2512C, t);
    return mix(RGB#F45A30, RGB#DC3A22, t);
}

void main() {
    vec3 n = normalize(vec3(world * vec4(vNormal, 0.0)));
    vec3 v = vec3(0.0, 0.0, 1.0);
    vec3 base = partColor(vUV.x, clamp(vUV.y, 0.0, 1.0));

    vec3 key = normalize(vec3(-30.0, 50.0, 60.0));
    vec3 rim = normalize(vec3(40.0, -20.0, -40.0));
    vec3 fill = normalize(vec3(30.0, -10.0, 60.0));

    float dKey = max(dot(n, key), 0.0);
    float dFill = max(dot(n, fill), 0.0);
    float dRim = max(dot(n, rim), 0.0);
    // a light logo on its coloured tile is lit more softly (it would turn grey in the intro's contrast)
    float lo = sgCustom > 0.5 ? 0.70 : 0.42;
    float hi = sgCustom > 0.5 ? 0.36 : 0.62;
    vec3 color = base * (lo + hi * dKey + 0.18 * dFill);
    color += (sgCustom > 0.5 ? base : RGB#FF8A5C) * 0.35 * dRim;

    // a soft clear coat: wide highlight from the key light, a thin moving glint
    vec3 h = normalize(key + v);
    float spec = pow(max(dot(n, h), 0.0), 28.0) * 0.22;
    vec3 h2 = normalize(normalize(vec3(sin(time * 0.35) * 40.0, 30.0, 60.0)) + v);
    spec += pow(max(dot(n, h2), 0.0), 90.0) * 0.12;
    color += vec3(1.0, 0.95, 0.88) * spec;

    // the edges light up a little, as on the preview
    float fresnel = pow(1.0 - max(dot(n, v), 0.0), 3.0);
    color += (sgCustom > 0.5 ? vec3(1.0) : RGB#FFC27A) * fresnel * 0.18;

    if (sgSnow > 0.5) {
        // a soft, uneven cap on the upward faces; a few glints twinkle in it
        vec3 p = modelViewVertex * 6.0;
        float nz = fract(sin(dot(floor(p.xz * 3.0), vec2(12.9898, 78.233))) * 43758.5453);
        float lump = sin(p.x * 2.3) * 0.5 + sin(p.z * 3.1 + p.x) * 0.5;
        float up = n.y + lump * 0.10 + (nz - 0.5) * 0.06;
        float cover = smoothstep(0.30, 0.52, up);
        vec3 snow = vec3(0.93, 0.96, 1.0) * (0.78 + 0.26 * dKey) + vec3(0.04, 0.05, 0.08) * dFill;
        float glint = step(0.985, nz) * pow(0.5 + 0.5 * sin(time * 2.2 + nz * 40.0), 6.0);
        snow += vec3(1.0) * glint * 0.45;
        color = mix(color, snow, cover);
    }
    color = min(color, vec3(1.0));
    gl_FragColor = mix(vec4(color, 1.0) * f_alpha, vec4(1.0), white);
}
