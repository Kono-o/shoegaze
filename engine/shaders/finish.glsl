// Everything that happens to the finished picture: strength, curves, colour mix,
// grading, vignette, light leaks, dust, tape, date stamp, frame.
uniform sampler2D u_tex0;   // look output
uniform sampler2D u_tex1;   // clean toned image, for the strength slider
uniform sampler2D u_tex2;   // 256x1 curves: r,g,b with master baked in
uniform sampler3D u_tex3;   // imported .cube LUT
uniform float u_mask_show;
uniform float u_lut_size, u_lut_amount, u_lut_input, u_wide;
uniform float u_screen_type, u_screen_mix, u_screen_pitch;
uniform float u_mirror, u_pixelate, u_split, u_glitch, u_halftone, u_dots, u_duotone, u_crt, u_edges;
uniform float u_print_c, u_print_m, u_print_y, u_density, u_rich, u_bleach, u_skin, u_chem, u_flicker, u_tick;
uniform float u_bits, u_dither, u_palette, u_hue;
uniform vec3 u_duo_dark, u_duo_light;
uniform float u_s_on, u_strength, u_f_expand, u_seed;
uniform vec4 u_inset;       // frame insets l,t,r,b as a fraction of the output
uniform float u_frame;
uniform float u_hsl[24];
uniform float u_grade[9];
uniform float u_fade, u_vignette;
uniform float u_leak, u_leak_hue, u_dust, u_tape, u_date_on;
uniform float u_date[8];
vec2 fold(vec2 p) { return 1.0 - abs(1.0 - mod(abs(p), 2.0)); }
uniform vec3 u_date_color, u_tint_dark, u_tint_light;

