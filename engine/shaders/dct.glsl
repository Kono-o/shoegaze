// A real 8x8 JPEG round trip in four passes: forward X, forward Y + quantise,
// inverse Y, inverse X. Chroma is subsampled 2:1, so its blocks span 16 pixels.
uniform sampler2D u_tex0;
uniform float u_stage, u_s_jpeg, u_jpegScale;
const float PI = 3.14159265;
float basis(int k, int n) {
  return (k == 0 ? 0.35355339 : 0.5) * cos((2.0 * float(n) + 1.0) * float(k) * PI / 16.0);
}
vec3 at(ivec2 p) { return texelFetch(u_tex0, clamp(p, ivec2(0), ivec2(u_res) - 1), 0).rgb; }
vec3 toYcc(vec3 c) {
  float y = dot(c, vec3(0.299, 0.587, 0.114));
  return vec3(y - 0.5, (c.b - y) * 0.564, (c.r - y) * 0.713);
}
vec3 toRgb(vec3 y) {
  y.x += 0.5;
  return vec3(y.x + 1.402 * y.z, y.x - 0.344 * y.y - 0.714 * y.z, y.x + 1.772 * y.y);
}
void main() {
  ivec2 p = ivec2(gl_FragCoord.xy);
  int st = int(u_stage + 0.5);
  bool horiz = st == 0 || st == 3;
  ivec2 ax = horiz ? ivec2(1, 0) : ivec2(0, 1);
  int c = horiz ? p.x : p.y;
  int b8 = c - c % 8, b16 = c - c % 16;
  int i8 = c % 8, i16 = (c % 16) / 2;
  ivec2 rest = p - ax * c;
  vec3 s = vec3(0.0);
  for (int n = 0; n < 8; n++) {
    ivec2 pl = rest + ax * (b8 + n), pc = rest + ax * (b16 + n * 2);
    vec3 L = at(pl);
    vec3 C = 0.5 * (at(pc) + at(pc + ax));
    if (st == 0) { L = toYcc(L); C = toYcc(C); }
    bool fwd = st < 2;
    s.x += L.x * (fwd ? basis(i8, n) : basis(n, i8));
    s.yz += C.yz * (fwd ? basis(i16, n) : basis(n, i16));
  }
  if (st == 1) {
    // Quantiser steps rise with frequency, like the standard tables.
    float fl = float(p.x % 8 + p.y % 8), fc = float((p.x % 16) / 2 + (p.y % 16) / 2);
    float q = u_s_jpeg * u_s_jpeg * u_jpegScale;
    float ql = (0.03 + fl * 0.021) * q * 1.6 + 1e-4;
    float qc = (0.05 + fc * 0.05) * q * 1.6 + 1e-4;
    s = vec3(round(s.x / ql) * ql, round(s.yz / qc) * qc);
  }
  o_color = vec4(st == 3 ? clamp(toRgb(s), 0.0, 1.0) : s, 1.0);
}
