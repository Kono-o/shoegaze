// Early-2000s sensor: small wells that clip hard, blotchy colour noise,
// purple fringes round blown edges, column smear, contrasty in-camera JPEG tone.
uniform sampler2D u_tex0;   // scene light (or film output)
uniform sampler2D u_tex1;   // halo, reused for fringing
uniform sampler2D u_tex2;   // smear
uniform float u_s_gain, u_s_clip, u_s_noise, u_s_chroma, u_s_sat, u_s_contrast;
uniform float u_s_band, u_s_hot, u_s_moire;
uniform float u_s_fringe, u_s_smear, u_seed, u_tick;
uniform vec3 u_s_tint, u_s_shadow;
void main() {
  vec3 c = vec3(0.0);
  for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++)
    c += texture(u_tex0, v_uv + (vec2(x, y) - 0.5) * 0.5 * u_px).rgb;
  c *= 0.25;
  vec3 h = texture(u_tex1, v_uv).rgb;
  float here = lum(c);
  float edge = max(lum(h) - here * 0.55, 0.0) * (1.0 - smoothstep(0.7, 1.6, here));
  c += vec3(0.42, 0.10, 0.95) * edge * u_s_fringe * 0.55;
  c += texture(u_tex2, v_uv).rgb * vec3(1.0, 0.85, 1.1) * u_s_smear * 1.3;
  c *= u_s_tint * exp2(u_s_gain);

  // Photon noise grows with the square root of light; read noise is constant.
  uint sd = uint(u_seed) * 13u + uint(u_tick) * 101u;
  vec2 p = v_uv * u_res;
  float amp = u_s_noise * 0.055;
  vec3 n = gauss3(ivec2(p), sd + 11u) * vec3(1.1, 0.75, 1.5);
  c += n * amp * (sqrt(max(c, 0.0)) * 0.55 + 0.07);
  float ref = u_res.y < u_res.x ? u_res.y : u_res.x;
  vec2 q = v_uv * u_res / ref;
  vec3 blot = noise3(q * 210.0, sd + 21u) * 0.6 + noise3(q * 90.0, sd + 22u) * 0.5;
  blot -= lum(blot);
  c += blot * u_s_chroma * 0.045 * (0.25 + sqrt(max(here, 0.0)));

  if (u_s_band > 0.0) {                                   // readout banding, strongest in the dark
    ivec2 ip = ivec2(p);
    float row = hash1(ivec2(ip.y, 7), sd + 31u) - 0.5 + (hash1(ivec2(ip.y / 9, 8), sd + 32u) - 0.5) * 1.4;
    float col = hash1(ivec2(ip.x, 9), 33u) - 0.5;
    c += (row * vec3(1.0, 0.85, 1.15) + col * 0.5) * u_s_band * 0.045 * (1.0 - 0.7 * smoothstep(0.0, 0.7, here));
  }
  if (u_s_moire > 0.0) {                                  // no anti-alias filter: fine detail turns to rainbow
    float d = lum(texture(u_tex0, v_uv + vec2(u_px.x, 0.0)).rgb) - lum(texture(u_tex0, v_uv - vec2(u_px.x, 0.0)).rgb);
    float ph = p.x * 0.9 + p.y * 0.35;
    c += vec3(sin(ph), sin(ph + 2.09), sin(ph + 4.19)) * abs(d) * u_s_moire * 0.55;
  }
  if (u_s_hot > 0.0 && hash1(ivec2(p), 51u) < u_s_hot * 0.0009)  // stuck pixels sit in the same place every shot
    c += normalize(vec3(hash1(ivec2(p), 52u), hash1(ivec2(p), 53u), hash1(ivec2(p), 54u)) + 0.05) * 0.9;

  c = c / u_s_clip;
  c = min(c, vec3(1.0));                                  // full well: no rolloff at all
  c = max(c, 0.0);
  float y = lum(c);
  c = max(mix(vec3(y), c, u_s_sat), 0.0);
  vec3 e = toSrgb(c);
  vec3 sc = e * e * (3.0 - 2.0 * e);
  e = mix(e, sc, u_s_contrast);
  e += u_s_shadow * (1.0 - e) * (1.0 - e);
  o_color = vec4(clamp(e, 0.0, 1.0), 1.0);                // display-encoded from here on
}
