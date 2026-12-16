// Veil Lab UI: the Veil as a second reality you investigate with Victorian instruments.
// Browser simulation: the photo stands in for the camera, the pointer (or phone tilt) for aiming the
// lantern. Every interaction goes through the rules engine via act(), the same as the command box.

import type { Action, ActionResult, GameEvent, Json } from "../engine";
import type { Ctx } from "../engine/casework";
import { VL_LENSES, formOf, hiddenReason, isLit, lightRadius, posOf, vlScene, vlScenes, type VeilLabState } from "../engine/veillab";
import { assetUrl } from "./content";
import { h, svg, store, type Child } from "./dom";
import { puppet } from "./creatures";

export interface VlDeps { act: (a: Action) => ActionResult; ctx: () => Ctx; rerender: () => void; lastEvents: () => GameEvent[] }

let armed: string | null = null;
let pick = "vs.001";
let tilt = false;
let sound = store.get("um-vl-sound") !== "off";
let suppressClick = false;
let readout: { title: string; text: string; kind: string } | null = null;

// ------------------------------------------------------------------ drawings (viewBox 0 0 100 100)

const P = (d: string, attrs: Record<string, unknown> = {}) => svg("path", { d, ...attrs });
function drawing(kind: string): SVGElement {
  const g: Element[] = [];
  switch (kind) {
    case "arch": g.push(P("M10 100 V40 Q50 0 90 40 V100 Z", { fill: "#5a3c32" }), P("M20 100 V44 Q50 12 80 44 V100 Z", { fill: "#6d4a3c" }),
      ...[56, 68, 80, 92].map((y) => P(`M20 ${y} H80`, { stroke: "#4a3028", "stroke-width": 2 }))); break;
    case "doorway": g.push(P("M10 100 V40 Q50 0 90 40 V100 Z", { fill: "#1f3b3a" }), P("M22 100 V46 Q50 16 78 46 V100 Z", { fill: "#0b1514", class: "door-dark" }),
      P("M22 100 V46 Q50 16 78 46 V100", { fill: "none", stroke: "#8fe6d0", "stroke-width": 2.5, class: "door-glow" }), svg("circle", { cx: 68, cy: 70, r: 3, fill: "#c9a55c" })); break;
    case "scratches": g.push(...["M15 30 l12 18", "M30 25 l-4 26", "M40 30 h14 m-7 0 v20", "M62 28 l10 22 l8-22", "M20 70 h60", "M30 62 l6 16"].map((d) => P(d, { stroke: "#cfe9df", "stroke-width": 2.4, fill: "none", "stroke-linecap": "round", opacity: 0.85 }))); break;
    case "runes": g.push(...["M10 50 l8-20 l8 20", "M32 30 v20 m0-10 h10", "M50 30 q10 10 0 20", "M64 30 l10 20 m0-20 l-10 20", "M84 30 v20"].map((d) => P(d, { stroke: "#ffd98a", "stroke-width": 3, fill: "none", "stroke-linecap": "round", class: "rune" }))); break;
    case "eyes": g.push(svg("ellipse", { cx: 30, cy: 50, rx: 10, ry: 7, fill: "#ffef9a", class: "eye" }), svg("ellipse", { cx: 70, cy: 50, rx: 10, ry: 7, fill: "#ffef9a", class: "eye" }),
      svg("ellipse", { cx: 30, cy: 50, rx: 2.5, ry: 6, fill: "#1a1300" }), svg("ellipse", { cx: 70, cy: 50, rx: 2.5, ry: 6, fill: "#1a1300" })); break;
    case "moth": g.push(svg("g", { class: "wings" }, P("M50 50 C20 10 0 30 8 55 C14 75 40 70 50 55 Z", { fill: "#b8ab8e" }), P("M50 50 C80 10 100 30 92 55 C86 75 60 70 50 55 Z", { fill: "#b8ab8e" }),
      svg("circle", { cx: 26, cy: 44, r: 7, fill: "#2b2216" }), svg("circle", { cx: 74, cy: 44, r: 7, fill: "#2b2216" })), svg("ellipse", { cx: 50, cy: 58, rx: 6, ry: 18, fill: "#6b5d45" }),
      P("M47 42 Q40 26 34 24 M53 42 Q60 26 66 24", { stroke: "#6b5d45", "stroke-width": 2, fill: "none" })); break;
    case "lamp": g.push(P("M10 10 H60 V16 H16 V20 H10 Z", { fill: "#2c2a28" }), P("M52 16 H68 L64 34 H56 Z", { fill: "#3d3a36" }), svg("ellipse", { cx: 60, cy: 35, rx: 5, ry: 2, fill: "#575048" })); break;
    case "gaslamp": g.push(P("M10 10 H60 V16 H16 V20 H10 Z", { fill: "#1b2a28" }), P("M48 16 H72 L68 44 H52 Z", { fill: "rgba(140,255,200,.25)", stroke: "#2c403c", "stroke-width": 3 }),
      svg("ellipse", { cx: 60, cy: 34, rx: 5, ry: 8, fill: "#a8ffd8", class: "flame" }), svg("circle", { cx: 60, cy: 32, r: 26, fill: "url(#lampglow)", class: "lamp-halo" })); break;
    case "box": g.push(P("M15 45 L50 30 L85 45 L85 80 L50 95 L15 80 Z", { fill: "#7c8a8a" }), P("M15 45 L50 60 L85 45 M50 60 V95", { stroke: "#4c5656", "stroke-width": 2.5, fill: "none" })); break;
    case "footprints": g.push(...[0, 1, 2, 3, 4, 5].map((i) => svg("ellipse", { cx: 30 + (i % 2) * 22 + i * 4, cy: 92 - i * 15, rx: 6, ry: 9, fill: "#bfefff", class: `fp fp${i}` }))); break;
    case "ghost": g.push(P("M30 95 Q28 40 50 22 Q72 40 70 95 Q64 86 58 95 Q52 86 46 95 Q40 86 34 95 Z", { fill: "rgba(225,235,240,.75)" }),
      svg("circle", { cx: 43, cy: 46, r: 3.5, fill: "#223" }), svg("circle", { cx: 57, cy: 46, r: 3.5, fill: "#223" }), P("M44 58 Q50 54 56 58", { stroke: "#223", "stroke-width": 2, fill: "none" })); break;
    case "bench": g.push(P("M5 60 H95 V68 H5 Z", { fill: "#6b4a2e" }), P("M5 40 H95 V48 H5 Z", { fill: "#7a5636" }), P("M12 68 V92 M88 68 V92 M12 48 V60 M88 48 V60", { stroke: "#2a2622", "stroke-width": 5 })); break;
    case "bench-reader": g.push(P("M5 60 H95 V68 H5 Z", { fill: "#3d5a56" }), P("M5 40 H95 V48 H5 Z", { fill: "#44625e" }), P("M12 68 V92 M88 68 V92", { stroke: "#16201f", "stroke-width": 5 }),
      svg("g", { class: "reader" }, P("M40 60 Q38 30 50 22 Q62 30 60 60 Z", { fill: "rgba(210,235,235,.8)" }), svg("circle", { cx: 50, cy: 18, r: 8, fill: "rgba(220,240,240,.85)" }),
        P("M30 30 L56 26 L60 50 L34 54 Z", { fill: "#eae2cc", class: "paper" }), P("M36 34 h16 M37 40 h18 M38 46 h14", { stroke: "#8a8270", "stroke-width": 1.5 }))); break;
    case "statue": g.push(P("M30 100 H70 V88 H30 Z", { fill: "#8d8a82" }), P("M38 88 Q36 50 50 40 Q64 50 62 88 Z", { fill: "#a19e95" }), svg("circle", { cx: 50, cy: 30, r: 10, fill: "#a19e95" }),
      P("M40 22 H60 V18 H40 Z", { fill: "#8d8a82" })); break;
    case "tree": g.push(P("M46 100 V55 Q44 45 36 40 M54 100 V55 Q58 45 66 38", { stroke: "#4a3a2a", "stroke-width": 7, fill: "none" }), svg("circle", { cx: 50, cy: 32, r: 28, fill: "#4f6b3a" }),
      svg("circle", { cx: 30, cy: 40, r: 16, fill: "#5d7c44" }), svg("circle", { cx: 70, cy: 38, r: 18, fill: "#577540" })); break;
    case "sleeper": g.push(svg("g", { class: "breathe" }, P("M46 100 V55 Q40 40 26 34 Q16 26 20 12 M54 100 V55 Q62 40 76 34 Q86 26 82 10 M36 40 Q30 30 34 20 M66 38 Q72 28 68 18", { stroke: "#b9c9b8", "stroke-width": 6, fill: "none", "stroke-linecap": "round" }),
      P("M0 100 Q50 80 100 100 Z", { fill: "rgba(30,50,48,.9)" }), svg("ellipse", { cx: 50, cy: 96, rx: 9, ry: 2, fill: "#d9ffb0", class: "sleep-eye" }))); break;
    case "puddle": g.push(svg("ellipse", { cx: 50, cy: 70, rx: 44, ry: 12, fill: "rgba(120,140,160,.55)" })); break;
    case "puddle-reflection": g.push(svg("ellipse", { cx: 50, cy: 70, rx: 44, ry: 12, fill: "rgba(40,80,90,.8)" }),
      svg("g", { class: "reflect" }, P("M50 62 V76", { stroke: "#cfe", "stroke-width": 1.5 }), svg("circle", { cx: 50, cy: 76, r: 2.5, fill: "#ffe9a6" }), P("M60 62 q2 6 0 10", { stroke: "rgba(220,240,255,.8)", "stroke-width": 3, fill: "none" }))); break;
    case "cab": g.push(svg("g", { class: "echo" }, P("M10 60 H60 V36 H24 Z", { fill: "rgba(200,220,255,.35)", stroke: "rgba(220,235,255,.7)" }), svg("circle", { cx: 26, cy: 66, r: 10, fill: "none", stroke: "rgba(220,235,255,.7)", "stroke-width": 2 }),
      svg("circle", { cx: 54, cy: 66, r: 10, fill: "none", stroke: "rgba(220,235,255,.7)", "stroke-width": 2 }), P("M60 50 H90 M80 40 Q86 30 94 34 L92 56 H80 Z", { stroke: "rgba(220,235,255,.7)", fill: "rgba(200,220,255,.25)" }))); break;
    case "sign": g.push(P("M5 30 H95 V70 H5 Z", { fill: "#2d1f10", stroke: "#c9a55c", "stroke-width": 3 }), svg("text", { x: 50, y: 48, "text-anchor": "middle", "font-size": 11, fill: "#e9cf8a", "font-family": "Georgia" }, "CLOCKS MENDED"),
      svg("text", { x: 50, y: 62, "text-anchor": "middle", "font-size": 7, fill: "#e9cf8a", "font-family": "Georgia" }, "time not guaranteed")); break;
    case "energy": g.push(...["M0 70 Q30 40 50 30", "M100 70 Q70 40 50 30", "M10 100 Q40 60 50 30", "M90 100 Q60 60 50 30"].map((d) => P(d, { stroke: "#b88cff", "stroke-width": 2.5, fill: "none", class: "ley" }))); break;
    case "statue-alive": return puppet("figure", "smug", false);
    default: g.push(svg("circle", { cx: 50, cy: 50, r: 20, fill: "#888" }));
  }
  return svg("svg", { viewBox: "0 0 100 100", class: `vl-draw k-${kind}`, "aria-hidden": "true" },
    svg("defs", {}, svg("radialGradient", { id: "lampglow" }, svg("stop", { offset: "0", "stop-color": "rgba(160,255,210,.55)" }), svg("stop", { offset: "1", "stop-color": "rgba(160,255,210,0)" }))), ...g);
}

