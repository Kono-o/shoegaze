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
