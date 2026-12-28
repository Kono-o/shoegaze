// Real bokeh: a disc of light per point, highlights kept bright so they open into balls.
// Used for tilt-shift, toy depth of field and swirly portrait lenses.
uniform sampler2D u_tex0;
uniform sampler2D u_tex1;     // where the people are
uniform float u_blur, u_blur_shape, u_blur_x, u_blur_y, u_blur_zone, u_blur_angle, u_blur_swirl;
void main() {
  vec2 per = vec2(max(u_aspect, 1.0), max(1.0 / u_aspect, 1.0));
  vec2 q = (v_uv - vec2(u_blur_x, u_blur_y)) * per;
  float a = radians(u_blur_angle);
  float away = u_blur_shape < 0.5 ? length(q)                                    // spot in focus
             : u_blur_shape < 1.5 ? abs(dot(q, vec2(-sin(a), cos(a))))           // band in focus
             : 9.0;                                                              // all of it
  bool people = u_blur_shape > 2.5;                                              // everyone in focus
  float keep = people ? person(u_tex1, u_tex0, v_uv) : 0.0;
  float R = u_blur * 0.045 * (people ? 1.0 - keep : smoothstep(u_blur_zone * 0.6, u_blur_zone * 0.6 + 0.35, away));
  vec3 c = texture(u_tex0, v_uv).rgb;
  if (R * u_short < 0.6) { o_color = vec4(c, 1.0); return; }
  // Swirl: the disc is cut into a cat's eye that turns around the centre of the lens.
  vec2 rd = (v_uv - 0.5) * per; float off = length(rd); rd /= max(off, 1e-4);
  float cut = 1.0 - u_blur_swirl * 0.72 * smoothstep(0.05, 0.62, off);
  float spin = hash1(ivec2(gl_FragCoord.xy), 3u) * 6.2832;
  vec3 s = vec3(0.0); float w = 0.0;
  for (int i = 0; i < 56; i++) {
    float r = sqrt((float(i) + 0.5) / 56.0), th = float(i) * 2.39996 + spin * 0.12;
    vec2 o = vec2(cos(th), sin(th)) * r;
    float along = dot(o, rd); o += rd * along * (cut - 1.0);
    vec3 t = texture(u_tex0, v_uv + o * R / per).rgb;
    float k = 1.0 + 1.6 * smoothstep(0.7, 2.6, lum(t)) + 0.35 * r;               // bright rim
    if (people) k *= 1.02 - smoothstep(0.3, 0.7, texture(u_tex1, turned(level(v_uv + o * R / per))).r); // no glow of skin around the shoulders
    s += t * k; w += k;
  }
  o_color = vec4(mix(s / w, c, keep), 1.0);
}
