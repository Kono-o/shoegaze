// The photochemical model. Light exposes three dye layers, each layer follows
// its own characteristic curve, developing layers inhibit each other, and the
// negative is printed onto paper with imperfect dyes. Grain lives in the
// negative's density, so it fades out in paper white and deep black by itself.
uniform sampler2D u_tex0;   // toned scene light
uniform sampler2D u_tex1;   // halation
uniform sampler2D u_tex2;   // wide bloom
uniform float u_f_mode;     // 0 none, 1 negative + print, 2 slide, 3 black & white
uniform float u_s_on, u_f_expand;
uniform float u_h_amount, u_bloom, u_mist, u_mist_type;
uniform vec3 u_h_color;
uniform float u_f_contrast, u_f_coupler, u_f_cross, u_f_dye, u_f_pmax, u_f_push;
uniform vec3 u_f_gamma, u_f_shift, u_f_cast, u_f_paper, u_f_mix, u_f_tone;
uniform sampler2D u_tex3;   // streaks and stars
uniform float u_infrared, u_curve_type, u_grain_type, u_streak, u_star;
uniform float u_grain, u_grain_size, u_grain_color, u_seed, u_tick;

const float NEG_G = 0.6;    // negative slope, density per decade
const float NEG_SHOULDER = 0.62;

vec3 negCurve(vec3 x, vec3 g) {
  vec3 d = g * x;                                        // straight line through grey
  return d - 0.16 * log(1.0 + exp((d - NEG_SHOULDER) / 0.16)); // shoulder
}
vec3 grainField(vec2 uv) {
  // Size is relative to the frame, so a preview and a full export match.
  float cell = u_grain_size / 1500.0;
  vec2 p = uv * vec2(max(u_aspect, 1.0), max(1.0 / u_aspect, 1.0)) / cell;
  float px = cell * u_short;                             // cell size in output pixels
  uint sd = uint(u_seed) * 17u + uint(u_tick) * 101u;
  mat2 r = mat2(0.8, 0.6, -0.6, 0.8);
  vec3 n = noise3(p, sd + 1u) * 0.75 * min(px, 1.0)
         + noise3(r * p * 0.47 + 31.7, sd + 2u) * 0.5 * min(px * 2.1, 1.0)
         + noise3(r * r * p * 0.19 + 77.1, sd + 3u) * 0.22;
  int kind = int(u_grain_type + 0.5);
  if (kind == 1) {                                       // tabular: flat, tight crystals
    n = noise3(p * 1.7, sd + 1u) * 0.62 * min(px * 0.6, 1.0) + noise3(r * p * 0.9, sd + 2u) * 0.25 * min(px, 1.0);
  } else if (kind == 2) {                                // clumped: pushed film, crystals gang up
    vec3 big = noise3(r * p * 0.33, sd + 4u);
    n = n * (0.55 + 0.6 * abs(big)) + sign(big) * pow(abs(big), vec3(1.6)) * 0.42;
  } else if (kind == 3) {                                // reticulated: emulsion cracked by hot water
    vec2 g = p * 0.115; ivec2 c0 = ivec2(floor(g)); float d1 = 9.0, d2 = 9.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
      ivec2 c = c0 + ivec2(x, y);
      float d = length(vec2(c) + vec2(hash1(c, sd + 5u), hash1(c, sd + 6u)) - g);
      if (d < d1) { d2 = d1; d1 = d; } else d2 = min(d2, d);
    }
    n = n * 0.45 + vec3(1.5 * (smoothstep(0.0, 0.22, d2 - d1) - 0.72));
  } else if (kind == 4) {                                // speckle: sparse hard flecks
    n = n * 0.3 + sign(n) * smoothstep(1.35, 1.7, abs(noise3(p * 1.1, sd + 7u))) * 3.2;
  }
  float mono = dot(n, vec3(0.3333)) * 1.5;
  return mix(vec3(mono), n, u_grain_color);
}

// Ways of fitting a bright scene onto a screen when no film is loaded.
// Each keeps mid grey where it was.
vec3 display(vec3 c, float e) {
  int k = int(u_curve_type + 0.5);
  if (k == 1) { vec3 x = c * 1.22; float w = 1.22 * (1.0 + e); return x * (1.0 + x / (w * w)) / (1.0 + x); }   // filmic
  if (k == 2) { vec3 x = c * 0.72; return clamp(x * (2.51 * x + 0.03) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); } // punchy
  if (k == 3) {                                          // soft: bright colour fades to white, never to neon
    vec3 x = max(mix(c, vec3(lum(c)), 0.12), 1e-6);
    vec3 y = 1.0 / (1.0 + pow(x / GREY, vec3(-1.08)) * (1.0 / GREY - 1.0));
    return max(mix(vec3(lum(y)), y, 1.1), 0.0);
  }
  if (k == 4) return toLinear(clamp(log2(c / GREY + 0.004) / 11.0 + 0.44, 0.0, 1.0));  // flat log, for grading
  return compressHi(c, e);
}

