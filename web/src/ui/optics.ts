// Penumbral Spectacles, lens looks and photo transformations. Presentation only: whether the Veil is
// down and which lens is fitted live in the rules engine (VEIL / LENS actions). Everything here is
// how it looks, tuned with sliders and kept in browser storage, never in the save or the trace.

import { FUNCTIONAL_LENSES, LENSES, type LensId } from "../engine";
import { h, svg, store, type Child } from "./dom";
import { animateFx, fxActive, mountFx } from "./veilfx";

export type TransitionStyle = "creep" | "ripple" | "fogwipe" | "iris" | "crossfade" | "inkbleed" | "flicker" | "instant";
export type DarkSource = "painted" | "filter";

export interface Optics {
  transition: TransitionStyle;
  durationMs: number;
  fog: number; vignette: number; grain: number; // 0..100
  hue: number; saturation: number; contrast: number; // deg, %, %
  lensStrength: number; // 0..100
  frame: boolean;
  dark: DarkSource;
  renderer: "webgl" | "css";
  distort: number; shadow: number; fogSpeed: number; motes: number; breath: number; glow: number; // 0..100
  instrument: boolean; sound: boolean;
}

export const DEFAULT_OPTICS: Optics = {
  transition: "creep", durationMs: 1800, fog: 45, vignette: 55, grain: 20,
  hue: 0, saturation: 100, contrast: 105, lensStrength: 70, frame: true, dark: "painted",
  renderer: "webgl", distort: 60, shadow: 55, fogSpeed: 25, motes: 60, breath: 40, glow: 50,
  instrument: true, sound: false,
};

const KEY = "um-sandbox-optics";
export const optics: Optics = { ...DEFAULT_OPTICS, ...safeParse(store.get(KEY)) };
function safeParse(raw: string | null): Partial<Optics> {
  try { return raw ? JSON.parse(raw) : {}; } catch { return {}; }
}
export function saveOptics() { store.set(KEY, JSON.stringify(optics)); }

export const TRANSITIONS: [TransitionStyle, string][] = [
  ["creep", "Creeping shadow"], ["ripple", "Ripple"], ["fogwipe", "Rising fog"], ["iris", "Iris"], ["crossfade", "Crossfade"], ["flicker", "Gaslight flicker"], ["inkbleed", "Ink bleed (CSS)"], ["instant", "Instant"],
];

export const LENS_INFO: Record<LensId, { name: string; look: string }> = {
  observer: { name: "Observer", look: "Plain Veil sight. Shows what is there." },
  victorian: { name: "Victorian", look: "Gaslight sepia. Shows what used to be there." },
  cipher: { name: "Cipher", look: "Hard contrast and a glyph grid. Shows hidden writing." },
  temporal: { name: "Temporal", look: "Ghost double image, as if two moments overlap." },
  spectral: { name: "Spectral", look: "Cold blue bloom." },
  abyssal: { name: "Abyssal", look: "Deep green-black, heavy vignette." },
  mechanist: { name: "Mechanist", look: "Blueprint grid on grey." },
  oneiric: { name: "Oneiric", look: "Over-saturated, softly shifting colour." },
  pursuer: { name: "Pursuer", look: "Red edges that pulse, as if something is close." },
};
export const isFunctional = (l: LensId) => FUNCTIONAL_LENSES.includes(l);

const reducedMotion = () => window.matchMedia?.("(prefers-reduced-motion: reduce)").matches === true;

/** CSS custom properties for the current optics settings. */
export function opticsStyle(): string {
  const o = optics;
  return [
    `--fog:${o.fog / 100}`, `--vig:${o.vignette / 100}`, `--grain:${o.grain / 100}`,
    `--hue:${o.hue}deg`, `--sat:${o.saturation}%`, `--con:${o.contrast}%`, `--lens:${o.lensStrength / 100}`,
  ].join(";");
}

/**
 * A layered stage: the ordinary photo, a Veil layer (painted dark version, or the ordinary photo run
 * through filters), a lens layer, fog, grain, vignette and the goggles frame.
 */
