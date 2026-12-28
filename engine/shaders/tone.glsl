// Lightroom-style light and detail controls plus local masks, all scene-linear.
uniform sampler2D u_tex0;   // developed image
uniform sampler2D u_tex1;   // blurred log-luminance (mean, mean of squares)
uniform sampler2D u_tex2;   // painted masks, one per channel, over the whole picture
uniform vec4 u_crop;
uniform float u_srcAspect, u_f_expand;
uniform float u_squash, u_squash_range, u_squash_colour, u_skin_soft;
uniform float u_contrast, u_highlights, u_shadows, u_whites, u_blacks;
uniform float u_sharp, u_texture, u_clarity, u_dehaze, u_vibrance, u_saturation, u_range;
uniform vec3 u_mix_r, u_mix_g, u_mix_b;
uniform float u_mask[56];   // 4 masks x 14 floats, see params.json

float maskWeight(int o, vec2 uv) {
  int kind = int(u_mask[o] + 0.5);
  if (kind == 0) return 0.0;
  vec2 a = vec2(u_mask[o + 1], u_mask[o + 2]), b = vec2(u_mask[o + 3], u_mask[o + 4]);
  if (kind == 3) {
    // Picking a channel with [o / 14] is legal but crashes some drivers.
    float p = dot(texture(u_tex2, uv), vec4(o == 0, o == 14, o == 28, o == 42));
    return u_mask[o + 6] > 0.5 ? 1.0 - p : p;
  }
  float feather = clamp(u_mask[o + 5], 0.02, 1.0), w;
  vec2 asp = vec2(u_srcAspect, 1.0);
  if (kind == 1) {            // linear: full strength at a, fades out by b
    vec2 ab = (b - a) * asp;
    float t = dot((uv - a) * asp, ab) / max(dot(ab, ab), 1e-5);
    w = 1.0 - smoothstep(0.0, 1.0, t);
  } else {                    // radial: centre a, radii b
    float r = length((uv - a) / max(b, vec2(0.01)));
    w = 1.0 - smoothstep(1.0 - feather, 1.0 + 0.001, r);
  }
  return u_mask[o + 6] > 0.5 ? 1.0 - w : w;
}