void main() {
  vec3 c = texture(u_tex0, v_uv).rgb;
  vec3 halo = texture(u_tex1, v_uv).rgb, wide = texture(u_tex2, v_uv).rgb;
  // Halation: light passes the emulsion, bounces off the base, re-exposes red first.
  c += u_h_color * lum(halo) * u_h_amount * 0.55;
  c += wide * u_bloom * 0.5;
  if (u_streak + u_star > 0.0) c += texture(u_tex3, v_uv).rgb;
  vec3 veil = wide * 0.5 + vec3(lum(wide)) * 0.25;
  int fog = int(u_mist_type + 0.5);
  if (fog == 0) c = mix(c, c * 0.82 + veil + 0.012, u_mist);
  else {                                                 // black mist glows without greying the shadows
    veil *= smoothstep(0.03, 0.7, lum(wide)) * (fog == 2 ? vec3(1.18, 1.0, 0.72) : fog == 3 ? vec3(1.2, 0.84, 1.04) : vec3(1.0));
    c = mix(c, c * 0.9 + veil * 1.1, u_mist);
  }

  if (u_infrared > 0.0) {
    // Infrared colour film: leaves reflect hard, and every channel slides down one.
    float leaf = clamp((c.g - max(c.b, c.r * 0.85)) / (c.g + 1e-3) * 3.5, 0.0, 1.0) * smoothstep(0.008, 0.05, c.g);
    c = mix(c, vec3(c.g * (0.55 + 3.2 * leaf) + c.r * 0.45, c.r * 0.55 + c.g * 0.25 * (1.0 - leaf), c.g * (0.55 + 0.5 * leaf) + c.b * 0.35), u_infrared);
  }

  int mode = int(u_f_mode + 0.5);
  if (mode == 0) {
    if (u_s_on < 0.5) {
      c = display(c, u_f_expand);
      if (u_grain > 0.0) {
        vec3 e = toSrgb(c);
        e += grainField(v_uv) * u_grain * 0.09 * (0.35 + e * (1.0 - e) * 2.6);
        c = toLinear(clamp(e, 0.0, 1.0));
      }
    }
    o_color = vec4(c, 1.0); return;
  }

  mat3 cross_ = mat3(1.0 - u_f_cross, u_f_cross * 0.6, u_f_cross * 0.15,
                     u_f_cross * 0.75, 1.0 - u_f_cross, u_f_cross * 0.6,
                     u_f_cross * 0.25, u_f_cross * 0.4, 1.0 - u_f_cross * 0.75);
  if (mode == 3) c = vec3(max(dot(c, u_f_mix), 0.0));
  else c = max(cross_ * c, 0.0);
  // Pushing develops thin negatives for longer: more contrast, more grain, and layers that drift apart.
  // Pulling does the reverse. The meter makes up most of the exposure.
  float dev = 1.0 + 0.15 * u_f_push;
  vec3 x = (log10v(c / GREY + 0.0008) + vec3(0.03, 0.0, -0.035) * u_f_push) * dev + u_f_push * 0.1;

  // Dye absorption: rows are what each output channel loses to C, M, Y dye.
  float k = mode == 3 ? 0.0 : u_f_dye;
  mat3 dye = mat3(1.0, 0.16 * k, 0.05 * k,
                  0.10 * k, 1.0, 0.24 * k,
                  0.01 * k, 0.07 * k, 1.0);
  vec3 pg = inverse(dye) * vec3(-log(GREY) / LN10);      // dye amounts that print neutral grey
  vec3 s0 = clamp(pg / u_f_pmax, 0.05, 0.95);
  vec3 grainN = grainField(v_uv) * u_grain * exp2(0.45 * u_f_push);

  vec3 P;
  if (mode == 2) {
    // Reversal: one steep stage, little latitude, clear highlights.
    vec3 g = u_f_contrast * u_f_gamma / (u_f_pmax * s0 * (1.0 - s0));
    vec3 d = x + u_f_shift;
    d += u_f_coupler * (d - dot(d, vec3(0.3333)));
    d += grainN * 0.10;
    P = u_f_pmax / (1.0 + exp(-(log(s0 / (1.0 - s0)) - g * LN10 * d / LN10)));
  } else {
    vec3 gN = NEG_G * u_f_gamma;
    vec3 d = negCurve(x + u_f_shift, gN) - negCurve(u_f_shift, gN) * 0.55;
    d += u_f_coupler * (d - dot(d, vec3(0.3333)));
    d += grainN * 0.075;
    // Print slope is solved so the whole system lands on u_f_contrast at mid grey.
    vec3 gP = u_f_contrast / (NEG_G * u_f_pmax * s0 * (1.0 - s0));
    P = u_f_pmax / (1.0 + exp(-(log(s0 / (1.0 - s0)) - gP * d)));
  }
  vec3 rgb = exp10v(-(dye * P));
  if (mode == 3) {
    float y = rgb.g;
    rgb = mix(vec3(y), pow(vec3(y), vec3(1.0) + u_f_tone * (1.0 - y)), 1.0);
  }
  // Printer lights: a cast that leaves paper white alone.
  rgb *= mix(exp2(u_f_cast), vec3(1.0), smoothstep(0.3, 1.0, rgb));
  o_color = vec4(rgb * u_f_paper * 1.09, 1.0);
}