// ------------------------------------------------------------------ sound (WebAudio, optional)

let ac: AudioContext | null = null;
function audio(): AudioContext | null {
  if (!sound) return null;
  try { ac = ac ?? new AudioContext(); if (ac.state === "suspended") void ac.resume(); return ac; } catch { return null; }
}
function tone(freq: number, dur: number, type: OscillatorType = "sine", vol = 0.08, at = 0, slide?: number) {
  const a = audio(); if (!a) return;
  const t = a.currentTime + at, o = a.createOscillator(), g = a.createGain();
  o.type = type; o.frequency.setValueAtTime(freq, t); if (slide) o.frequency.exponentialRampToValueAtTime(slide, t + dur);
  g.gain.setValueAtTime(0.0001, t); g.gain.exponentialRampToValueAtTime(vol, t + 0.02); g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
  o.connect(g).connect(a.destination); o.start(t); o.stop(t + dur + 0.05);
}
function noise(dur: number, vol = 0.05, freq = 1200, q = 0.7, at = 0) {
  const a = audio(); if (!a) return;
  const len = Math.floor(a.sampleRate * dur), buf = a.createBuffer(1, len, a.sampleRate), d = buf.getChannelData(0);
  for (let i = 0; i < len; i++) d[i] = (Math.random() * 2 - 1) * (1 - i / len);
  const src = a.createBufferSource(), f = a.createBiquadFilter(), g = a.createGain(), t = a.currentTime + at;
  f.type = "bandpass"; f.frequency.value = freq; f.Q.value = q; g.gain.value = vol;
  src.buffer = buf; src.connect(f).connect(g).connect(a.destination); src.start(t);
}
function playFor(e: GameEvent) {
  switch (e.type) {
    case "VL_VEIL": if (e.on) { tone(55, 3.2, "sawtooth", 0.05, 0, 41); tone(82, 3, "sine", 0.04, 0.1); if (e.dark) { noise(1.4, 0.06, 300, 2, 0.6); tone(620, 0.9, "triangle", 0.03, 1.2, 380); } } else tone(330, 0.5, "sine", 0.04, 0, 520); break;
    case "VL_LANTERN": if (e.on) { noise(0.35, 0.09, 2500, 0.5); tone(110, 1.2, "triangle", 0.03, 0.1); } else noise(0.5, 0.05, 600, 0.6); break;
    case "VL_REVEALED": tone(880, 0.6, "sine", 0.03); tone(1320, 0.8, "sine", 0.02, 0.08); break;
    case "VL_REACTED": if (e.how === "retreats") noise(0.5, 0.05, 4000, 4); else { noise(0.25, 0.04, 900, 6); noise(0.25, 0.04, 900, 6, 0.15); } break;
    case "VL_ACTIVATED": case "VL_NO_EFFECT": tone(440, 2.6, "sine", 0.08); tone(880, 2.2, "sine", 0.03, 0.02); if (e.type === "VL_ACTIVATED") tone(293, 2.8, "sine", 0.05, 0.5); break;
    case "VL_WARDED": for (let i = 0; i < 4; i++) tone(1800, 0.05, "square", 0.03, i * 0.25); tone(1200, 1.2, "sine", 0.04, 1); break;
    case "VL_HEARD": noise(1.6, 0.04, 1600, 0.4); if (e.text) tone(180, 1.2, "sawtooth", 0.015, 0.3, 140); break;
    case "VL_MAGNIFIED": tone(2400, 0.4, "sine", 0.03); break;
    case "VL_COMPASS": for (let i = 0; i < 3; i++) tone(e.strength === "strong" ? 1500 : 1000, 0.05, "square", 0.025, i * (e.strength === "strong" ? 0.1 : 0.22)); break;
    case "VL_REPELLED": tone(200, 0.4, "sawtooth", 0.05, 0, 60); break;
    case "VL_INSPECTED": tone(660, 0.15, "triangle", 0.02); break;
  }
}

