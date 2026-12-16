// WebGL Veil renderer: draws the Waking photo and its Veil counterpart in one shader so the transition
// can distort, creep in as shadow, roll in as fog or ripple outwards, and so the Veil keeps moving
// (drifting fog, breathing warp, motes, glints) after it has arrived. Presentation only.
// One canvas is kept for the life of the page and moved between renders, so the GL context survives.

import { optics } from "./optics";

const VERT = `
attribute vec2 aPos;
varying vec2 vUv;
void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }`;

const FRAG = `
precision mediump float;
varying vec2 vUv;
uniform sampler2D uWake, uVeil;
uniform float uHasVeil, uImgA, uTime, uP, uMode, uCover;
uniform vec2 uRes;
uniform float uDistort, uShadow, uFog, uFogSpeed, uGrain, uVig, uHue, uSat, uCon, uMotes, uBreath, uGlow;

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float noise(vec2 p) {
  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}
float fbm(vec2 p) { float v = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { v += a * noise(p); p *= 2.03; a *= 0.5; } return v; }
vec3 hueRot(vec3 c, float a) {
  const vec3 k = vec3(0.57735);
  float ca = cos(a);
  return c * ca + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - ca);
}
vec3 grade(vec3 c) {
  c = hueRot(c, uHue);
  float l = dot(c, vec3(0.299, 0.587, 0.114));
  c = mix(vec3(l), c, uSat);
  return (c - 0.5) * uCon + 0.5;
}
vec3 veilFromWake(vec3 c) {
  float l = dot(c, vec3(0.299, 0.587, 0.114));
  vec3 t = mix(vec3(0.02, 0.05, 0.06), vec3(0.45, 0.62, 0.58), l);
  return pow(t, vec3(1.25));
}
void main() {
  // Fit the 4:3 photo inside the canvas (letterboxed), like object-fit: contain.
  vec2 uv = vUv; float ca = uRes.x / uRes.y; vec2 iuv = uv;
  // Or fill it and crop (object-fit: cover) when the stage has the "cover" class (field view).
  if ((ca > uImgA) != (uCover > 0.5)) iuv.x = (uv.x - 0.5) * ca / uImgA + 0.5; else iuv.y = (uv.y - 0.5) * uImgA / ca + 0.5;
  if (iuv.x < 0.0 || iuv.x > 1.0 || iuv.y < 0.0 || iuv.y > 1.0) { gl_FragColor = vec4(0.0); return; }
  float t = uTime;
  float n = fbm(iuv * 3.0 + vec2(t * 0.03, -t * 0.02));
  float m;
  if (uMode < 0.5) {            // creeping shadow: edges first, following the noise
    float edge = min(min(iuv.x, 1.0 - iuv.x), min(iuv.y, 1.0 - iuv.y));
    float k = n * 0.6 + (1.0 - edge * 2.0) * 0.6;
    float th = 1.25 - uP * 1.6;
    m = smoothstep(th, th + 0.12, k);
  } else if (uMode < 1.5) {     // ripple outward from the centre
    float d = length((iuv - 0.5) * vec2(uImgA, 1.0)) + (n - 0.5) * 0.08;
    float r = uP * 1.0;
    m = 1.0 - smoothstep(r - 0.06, r, d);
  } else if (uMode < 2.5) {     // fog rolls up from the ground
    float k = n * 0.55 + iuv.y * 0.75;
    float th = uP * 1.5 - 0.1;
    m = 1.0 - smoothstep(th - 0.12, th, k);
  } else if (uMode < 3.5) {     // iris
    float d = length((iuv - 0.5) * vec2(uImgA, 1.0));
    float r = uP * 0.86;
    m = 1.0 - smoothstep(r - 0.01, r, d);
  } else {                      // crossfade (flicker is applied to uP from outside)
    m = uP;
  }
  m = clamp(m, 0.0, 1.0);
  float front = clamp(m * (1.0 - m) * 4.0, 0.0, 1.0) * step(0.001, uP) * step(uP, 0.999);
  vec2 warp = vec2(noise(iuv * 7.0 + t * 0.4), noise(iuv * 7.0 + 17.0 + t * 0.4)) - 0.5;
  vec2 duv = iuv + warp * (uDistort * 0.06 * front + uBreath * 0.01 * m);
  vec3 wake = texture2D(uWake, duv).rgb;
  vec3 veil = uHasVeil > 0.5 ? texture2D(uVeil, duv).rgb : veilFromWake(wake);
  veil = grade(veil);
  // Creeping shadows: tendrils that slowly crawl up the frame.
  float sh = smoothstep(0.58, 0.32, fbm(iuv * vec2(2.5, 6.0) + vec2(sin(t * 0.07) * 0.3, -t * 0.05)));
  sh *= smoothstep(0.85, 0.0, iuv.y);
  veil *= 1.0 - sh * 0.85 * uShadow;
  // Drifting fog, heavier near the ground.
  float fog = fbm(iuv * vec2(3.0, 1.6) + vec2(t * 0.025 * uFogSpeed, t * 0.004));
  fog = smoothstep(0.35, 0.85, fog) * mix(1.0, 0.25, iuv.y);
  veil = mix(veil, vec3(0.62, 0.74, 0.72), fog * uFog * 0.8);
  // Motes: slow sparks rising through the Veil.
  vec3 motes = vec3(0.0);
  for (int L = 0; L < 3; L++) {
    float fl = float(L);
    vec2 g = iuv * (9.0 + fl * 5.0) + vec2(fl * 3.7, -t * (0.12 + fl * 0.05));
    vec2 id = floor(g), f = fract(g) - 0.5;
    float h = hash(id + fl);
    vec2 o = vec2(hash(id + 3.1) - 0.5, hash(id + 7.7) - 0.5) * 0.6;
    float d = length(f - o);
    float tw = 0.5 + 0.5 * sin(t * (1.5 + h * 3.0) + h * 6.28);
    motes += vec3(0.75, 1.0, 0.85) * smoothstep(0.08, 0.0, d) * step(0.86, h) * tw;
  }
  veil += motes * uMotes;
  // Eyes that open somewhere in the dark, blink, and move on.
  for (int E = 0; E < 3; E++) {
    float fe = float(E);
    float cyc = floor(t / 7.0 + fe * 0.37);
    vec2 c = vec2(0.12 + 0.76 * hash(vec2(cyc, fe)), 0.35 + 0.5 * hash(vec2(fe, cyc + 4.0)));
    float ph = fract(t / 7.0 + fe * 0.37);
    float open = smoothstep(0.1, 0.2, ph) * smoothstep(0.9, 0.75, ph) * (1.0 - step(0.47, ph) * step(ph, 0.5));
    vec2 q = (iuv - c) * vec2(uImgA, 1.0);
    float sep = 0.018;
    float e1 = length((q - vec2(-sep, 0.0)) * vec2(1.0, 2.6)), e2 = length((q - vec2(sep, 0.0)) * vec2(1.0, 2.6));
    float eye = smoothstep(0.009, 0.004, min(e1, e2)) * open * step(0.35, hash(vec2(cyc, fe + 9.0)));
    veil += vec3(0.95, 1.0, 0.7) * eye * uMotes;
  }
  vec3 col = mix(wake, veil, m);
  // A sickly glow along the edge of the transition.
  col += vec3(0.25, 0.65, 0.5) * front * uGlow;
  float vig = smoothstep(0.85, 0.3, distance(iuv, vec2(0.5)));
  col *= mix(1.0, mix(0.15, 1.0, vig), m * uVig);
  col += (hash(iuv * uRes + fract(t)) - 0.5) * 0.18 * uGrain * m;
  gl_FragColor = vec4(col, 1.0);
}`;

