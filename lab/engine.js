// WebGL2 host for the shared engine. Engine.kt is the same interpreter on Android.
import { bakeCurves } from './resolve.js';

const FILES = ['develop', 'defocus', 'flare', 'guide', 'down', 'blur', 'tone', 'bright', 'smear', 'film', 'ccd', 'isp', 'dct', 'finish', 'peek', 'present'];

export async function loadEngineData(base = '../engine/') {
  const json = n => fetch(`${base}${n}.json`).then(r => r.json());
  const text = n => fetch(`${base}shaders/${n}.glsl`).then(r => r.text());
  const [params, pipeline, vibes, looks, common, ...src] = await Promise.all([
    json('params'), json('pipeline'), json('vibes'), json('looks'), text('common'), ...FILES.map(text)]);
  return { params, pipeline, vibes, looks, common, shaders: Object.fromEntries(FILES.map((f, i) => [f, src[i]])) };
}

const VERT = `#version 300 es
out vec2 v_uv;
void main() {
  vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
  v_uv = p; gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}`;
const HEAD = `#version 300 es
precision highp float;
precision highp int;
precision highp sampler2D;
precision highp sampler3D;
#define SRC_SAMPLER sampler2D
in vec2 v_uv;
out vec4 o_color;
uniform vec2 u_px;
uniform vec2 u_res;
uniform float u_aspect;
uniform float u_short;
`;

export class Engine {
  constructor(canvas, data) {
    const gl = this.gl = canvas.getContext('webgl2', { antialias: false, preserveDrawingBuffer: true });
    if (!gl) throw new Error('This browser has no WebGL 2.');
    if (!gl.getExtension('EXT_color_buffer_float') && !gl.getExtension('EXT_color_buffer_half_float')) {
      throw new Error('This GPU cannot draw to half-float textures.');
    }
    this.canvas = canvas; this.data = data; this.pool = []; this.programs = {};
    gl.bindVertexArray(gl.createVertexArray());
    for (const f of FILES) this.programs[f] = this.#program(f);
    this.curveTex = this.#texture(256, 1, gl.RGBA16F);
    this.setLut(null);
    this.black = this.#texture(1, 1, gl.RGBA8);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(4));
    this.extra = {};
  }