export function opticsStage(p: { image: string | null; veilImage: string | null; veil: boolean; lens: LensId; label: string; extraClass?: string }): { el: HTMLElement; img: HTMLImageElement | null } {
  const darkSrc = optics.dark === "painted" && p.veilImage ? p.veilImage : p.image;
  const filterOnly = !(optics.dark === "painted" && p.veilImage);
  const img = p.image ? (h("img", { src: p.image, alt: "Ordinary view", class: "layer waking" }) as HTMLImageElement) : null;
  const veilLayer = h("div", { class: `veil-layer ${filterOnly ? "filter-only" : "painted"}`, "aria-hidden": "true" },
    darkSrc ? h("img", { src: darkSrc, alt: "", class: "layer dark" }) : h("div", { class: "layer dark blank" }),
    darkSrc ? h("img", { src: darkSrc, alt: "", class: `layer lens-copy lens-${p.lens}` }) : null,
    h("div", { class: `lens-overlay lens-${p.lens}` }),
    h("div", { class: "fog" }), h("div", { class: "grain" }), h("div", { class: "vignette" }),
    optics.frame ? gogglesFrame() : null);
  const el = h("div", { class: `stage ${p.veil ? "veil-on" : "waking-on"} ${p.extraClass ?? ""}`, style: opticsStyle() },
    img ?? h("div", { class: "noimg layer" }, "No picture for this place (placeholder)."),
    veilLayer,
    h("span", { class: "stage-tag" }, p.veil ? `Veil · ${LENS_INFO[p.lens].name}${isFunctional(p.lens) ? "" : " (look only)"}` : "Waking", " · ", p.label));
  if (optics.renderer === "webgl" && p.image) {
    const gl = mountFx(el, p.image, optics.dark === "painted" ? p.veilImage : null, p.veil, (prog) => el.style.setProperty("--p", prog.toFixed(3)));
    if (gl) { el.classList.add("gl"); el.insertBefore(el.querySelector(".veil-canvas")!, veilLayer); el.style.setProperty("--p", p.veil ? "1" : "0"); }
  }
  return { el, img };
}

function gogglesFrame(): Element {
  // Two eyepieces cut out of a dark mask, with brass rims and rivets. Slice keeps the circles round.
  const rivets: Element[] = [];
  for (const cx of [118, 282]) for (let i = 0; i < 12; i++) {
    const a = (i / 12) * Math.PI * 2;
    rivets.push(svg("circle", { cx: cx + Math.cos(a) * 80, cy: 150 + Math.sin(a) * 80, r: 2.2, class: "rivet" }));
  }
  return svg("svg", { class: "goggles-frame", viewBox: "0 0 400 300", preserveAspectRatio: "xMidYMid slice", "aria-hidden": "true" },
    svg("defs", {}, svg("mask", { id: "eyes" },
      svg("rect", { x: -2000, y: -2000, width: 4400, height: 4300, fill: "white" }),
      svg("circle", { cx: 118, cy: 150, r: 74, fill: "black" }), svg("circle", { cx: 282, cy: 150, r: 74, fill: "black" }))),
    svg("rect", { x: -2000, y: -2000, width: 4400, height: 4300, class: "mask-fill", mask: "url(#eyes)" }),
    svg("circle", { cx: 118, cy: 150, r: 77, class: "rim" }), svg("circle", { cx: 282, cy: 150, r: 77, class: "rim" }),
    svg("path", { d: "M 196 142 Q 200 134 204 142", class: "bridge" }),
    ...rivets);
}

/** Plays the chosen transition on a freshly rendered stage. dir "in" = lowering the Spectacles. */
export function playTransition(stage: Element | null, dir: "in" | "out") {
  if (stage?.classList.contains("gl") && fxActive()) {
    const dur = reducedMotion() || optics.transition === "instant" ? 0 : optics.durationMs;
    const lead = dir === "in" && optics.instrument && dur > 0 ? instrumentSequence(stage as HTMLElement, dur) : 0;
    animateFx(dir, dur, lead);
    if (optics.sound && dur > 0) playSound(dir, lead, dur);
    return;
  }
  const layer = stage?.querySelector(".veil-layer") as HTMLElement | null;
  if (!layer) return;
  const dur = reducedMotion() || optics.transition === "instant" ? 0 : optics.durationMs;
  if (dur === 0) return;
  let frames: Keyframe[];
  switch (optics.transition) {
    case "iris": frames = [{ clipPath: "circle(0% at 50% 50%)" }, { clipPath: "circle(75% at 50% 50%)" }]; break;
    case "crossfade": frames = [{ opacity: 0 }, { opacity: 1 }]; break;
    case "inkbleed": frames = [
      { clipPath: "circle(0% at 50% 110%)", filter: "blur(12px)" },
      { clipPath: "circle(60% at 50% 90%)", filter: "blur(6px)", offset: 0.55 },
      { clipPath: "circle(130% at 50% 60%)", filter: "blur(0px)" }]; break;
    case "flicker": frames = [
      { opacity: 0 }, { opacity: 0.8, offset: 0.1 }, { opacity: 0.1, offset: 0.18 }, { opacity: 0.9, offset: 0.35 },
      { opacity: 0.3, offset: 0.45 }, { opacity: 1, offset: 0.7 }, { opacity: 0.7, offset: 0.8 }, { opacity: 1 }]; break;
    default: return;
  }
  if (dir === "out") {
    frames = frames.slice().reverse().map((f) => ("offset" in f ? { ...f, offset: 1 - (f.offset as number) } : f));
    layer.classList.add("leaving");
    const anim = layer.animate(frames, { duration: dur, easing: "ease-in-out" });
    anim.onfinish = anim.oncancel = () => layer.classList.remove("leaving");
  } else {
    layer.animate(frames, { duration: dur, easing: "ease-in-out" });
  }
}

