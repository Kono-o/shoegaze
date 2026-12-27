// Small log-luminance map used for shadows, highlights and clarity.
uniform sampler2D u_tex0;
void main() {
  float a = 0.0, b = 0.0;
  for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
    vec2 o = (vec2(x, y) - 1.5) * 0.25 * u_px;
    float l = log2(lum(max(texture(u_tex0, v_uv + o).rgb, 0.0)) + 0.002);
    a += l; b += l * l;
  }
  o_color = vec4(a / 16.0, b / 16.0, 0.0, 1.0);
}
