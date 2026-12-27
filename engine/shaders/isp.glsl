// Cheap image processor: smeary noise reduction, then over-sharpening with halos.
uniform sampler2D u_tex0;
uniform float u_s_sharp, u_s_nr;
void main() {
  vec3 c = texture(u_tex0, v_uv).rgb;
  vec3 sum = c, wide = c * 2.0; float w = 1.0, ww = 2.0;
  for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
    if (x == 0 && y == 0) continue;
    vec3 s = texture(u_tex0, v_uv + vec2(x, y) * u_px).rgb;
    float d = lum(abs(s - c));
    float k = exp(-d * d / 0.006);
    sum += s * k; w += k;
    if (abs(x) + abs(y) <= 2) { wide += s; ww += 1.0; }
  }
  vec3 nr = mix(c, sum / w, u_s_nr);
  float hp = lum(nr - wide / ww);
  o_color = vec4(clamp(nr + hp * u_s_sharp * 2.6, 0.0, 1.0), 1.0);
}