// ------------------------------------------------------------------ controls

function slider(label: string, key: keyof Optics, min: number, max: number, step: number, unit: string, onChange: () => void) {
  const input = h("input", { type: "range", min, max, step, value: optics[key] as number, "aria-label": label }) as HTMLInputElement;
  const out = h("output", {}, `${optics[key]}${unit}`);
  input.addEventListener("input", () => {
    (optics as unknown as Record<string, number>)[key] = Number(input.value);
    out.textContent = `${input.value}${unit}`;
    saveOptics();
    onChange();
  });
  return h("label", { class: "slider" }, h("span", {}, label), input, out);
}

/** Sliders and pickers. `live` restyles the stage without a full re-render; `rerender` rebuilds it. */
export function opticsControls(live: () => void, rerender: () => void, replay: () => void): HTMLElement {
  const seg = <T extends string>(cur: T, opts: [T, string][], set: (v: T) => void) =>
    h("div", { class: "row wrap" }, opts.map(([v, txt]) => h("button", { class: `seg ${cur === v ? "on" : ""}`, "aria-pressed": cur === v, onclick: () => { set(v); saveOptics(); rerender(); } }, txt)));
  return h("div", { class: "panel optics-controls" },
    h("h3", {}, "Transition"),
    seg(optics.transition, TRANSITIONS, (v) => { optics.transition = v; }),
    slider("Duration", "durationMs", 0, 3000, 100, " ms", live),
    h("div", { class: "row" }, h("button", { class: "btn small", onclick: replay }, "Replay transition"),
      reducedMotion() ? h("span", { class: "muted small" }, "Your device asks for reduced motion, so transitions are instant.") : null),
    h("h3", {}, "Renderer"),
    seg(optics.renderer, [["webgl", "Shader (WebGL)"], ["css", "Simple (CSS)"]], (v) => { optics.renderer = v; }),
    h("div", { class: "row wrap" },
      check("Instrument sequence (shutters and dial)", "instrument", rerender), check("Sound (instrument and creature voices)", "sound", rerender)),
    h("h3", {}, "Dark version"),
    seg(optics.dark, [["painted", "Painted image"], ["filter", "Filters only"]], (v) => { optics.dark = v; }),
    h("p", { class: "muted small" }, "Painted uses a separate dark picture. Filters only darkens the ordinary photo, which needs no extra art."),
    h("h3", {}, "Atmosphere"),
    slider("Distortion", "distort", 0, 100, 1, "", live),
    slider("Creeping shadow", "shadow", 0, 100, 1, "", live),
    slider("Edge glow", "glow", 0, 100, 1, "", live),
    slider("Fog", "fog", 0, 100, 1, "", live),
    slider("Fog drift", "fogSpeed", 0, 100, 1, "", live),
    slider("Motes", "motes", 0, 100, 1, "", live),
    slider("Breathing", "breath", 0, 100, 1, "", live),
    slider("Vignette", "vignette", 0, 100, 1, "", live),
    slider("Grain", "grain", 0, 100, 1, "", live),
    slider("Tint", "hue", -180, 180, 5, "°", live),
    slider("Saturation", "saturation", 0, 200, 5, "%", live),
    slider("Contrast", "contrast", 50, 200, 5, "%", live),
    slider("Lens strength", "lensStrength", 0, 100, 1, "", live),
    h("div", { class: "row" },
      h("label", { class: "row" }, (() => {
        const c = h("input", { type: "checkbox", "aria-label": "Goggles frame" }) as HTMLInputElement;
        c.checked = optics.frame;
        c.addEventListener("change", () => { optics.frame = c.checked; saveOptics(); rerender(); });
        return c;
      })(), " Goggles frame"),
      h("button", { class: "btn small ghost", onclick: () => { Object.assign(optics, DEFAULT_OPTICS); saveOptics(); rerender(); } }, "Reset sliders")),
  );
}

