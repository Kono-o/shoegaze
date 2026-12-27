uniform sampler2D u_tex0;
void main() {
  vec3 s = vec3(0.0);
  for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++)
    s += texture(u_tex0, v_uv + (vec2(x, y) - 1.5) * 0.25 * u_px).rgb;
  o_color = vec4(s / 16.0, 1.0);
}