// ------------------------------------------------------------------ view

const LENS_NAME: Record<string, string> = { penumbral: "Penumbral", spectral: "Spectral", cipher: "Cipher", residual: "Residual", aetheric: "Aetheric", chronoscopic: "Chronoscopic" };
const INST_ICON: Record<string, string> = { "it.lantern": "🏮", "it.compass": "🧭", "it.fork": "⑂", "it.watch": "⌚", "it.magnifier": "🔍", "it.receiver": "📯", "it.disruptor": "⚡" };
const TARGETED = new Set(["it.fork", "it.magnifier", "it.disruptor"]);

function describe(e: GameEvent, sc: Json, d: VlDeps): { title: string; text: string; kind: string } | null {
  const name = (id: unknown) => (sc.objects ?? []).find((o: Json) => o.id === id)?.name ?? String(id);
  switch (e.type) {
    case "VL_INSPECTED": return { title: name(e.id) + (e.lens ? ` · ${LENS_NAME[String(e.lens)]} lens` : ""), text: String(e.text), kind: "inspect" };
    case "VL_MAGNIFIED": return { title: `${name(e.id)} · magnifier`, text: String(e.text), kind: "magnify" };
    case "VL_HEARD": return { title: "Phonographic receiver", text: e.text ? String(e.text) : "Only static. Nothing here has anything to say.", kind: "heard" };
    case "VL_ACTIVATED": return { title: `${name(e.id)} · resonance fork`, text: String(e.text ?? "It answers the note."), kind: "activate" };
    case "VL_NO_EFFECT": return { title: "Nothing happens", text: `The ${String(e.instrument).replace("it.", "")} has no effect on the ${name(e.id).toLowerCase()}.`, kind: "none" };
    case "VL_COMPASS": return { title: "Aetheric compass", text: e.target ? `The needle swings to ${e.bearing}° and holds ${e.strength}.${e.lens ? ` It trembles as if it wants the ${LENS_NAME[String(e.lens)]} lens.` : ""}` : "The needle drifts. Nothing unseen nearby.", kind: "compass" };
    case "VL_WARDED": return { title: "Protective watch", text: "The watch ticks loudly. Hostile things keep their distance for a few moments.", kind: "ward" };
    case "VL_REPELLED": return { title: "Aetheric disruptor", text: `A crackle, and the ${name(e.id).toLowerCase()} is pushed back where it came from.`, kind: "repel" };
    case "VL_REACTED": return { title: name(e.id), text: e.how === "retreats" ? "It shrinks back from the light into the dark." : "It's drawn toward your lantern.", kind: "react" };
    case "VL_VEIL": return e.on ? { title: "The Spectacles are lowered", text: e.dark ? "It goes unnaturally dark. Somewhere close, something shifts its weight." : "The square is the same, and not the same.", kind: "veil" } : { title: "Spectacles lifted", text: "The ordinary world again. Was it really there?", kind: "veil" };
    case "VL_REVEALED": return d && (e.ids as string[]).length ? { title: "Something comes into view", text: (e.ids as string[]).map(name).join(", "), kind: "reveal" } : null;
    default: return null;
  }
}

