uniform sampler2D u_tex0;
uniform float u_flipY, u_wide, u_argb;
void main() {
  vec3 c = texture(u_tex0, vec2(v_uv.x, u_flipY > 0.5 ? 1.0 - v_uv.y : v_uv.y)).rgb;
  if (u_wide > 0.5) c = toSrgb(mat3(1.22494, -0.04206, -0.01964, -0.22494, 1.04206, -0.07864, 0.0, 0.0, 1.09827) * toLinear(c));
  o_color = vec4(u_argb > 0.5 ? c.bgr : c, 1.0);   // Android packs pixels as ARGB ints
}
