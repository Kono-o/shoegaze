// CCD smear: a blown highlight leaks charge down its whole column.
uniform sampler2D u_tex0;
void main() {
  vec3 s = vec3(0.0);
  for (int i = 0; i < 48; i++) {
    float y = (float(i) + 0.5) / 48.0;
    vec3 c = texture(u_tex0, vec2(v_uv.x, y)).rgb;
    s += max(c - 3.0, 0.0) * exp(-abs(y - v_uv.y) * 1.2);
  }
  o_color = vec4(s / 48.0, 1.0);
}