function check(label: string, key: "instrument" | "sound" | "frame", after: () => void) {
  const c = h("input", { type: "checkbox", "aria-label": label }) as HTMLInputElement;
  c.checked = optics[key];
  c.addEventListener("change", () => { optics[key] = c.checked; saveOptics(); after(); });
  return h("label", { class: "row" }, c, ` ${label}`);
}

export function lensPicker(current: LensId, pick: (l: LensId) => void): HTMLElement {
  return h("div", { class: "lens-grid" }, LENSES.map((l) =>
    h("button", { class: `lens-btn ${current === l ? "on" : ""}`, "aria-pressed": current === l, onclick: () => pick(l) },
      h("span", { class: `swatch lens-${l}` }),
      h("strong", {}, LENS_INFO[l].name),
      h("span", { class: `tag ${isFunctional(l) ? "ready" : "planned"}` }, isFunctional(l) ? "Reveals" : "Look only"))));
}

// ------------------------------------------------------------------ transformation comparison

export type CompareMethod = "wipe" | "fade" | "hold" | "spotlight" | "bleed";
export const COMPARE_METHODS: [CompareMethod, string][] = [
  ["wipe", "Wipe slider"], ["fade", "Crossfade slider"], ["hold", "Press and hold"], ["spotlight", "Spotlight"], ["bleed", "Ink bleed"],
];

/** Two stacked images and one way of revealing the second. */
export function compareWidget(before: string | null, after: string | null, method: CompareMethod, filterOnly: boolean): Child[] {
  const top = h("img", { src: after ?? before ?? "", alt: "Darker version", class: `layer top ${filterOnly ? "filtered" : ""}` }) as HTMLImageElement;
  const wrap = h("div", { class: "compare2", style: opticsStyle() }, before ? h("img", { src: before, alt: "Ordinary version", class: "layer" }) : h("div", { class: "noimg" }, "Missing image"), top);
  const ctl: Child[] = [];
  const range = (label: string, val: number, on: (v: number) => void) => {
    const r = h("input", { type: "range", min: 0, max: 100, value: val, "aria-label": label }) as HTMLInputElement;
    r.addEventListener("input", () => on(Number(r.value)));
    on(val);
    return h("label", { class: "row" }, "Ordinary ", r, " Darker");
  };
  switch (method) {
    case "wipe": ctl.push(range("Wipe between versions", 50, (v) => { top.style.clipPath = `inset(0 ${100 - v}% 0 0)`; })); break;
    case "fade": ctl.push(range("Fade between versions", 50, (v) => { top.style.opacity = String(v / 100); })); break;
    case "hold": {
      top.style.opacity = "0";
      const show = (on: boolean) => { top.style.opacity = on ? "1" : "0"; };
      wrap.addEventListener("pointerdown", () => show(true));
      for (const ev of ["pointerup", "pointerleave", "pointercancel"]) wrap.addEventListener(ev, () => show(false));
      const b = h("button", { class: "btn small" }, "Hold to see the dark version (or press and hold the picture)");
      b.addEventListener("pointerdown", () => show(true));
      for (const ev of ["pointerup", "pointerleave", "pointercancel", "blur"]) b.addEventListener(ev, () => show(false));
      b.addEventListener("keydown", (e) => { if ((e as KeyboardEvent).key === " " || (e as KeyboardEvent).key === "Enter") show(true); });
      b.addEventListener("keyup", () => show(false));
      ctl.push(b);
      break;
    }
    case "spotlight": {
      let radius = 22;
      const at = (x: number, y: number) => { top.style.clipPath = `circle(${radius}% at ${x}% ${y}%)`; };
      at(50, 50);
      wrap.addEventListener("pointermove", (e) => {
        const r = wrap.getBoundingClientRect();
        at(((e.clientX - r.left) / r.width) * 100, ((e.clientY - r.top) / r.height) * 100);
      });
      const r = h("input", { type: "range", min: 5, max: 60, value: radius, "aria-label": "Spotlight size" }) as HTMLInputElement;
      r.addEventListener("input", () => { radius = Number(r.value); at(50, 50); });
      ctl.push(h("label", { class: "row" }, "Spotlight size ", r), h("p", { class: "muted small" }, "Move over the picture, or drag on a touch screen."));
      break;
    }
    case "bleed": {
      top.style.clipPath = "circle(0% at 50% 100%)";
      const play = (dir: 1 | -1) => {
        const dur = reducedMotion() ? 0 : Math.max(optics.durationMs, 300) * 1.5;
        const a = ["circle(0% at 50% 100%)", "circle(140% at 50% 60%)"];
        const [from, to] = dir === 1 ? a : [a[1], a[0]];
        top.style.clipPath = to;
        if (dur) top.animate([{ clipPath: from, filter: "blur(10px)" }, { clipPath: to, filter: "blur(0px)" }], { duration: dur, easing: "ease-in" });
      };
      ctl.push(h("div", { class: "row" }, h("button", { class: "btn small", onclick: () => play(1) }, "Bleed in"), h("button", { class: "btn small ghost", onclick: () => play(-1) }, "Fade back")));
      break;
    }
  }
  return [wrap, ...ctl];
}