export const FX_MODES = ["creep", "ripple", "fogwipe", "iris", "crossfade"] as const;
export type FxMode = (typeof FX_MODES)[number];

interface Fx {
  canvas: HTMLCanvasElement;
  gl: WebGLRenderingContext;
  prog: WebGLProgram;
  tex: [WebGLTexture, WebGLTexture];
  srcs: [string | null, string | null];
  hasVeil: boolean;
  imgA: number;
  p: number;
  anim: { from: number; to: number; start: number; dur: number; flicker: boolean } | null;
  raf: number;
  t0: number;
  onFrame?: (p: number) => void;
}
let fx: Fx | null = null;
let failed = false;

export function webglAvailable(): boolean {
  if (failed) return false;
  if (fx) return true;
  try {
    const c = document.createElement("canvas");
    return !!c.getContext("webgl");
  } catch { return false; }
}

function compile(gl: WebGLRenderingContext, type: number, src: string) {
  const s = gl.createShader(type)!;
  gl.shaderSource(s, src);
  gl.compileShader(s);
  if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s) ?? "shader");
  return s;
}

function init(): Fx | null {
  if (fx) return fx;
  if (failed) return null;
  try {
    const canvas = document.createElement("canvas");
    canvas.className = "veil-canvas";
    canvas.setAttribute("aria-hidden", "true");
    const gl = canvas.getContext("webgl", { premultipliedAlpha: false, antialias: false })!;
    if (!gl) throw new Error("no webgl");
    const prog = gl.createProgram()!;
    gl.attachShader(prog, compile(gl, gl.VERTEX_SHADER, VERT));
    gl.attachShader(prog, compile(gl, gl.FRAGMENT_SHADER, FRAG));
    gl.linkProgram(prog);
    if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(prog) ?? "link");
    gl.useProgram(prog);
    const buf = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, buf);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    const loc = gl.getAttribLocation(prog, "aPos");
    gl.enableVertexAttribArray(loc);
    gl.vertexAttribPointer(loc, 2, gl.FLOAT, false, 0, 0);
    const mk = () => {
      const t = gl.createTexture()!;
      gl.bindTexture(gl.TEXTURE_2D, t);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([10, 12, 12, 255]));
      for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, v);
      return t;
    };
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, true);
    fx = { canvas, gl, prog, tex: [mk(), mk()], srcs: [null, null], hasVeil: false, imgA: 4 / 3, p: 0, anim: null, raf: 0, t0: performance.now() };
    canvas.addEventListener("webglcontextlost", () => { failed = true; fx = null; });
    return fx;
  } catch {
    failed = true;
    return null;
  }
}

