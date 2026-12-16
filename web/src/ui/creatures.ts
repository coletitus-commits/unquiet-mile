// Creatures that live in the scene: SVG puppets with idle motion, blinking and expressions, green-screen
// video creatures keyed out in the browser, tap-to-talk, speech bubbles and optional murmured voices.
// Browser only, laid over a photo: this is a simulation, not AR.

import { svg, h } from "./dom";
import type { Json } from "../engine";

export type Mood = "neutral" | "pleased" | "delighted" | "cross" | "bored" | "anxious" | "scheming" | "wistful" | "smug" | "ominous" | "wary" | "fond";

export interface Placement { character?: string; puppet: string; x: number; y: number; h: number; video?: string; label?: string }

/** Brow angle, mouth shape and eye openness per mood. */
const FACE: Record<string, { brow: number; mouth: string; eye: number }> = {
  neutral: { brow: 0, mouth: "M-10 0 Q0 2 10 0", eye: 1 },
  pleased: { brow: -6, mouth: "M-11 -1 Q0 9 11 -1", eye: 0.85 },
  delighted: { brow: -12, mouth: "M-12 -2 Q0 14 12 -2 Z", eye: 1.1 },
  fond: { brow: -6, mouth: "M-11 -1 Q0 9 11 -1", eye: 0.8 },
  cross: { brow: 16, mouth: "M-10 4 Q0 -5 10 4", eye: 0.7 },
  wary: { brow: 10, mouth: "M-9 2 L9 1", eye: 0.8 },
  bored: { brow: 0, mouth: "M-10 1 L10 1", eye: 0.45 },
  anxious: { brow: -14, mouth: "M-9 3 Q-4 -2 0 3 Q4 -2 9 3", eye: 1.25 },
  scheming: { brow: 12, mouth: "M-11 0 Q4 6 11 -4", eye: 0.6 },
  wistful: { brow: -10, mouth: "M-8 2 Q0 0 8 2", eye: 0.7 },
  smug: { brow: 6, mouth: "M-10 1 Q6 6 11 -3", eye: 0.55 },
  ominous: { brow: 0, mouth: "", eye: 1 },
};

const PALETTE: Record<string, { body: string; dark: string; eye: string }> = {
  gargoyle: { body: "#8d8a80", dark: "#55534c", eye: "#f2e6b0" },
  drainpipe: { body: "#6f7a6a", dark: "#3f473c", eye: "#fff7d0" },
  cat: { body: "#1d1b1f", dark: "#000", eye: "#e9c93a" },
  tall: { body: "#0b0d10", dark: "#000", eye: "#dfe8ff" },
  figure: { body: "#24201c", dark: "#0e0c0a", eye: "#f4ead2" },
  lamppost: { body: "#2b3030", dark: "#151818", eye: "#ffd98a" },
};

