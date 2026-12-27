// Light drawn out into lines: blue anamorphic streaks and star-filter sparkles.
uniform sampler2D u_tex0, u_tex1;   // bright light, and the same light spread wide
uniform float u_streak, u_star, u_star_points;
// Only light brighter than its surroundings flares, so a lit wall doesn't turn to fog.
vec3 line(vec2 dir, float len, int n, float fall) {
  vec3 s = vec3(0.0);
  for (int i = -n; i <= n; i++) {
    float t = float(i) / float(n), g = exp(-abs(t) * fall);
    vec2 q = v_uv + dir * t * len;
    if (q.x < 0.0 || q.y < 0.0 || q.x > 1.0 || q.y > 1.0) continue;
    s += max(texture(u_tex0, q).rgb - 0.7 - 1.1 * texture(u_tex1, q).rgb, 0.0) * g;
  }
  return s / float(n) * fall * 0.5;
}
void main() {
  vec2 per = vec2(min(1.0 / u_aspect, 1.0), min(u_aspect, 1.0));
  vec3 o = vec3(0.0);
  if (u_streak > 0.0) o += lum(line(vec2(1.0, 0.0), 0.5, 96, 4.5)) * vec3(0.25, 0.55, 1.5) * u_streak * 3.4;
  if (u_star > 0.0) {
    int n = u_star_points < 0.5 ? 2 : u_star_points < 1.5 ? 3 : 4;
    for (int i = 0; i < n; i++) {
      float th = (float(i) + 0.5) * 3.14159265 / float(n) + 0.12;
      o += line(vec2(cos(th), sin(th)) * per, 0.24, 44, 4.0) * u_star * 2.4;
    }
  }
  o_color = vec4(o / (1.0 + 0.3 * lum(o)), 1.0);
}
