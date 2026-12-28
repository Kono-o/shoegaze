uniform sampler2D u_tex0;
uniform int u_turn;
uniform float u_flipY, u_wide, u_argb;
uniform float u_zebra, u_peak, u_time;   // viewfinder aids, never part of a photo
void main() {
  // Map upright output to the source in top-left coordinates. No intermediate texture.
  vec2 p = vec2(v_uv.x, u_flipY > 0.5 ? 1.0 - v_uv.y : v_uv.y);
  if (u_turn == 1) p = vec2(p.y, 1.0 - p.x);
  else if (u_turn == 2) p = 1.0 - p;
  else if (u_turn == 3) p = vec2(1.0 - p.y, p.x);
  vec3 c = texture(u_tex0, p).rgb;
  if (u_wide > 0.5) c = toSrgb(mat3(1.22494, -0.04206, -0.01964, -0.22494, 1.04206, -0.07864, 0.0, 0.0, 1.09827) * toLinear(c));
  if (u_peak > 0.5) {
    float g = 0.0;
    for (int i = 0; i < 4; i++) { float th = float(i) * 0.7854; vec2 o = vec2(cos(th), sin(th)) / vec2(textureSize(u_tex0, 0)); g = max(g, abs(lum(texture(u_tex0, p + o).rgb) - lum(texture(u_tex0, p - o).rgb))); }
    c = mix(c, vec3(0.77, 0.94, 0.29), smoothstep(0.10, 0.22, g));
  }
  if (u_zebra > 0.5 && max(c.r, max(c.g, c.b)) > 0.985 && lum(c) > 0.93) c = mix(c, vec3(0.0), step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) / 18.0 + u_time)) * 0.7);
  o_color = vec4(u_argb > 0.5 ? c.bgr : c, 1.0);   // Android packs pixels as ARGB ints
}