export function viewVeilLab(d: VlDeps): HTMLElement {
  const c = d.ctx(), s = c.s, v = s.veilLab;
  const evs = d.lastEvents();
  if (evs.length) {
    for (const e of evs) playFor(e);
    const sc0 = v ? vlScene(c, v.scene) : undefined;
    const rd = sc0 ? evs.map((e) => describe(e, sc0, d)).filter(Boolean).at(-1) : null;
    if (rd) readout = rd;
  }
  const parts: Child[] = [h("h2", {}, "Veil Lab"),
    h("p", { class: "muted small" }, "The Veil is a second reality in the same place as ours. Lower the Spectacles, change lenses, light the lantern and use the instruments to find what's there. ",
      h("strong", {}, "Browser simulation: "), "a photo stands in for the camera and your pointer (or tilting a phone) aims the lantern. Only while stopped somewhere safe.")];
  const safe = s.location.stationary === true && s.location.safe === true;
  if (!v) {
    parts.push(h("div", { class: "panel" }, h("h3", {}, "Experiments"),
      h("div", { class: "vl-scenes" }, vlScenes(c).map((sc) => h("label", { class: `vl-scene-pick ${pick === sc.id ? "on" : ""}` },
        h("input", { type: "radio", name: "vlscene", checked: pick === sc.id, onchange: () => { pick = sc.id; d.rerender(); } }),
        h("strong", {}, sc.title), h("ol", { class: "small muted" }, (sc.steps ?? []).map((st: string) => h("li", {}, st)))))),
      safe ? null : h("button", { class: "btn ghost", onclick: () => { d.act({ type: "SAFETY", key: "stationary", value: true }); d.act({ type: "SAFETY", key: "safe", value: true }); } }, "I've stopped somewhere safe"),
      h("button", { class: "btn", disabled: !safe, onclick: () => { readout = null; armed = null; d.act({ type: "VL_ENTER", sceneId: pick }); } }, "Begin")));
    return h("section", { class: "veillab" }, parts);
  }
  const sc = vlScene(c, v.scene)!;
  parts.push(stage(d, c, v, sc, evs));
  parts.push(controls(d, c, v, sc));
  return h("section", { class: "veillab" }, parts);
}

