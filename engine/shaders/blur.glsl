// One axis of a gaussian. u_radius is sigma as a fraction of the short side.
uniform sampler2D u_tex0;
uniform vec2 u_dir;
uniform float u_radius;
void main() {
  float sigma = max(u_radius * u_short, 0.4);
  float stepPx = max(sigma * 3.0 / 14.0, 1.0);
  vec4 s = texture(u_tex0, v_uv); float w = 1.0;
  for (int i = 1; i <= 14; i++) {
    float x = float(i) * stepPx;
    float g = exp(-0.5 * x * x / (sigma * sigma));
    vec2 o = u_dir * u_px * x;
    s += (texture(u_tex0, v_uv + o) + texture(u_tex0, v_uv - o)) * g;
    w += 2.0 * g;
  }
  o_color = s / w;
}
