// The plain source, upright, for whatever needs to look at the picture itself.
uniform SRC_SAMPLER u_tex0;
uniform mat4 u_srcMatrix;
void main() { o_color = vec4(texture(u_tex0, (u_srcMatrix * vec4(v_uv, 0.0, 1.0)).xy).rgb, 1.0); }