void main() {
  vec3 c = max(texture(u_tex0, v_uv).rgb, 0.0);
  float ev = 0.0, mTemp = 0.0, mCon = 0.0, mSat = 0.0, mHi = 0.0, mSh = 0.0, mCl = 0.0;
  for (int i = 0; i < 4; i++) {
    int o = i * 14;
    float w = maskWeight(o, u_crop.xy + v_uv * u_crop.zw);   // masks stay put when the crop changes
    if (w <= 0.0) continue;
    ev += w * u_mask[o + 7]; mTemp += w * u_mask[o + 8]; mCon += w * u_mask[o + 9];
    mSat += w * u_mask[o + 10]; mHi += w * u_mask[o + 11]; mSh += w * u_mask[o + 12];
    mCl += w * u_mask[o + 13];
  }
  c *= exp2(vec3(ev) + vec3(0.55, 0.0, -0.75) * mTemp);

  float l0 = log2(lum(c) + 0.002), l = l0;
  // Self-guided filter: smooths flat areas but keeps edges, so no halos.
  vec2 g = texture(u_tex1, v_uv).rg;
  float var = max(g.y - g.x * g.x, 0.0);
  float a = var / (var + 0.35);
  float base = mix(g.x + ev, l0, a);
  float detail = l0 - base;

  // Dynamic range: squeeze or stretch the big shapes, leave fine detail alone.
  l -= (base + 2.47) * u_range * (u_range > 0.0 ? 0.5 : 0.7);

  float hi = u_highlights + mHi, sh = u_shadows + mSh;
  l += sh * 1.5 * (1.0 - smoothstep(-6.5, -2.2, base)) * smoothstep(-9.0, -6.0, base + 0.5);
  l += hi * 1.5 * smoothstep(-3.0, 0.8, base);
  l += u_whites * 0.8 * smoothstep(-2.2, 1.5, l0);
  l += u_blacks * 1.4 * (1.0 - smoothstep(-7.5, -3.0, l0));
  float con = u_contrast + mCon;
  l += (l - (-2.47)) * con * 0.45;
  l += detail * (u_clarity + mCl) * 0.8 * (1.0 - smoothstep(0.5, 2.0, abs(base + 2.47) * 0.5));

  if (abs(u_sharp) + abs(u_texture) > 0.001) {
    vec2 r1 = u_px * max(u_short / 1600.0, 0.7), r2 = r1 * 3.0;
    float n = 0.0, f = 0.0;
    for (int i = 0; i < 8; i++) {
      float th = float(i) * 0.7853982; vec2 d = vec2(cos(th), sin(th));
      n += log2(lum(texture(u_tex0, v_uv + d * r1).rgb) + 0.004);
      f += log2(lum(texture(u_tex0, v_uv + d * r2).rgb) + 0.004);
    }
    float me = log2(lum(texture(u_tex0, v_uv).rgb) + 0.004);
    float dn = me - n / 8.0, df = me - f / 8.0;
    l += clamp(dn, -0.4, 0.4) * u_sharp * 1.8 + clamp(df, -0.5, 0.5) * u_texture * 0.8;
  }
  if (u_skin_soft > 0.0) {
    // Evens out skin-coloured areas at blotch size. Pores, lashes and edges stay.
    float hi_ = max(c.r, max(c.g, c.b)) + 1e-4, s_ = (hi_ - min(c.r, min(c.g, c.b))) / hi_;
    float skinny = step(c.b, c.g) * step(c.g, c.r) * smoothstep(0.08, 0.25, s_) * (1.0 - smoothstep(0.65, 0.85, s_)) * smoothstep(-6.0, -4.0, base);
    float mean = 0.0;
    vec2 r3 = u_px * max(u_short / 1600.0, 0.7) * 5.0;
    for (int i = 0; i < 12; i++) { float th = float(i) * 2.39996; mean += log2(lum(texture(u_tex0, v_uv + vec2(cos(th), sin(th)) * r3 * sqrt(float(i) + 1.0)).rgb) + 0.002); }
    float blotch = mean / 12.0 + ev - l0;
    l += blotch * exp(-blotch * blotch * 9.0) * skinny * u_skin_soft * 0.8;
  }
  c *= exp2(l - l0);

  if (abs(u_dehaze) > 0.001) {
    float v = u_dehaze * 0.09;
    vec3 air = vec3(0.92, 0.98, 1.08);
    c = v > 0.0 ? max(c - v * air, 0.0) / (1.0 - v) : c * (1.0 + v) - v * air * 1.4;
  }
  // Channel mixer: what each output channel is made of.
  c = max(vec3(dot(c, u_mix_r), dot(c, u_mix_g), dot(c, u_mix_b)), 0.0);
  float y = lum(c);
  float mx = max(c.r, max(c.g, c.b)), mn = min(c.r, min(c.g, c.b));
  float s = mx > 0.0 ? (mx - mn) / mx : 0.0;
  // Vibrance eases off on already saturated colour and on skin tones.
  float skin = smoothstep(0.0, 0.25, (c.r - c.b) / (mx + 1e-4)) * step(c.b, c.g) * step(c.g, c.r);
  float sat = 1.0 + u_saturation + mSat + u_vibrance * (1.0 - s) * (1.0 - 0.5 * skin);
  c = max(mix(vec3(y), c, max(sat, 0.0)), 0.0);
  if (u_squash > 0.0) {
    // Film compression: bright light is pressed towards the middle before it reaches the film, never clipped.
    float W = 1.0 + u_f_expand, m = max(c.r, max(c.g, c.b)), knee = mix(0.55, 0.05, u_squash_range);
    if (m > knee) {
      float x = (m - knee) / (W - knee), to = knee + (W - knee) * x / (1.0 + 3.0 * u_squash * x);
      c = mix(vec3(lum(c)), c, 1.0 - (1.0 - u_squash_colour) * u_squash * 0.8 * smoothstep(0.0, 0.8, x)) * to / m;
    }
  }
  o_color = vec4(c, 1.0);
}
