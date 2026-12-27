// Source photo or camera frame -> scene-linear light.
// Geometry, lens faults, white balance, exposure, flash.
uniform SRC_SAMPLER u_tex0;
uniform mat4 u_srcMatrix;     // SurfaceTexture transform; identity for stills
uniform vec4 u_crop;          // x, y, w, h in the upright image
uniform float u_srcAspect;    // upright source width / height
uniform float u_rot90, u_flip, u_straighten;
uniform float u_l_distort, u_l_ca, u_l_soft, u_l_shake, u_l_angle;
uniform float u_fisheye, u_swirl, u_ripple, u_reeded, u_reeds, u_squeeze;
uniform float u_exposure, u_temp, u_tint, u_f_expand, u_flash;

vec2 srcUv(vec2 uv) {
  vec2 c = u_crop.xy + uv * u_crop.zw;
  if (abs(u_straighten) > 1e-4) {
    float a = radians(u_straighten), s = sin(a), k = cos(a);
    float zoom = 1.0 / (k + abs(s) * max(u_srcAspect, 1.0 / u_srcAspect));
    vec2 q = (c - 0.5) * vec2(u_srcAspect, 1.0);
    q = mat2(k, s, -s, k) * q * zoom;
    c = q / vec2(u_srcAspect, 1.0) + 0.5;
  }
  if (u_flip > 0.5) c.x = 1.0 - c.x;
  int r = int(u_rot90 + 0.5);
  if (r == 1) c = vec2(c.y, 1.0 - c.x);
  else if (r == 2) c = 1.0 - c;
  else if (r == 3) c = vec2(1.0 - c.y, c.x);
  return (u_srcMatrix * vec4(c, 0.0, 1.0)).xy;
}
vec3 fetch(vec2 uv) { return toLinear(texture(u_tex0, srcUv(uv)).rgb); }

// Coordinates that leave the picture fold back in, so warps never show an empty edge.
vec2 fold(vec2 p) { return 1.0 - abs(1.0 - mod(abs(p), 2.0)); }

vec2 warp(vec2 uv) {
  vec2 per = vec2(max(u_aspect, 1.0), max(1.0 / u_aspect, 1.0));   // uv -> short-side units
  vec2 q = (uv - 0.5) * per;
  if (u_fisheye > 0.0) {                                          // equidistant: strong bulge, corners pinned
    float R = length(per * 0.5), r = length(q) / R, a = u_fisheye * 1.35;
    q *= (tan(r * a) / max(r, 1e-4)) / tan(a);
  }
  if (abs(u_swirl) > 0.001) {
    float t = u_swirl * 3.0 * exp(-dot(q, q) * 5.0);
    q = mat2(cos(t), sin(t), -sin(t), cos(t)) * q;
  }
  if (u_ripple > 0.0) q += u_ripple * 0.018 * vec2(sin(q.y * 34.0 + sin(q.x * 11.0) * 2.0), sin(q.x * 27.0 + sin(q.y * 13.0) * 2.0));
  if (u_reeded > 0.0) {                                           // fluted glass: each reed is a little lens
    float w = mix(0.012, 0.09, u_reeds), k = q.x / w, f = fract(k) - 0.5;
    q.x += (f * abs(f) * 4.0 - f * 0.4) * w * u_reeded * 3.2;
  }
  q.x *= 1.0 - u_squeeze * 0.3;
  return fold(q / per + 0.5);
}

vec3 lens(vec2 uv0) {
  vec2 uv = uv0;
  if (u_fisheye + abs(u_swirl) + u_ripple + u_reeded + abs(u_squeeze) > 0.001) uv = warp(uv0);
  vec2 d = uv - 0.5;
  float r2 = dot(d * vec2(min(u_aspect, 1.0), min(1.0 / u_aspect, 1.0)), d) * 2.0;
  // Barrel distortion, scaled so the corners always stay inside the picture.
  float k = u_l_distort * 0.35;
  d *= (1.0 + k * r2) / (1.0 + k);
  vec2 p = d + 0.5;
  if (u_l_ca < 0.002) return fetch(p);
  float s = u_l_ca * 0.012 * r2;
  return vec3(fetch(p + d * s).r, fetch(p).g, fetch(p - d * s).b);
}

void main() {
  vec2 d = v_uv - 0.5;
  float edge = smoothstep(0.08, 0.5, dot(d, d) * 2.0);
  float soft = u_l_soft * (0.25 + 0.75 * edge) * 0.012;
  float shake = u_l_shake * 0.03;
  vec3 c;
  if (soft + shake < 0.0002) c = lens(v_uv);
  else {
    vec2 per = vec2(min(1.0 / u_aspect, 1.0), min(u_aspect, 1.0));
    float a = radians(u_l_angle);
    vec2 dir = vec2(cos(a), sin(a));
    float jit = hash1(ivec2(gl_FragCoord.xy), 5u);
    vec3 sum = vec3(0.0); float w = 0.0;
    for (int i = 0; i < 20; i++) {
      float t = (float(i) + jit) / 20.0;
      float th = float(i) * 2.39996;
      // Handshake is not a straight smear: it starts sharp, then drifts off.
      float drift = t * t;
      vec2 o = dir * drift * shake + vec2(-dir.y, dir.x) * sin(t * 3.0) * shake * 0.12;
      o += vec2(cos(th), sin(th)) * sqrt(t) * soft;
      float wi = mix(1.0, 1.6 - t, step(0.0005, shake));
      sum += lens(v_uv + o * per) * wi; w += wi;
    }
    c = sum / w;
  }
  c = expandHi(c, u_f_expand);
  vec3 wb = exp2(vec3(u_temp * 0.55 + u_tint * 0.18, -u_tint * 0.32, -u_temp * 0.75 + u_tint * 0.18));
  c *= wb / lum(wb);
  c *= exp2(u_exposure);
  if (u_flash > 0.0) {
    // On-camera flash: hot middle, background falls into the dark.
    vec2 q = d * vec2(min(u_aspect, 1.0), min(1.0 / u_aspect, 1.0)) - vec2(0.0, -0.03);
    float f = exp(-dot(q, q) * 7.0);
    c *= mix(1.0, 0.42 + 1.25 * f, u_flash);
  }
  o_color = vec4(c, 1.0);
}
