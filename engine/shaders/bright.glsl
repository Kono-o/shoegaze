// Light strong enough to scatter: feeds halation, bloom and CCD smear.
uniform sampler2D u_tex0;
uniform float u_h_threshold;
void main() {
  vec3 s = vec3(0.0);
  for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
    vec3 c = min(texture(u_tex0, v_uv + (vec2(x, y) - 1.5) * 0.25 * u_px).rgb, vec3(8.0));
    float m = max(c.r, max(c.g, c.b));
    s += c * smoothstep(u_h_threshold * 0.5, u_h_threshold * 1.6, m);
  }
  o_color = vec4(s / 16.0, 1.0);
}