function stage(d: VlDeps, c: Ctx, v: VeilLabState, sc: Json, evs: GameEvent[]): HTMLElement {
  const dark = v.veil && sc.dark === true;
  const switched = evs.find((e) => e.type === "VL_VEIL");
  const revealed = new Set(evs.filter((e) => e.type === "VL_REVEALED").flatMap((e) => e.ids as string[]));
  const reacted = new Map(evs.filter((e) => e.type === "VL_REACTED").map((e) => [String(e.id), String(e.how)]));
  const activated = new Set(evs.filter((e) => e.type === "VL_ACTIVATED").map((e) => String(e.id)));
  const R = lightRadius(c);
  const el = h("div", { class: `vl-stage ${v.veil ? "in-veil" : "waking"} ${dark ? "dark" : ""} ${v.lantern ? "lit" : ""} ${switched ? (v.veil ? "switch-in" : "switch-out") : ""} lens-${v.lens} ${armed ? "armed" : ""}`,
    style: `--ax:${v.aim[0] / 10}%;--ay:${v.aim[1] / 10}%;--rx:${R / 10}%;--ry:${(R / 10) * (4 / 3)}%`, tabindex: 0, "aria-label": "Veil Lab view. Arrow keys move the lantern." },
    h("img", { class: "vl-img waking-img", src: assetUrl(sc.image) ?? "", alt: "Ordinary view (placeholder photo)" }),
    h("img", { class: "vl-img veil-img", src: assetUrl(sc.veilImage ?? sc.image) ?? "", alt: "" }),
    h("div", { class: "vl-fog", "aria-hidden": "true" }), h("div", { class: "vl-motes", "aria-hidden": "true" }));
  const layer = h("div", { class: "vl-objects" }), top = h("div", { class: "vl-objects top" });
  for (const o of sc.objects ?? []) {
    const f = formOf(v, o);
    if (!f || f.kind === "none") continue;
    const why = hiddenReason(c, v, o);
    if (why === "lens" || why === "absent" || why === "fled") continue;
    const [x, y] = posOf(v, o);
    const vis = why === null;
    const b = h("button", {
      class: `vl-obj ${vis ? "vis" : "unlit"} ${revealed.has(o.id) ? "appear" : ""} ${reacted.has(o.id) ? `react-${reacted.get(o.id)}` : ""} ${activated.has(o.id) ? "activated" : ""} ${v.activated.includes(o.id) ? "is-active" : ""} ${o.lens ? `lens-obj` : ""}`,
      style: `left:${x / 10}%;top:${y / 10}%;height:${(o.size ?? 120) / 10 * 1.33}%`,
      "aria-label": vis ? `${o.name}${armed ? `: use ${armed.replace("it.", "")}` : ": look closer"}` : undefined, tabindex: vis ? 0 : -1, disabled: !vis,
      onclick: (ev: Event) => { ev.stopPropagation(); if (!vis || suppressClick) { suppressClick = false; return; } if (armed && TARGETED.has(armed)) { const i = armed; armed = null; d.act({ type: "VL_USE", instrument: i, objectId: o.id }); } else d.act({ type: "VL_INSPECT", objectId: o.id }); },
    }, drawing((v.veil && o.lensKind?.[v.lens]) || f.kind));
    if (v.veil && v.lens === "aetheric" && o.creature) b.classList.add("aether");
    ((o.glow || o.inDark === "visible") && dark ? top : layer).append(b);
  }
  el.append(layer);
  if (dark) el.append(h("div", { class: "vl-dark", "aria-hidden": "true" }), h("div", { class: "vl-glow", "aria-hidden": "true" }));
  el.append(top);
  if (v.veil) el.append(h("div", { class: "vl-vignette", "aria-hidden": "true" }));
  el.append(h("span", { class: "stage-tag" }, v.veil ? `Veil · ${LENS_NAME[v.lens]} lens${dark ? (v.lantern ? " · lantern lit" : " · dark") : ""}` : "Ordinary world", " · simulated"));
  if (readout) el.append(h("div", { class: `vl-readout r-${readout.kind}`, role: "status" }, h("strong", {}, readout.title), h("span", {}, readout.text)));

  // Aiming: the light follows the pointer live; the rules hear about it when you let go (or every so often when tilting).
  const setAim = (px: number, py: number) => { el.style.setProperty("--ax", `${px / 10}%`); el.style.setProperty("--ay", `${py / 10}%`); };
  const toAim = (ev: PointerEvent) => {
    const r = el.getBoundingClientRect();
    return [Math.round(Math.max(0, Math.min(1, (ev.clientX - r.left) / r.width)) * 1000), Math.round(Math.max(0, Math.min(1, (ev.clientY - r.top) / r.height)) * 1000)] as const;
  };
  // A press that moves more than a few pixels is a drag of the lantern; a press that doesn't is a tap.
  let down: { x: number; y: number; id: number } | null = null, dragging = false, last: readonly [number, number] = [v.aim[0], v.aim[1]];
  el.addEventListener("pointerdown", (ev) => { if (!v.lantern) return; down = { x: ev.clientX, y: ev.clientY, id: ev.pointerId }; dragging = false; });
  el.addEventListener("pointermove", (ev) => {
    if (!down) return;
    if (!dragging && Math.hypot(ev.clientX - down.x, ev.clientY - down.y) > 6) { dragging = true; el.setPointerCapture(down.id); }
    if (dragging) { last = toAim(ev); setAim(...last); }
  });
  const end = (ev: PointerEvent) => {
    if (!down) return;
    const wasDrag = dragging; down = null; dragging = false;
    if (wasDrag) { suppressClick = true; setTimeout(() => { suppressClick = false; }, 0); d.act({ type: "VL_AIM", x: last[0], y: last[1] }); return; }
    // A tap on empty space moves the light there.
    if (!(ev.target as HTMLElement).closest(".vl-obj.vis")) { last = toAim(ev); d.act({ type: "VL_AIM", x: last[0], y: last[1] }); }
  };
  el.addEventListener("pointerup", end);
  el.addEventListener("pointercancel", () => { down = null; dragging = false; });
  el.addEventListener("keydown", (ev) => {
    if (!v.lantern) return;
    const k = (ev as KeyboardEvent).key, st = 60;
    const m = ({ ArrowLeft: [-st, 0], ArrowRight: [st, 0], ArrowUp: [0, -st], ArrowDown: [0, st] } as Record<string, number[]>)[k];
    if (!m) return;
    ev.preventDefault();
    d.act({ type: "VL_AIM", x: Math.max(0, Math.min(1000, v.aim[0] + m[0])), y: Math.max(0, Math.min(1000, v.aim[1] + m[1])) });
    requestAnimationFrame(() => (document.querySelector(".vl-stage") as HTMLElement | null)?.focus());
  });
  if (v.lantern && tilt) startTilt(d, el);
  if (dark && v.lantern) flicker(el, R);
  return el;
}

