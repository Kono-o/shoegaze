// Lightroom-style light and detail controls plus local masks, all scene-linear.
uniform sampler2D u_tex0;   // developed image
uniform sampler2D u_tex1;   // blurred log-luminance (mean, mean of squares)
uniform sampler2D u_tex2;   // brushwork for areas 1 to 4, one per channel, over the whole picture
uniform sampler2D u_tex3;   // and for areas 5 to 8
uniform sampler2D u_tex4;   // where the people are, over the photo as taken
uniform float u_f_expand, u_mask_show;
uniform float u_squash, u_squash_range, u_squash_colour, u_skin_soft;
uniform float u_contrast, u_highlights, u_shadows, u_whites, u_blacks;
uniform float u_sharp, u_texture, u_clarity, u_dehaze, u_vibrance, u_saturation, u_range;
uniform vec3 u_mix_r, u_mix_g, u_mix_b;
uniform vec4 u_mask[40];    // 8 areas x 20 numbers, see maskFields in params.json
uniform float u_temp, u_tint;

// How much of area i covers this pixel, 0 to 1.
float maskWeight(int i, vec4 a, vec4 b, vec2 uv, vec3 c, vec4 p0, vec4 p1) {
  int kind = int(a.x + 0.5);
  float w, feather = clamp(b.y, 0.02, 1.0);
  // Picking a channel with an index is legal but crashes some drivers.
  int k = i - i / 4 * 4;
  float paint = dot(i < 4 ? p0 : p1, vec4(k == 0, k == 1, k == 2, k == 3));
  if (kind == 1) {            // linear: full strength at a, fades out by b
    vec2 asp = vec2(u_srcAspect, 1.0), ab = (vec2(a.w, b.x) - a.yz) * asp;
    w = 1.0 - smoothstep(0.0, 1.0, dot((uv - a.yz) * asp, ab) / max(dot(ab, ab), 1e-5));
  } else if (kind == 2) {     // radial: centre a, radii b
    w = 1.0 - smoothstep(1.0 - feather, 1.001, length((uv - a.yz) / max(vec2(a.w, b.x), vec2(0.01))));
  } else if (kind == 3) w = paint;
  else if (kind == 4) {       // one colour, whatever its brightness
    vec3 want = a.yzw * exp2(vec3(u_temp * 0.55 + u_tint * 0.18, -u_tint * 0.32, -u_temp * 0.75 + u_tint * 0.18));
    vec3 x = log2(c + 0.004), y = log2(want + 0.004);
    vec2 d = vec2(x.r - x.g, x.b - x.g) - vec2(y.r - y.g, y.b - y.g);
    w = 1.0 - smoothstep(0.5, 1.0, (length(d) + 0.12 * abs(x.g - y.g)) / (0.25 + 2.2 * feather));
  } else if (kind == 5) {     // a range of brightness
    float l = clamp((log2(lum(c) + 0.002) + 8.2) / 8.4, 0.0, 1.0), s = 0.02 + 0.3 * feather;
    w = smoothstep(a.y - s, a.y + 0.001, l) * (1.0 - smoothstep(a.z - 0.001, a.z + s, l));
  } else if (kind == 6) w = person(u_tex4, u_tex0, v_uv);
  else w = 1.0;               // everything
  if (b.z > 0.5) w = 1.0 - w;
  if (b.w > 0.5 && kind != 3) w = paint > 0.5 ? mix(w, 1.0, paint * 2.0 - 1.0) : w * paint * 2.0; // touched up by hand
  return w;
}

// Airbrush. Averages neighbours of nearly the same colour, then puts a little of the finest texture back,
// so skin turns even without turning to plastic and edges never move.
vec3 airbrush(vec3 c, float amount) {
  vec3 x = log2(c + 0.004), near = x, sum = vec3(0.0); float w = 0.0, tight = mix(9.0, 3.2, amount);
  vec2 r = u_px * max(u_short / 1600.0, 0.4) * mix(9.0, 24.0, amount);
  // Judge neighbours against the average around here. One noisy pixel is no judge of anything.
  for (int i = 0; i < 6; i++) { float th = float(i) * 1.0472; near += log2(max(texture(u_tex0, v_uv + vec2(cos(th), sin(th)) * u_px * max(u_short / 1600.0, 0.8) * 1.6).rgb, 0.0) + 0.004); }
  near /= 7.0;
  for (int i = 0; i < 40; i++) {
    float th = float(i) * 2.39996, d = sqrt((float(i) + 0.5) / 40.0);
    vec3 s = log2(max(texture(u_tex0, v_uv + vec2(cos(th), sin(th)) * d * r).rgb, 0.0) + 0.004), e = s - near;
    float k = exp(-dot(e, e) * tight) * (1.0 - 0.5 * d) + 1e-4;
    sum += s * k; w += k;
  }
  vec3 fine = clamp(x - near, -0.25, 0.25);
  return max(exp2(mix(x, sum / w + fine * 0.22, amount)) - 0.004, 0.0);
}