// ------------------------------------------------------------------ the instrument

/** Brass shutters close, the dial turns, the shutters open on the Veil. Returns how long before the reveal starts. */
function instrumentSequence(stage: HTMLElement, dur: number): number {
  const lead = Math.min(1400, Math.max(500, dur * 0.6));
  const dial = h("div", { class: "inst-dial" }, h("div", { class: "inst-needle" }), h("span", {}, "PENUMBRAL"));
  const ov = h("div", { class: "instrument", "aria-hidden": "true" }, h("div", { class: "shutter top" }), h("div", { class: "shutter bottom" }), dial);
  stage.append(ov);
  const close = lead * 0.45, hold = lead * 0.55;
  const ease = "cubic-bezier(.6,0,.4,1)";
  for (const [sel, y] of [[".shutter.top", "-100%"], [".shutter.bottom", "100%"]] as const) {
    ov.querySelector(sel)!.animate([{ transform: `translateY(${y})` }, { transform: "translateY(0)", offset: close / (lead + dur * 0.5) }, { transform: "translateY(0)", offset: lead / (lead + dur * 0.5) }, { transform: `translateY(${y})` }], { duration: lead + dur * 0.5, easing: ease, fill: "forwards" });
  }
  dial.animate([{ opacity: 0, transform: "translate(-50%,-50%) scale(.8)" }, { opacity: 1, transform: "translate(-50%,-50%) scale(1)", offset: 0.3 }, { opacity: 1, offset: 0.8 }, { opacity: 0, transform: "translate(-50%,-50%) scale(1.1)" }], { duration: lead + dur * 0.3, fill: "forwards" });
  dial.querySelector(".inst-needle")!.animate([{ transform: "rotate(-120deg)" }, { transform: "rotate(-60deg)", offset: 0.3 }, { transform: "rotate(-75deg)", offset: 0.4 }, { transform: "rotate(95deg)" }], { duration: close + hold, easing: "ease-in-out", fill: "forwards" });
  setTimeout(() => ov.remove(), lead + dur * 0.6);
  return lead;
}

let audio: AudioContext | null = null;
function playSound(dir: "in" | "out", lead: number, dur: number) {
  try {
    audio ??= new AudioContext();
    const a = audio, now = a.currentTime;
    // Clockwork ticks while the dial turns.
    for (let i = 0; i < Math.round(lead / 120); i++) {
      const at = now + i * 0.12, o = a.createOscillator(), g = a.createGain();
      o.type = "square"; o.frequency.value = i % 2 ? 1800 : 2400;
      g.gain.setValueAtTime(0.0001, at); g.gain.exponentialRampToValueAtTime(0.08, at + 0.003); g.gain.exponentialRampToValueAtTime(0.0001, at + 0.03);
      o.connect(g).connect(a.destination); o.start(at); o.stop(at + 0.04);
    }
    // A low swell as the Veil arrives (or a falling one as it leaves).
    const at = now + lead / 1000, o = a.createOscillator(), o2 = a.createOscillator(), g = a.createGain();
    o.type = "sine"; o2.type = "triangle";
    o.frequency.setValueAtTime(dir === "in" ? 55 : 90, at); o.frequency.linearRampToValueAtTime(dir === "in" ? 82 : 45, at + dur / 1000);
    o2.frequency.setValueAtTime(dir === "in" ? 110.7 : 181, at); o2.frequency.linearRampToValueAtTime(dir === "in" ? 164 : 90.5, at + dur / 1000);
    g.gain.setValueAtTime(0.0001, at); g.gain.exponentialRampToValueAtTime(0.12, at + dur / 2000); g.gain.exponentialRampToValueAtTime(0.0001, at + dur / 1000 + 0.6);
    o.connect(g); o2.connect(g); g.connect(a.destination);
    o.start(at); o2.start(at); o.stop(at + dur / 1000 + 0.7); o2.stop(at + dur / 1000 + 0.7);
  } catch { /* sound is optional */ }
}