function loadTex(f: Fx, i: 0 | 1, src: string | null) {
  if (f.srcs[i] === src) return;
  f.srcs[i] = src;
  if (!src) return;
  const img = new Image();
  img.onload = () => {
    if (f.srcs[i] !== src) return;
    const gl = f.gl;
    gl.bindTexture(gl.TEXTURE_2D, f.tex[i]);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, img);
    if (i === 0) f.imgA = img.naturalWidth / img.naturalHeight;
  };
  img.src = src;
}

const reducedMotion = () => window.matchMedia?.("(prefers-reduced-motion: reduce)").matches === true;

function frame(now: number) {
  const f = fx;
  if (!f) return;
  if (!f.canvas.isConnected) { f.raf = 0; return; }
  if (f.anim) {
    const k = Math.max(0, Math.min(1, (now - f.anim.start) / Math.max(1, f.anim.dur)));
    const e = k < 0.5 ? 2 * k * k : 1 - Math.pow(-2 * k + 2, 2) / 2;
    let p = f.anim.from + (f.anim.to - f.anim.from) * e;
    if (f.anim.flicker && k < 1) p *= 0.55 + 0.45 * Math.abs(Math.sin(k * 37)) * (Math.sin(k * 11) > -0.3 ? 1 : 0.2);
    f.p = p;
    if (k >= 1) { f.p = f.anim.to; f.anim = null; }
  }
  // Testing hook: window.__veilProgress = 0..1 freezes the transition at that point.
  const frozen = (window as unknown as { __veilProgress?: number }).__veilProgress;
  if (typeof frozen === "number") f.p = Math.max(0, Math.min(1, frozen));
  const gl = f.gl, c = f.canvas;
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const w = Math.max(1, Math.round(c.clientWidth * dpr)), h = Math.max(1, Math.round(c.clientHeight * dpr));
  if (c.width !== w || c.height !== h) { c.width = w; c.height = h; }
  gl.viewport(0, 0, w, h);
  const u = (n: string) => gl.getUniformLocation(f.prog, n);
  const o = optics;
  const mode = o.transition === "flicker" ? 4 : Math.max(0, FX_MODES.indexOf((o.transition === "inkbleed" ? "creep" : o.transition) as FxMode));
  const still = reducedMotion();
  gl.uniform1i(u("uWake"), 0); gl.uniform1i(u("uVeil"), 1);
  gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, f.tex[0]);
  gl.activeTexture(gl.TEXTURE1); gl.bindTexture(gl.TEXTURE_2D, f.tex[1]);
  gl.uniform1f(u("uHasVeil"), f.hasVeil ? 1 : 0);
  gl.uniform1f(u("uImgA"), f.imgA);
  gl.uniform1f(u("uCover"), c.closest(".cover") ? 1 : 0);
  gl.uniform2f(u("uRes"), w, h);
  gl.uniform1f(u("uTime"), still ? 0 : (now - f.t0) / 1000);
  gl.uniform1f(u("uP"), f.p);
  gl.uniform1f(u("uMode"), mode);
  gl.uniform1f(u("uDistort"), o.distort / 100);
  gl.uniform1f(u("uShadow"), o.shadow / 100);
  gl.uniform1f(u("uFog"), o.fog / 100);
  gl.uniform1f(u("uFogSpeed"), o.fogSpeed / 25);
  gl.uniform1f(u("uGrain"), o.grain / 100);
  gl.uniform1f(u("uVig"), o.vignette / 100);
  gl.uniform1f(u("uHue"), (o.hue * Math.PI) / 180);
  gl.uniform1f(u("uSat"), o.saturation / 100);
  gl.uniform1f(u("uCon"), o.contrast / 100);
  gl.uniform1f(u("uMotes"), o.motes / 100);
  gl.uniform1f(u("uBreath"), o.breath / 100);
  gl.uniform1f(u("uGlow"), o.glow / 100);
  gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
  f.onFrame?.(f.p);
  f.raf = requestAnimationFrame(frame);
}

/** Puts the shared canvas into a stage. Returns false if WebGL isn't usable (the CSS path is used instead). */
export function mountFx(host: HTMLElement, wake: string | null, veil: string | null, veilOn: boolean, onFrame: (p: number) => void): boolean {
  const f = init();
  if (!f) return false;
  host.append(f.canvas);
  loadTex(f, 0, wake);
  loadTex(f, 1, veil ?? wake);
  f.hasVeil = !!veil;
  f.onFrame = onFrame;
  if (!f.anim) f.p = veilOn ? 1 : 0;
  if (!f.raf) f.raf = requestAnimationFrame(frame);
  return true;
}

export function animateFx(dir: "in" | "out", durMs: number, delayMs = 0) {
  const f = fx;
  if (!f) return;
  const to = dir === "in" ? 1 : 0;
  if (reducedMotion() || durMs <= 0) { f.anim = null; f.p = to; return; }
  f.p = 1 - to;
  f.anim = { from: 1 - to, to, start: performance.now() + delayMs, dur: durMs, flicker: optics.transition === "flicker" };
}

export function fxActive(): boolean { return !!fx && fx.canvas.isConnected; }