/** An SVG puppet. viewBox is 100 wide by 140 tall; the feet sit at the bottom centre. */
export function puppet(kind: string, mood: Mood, talking: boolean): SVGElement {
  const pal = PALETTE[kind] ?? PALETTE.gargoyle;
  const face = FACE[mood] ?? FACE.neutral;
  const parts: Element[] = [];
  if (kind === "gargoyle") {
    parts.push(
      svg("path", { d: "M20 140 Q16 96 30 80 L70 80 Q84 96 80 140 Z", fill: pal.dark }),
      svg("path", { d: "M50 18 C24 18 16 40 18 60 C20 80 34 92 50 92 C66 92 80 80 82 60 C84 40 76 18 50 18 Z", fill: pal.body }),
      svg("path", { d: "M26 28 L14 4 L36 22 Z M74 28 L86 4 L64 22 Z", fill: pal.dark }),
      svg("path", { d: "M8 70 Q-6 50 10 36 Q12 56 24 66 Z M92 70 Q106 50 90 36 Q88 56 76 66 Z", fill: pal.dark, class: "wing" }));
  } else if (kind === "drainpipe") {
    parts.push(
      svg("rect", { x: 36, y: 90, width: 28, height: 50, fill: pal.dark }),
      svg("ellipse", { cx: 50, cy: 62, rx: 30, ry: 32, fill: pal.body }),
      svg("rect", { x: 40, y: 80, width: 20, height: 22, rx: 4, fill: pal.dark }));
  } else if (kind === "cat") {
    parts.push(
      svg("path", { d: "M22 140 Q14 100 32 88 L68 88 Q86 100 78 140 Z", fill: pal.body }),
      svg("path", { d: "M76 132 Q100 120 92 92", stroke: pal.body, "stroke-width": 7, fill: "none", "stroke-linecap": "round", class: "tail" }),
      svg("ellipse", { cx: 50, cy: 66, rx: 28, ry: 25, fill: pal.body }),
      svg("path", { d: "M26 52 L28 26 L42 44 Z M74 52 L72 26 L58 44 Z", fill: pal.body }));
  } else if (kind === "figure") {
    // A rival in a frock coat and top hat; the face sits under the brim.
    parts.push(
      svg("path", { d: "M26 140 L32 92 Q50 82 68 92 L74 140 Z", fill: pal.body }),
      svg("path", { d: "M44 92 L50 120 L56 92 Z", fill: "#d8d0c0" }),
      svg("ellipse", { cx: 50, cy: 62, rx: 20, ry: 24, fill: "#c9b9a3" }),
      svg("rect", { x: 26, y: 38, width: 48, height: 5, rx: 2, fill: pal.dark }),
      svg("rect", { x: 34, y: 6, width: 32, height: 34, rx: 2, fill: pal.dark, class: "hat" }));
  } else if (kind === "lamppost") {
    // A gas lamp with opinions: the lantern is the head.
    parts.push(
      svg("rect", { x: 46, y: 86, width: 8, height: 54, fill: pal.body }),
      svg("path", { d: "M36 140 L64 140 L58 128 L42 128 Z", fill: pal.dark }),
      svg("path", { d: "M28 40 L72 40 L66 90 L34 90 Z", fill: "rgba(255,210,120,0.28)", stroke: pal.body, "stroke-width": 4, class: "lamp-glow" }),
      svg("path", { d: "M24 40 L50 18 L76 40 Z", fill: pal.body }),
      svg("rect", { x: 47, y: 8, width: 6, height: 12, fill: pal.body }));
  } else if (kind === "tall") {
    parts.push(
      svg("path", { d: "M38 140 L42 30 Q50 0 58 30 L62 140 Z", fill: pal.body, opacity: 0.92 }),
      svg("path", { d: "M42 60 Q20 90 26 136 M58 60 Q80 90 74 136", stroke: pal.body, "stroke-width": 3, fill: "none", opacity: 0.85 }));
  }
  // Face: eyes (blinking), brows and mouth. The tall one has only two pale lights.
  const eyeY = kind === "tall" ? 24 : kind === "figure" ? 58 : kind === "lamppost" ? 58 : 56, eyeDX = kind === "tall" ? 4 : kind === "cat" ? 11 : kind === "figure" ? 8 : 13;
  const eyeR = kind === "tall" ? 1.6 : kind === "cat" ? 5.5 : kind === "figure" ? 2.6 : 5;
  const eyes = svg("g", { class: "eyes", style: `transform-origin:50px ${eyeY}px` },
    svg("ellipse", { cx: 50 - eyeDX, cy: eyeY, rx: eyeR, ry: eyeR * face.eye, fill: pal.eye, class: "eye" }),
    svg("ellipse", { cx: 50 + eyeDX, cy: eyeY, rx: eyeR, ry: eyeR * face.eye, fill: pal.eye, class: "eye" }));
  parts.push(eyes);
  if (kind === "cat") parts.push(svg("g", {}, svg("rect", { x: 50 - eyeDX - 1, y: eyeY - eyeR * face.eye, width: 2, height: eyeR * 2 * face.eye, fill: "#000" }), svg("rect", { x: 50 + eyeDX - 1, y: eyeY - eyeR * face.eye, width: 2, height: eyeR * 2 * face.eye, fill: "#000" })));
  if (kind !== "tall") {
    const by = eyeY - 10;
    parts.push(
      svg("path", { d: `M${50 - eyeDX - 8} ${by} L${50 - eyeDX + 8} ${by}`, stroke: pal.dark, "stroke-width": 3.5, "stroke-linecap": "round", transform: `rotate(${face.brow} ${50 - eyeDX} ${by})` }),
      svg("path", { d: `M${50 + eyeDX - 8} ${by} L${50 + eyeDX + 8} ${by}`, stroke: pal.dark, "stroke-width": 3.5, "stroke-linecap": "round", transform: `rotate(${-face.brow} ${50 + eyeDX} ${by})` }));
    const my = kind === "cat" ? 78 : kind === "drainpipe" ? 78 : kind === "figure" ? 74 : 76;
    if (face.mouth) parts.push(svg("g", { transform: `translate(50 ${my})` }, svg("path", { d: face.mouth, stroke: "#1a1815", "stroke-width": 2.5, fill: face.mouth.endsWith("Z") ? "#2a1a18" : "none", "stroke-linecap": "round", class: talking ? "mouth talking" : "mouth" })));
  }
  return svg("svg", { viewBox: "0 0 100 140", class: `puppet p-${kind} mood-${mood} ${talking ? "is-talking" : ""}`, "aria-hidden": "true" }, ...parts);
}

