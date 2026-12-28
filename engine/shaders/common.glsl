// Shared helpers. Every shader gets this prepended by the host.
// Convention: in every internal texture, uv.y = 0 is the TOP row of the image.
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
const float GREY = 0.18;
const float LN10 = 2.302585;

float lum(vec3 c) { return dot(c, LUMA); }
vec3 toLinear(vec3 c) {
  return mix(c / 12.92, pow((max(c, 0.0) + 0.055) / 1.055, vec3(2.4)), step(0.04045, c));
}
vec3 toSrgb(vec3 c) {
  c = max(c, 0.0);
  return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c));
}
vec3 log10v(vec3 x) { return log(x) / LN10; }
vec3 exp10v(vec3 x) { return exp(x * LN10); }

uint hashu(uint x) {
  x ^= x >> 16; x *= 0x7feb352du; x ^= x >> 15; x *= 0x846ca68bu; x ^= x >> 16;
  return x;
}
uint hash2u(ivec2 p, uint seed) {
  return hashu(uint(p.x + 32768) + hashu(uint(p.y + 32768) + hashu(seed)));
}
float hash1(ivec2 p, uint seed) { return float(hash2u(p, seed) >> 8) / 16777216.0; }
// Three near-gaussian values, unit variance.
vec3 gauss3(ivec2 p, uint seed) {
  uint h = hash2u(p, seed);
  uint h2 = hashu(h + 0x9e3779b9u);
  vec3 a = vec3(h & 1023u, (h >> 10) & 1023u, (h >> 20) & 1023u) / 1023.0;
  vec3 b = vec3(h2 & 1023u, (h2 >> 10) & 1023u, (h2 >> 20) & 1023u) / 1023.0;
  return (a + b - 1.0) * 2.449;
}
// Smooth gaussian noise field, roughly unit variance.
vec3 noise3(vec2 p, uint seed) {
  vec2 f = fract(p); ivec2 i = ivec2(floor(p));
  f = f * f * (3.0 - 2.0 * f);
  vec3 a = gauss3(i, seed), b = gauss3(i + ivec2(1, 0), seed);
  vec3 c = gauss3(i + ivec2(0, 1), seed), d = gauss3(i + ivec2(1, 1), seed);
  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y) * 1.45;
}

// Phone photos arrive with highlights already squashed below 1.0. Film and
// sensor models need the scene behind them, so push the top end back up.
// expandHi and compressHi are exact inverses, which keeps a no-edit render clean.
vec3 expandHi(vec3 c, float e) {
  float m = max(c.r, max(c.g, c.b));
  float m2 = m * m;
  return c * (1.0 + e * m2 * m2);
}
vec3 compressHi(vec3 c, float e) {
  float M = max(c.r, max(c.g, c.b));
  if (M < 1e-5) return c;
  if (M >= 1.0 + e) return mix(c / M, vec3(1.0), clamp(log2(M / (1.0 + e)) * 0.35, 0.0, 1.0));
  float L = min(M, 1.0);
  for (int i = 0; i < 6; i++) {
    float L4 = L * L * L * L;
    L -= (L * (1.0 + e * L4) - M) / (1.0 + 5.0 * e * L4);
  }
  return c * (L / M);
}

// Where a point of the finished frame sits in the photo. Masks and healing need it as well as develop.
uniform vec4 u_crop;          // x, y, w, h in the upright image
uniform float u_srcAspect;    // upright source width / height
uniform float u_rot90, u_flip, u_straighten, u_lean_v, u_lean_h;
vec2 level(vec2 uv) {
  vec2 c = u_crop.xy + uv * u_crop.zw;
  if (abs(u_lean_v) + abs(u_lean_h) > 1e-4) {   // keystone, sized so the picture always fills the frame
    vec2 q = c - 0.5, k = vec2(u_lean_h, u_lean_v) * 0.9;
    c = q * (1.0 - 0.5 * (abs(k.x) + abs(k.y))) / (1.0 + dot(k, q)) + 0.5;
  }
  if (abs(u_straighten) > 1e-4) {
    float a = radians(u_straighten), s = sin(a), k = cos(a);
    float zoom = 1.0 / (k + abs(s) * max(u_srcAspect, 1.0 / u_srcAspect));
    vec2 q = (c - 0.5) * vec2(u_srcAspect, 1.0);
    q = mat2(k, s, -s, k) * q * zoom;
    c = q / vec2(u_srcAspect, 1.0) + 0.5;
  }
  return c;
}
// And from there to the file as the camera wrote it.
vec2 turned(vec2 c) {
  if (u_flip > 0.5) c.x = 1.0 - c.x;
  int r = int(u_rot90 + 0.5);
  if (r == 1) c = vec2(c.y, 1.0 - c.x);
  else if (r == 2) c = 1.0 - c;
  else if (r == 3) c = vec2(1.0 - c.y, c.x);
  return c;
}
// The person mask is small. Neighbours of the same colour vote on each pixel, which puts its edge back on the real one.
float person(sampler2D mask, sampler2D pic, vec2 uv) {
  vec3 c = sqrt(max(texture(pic, uv).rgb, 0.0));
  vec2 per = vec2(max(u_aspect, 1.0), max(1.0 / u_aspect, 1.0));
  float m = 0.0, w = 0.0;
  for (int i = 0; i < 14; i++) {
    float th = float(i) * 2.39996;
    vec2 p = uv + vec2(cos(th), sin(th)) * sqrt(float(i) / 14.0) * 0.014 / per;
    vec3 d = sqrt(max(texture(pic, p).rgb, 0.0)) - c;
    float k = exp(-dot(d, d) * 60.0) + 1e-3;
    m += texture(mask, turned(level(p))).r * k; w += k;
  }
  return smoothstep(0.25, 0.75, m / w);
}