// Lantern flicker: the light radius breathes a little, irregularly.
let flickerRaf = 0;
function flicker(el: HTMLElement, R: number) {
  cancelAnimationFrame(flickerRaf);
  if (matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  const t0 = performance.now();
  const step = (t: number) => {
    if (!el.isConnected) return;
    const k = (t - t0) / 1000;
    const f = 1 + 0.035 * Math.sin(k * 11) + 0.025 * Math.sin(k * 23 + 1) + 0.02 * Math.sin(k * 5.3);
    el.style.setProperty("--rx", `${(R / 10) * f}%`);
    el.style.setProperty("--ry", `${(R / 10) * (4 / 3) * f}%`);
    el.style.setProperty("--fl", String(0.85 + 0.15 * Math.sin(k * 17) * Math.sin(k * 7)));
    flickerRaf = requestAnimationFrame(step);
  };
  flickerRaf = requestAnimationFrame(step);
}

// Phone tilt aims the lantern (browser stand-in for the Android rotation sensor).
let tiltHandler: ((e: DeviceOrientationEvent) => void) | null = null;
let tiltSent = 0;
function startTilt(d: VlDeps, el: HTMLElement) {
  if (tiltHandler) window.removeEventListener("deviceorientation", tiltHandler);
  tiltHandler = (e) => {
    if (!el.isConnected || e.gamma === null || e.beta === null) return;
    const x = Math.round(Math.max(0, Math.min(1000, 500 + (e.gamma / 30) * 500)));
    const y = Math.round(Math.max(0, Math.min(1000, 500 + ((e.beta - 45) / 30) * 500)));
    el.style.setProperty("--ax", `${x / 10}%`); el.style.setProperty("--ay", `${y / 10}%`);
    const now = performance.now();
    if (now - tiltSent > 700) { tiltSent = now; d.act({ type: "VL_AIM", x, y }); }
  };
  window.addEventListener("deviceorientation", tiltHandler);
}
async function enableTilt(d: VlDeps) {
  const DOE = (window as unknown as { DeviceOrientationEvent?: { requestPermission?: () => Promise<string> } }).DeviceOrientationEvent;
  if (DOE?.requestPermission) { try { if ((await DOE.requestPermission()) !== "granted") return; } catch { return; } }
  tilt = !tilt;
  if (!tilt && tiltHandler) { window.removeEventListener("deviceorientation", tiltHandler); tiltHandler = null; }
  d.rerender();
}

function controls(d: VlDeps, c: Ctx, v: VeilLabState, sc: Json): HTMLElement {
  const lenses: Json[] = c.bundle.sandbox?.json.veilLab?.lenses ?? [];
  const inst: Json[] = c.bundle.sandbox?.json.veilLab?.instruments ?? [];
  const dark = v.veil && sc.dark === true;
  const inspected = new Set(v.inspected.map((x) => x.split("@")[0]));
  const seenCount = (sc.objects ?? []).filter((o: Json) => v.seen.includes(o.id)).length;
  return h("div", { class: "vl-controls" },
    h("div", { class: "vl-row" },
      h("button", { class: `spectacles-btn small ${v.veil ? "lowered" : ""}`, "aria-pressed": v.veil, "aria-label": v.veil ? "Lift the Spectacles" : "Lower the Spectacles", onclick: () => d.act({ type: "VL_VEIL", on: !v.veil }) },
        h("span", { class: "lens l" }), h("span", { class: "lens r" }), h("span", { class: "cap" }, v.veil ? "Lift" : "Lower")),
      h("div", { class: "vl-lenses", role: "group", "aria-label": "Lens" }, VL_LENSES.map((l) => {
        const info = lenses.find((x) => x.id === l);
        return h("button", { class: `vl-lens l-${l} ${v.lens === l ? "on" : ""}`, disabled: !v.veil, "aria-pressed": v.lens === l, title: info?.reveals ?? "", onclick: () => d.act({ type: "VL_LENS", lens: l }) },
          h("span", { class: "lens-dot" }), h("span", {}, LENS_NAME[l]), h("span", { class: "muted tiny" }, info?.reveals ?? ""));
      }))),
    h("div", { class: "vl-row vl-instruments", role: "group", "aria-label": "Instruments" }, inst.map((i) => {
      const isLantern = i.id === "it.lantern";
      const on = isLantern ? v.lantern : armed === i.id;
      const dis = isLantern ? !v.veil : false;
      return h("button", { class: `vl-inst ${on ? "on" : ""}`, disabled: dis, "aria-pressed": on, title: i.does,
        onclick: () => {
          if (isLantern) { d.act({ type: "VL_LANTERN", on: !v.lantern }); return; }
          if (TARGETED.has(i.id)) { armed = armed === i.id ? null : i.id; readout = armed ? { title: i.name, text: `Now tap something in the view to use the ${i.name.toLowerCase()} on it.`, kind: "armed" } : null; d.rerender(); return; }
          armed = null; d.act({ type: "VL_USE", instrument: i.id });
        } }, h("span", { class: "ico", "aria-hidden": "true" }, INST_ICON[i.id] ?? "✦"), h("span", {}, i.name));
    })),
    h("div", { class: "vl-row small" },
      dark && v.lantern ? h("span", {}, "Drag on the view (or use arrow keys) to move the lantern. ") : dark ? h("span", {}, "It's very dark in here. Light the lantern. ") : null,
      h("label", { class: "row" }, h("input", { type: "checkbox", checked: tilt, onchange: () => void enableTilt(d) }), " Tilt the phone to aim (simulation)"),
      h("label", { class: "row" }, h("input", { type: "checkbox", checked: sound, onchange: () => { sound = !sound; store.set("um-vl-sound", sound ? "on" : "off"); } }), " Sound"),
      h("span", { class: "muted" }, ` Found ${seenCount} of ${(sc.objects ?? []).length} · examined ${inspected.size}`),
      h("button", { class: "btn small ghost", onclick: () => { armed = null; readout = null; d.act({ type: "VL_LEAVE" }); } }, "Leave the experiment")),
    h("details", { class: "vl-steps" }, h("summary", {}, "What to try"), h("ol", {}, (sc.steps ?? []).map((st: string) => h("li", {}, st)))),
    h("p", { class: "muted tiny" }, "Simulated here. Not yet verified on Android: camera feed, tilt-aimed lantern and anchored objects come with the Android build."));
}

export const vlIsLit = isLit;