/** A green-screen video keyed to transparency on a canvas, frame by frame. */
export function keyedVideo(src: string, opts: { similarity: number; smooth: number } = { similarity: 0.42, smooth: 0.08 }): HTMLElement {
  const video = h("video", { src, muted: true, loop: true, playsinline: true, autoplay: true, crossorigin: "anonymous" }) as HTMLVideoElement;
  video.muted = true;
  const canvas = h("canvas", { class: "keyed" }) as HTMLCanvasElement;
  const ctx = canvas.getContext("2d", { willReadFrequently: true });
  const draw = () => {
    if (!canvas.isConnected && canvas.dataset.started) { video.pause(); return; }
    if (ctx && video.readyState >= 2 && video.videoWidth) {
      canvas.dataset.started = "1";
      if (canvas.width !== video.videoWidth) { canvas.width = video.videoWidth; canvas.height = video.videoHeight; }
      ctx.drawImage(video, 0, 0);
      const fr = ctx.getImageData(0, 0, canvas.width, canvas.height), d = fr.data;
      const { similarity: sim, smooth } = opts;
      for (let i = 0; i < d.length; i += 4) {
        const r = d[i] / 255, g = d[i + 1] / 255, b = d[i + 2] / 255;
        // Distance from pure green in chroma terms; close to green becomes transparent.
        const cb = -0.169 * r - 0.331 * g + 0.5 * b, cr = 0.5 * r - 0.419 * g - 0.081 * b;
        const dist = Math.hypot(cb - -0.331, cr - -0.419);
        const a = Math.min(1, Math.max(0, (dist - sim) / smooth));
        d[i + 3] = Math.round(a * 255);
        if (a < 1) d[i + 1] = Math.min(d[i + 1], Math.max(d[i], d[i + 2])); // remove green spill
      }
      ctx.putImageData(fr, 0, 0);
    }
    requestAnimationFrame(draw);
  };
  video.addEventListener("loadeddata", () => { void video.play().catch(() => {}); });
  requestAnimationFrame(draw);
  const wrap = h("div", { class: "keyed-wrap" }, canvas, video);
  return wrap;
}

/** Positions creatures over the photo's displayed rectangle. `onTap` gets the placement tapped. */
export function creatureLayer(
  wrap: HTMLElement, img: HTMLImageElement, placements: Placement[],
  st: { speaker?: string; moods: Record<string, Mood>; names: (c: string) => string; onTap: (p: Placement) => void },
) {
  const nodes = placements.map((p) => {
    const talking = !!p.character && st.speaker === p.character;
    const body = p.puppet === "video" && p.video ? keyedVideo(p.video) : puppet(p.puppet, (p.character && st.moods[p.character]) || "neutral", talking);
    const label = p.label ?? (p.character ? st.names(p.character) : "Creature");
    const b = h("button", { class: `creature-btn ${talking ? "speaking" : ""} c-${p.puppet}`, "aria-label": `Talk to ${label}`, title: label, onclick: () => st.onTap(p) }, body);
    wrap.append(b);
    return [p, b] as const;
  });
  const place = () => {
    const cw = wrap.clientWidth, ch = wrap.clientHeight, iw = img.naturalWidth || 4, ih = img.naturalHeight || 3;
    const sc = (wrap.closest(".cover") ? Math.max : Math.min)(cw / iw, ch / ih), dw = iw * sc, dh = ih * sc, ox = (cw - dw) / 2, oy = (ch - dh) / 2;
    for (const [p, b] of nodes) {
      const hh = p.h * dh, ww = p.puppet === "video" ? hh * 0.8 : hh * (100 / 140);
      b.style.cssText = `left:${ox + p.x * dw - ww / 2}px;top:${oy + p.y * dh - hh / 2}px;width:${ww}px;height:${hh}px`;
    }
  };
  if (img.complete) requestAnimationFrame(place); else img.addEventListener("load", place);
  new ResizeObserver(place).observe(wrap);
}

export function placementsOf(pr: Json): Placement[] {
  return Array.isArray(pr?.creatures) ? pr.creatures.filter((c: Json) => typeof c?.x === "number" && typeof c?.y === "number") : [];
}

// ------------------------------------------------------------------ voices

let ac: AudioContext | null = null;
const PITCH: Record<string, number> = { gargoyle: 140, drainpipe: 260, cat: 420, tall: 60 };
/** A murmur of soft syllables, one per couple of letters, pitched by creature. Optional. */
export function murmur(kind: string, text: string) {
  try {
    ac ??= new AudioContext();
    const a = ac, base = PITCH[kind] ?? 180, now = a.currentTime;
    const n = Math.min(40, Math.ceil(text.replace(/[^A-Za-z]/g, "").length / 2));
    for (let i = 0; i < n; i++) {
      const at = now + i * 0.07, o = a.createOscillator(), g = a.createGain();
      o.type = kind === "tall" ? "sine" : "triangle";
      o.frequency.value = base * (1 + ((text.charCodeAt(i * 2) || 0) % 7) / 14);
      g.gain.setValueAtTime(0.0001, at);
      g.gain.exponentialRampToValueAtTime(kind === "tall" ? 0.09 : 0.05, at + 0.01);
      g.gain.exponentialRampToValueAtTime(0.0001, at + 0.06);
      o.connect(g).connect(a.destination);
      o.start(at); o.stop(at + 0.07);
    }
  } catch { /* optional */ }
}