void main() {
  vec3 c = max(texture(u_tex0, v_uv).rgb, 0.0);
  float ev = 0.0, mTemp = 0.0, mTint = 0.0, mHue = 0.0, mCon = 0.0, mHi = 0.0, mSh = 0.0, mSat = 0.0, mCl = 0.0, mTx = 0.0, mSoft = 0.0, mWh = 0.0, shown = 0.0;
  if (u_mask[0].x + u_mask[5].x + u_mask[10].x + u_mask[15].x + u_mask[20].x + u_mask[25].x + u_mask[30].x + u_mask[35].x > 0.5) {
    vec2 at = u_crop.xy + v_uv * u_crop.zw;   // areas stay put when the crop changes
    vec4 p0 = texture(u_tex2, at), p1 = texture(u_tex3, at); vec3 seen = c;
    for (int i = 0; i < 8; i++) {
      vec4 a = u_mask[i * 5];
      if (a.x < 0.5) continue;
      float w = maskWeight(i, a, u_mask[i * 5 + 1], at, seen, p0, p1);
      if (abs(u_mask_show - float(i) - 1.0) < 0.5) shown = w;
      if (w <= 0.0) continue;
      vec4 m = u_mask[i * 5 + 2] * w, n = u_mask[i * 5 + 3] * w, q = u_mask[i * 5 + 4] * w;
      ev += m.x; mTemp += m.y; mTint += m.z; mHue += m.w;
      mCon += n.x; mHi += n.y; mSh += n.z; mSat += n.w;
      mCl += q.x; mTx += q.y; mSoft += q.z; mWh += q.w;
    }
    if (mSoft > 0.0) c = airbrush(c, min(mSoft, 1.0));
    if (abs(mHue) > 0.001) {   // turn around the grey axis
      float h = mHue * 3.14159, k = cos(h), s = sin(h) * 0.57735; float g = (c.r + c.g + c.b) / 3.0;
      c = max(vec3(g) + (c - g) * k + s * (c.gbr - c.brg), 0.0);
    }
  }
  c *= exp2(vec3(ev) + vec3(0.55, 0.0, -0.75) * mTemp + vec3(0.18, -0.32, 0.18) * mTint);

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
  l += (u_whites + mWh) * 0.8 * smoothstep(-2.2, 1.5, l0);
  l += u_blacks * 1.4 * (1.0 - smoothstep(-7.5, -3.0, l0));
  float con = u_contrast + mCon;
  l += (l - (-2.47)) * con * 0.45;
  l += detail * (u_clarity + mCl) * 0.8 * (1.0 - smoothstep(0.5, 2.0, abs(base + 2.47) * 0.5));

  if (abs(u_sharp) + abs(u_texture) + abs(mTx) > 0.001) {
    vec2 r1 = u_px * max(u_short / 1600.0, 0.7), r2 = r1 * 3.0;
    float n = 0.0, f = 0.0;
    for (int i = 0; i < 8; i++) {
      float th = float(i) * 0.7853982; vec2 d = vec2(cos(th), sin(th));
      n += log2(lum(texture(u_tex0, v_uv + d * r1).rgb) + 0.004);
      f += log2(lum(texture(u_tex0, v_uv + d * r2).rgb) + 0.004);
    }
    float me = log2(lum(texture(u_tex0, v_uv).rgb) + 0.004);
    float dn = me - n / 8.0, df = me - f / 8.0;
    l += clamp(dn, -0.4, 0.4) * u_sharp * 1.8 + clamp(df, -0.5, 0.5) * (u_texture + mTx) * 0.8;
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
  o_color = vec4(c, shown);   // finish tints the area being worked on
}