vec3 rgb2hsv(vec3 c) {
  vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
  vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
  vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
  float d = q.x - min(q.w, q.y);
  return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + 1e-6)), d / (q.x + 1e-6), q.x);
}
vec3 hsv2rgb(vec3 c) {
  vec3 p = abs(fract(c.xxx + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0);
  return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y);
}
vec3 hueRgb(float h) { return clamp(abs(fract(h + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0); }

vec3 colourMix(vec3 c) {
  // Bands sit where the colours people name actually are, not every 45 degrees.
  float centre[9] = float[9](0.0, 0.083, 0.155, 0.333, 0.5, 0.611, 0.75, 0.861, 1.0);
  vec3 h = rgb2hsv(c);
  vec3 adj = vec3(0.0);
  for (int i = 0; i < 8; i++) {
    if (h.x >= centre[i] && h.x <= centre[i + 1]) {
      float t = smoothstep(0.0, 1.0, (h.x - centre[i]) / (centre[i + 1] - centre[i]));
      int a = i * 3, b = ((i + 1) % 8) * 3;
      adj = mix(vec3(u_hsl[a], u_hsl[a + 1], u_hsl[a + 2]), vec3(u_hsl[b], u_hsl[b + 1], u_hsl[b + 2]), t);
      break;
    }
  }
  float y0 = lum(c), sat = smoothstep(0.02, 0.25, h.y);
  h.x = fract(h.x + adj.x * 0.11 * sat);
  h.y = clamp(h.y * (1.0 + adj.y), 0.0, 1.0);
  vec3 r = hsv2rgb(h);
  r *= mix(1.0, (y0 + 0.001) / (lum(r) + 0.001), 0.6);
  return r * (1.0 + adj.z * 0.6 * h.y);
}
vec3 look(vec2 uv) {
  vec3 c = texture(u_tex0, uv).rgb;
  return u_s_on > 0.5 ? c : toSrgb(c);
}
vec3 cube(vec3 c) {
  return texture(u_tex3, clamp(c, 0.0, 1.0) * (u_lut_size - 1.0) / u_lut_size + 0.5 / u_lut_size).rgb;
}
// Creative LUTs take a finished photo. Camera LUTs take that maker's log footage, so
// move into its gamut and log curve first, the way the camera would have recorded it.
vec3 lutSrgb(vec3 c) {
  int k = int(u_lut_input + 0.5);
  if (k == 0) return cube(c);
  vec3 x = expandHi(toLinear(c), 2.0);
  if (k == 1) {        // ARRI Wide Gamut 3, LogC3 EI800
    x = mat3(0.63132, 0.03682, 0.01737, 0.27080, 0.79304, 0.14879, 0.09788, 0.17014, 0.83384) * x;
    vec3 lo = 5.367655 * x + 0.092809, hi = 0.247190 * log10v(5.555556 * max(x, 0.0) + 0.052272) + 0.385537;
    return cube(mix(lo, hi, step(0.010591, x)));
  }
  x = mat3(0.64568, 0.08753, 0.03696, 0.25911, 0.75970, 0.12928, 0.09521, 0.15277, 0.83376) * x;  // S-Gamut3.Cine, S-Log3
  vec3 lo = (x * (171.2102946929 - 95.0) / 0.01125 + 95.0) / 1023.0, hi = (420.0 + log10v((max(x, 0.0) + 0.01) / 0.19) * 261.5) / 1023.0;
  return cube(mix(lo, hi, step(0.01125, x)));
}
// LUTs are made for sRGB. A Display P3 photo visits sRGB for the lookup and comes back.
vec3 applyLut(vec3 c) {
  if (u_wide < 0.5) return lutSrgb(c);
  vec3 s = toSrgb(mat3(1.22494, -0.04206, -0.01964, -0.22494, 1.04206, -0.07864, 0.0, 0.0, 1.09827) * toLinear(c));
  return toSrgb(mat3(0.82246, 0.03319, 0.01708, 0.17754, 0.96681, 0.07240, 0.0, 0.0, 0.91052) * toLinear(clamp(lutSrgb(s), 0.0, 1.0)));
}
float bayer(ivec2 p) {
  int v = 0;
  for (int i = 0; i < 3; i++) { int x = (p.x >> i) & 1, y = (p.y >> i) & 1; v += ((x ^ y) * 2 + y) << (2 * (2 - i)); }
  return (float(v) + 0.5) / 64.0 - 0.5;
}
float dotScreen(vec2 q, float deg, float ink) {
  float a = radians(deg); vec2 g = fract(mat2(cos(a), sin(a), -sin(a), cos(a)) * q) - 0.5;
  ink = clamp(ink, 0.0, 1.0);
  float r = sqrt(ink) * 0.564 + 0.16 * smoothstep(0.7, 1.0, ink),   // dot area matches ink
        w = fwidth(q.x) * 1.2 + 0.02;
  return smoothstep(r + w, r - w, length(g));
}
vec3 turnHue(vec3 c, float t) {                          // rotate around grey, keeping brightness
  float s = sin(t), k = cos(t); vec3 n = vec3(0.57735);
  vec3 o = c * k + cross(n, c) * s + n * dot(n, c) * (1.0 - k);
  return clamp(o + (lum(c) - lum(o)), 0.0, 1.0);
}
// The darkroom stage: works on dye density, the way an enlarger and a developing tank do.
vec3 darkroom(vec3 c) {
  vec3 lin = max(toLinear(clamp(c, 0.0, 1.0)), 2e-4), D = -log10v(lin);
  float mx = max(lin.r, max(lin.g, lin.b)), s = (mx - min(lin.r, min(lin.g, lin.b))) / mx, m = min(D.r, min(D.g, D.b));
  float deep = smoothstep(0.45, 0.9, s);
  // More dye makes colour stronger and darker together. Digital saturation makes it stronger and brighter.
  // Measured from the clearest layer, because dye can only ever take light away.
  D = m + (D - m) * (1.0 + 0.3 * u_density + 0.35 * u_rich * deep) + s * 0.16 * u_density + deep * 0.1 * u_rich;
  // Silver left in the print by skipping the bleach.
  float g = -log10v(vec3(lum(lin))).x;
  D = mix(D, vec3(g), u_bleach * 0.5) + u_bleach * 0.62 * (g - 0.72);
  // Printer lights. Paper white stays white.
  D += vec3(u_print_c, u_print_m, u_print_y) * 0.2 * smoothstep(0.0, 0.3, D);
  return toSrgb(exp10v(-max(D, 0.0)));
}
vec3 skinBias(vec3 c) {
  vec3 h = rgb2hsv(clamp(c, 0.0, 1.0));
  float w = smoothstep(-0.01, 0.025, h.x) * (1.0 - smoothstep(0.1, 0.15, h.x)) * smoothstep(0.1, 0.22, h.y) * (1.0 - smoothstep(0.65, 0.85, h.y)) * smoothstep(0.12, 0.3, h.z);
  float k = u_skin * w;
  h.x = fract(h.x - 0.016 * k + 1.0); h.y *= 1.0 - 0.2 * k; h.z = pow(h.z, 1.0 - 0.28 * k);
  return hsv2rgb(h);
}
float seg(vec2 p, vec2 a, vec2 b) {
  vec2 pa = p - a, ba = b - a;
  return length(pa - ba * clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0));
}
float digit(vec2 p, int n) {   // seven-segment glyph in a 1 x 2 box, returns distance
  int bits[10] = int[10](119, 36, 93, 109, 46, 107, 123, 37, 127, 111);
  float d = 9.0;
  if (n == 10) return seg(p, vec2(0.55, 0.0), vec2(0.35, 0.5));      // apostrophe
  if (n < 0 || n > 9) return d;
  int m = bits[n];
  if ((m & 1) != 0) d = min(d, seg(p, vec2(0.18, 0.0), vec2(0.82, 0.0)));
  if ((m & 2) != 0) d = min(d, seg(p, vec2(0.0, 0.16), vec2(0.0, 0.84)));
  if ((m & 4) != 0) d = min(d, seg(p, vec2(1.0, 0.16), vec2(1.0, 0.84)));
  if ((m & 8) != 0) d = min(d, seg(p, vec2(0.18, 1.0), vec2(0.82, 1.0)));
  if ((m & 16) != 0) d = min(d, seg(p, vec2(0.0, 1.16), vec2(0.0, 1.84)));
  if ((m & 32) != 0) d = min(d, seg(p, vec2(1.0, 1.16), vec2(1.0, 1.84)));
  if ((m & 64) != 0) d = min(d, seg(p, vec2(0.18, 2.0), vec2(0.82, 2.0)));
  return d;
}

void main() {
  vec2 uv = (v_uv - u_inset.xy) / (1.0 - u_inset.xy - u_inset.zw);
  vec2 imgRes = u_res * (1.0 - u_inset.xy - u_inset.zw);
  float shortPx = min(imgRes.x, imgRes.y);
  vec2 per = imgRes / shortPx;                 // uv -> units of the short side
  int fr = int(u_frame + 0.5);
  uint sd = uint(u_seed);
  vec2 suv = clamp(uv, 0.0, 1.0);
  vec2 at = suv;                               // where the picture is read; effects below bend it
  int mir = int(u_mirror + 0.5);
  if (mir == 1) at.x = 0.5 - abs(at.x - 0.5);
  else if (mir == 2) at.y = 0.5 - abs(at.y - 0.5);
  else if (mir == 3) at = 0.5 - abs(at - 0.5);
  else if (mir == 4) {                         // kaleidoscope
    vec2 k = (at - 0.5) * per; float th = atan(k.y, k.x), w = 1.0471976;
    th = abs(mod(th, w) - w * 0.5); at = fold(length(k) * vec2(cos(th), sin(th)) / per + 0.5);
  }
  vec2 cells = per * mix(420.0, 44.0, sqrt(u_pixelate));
  ivec2 cellId = ivec2(gl_FragCoord.xy);
  if (u_pixelate > 0.0) { cellId = ivec2(floor(at * cells)); at = (floor(at * cells) + 0.5) / cells; }
  if (u_glitch > 0.0) {
    float y0 = floor(at.y * 26.0), k = hash1(ivec2(int(y0), 5), sd + 80u);
    if (k < u_glitch * 0.5) at.x = fract(at.x + (hash1(ivec2(int(y0), 6), sd + 81u) - 0.5) * 0.22 * u_glitch);
    float y1 = floor(at.y * 140.0);
    if (hash1(ivec2(int(y1), 7), sd + 82u) < u_glitch * 0.12) at.x = fract(at.x + 0.05);
  }

  vec3 c;
  if (u_tape > 0.0) {
    // Tape: colour carries far less detail than brightness, and drifts sideways.
    float line = floor(at.y * 480.0);
    float wob = (hash1(ivec2(int(line), 3), sd) - 0.5) * 0.0022 * u_tape
              + sin(uv.y * 9.0 + u_seed) * 0.0012 * u_tape;
    vec2 q = vec2(clamp(at.x + wob, 0.0, 1.0), at.y);
    vec3 sharp = look(q), blurC = vec3(0.0);
    for (int i = 0; i < 9; i++) blurC += look(q + vec2(float(i - 3) * 0.0032 * u_tape, 0.0));
    blurC /= 9.0;
    c = clamp(blurC + (lum(sharp) - lum(blurC)), 0.0, 1.0);
    c *= 1.0 - 0.13 * u_tape * step(0.5, fract(uv.y * 240.0));
    c += (hash1(ivec2(uv * vec2(420.0, 480.0)), sd + 9u) - 0.5) * 0.07 * u_tape;
  } else c = look(at);
  if (u_split + u_glitch > 0.0) {              // the three colours come apart
    vec2 o = vec2(0.02 * u_split + 0.012 * u_glitch, 0.004 * u_split);
    c.r = look(at + o).r; c.b = look(at - o).b;
  }
  if (u_edges > 0.0) {                         // ink outline
    vec2 e = 1.5 / (per * 900.0); float g = 0.0;
    for (int i = 0; i < 4; i++) { float th = float(i) * 0.7854; vec2 o = vec2(cos(th), sin(th)) * e; g += abs(lum(look(at + o)) - lum(look(at - o))); }
    c *= 1.0 - u_edges * smoothstep(0.12, 0.6, g);
  }

  if (abs(u_print_c) + abs(u_print_m) + abs(u_print_y) + abs(u_density) + abs(u_rich) + u_bleach > 0.001) c = darkroom(c);
  if (abs(u_skin) > 0.001) c = skinBias(c);
  c = mix(toSrgb(compressHi(texture(u_tex1, at).rgb, u_f_expand)), c, u_strength);
  c = clamp(c, 0.0, 1.0);

  if (u_lut_amount > 0.0) c = mix(c, clamp(applyLut(c), 0.0, 1.0), u_lut_amount);
  if (abs(u_hue) > 0.001) c = turnHue(c, u_hue * 3.14159);

  float vals = 0.0;
  c = vec3(texture(u_tex2, vec2((c.r * 255.0 + 0.5) / 256.0, 0.5)).r,
           texture(u_tex2, vec2((c.g * 255.0 + 0.5) / 256.0, 0.5)).g,
           texture(u_tex2, vec2((c.b * 255.0 + 0.5) / 256.0, 0.5)).b);
  for (int i = 0; i < 24; i++) vals += abs(u_hsl[i]);
  if (vals > 0.001) c = colourMix(c);

  float y = lum(c);
  float ws = (1.0 - smoothstep(0.0, 0.55, y)), wh = smoothstep(0.45, 1.0, y), wm = 1.0 - max(ws, wh);
  vec3 w3 = vec3(ws, wm, wh);
  for (int i = 0; i < 3; i++) {
    vec3 t = hueRgb(u_grade[i * 3]); t -= lum(t);
    c += (t * u_grade[i * 3 + 1] * 0.32 + u_grade[i * 3 + 2] * 0.22) * w3[i];
  }
  c += u_tint_dark * ws + u_tint_light * wh;
  c = mix(c, c * 0.80 + 0.105, u_fade);
  if (u_duotone > 0.0) {
    float t = clamp(lum(max(c, 0.0)), 0.0, 1.0);
    c = mix(c, mix(u_duo_dark, u_duo_light, smoothstep(0.02, 0.95, t)), u_duotone);
  }

  vec2 d = (suv - 0.5) * per;
  float r = length(d) / length(per * 0.5);
  float vig = smoothstep(0.35, 1.15, r);
  c = u_vignette >= 0.0 ? toSrgb(toLinear(max(c, 0.0)) * exp2(-2.6 * u_vignette * vig * vig))
                        : mix(c, vec3(1.0), -u_vignette * vig * 0.8);

  // Procedural screens stay registered to the photograph at every export size.
  if (u_screen_type > 0.5 && u_screen_mix > 0.0) {
    float cells = min(shortPx * 0.25, mix(230.0, 36.0, u_screen_pitch));
    vec2 q = suv * per * cells;
    float y = clamp(lum(c), 0.0, 1.0);
    float aa = max(0.012, cells / shortPx);
    vec3 ink;
    if (u_screen_type < 1.5) {
      vec2 lines = abs(fract(vec2(q.x + q.y, q.x - q.y) * 0.7071) - 0.5);
      vec2 width = 0.48 * clamp(vec2(1.0 - y, 0.52 - y) * 1.5, 0.0, 1.0);
      vec2 paper = smoothstep(width - aa, width + aa, lines);
      ink = mix(vec3(0.065,0.07,0.11), vec3(1.0,0.957,0.84), paper.x * paper.y);
    } else if (u_screen_type < 2.5) {
      vec3 triad = 1.0 + 0.86 * cos(6.2831853 * (q.x + vec3(0.0,0.3333,0.6667)));
      ink = c * triad * (0.91 + 0.18 * cos(q.y * 6.2831853));
    } else if (u_screen_type < 3.5) {
      vec2 centre = 0.5 + 0.26 * noise3(floor(q), 39u).xy;
      float radius = 0.65 * sqrt(1.0 - y);
      float paper = smoothstep(radius - aa, radius + aa, length(fract(q) - centre));
      ink = mix(vec3(0.08,0.055,0.105), vec3(1.0,0.96,0.91), paper);
    } else {
      float h = y * mix(24.0, 4.0, u_screen_pitch);
      float edge = abs(fract(h + 0.5) - 0.5);
      ink = mix(vec3(0.96,1.0,0.76), c * 0.5, smoothstep(0.02, 0.08 + min(0.22, fwidth(h)), edge));
    }
    c = mix(c, ink, u_screen_mix);
  }
  if (u_halftone > 0.0) {                      // four-colour print on newsprint
    vec2 q = suv * per * mix(190.0, 60.0, u_dots); vec3 ink = 1.0 - clamp(c, 0.0, 1.0);
    float k = min(ink.r, min(ink.g, ink.b)) * 0.8; ink -= k;
    vec3 pr = vec3(0.97, 0.955, 0.91);
    pr *= mix(vec3(1.0), vec3(0.05, 0.62, 0.86), dotScreen(q, 15.0, ink.r));
    pr *= mix(vec3(1.0), vec3(0.88, 0.12, 0.45), dotScreen(q, 75.0, ink.g));
    pr *= mix(vec3(1.0), vec3(0.99, 0.88, 0.08), dotScreen(q, 0.0, ink.b));
    pr *= mix(vec3(1.0), vec3(0.12), dotScreen(q, 45.0, k));
    c = mix(c, pr, u_halftone);
  }
  if (u_palette > 0.5 || u_bits < 7.5) {
    int pal = int(u_palette + 0.5);
    float th = u_dither > 1.5 ? hash1(cellId, 71u) - 0.5 : u_dither > 0.5 ? bayer(cellId) : 0.0;
    c = clamp(c, 0.0, 1.0);
    if (pal == 0) { float n = exp2(floor(u_bits + 0.5)) - 1.0; c = floor(c * n + 0.5 + th) / n; }
    else if (pal <= 2) {
      float g = clamp(floor(smoothstep(0.03, 0.92, lum(c)) * 3.0 + 0.5 + th), 0.0, 3.0);
      c = pal == 1 ? (g < 0.5 ? vec3(0.06, 0.22, 0.06) : g < 1.5 ? vec3(0.19, 0.38, 0.19) : g < 2.5 ? vec3(0.55, 0.67, 0.06) : vec3(0.61, 0.74, 0.06)) : vec3(0.08, 0.08, 0.09) + g * vec3(0.27, 0.27, 0.265);
    } else {                                   // nearest of eight candy colours
      vec3 cs[8] = vec3[8](vec3(0.10, 0.07, 0.20), vec3(0.36, 0.20, 0.55), vec3(0.91, 0.19, 0.44), vec3(1.0, 0.55, 0.45), vec3(1.0, 0.83, 0.56), vec3(0.98, 0.96, 0.92), vec3(0.35, 0.72, 0.80), vec3(0.16, 0.36, 0.62));
      vec3 want = c + th * 0.34; float best = 9.0;
      for (int i = 0; i < 8; i++) { float d = dot(want - cs[i], want - cs[i]); if (d < best) { best = d; c = cs[i]; } }
    }
  }
  if (u_crt > 0.0) {
    vec2 g = suv * per * vec2(300.0, 240.0); float m = fract(g.x);
    vec3 mask = vec3(smoothstep(0.36, 0.1, abs(m - 0.17)), smoothstep(0.36, 0.1, abs(m - 0.5)), smoothstep(0.36, 0.1, abs(m - 0.83)));
    float beam = 0.45 + 0.75 * pow(sin(fract(g.y) * 3.14159), 0.8);
    c = mix(c, clamp(c * (0.55 + mask * 1.1) * beam * 1.25 + c * c * 0.12, 0.0, 1.0), u_crt);
  }

  if (u_leak > 0.0) {
    float side = hash1(ivec2(1, 1), sd + 40u), pos = hash1(ivec2(2, 1), sd + 40u);
    vec2 e = side < 0.5 ? suv : vec2(1.0 - suv.x, suv.y);
    if (fract(side * 7.0) > 0.72) e = e.yx;
    float warp = noise3(vec2(e.y * 2.6, u_seed), sd + 41u).x * 0.09;
    float a = exp(-pow(max(e.x + warp, 0.0) * 3.6, 1.5));
    a *= 0.35 + 0.65 * exp(-pow((e.y - pos) * 1.9, 2.0));
    float b = exp(-pow((e.x + warp * 1.6 - 0.05) * 9.0, 2.0)) * 0.7;
    vec3 warm = mix(vec3(1.0, 0.24, 0.05), hueRgb(u_leak_hue), 0.35);
    vec3 leak = warm * a + mix(warm, vec3(1.0, 0.86, 0.55), 0.7) * b * exp(-pow((e.y - pos) * 2.4, 2.0));
    c = 1.0 - (1.0 - clamp(c, 0.0, 1.0)) * (1.0 - clamp(leak * u_leak, 0.0, 1.0));
  }

  if (u_chem > 0.0) {
    // Instant film gone wrong: paste that didn't reach the corners, roller streaks, blotches.
    vec2 q = suv * per; float e = min(min(suv.x * per.x, (1.0 - suv.x) * per.x), min(suv.y * per.y, (1.0 - suv.y) * per.y * 1.6));
    vec3 blot = noise3(q * 2.3 + 7.0, sd + 90u), streak = noise3(vec2(suv.x * per.x * 13.0, suv.y * 0.6), sd + 91u);
    c += (blot * vec3(0.05, 0.035, 0.05) + streak * vec3(0.02, 0.028, 0.045) * smoothstep(-0.2, 1.0, streak.z)) * u_chem;
    c = mix(c, c * 0.86 + vec3(0.10, 0.075, 0.05), u_chem * smoothstep(0.6, 1.6, blot.x + 0.6));
    float corner = length(max(abs(suv - 0.5) * 2.0 - 0.72, 0.0)) * 3.0;
    float dry = 1.0 - smoothstep(0.0, 0.035, e - 0.015 - 0.05 * corner * u_chem * (0.6 + 0.4 * blot.y) - 0.012 * noise3(q * 16.0, sd + 92u).x);
    c = mix(c, mix(vec3(0.33, 0.20, 0.13), vec3(0.90, 0.84, 0.70), smoothstep(0.0, 1.0, dry * dry)), dry * smoothstep(0.0, 0.5, u_chem));
  }
  if (u_flicker * u_tick > 0.0) c *= 1.0 + u_flicker * 0.09 * noise3(vec2(u_tick * 0.61, 1.3), 201u).x;

  if (u_dust > 0.0) {
    vec2 q = suv * per;
    float m = 0.0;
    for (int o = 0; o < 2; o++) {
      float n = o == 0 ? 13.0 : 5.0;
      ivec2 cell = ivec2(floor(q * n)); vec2 f = fract(q * n);
      uint ds = sd + 60u + uint(o);
      if (hash1(cell, ds) < u_dust * (o == 0 ? 0.32 : 0.26)) {
        vec2 a = 0.25 + 0.5 * vec2(hash1(cell, ds + 7u), hash1(cell, ds + 8u));
        if (o == 0) {
          float rad = 0.012 + 0.03 * pow(hash1(cell, ds + 9u), 3.0);
          m = max(m, 1.0 - smoothstep(rad * 0.5, rad, length(f - a)));
        } else {                                       // a hair, gently curved
          float th = hash1(cell, ds + 10u) * 6.28;
          vec2 g = mat2(cos(th), sin(th), -sin(th), cos(th)) * (f - a);
          g.y += g.x * g.x * 2.2 * (hash1(cell, ds + 11u) - 0.5);
          m = max(m, (1.0 - smoothstep(0.002, 0.007, abs(g.y))) * step(abs(g.x), 0.17) * 0.8);
        }
      }
    }
    c = mix(c, vec3(0.93, 0.92, 0.88), m * min(u_dust * 1.6, 0.85));
  }

  if (u_date_on > 0.5) {
    float h = 0.0175;                                  // half glyph height, short-side units
    vec2 q = (vec2(1.0) - suv) * per;                  // from bottom-right corner
    float x0[8] = float[8](0.0, 0.9, 2.5, 5.0, 6.6, 9.1, 10.7, 20.0);   // ' YY MM DD
    vec2 p = vec2((0.062 + 11.7 * h) - q.x, (0.066 + 2.0 * h) - q.y) / h;
    float dd = 9.0;
    for (int i = 0; i < 8; i++) {
      vec2 g = p - vec2(x0[i], 0.0);
      g.x += (g.y - 1.0) * 0.12;
      dd = min(dd, digit(g, int(u_date[i] + (u_date[i] < 0.0 ? -0.5 : 0.5))));
    }
    float core = 1.0 - smoothstep(0.09, 0.17, dd), glow = exp(-dd * 3.4) * 0.55;
    c = 1.0 - (1.0 - clamp(c, 0.0, 1.0)) * (1.0 - clamp(u_date_color * glow, 0.0, 1.0));
    c = mix(c, min(u_date_color * 1.1 + 0.12, 1.0), core * 0.95);
  }

  if (fr > 0) {
    vec2 q = (uv - 0.5) * per;                          // short-side units, centred
    vec2 hb = per * 0.5;
    float rad = fr == 2 ? 0.006 : fr == 3 ? 0.012 : fr == 4 ? 0.05 : 0.0;
    vec2 e = abs(q) - hb + rad;
    float sdf = length(max(e, 0.0)) + min(max(e.x, e.y), 0.0) - rad;
    if (fr == 3) sdf += noise3(q * 60.0, 90u).x * 0.0012;
    float aa = 0.8 / shortPx;
    float inside = 1.0 - smoothstep(-aa, aa, sdf);
    vec3 paper = vec3(0.985, 0.98, 0.965);
    if (fr == 2) paper = vec3(0.955, 0.948, 0.925) + noise3(v_uv * u_res / u_short * 420.0, 91u).x * 0.004
                       - 0.10 * exp(-max(sdf, 0.0) * 260.0);
    if (fr == 3) {
      paper = vec3(0.035, 0.027, 0.024);
      bool land = per.x >= per.y;                       // sprockets run along the long edge
      vec2 s = land ? q : q.yx; vec2 hs = land ? hb : hb.yx;
      float pitch = 0.1978;
      vec2 hole = vec2(mod(s.x + pitch * 0.5, pitch) - pitch * 0.5, abs(s.y) - hs.y - 0.076);
      vec2 he = abs(hole) - vec2(0.040, 0.058) + 0.014;
      float hd = length(max(he, 0.0)) + min(max(he.x, he.y), 0.0) - 0.014;
      paper = mix(paper, vec3(0.93, 0.92, 0.90), 1.0 - smoothstep(-aa, aa, hd));
    }
    if (fr == 4) paper = vec3(0.0);
    c = mix(paper, c, inside);
  }
  if (u_mask_show > 0.5) c = mix(c, vec3(1.0, 0.16, 0.30) * (0.35 + 0.65 * lum(c)), texture(u_tex1, at).a * 0.62);
  // Half an 8-bit step of dither stops banding in skies.
  c += (hash1(ivec2(gl_FragCoord.xy), 99u) - 0.5) / 255.0;
  o_color = vec4(clamp(c, 0.0, 1.0), 1.0);
}