  #program(name) {
    const gl = this.gl, prog = gl.createProgram();
    for (const [type, src] of [[gl.VERTEX_SHADER, VERT], [gl.FRAGMENT_SHADER, HEAD + this.data.common + this.data.shaders[name]]]) {
      const s = gl.createShader(type);
      gl.shaderSource(s, src); gl.compileShader(s);
      if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(`${name}: ${gl.getShaderInfoLog(s)}`);
      gl.attachShader(prog, s);
    }
    gl.linkProgram(prog);
    if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) throw new Error(`${name}: ${gl.getProgramInfoLog(prog)}`);
    const uniforms = {};
    for (let i = 0; i < gl.getProgramParameter(prog, gl.ACTIVE_UNIFORMS); i++) {
      const u = gl.getActiveUniform(prog, i), id = u.name.replace('[0]', '');
      uniforms[id] = { loc: gl.getUniformLocation(prog, u.name), type: u.type, size: u.size };
    }
    return { prog, uniforms };
  }

  #texture(w, h, format) {
    const gl = this.gl, t = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, t);
    gl.texStorage2D(gl.TEXTURE_2D, 1, format, w, h);
    for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR],
      [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, v);
    return t;
  }

  #target(w, h) {
    const gl = this.gl;
    let t = this.pool.find(x => !x.busy && x.w === w && x.h === h);
    if (!t) {
      const tex = this.#texture(w, h, gl.RGBA16F), fbo = gl.createFramebuffer();
      gl.bindFramebuffer(gl.FRAMEBUFFER, fbo);
      gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tex, 0);
      t = { tex, fbo, w, h }; this.pool.push(t);
    }
    t.busy = true; t.stamp = this.frame;
    return t;
  }

  /** size³ RGB floats, red fastest, as parseCube returns them. Null turns the LUT off. */
  setLut(lut) {
    const gl = this.gl, n = lut?.size ?? 2, px = new Float32Array(n ** 3 * 4);
    if (this.lutTex) gl.deleteTexture(this.lutTex);
    if (lut) for (let i = 0; i < n ** 3; i++) px.set([lut.rgb[i * 3], lut.rgb[i * 3 + 1], lut.rgb[i * 3 + 2], 1], i * 4);
    this.lutTex = gl.createTexture(); this.lutSize = n; this.hasLut = !!lut;
    gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_3D, this.lutTex);
    gl.texStorage3D(gl.TEXTURE_3D, 1, gl.RGBA16F, n, n, n);
    for (const k of [gl.TEXTURE_MIN_FILTER, gl.TEXTURE_MAG_FILTER]) gl.texParameteri(gl.TEXTURE_3D, k, gl.LINEAR);
    for (const k of [gl.TEXTURE_WRAP_S, gl.TEXTURE_WRAP_T, gl.TEXTURE_WRAP_R]) gl.texParameteri(gl.TEXTURE_3D, k, gl.CLAMP_TO_EDGE);
    gl.texSubImage3D(gl.TEXTURE_3D, 0, 0, 0, 0, n, n, n, gl.RGBA, gl.FLOAT, px);
  }

  setSource(img) {
    const gl = this.gl, w = img.naturalWidth || img.width, h = img.naturalHeight || img.height;
    if (this.src) gl.deleteTexture(this.src.tex);
    const tex = this.#texture(w, h, gl.RGBA8);
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, gl.RGBA, gl.UNSIGNED_BYTE, img);
    this.src = { tex, w, h };
  }

  /** '@brush' and '@brush2' (painted masks, one per channel), '@people' (who is in the photo) or '@second' (double exposure). Null clears it. */
  setExtra(name, img) {
    const gl = this.gl;
    if (this.extra[name]) gl.deleteTexture(this.extra[name]);
    delete this.extra[name];
    if (!img) return;
    this.extra[name] = this.#texture(img.width, img.height, gl.RGBA8);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, gl.RGBA, gl.UNSIGNED_BYTE, img);
  }

  size(values, maxLong) {
    let sw = this.src.w, sh = this.src.h;
    if (Math.round(values.rot90) % 2) [sw, sh] = [sh, sw];
    const w = sw * values.crop[2], h = sh * values.crop[3], s = Math.min(1, maxLong / Math.max(w, h));
    const iw = Math.max(16, Math.round(w * s)), ih = Math.max(16, Math.round(h * s)), short = Math.min(iw, ih);
    const [l, t, r, b] = this.data.params.frames[Math.round(values.frame)].map(v => Math.round(v * short));
    return { w: iw, h: ih, outW: iw + l + r, outH: ih + t + b, srcAspect: sw / sh,
      inset: [l / (iw + l + r), t / (ih + t + b), r / (iw + l + r), b / (ih + t + b)] };
  }

  render(values, maxLong = 1600, tick = 0) {
    const gl = this.gl, S = this.size(values, maxLong), aspect = S.w / S.h;
    this.frame = (this.frame ?? 0) + 1;
    gl.bindTexture(gl.TEXTURE_2D, this.curveTex);
    gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 256, 1, gl.RGBA, gl.FLOAT, bakeCurves(values.curve));

    const passes = this.data.pipeline.passes.filter(p =>
      (p.when ?? []).every(id => values[id] > 0.001) && (!p.whenAny || p.whenAny.some(id => values[id] > 0.001)));
    const alias = {}; // a skipped pass hands on its first input
    for (const p of this.data.pipeline.passes) alias[p.id] = passes.includes(p) ? p.id : alias[p.in[0]] ?? p.in[0];
    const lastUse = {};
    passes.forEach((p, i) => p.in.forEach(id => { lastUse[alias[id] ?? id] = i; }));

    const mp = Math.sqrt(values.s_mp * 1e6 * aspect);
    const live = {};
    let result;
    passes.forEach((p, i) => {
      let w = S.w, h = S.h;
      if (p.short) { const k = Math.min(1, p.short / Math.min(w, h)); w = Math.max(1, Math.round(w * k)); h = Math.max(1, Math.round(h * k)); }
      if (p.sensor) { const k = Math.min(1, mp / w); w = Math.max(16, Math.round(w * k / 16) * 16); h = Math.max(16, Math.round(h * k / 16) * 16); }
      if (p.framed) { w = S.outW; h = S.outH; }
      const target = this.#target(w, h), { prog, uniforms } = this.programs[p.shader];
      gl.useProgram(prog);
      gl.bindFramebuffer(gl.FRAMEBUFFER, target.fbo);
      gl.viewport(0, 0, w, h);
      const builtin = {
        u_px: [1 / w, 1 / h], u_res: [w, h], u_aspect: aspect, u_short: Math.min(w, h),
        u_srcMatrix: [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1], u_srcAspect: S.srcAspect, u_inset: S.inset, u_tick: tick, u_wide: 0, u_lut_size: this.lutSize, u_lut_amount: this.hasLut ? values.lut_amount : 0,
        u_jpegScale: Math.min(1, S.w / mp) ** 2, ...p.set,
      };
      p.in.forEach((id, n) => {
        const key = alias[id] ?? id;
        gl.activeTexture(gl.TEXTURE0 + n);
        if (key === '@lut') gl.bindTexture(gl.TEXTURE_3D, this.lutTex);
        else gl.bindTexture(gl.TEXTURE_2D, key === '@src' ? this.src.tex : key === '@curve' ? this.curveTex : key[0] === '@' ? this.extra[key] ?? this.black : live[key].tex);
        builtin[`u_tex${n}`] = n;
      });
      for (const [name, u] of Object.entries(uniforms)) {
        const v = builtin[name] ?? values[p.bind?.[name] ?? name.slice(2)];
        if (v === undefined) throw new Error(`${p.shader}: nothing supplies ${name}`);
        this.#set(u, v);
      }
      gl.drawArrays(gl.TRIANGLES, 0, 3);
      live[p.id] = target; result = target;
      for (const id in live) if (lastUse[id] === i) live[id].busy = false;
    });
    result.busy = false;
    this.pool = this.pool.filter(t => {
      if (t.stamp >= this.frame - 2) return true;
      gl.deleteTexture(t.tex); gl.deleteFramebuffer(t.fbo); return false;
    });

    this.canvas.width = result.w; this.canvas.height = result.h;
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, result.w, result.h);
    const pr = this.programs.present;
    gl.useProgram(pr.prog);
    gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, result.tex);
    gl.uniform1i(pr.uniforms.u_tex0.loc, 0); gl.uniform1f(pr.uniforms.u_flipY.loc, 1); gl.uniform1f(pr.uniforms.u_wide.loc, 0); gl.uniform1f(pr.uniforms.u_argb.loc, 0); gl.uniform1f(pr.uniforms.u_zebra.loc, 0); gl.uniform1f(pr.uniforms.u_peak.loc, 0);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    const err = gl.getError();
    if (err) throw new Error(`WebGL error ${err}`);
  }

  #set({ loc, type, size }, v) {
    const gl = this.gl;
    if (type === gl.SAMPLER_2D || type === gl.SAMPLER_3D) gl.uniform1i(loc, v);
    else if (type === gl.FLOAT) size > 1 ? gl.uniform1fv(loc, v) : gl.uniform1f(loc, v);
    else if (type === gl.FLOAT_VEC2) gl.uniform2fv(loc, v);
    else if (type === gl.FLOAT_VEC3) gl.uniform3fv(loc, v);
    else if (type === gl.FLOAT_VEC4) gl.uniform4fv(loc, v);
    else if (type === gl.FLOAT_MAT4) gl.uniformMatrix4fv(loc, false, v);
    else throw new Error(`unhandled uniform type ${type}`);
  }
}
