// Veil Lab (sandbox only): the Veil as a second reality you investigate, not a filter.
//
// A Veil Lab scene is a photo with objects laid over it. Each object can look different in the ordinary
// world and inside the Veil (or exist in only one of them), can need a particular lens to be seen, can
// need lantern light when the Veil is dark, can react to the light (retreat or approach), and can respond
// to an instrument (fork, magnifier, receiver, compass, watch, disruptor). Everything is deterministic:
// positions are integer thousandths of the photo (0..1000), and nothing depends on time or speed.
// The player must be stopped somewhere safe; moving ends the session (nothing is lost).

import { addSorted, emit, type Ctx } from "./casework";
import { GameError, type Json } from "./types";

export const VL_LENSES = ["penumbral", "spectral", "cipher", "residual", "aetheric", "chronoscopic"] as const;
export type VlLens = (typeof VL_LENSES)[number];
export const VL_INSTRUMENTS = ["it.lantern", "it.compass", "it.fork", "it.watch", "it.magnifier", "it.receiver", "it.disruptor"] as const;

export interface VeilLabState {
  scene: string;
  veil: boolean;
  lens: VlLens;
  lantern: boolean;
  aim: [number, number];
  /** Current positions of objects that have moved (approached or retreated). */
  pos: Record<string, [number, number]>;
  seen: string[];
  inspected: string[];
  activated: string[];
  /** Actions left during which the protective watch keeps hostile things back. */
  ward: number;
  /** What was visible after the last action, so newly revealed things can be announced. */
  visible: string[];
}

const cfg = (ctx: Ctx): Json => ctx.bundle.sandbox?.json.veilLab ?? {};
export const vlScenes = (ctx: Ctx): Json[] => (Array.isArray(cfg(ctx).scenes) ? cfg(ctx).scenes : []);
export const vlScene = (ctx: Ctx, id: string): Json | undefined => vlScenes(ctx).find((s) => s.id === id);
export const lightRadius = (ctx: Ctx): number => Number(cfg(ctx).lanternRadius ?? 200);

function lab(ctx: Ctx): VeilLabState {
  const v = ctx.s.veilLab;
  if (!v) throw new GameError("E_INVALID_ACTION", "not in the Veil Lab");
  return v;
}
function scene(ctx: Ctx, v: VeilLabState): Json { return vlScene(ctx, v.scene)!; }
function objects(ctx: Ctx, v: VeilLabState): Json[] { return Array.isArray(scene(ctx, v).objects) ? scene(ctx, v).objects : []; }

export function posOf(v: VeilLabState, o: Json): [number, number] { return v.pos[o.id] ?? [Number(o.x), Number(o.y)]; }
const dist = (a: [number, number], b: [number, number]) => Math.round(Math.hypot(a[0] - b[0], a[1] - b[1]));

/** The form an object takes in the reality you're looking at, or null if it isn't there at all. */
export function formOf(v: VeilLabState, o: Json): Json | null {
  if (o.hidden && !(o.revealedBy ?? []).some((r: string) => v.activated.includes(r))) return null;
  const f = v.veil ? o.veil : o.waking;
  return f ?? null;
}
export function isLit(ctx: Ctx, v: VeilLabState, o: Json): boolean {
  return v.veil && v.lantern && dist(v.aim, posOf(v, o)) <= lightRadius(ctx);
}

/** Why an object present in this reality can't be seen right now, or null if it can. */
export function hiddenReason(ctx: Ctx, v: VeilLabState, o: Json): string | null {
  const f = formOf(v, o);
  if (!f || f.kind === "none") return "absent";
  if (v.veil && o.lens && o.lens !== v.lens) return "lens";
  const dark = v.veil && scene(ctx, v).dark === true && o.inDark !== "visible";
  if (dark && !o.glow && !isLit(ctx, v, o)) return "dark";
  if (o.glow && isLit(ctx, v, o) && o.light === "retreat") return "fled";
  return null;
}
export function visibleIds(ctx: Ctx, v: VeilLabState): string[] {
  return objects(ctx, v).filter((o) => hiddenReason(ctx, v, o) === null).map((o) => o.id as string).sort();
}

function requireSafe(ctx: Ctx) {
  if (!ctx.bundle.sandbox) throw new GameError("E_NOT_AVAILABLE", "sandbox only");
  if (ctx.s.location.stationary !== true) throw new GameError("E_MOVING");
  if (ctx.s.location.safe !== true) throw new GameError("E_UNSAFE");
}

/** After every Veil Lab action: light reactions, then announce what came into or went out of view. */
function settle(ctx: Ctx, v: VeilLabState) {
  const R = lightRadius(ctx);
  for (const o of objects(ctx, v)) {
    if (!o.light || !formOf(v, o) || !v.veil || !v.lantern) continue;
    if (v.veil && o.lens && o.lens !== v.lens) continue;
    const p = posOf(v, o), d = dist(v.aim, p);
    if (d > R * 1.4) continue;
    if (o.light === "approach" && v.ward === 0 && d > 60) {
      // Drawn to the lantern: it closes a third of the gap each time you move the light near it.
      const np: [number, number] = [Math.round(p[0] + (v.aim[0] - p[0]) / 3), Math.round(p[1] + (v.aim[1] - p[1]) / 3)];
      v.pos[o.id] = np;
      emit(ctx, { type: "VL_REACTED", id: o.id, how: "approaches" });
    } else if (o.light === "retreat" && d <= R) {
      // Shies from the light: slips back into the dark on the far side.
      const dx = p[0] - v.aim[0], dy = p[1] - v.aim[1], len = Math.max(1, Math.hypot(dx, dy));
      const k = (R + 80) / len;
      const np: [number, number] = [clamp(Math.round(v.aim[0] + dx * k)), clamp(Math.round(v.aim[1] + dy * k))];
      v.pos[o.id] = np;
      emit(ctx, { type: "VL_REACTED", id: o.id, how: "retreats" });
    }
  }
  if (v.ward > 0) v.ward -= 1;
  const now = visibleIds(ctx, v);
  const appeared = now.filter((id) => !v.visible.includes(id));
  const vanished = v.visible.filter((id) => !now.includes(id));
  if (appeared.length) emit(ctx, { type: "VL_REVEALED", ids: appeared });
  if (vanished.length) emit(ctx, { type: "VL_CONCEALED", ids: vanished });
  for (const id of appeared) addSorted(v.seen, id);
  v.visible = now;
}
const clamp = (n: number) => Math.max(0, Math.min(1000, n));

export function vlEnter(ctx: Ctx, sceneId: string) {
  requireSafe(ctx);
  const sc = vlScene(ctx, sceneId);
  if (!sc) throw new GameError("E_UNKNOWN_ID", sceneId);
  if (ctx.s.scene || ctx.s.dialogue || ctx.s.fight) throw new GameError("E_SCENE_OPEN");
  ctx.s.veilLab = { scene: sceneId, veil: false, lens: "penumbral", lantern: false, aim: [500, 500], pos: {}, seen: [], inspected: [], activated: [], ward: 0, visible: [] };
  emit(ctx, { type: "VL_ENTERED", scene: sceneId });
  settle(ctx, ctx.s.veilLab);
}

export function vlLeave(ctx: Ctx, reason?: string) {
  if (!ctx.s.veilLab) { if (reason) return; throw new GameError("E_INVALID_ACTION", "not in the Veil Lab"); }
  emit(ctx, { type: "VL_LEFT", scene: ctx.s.veilLab.scene, ...(reason ? { reason } : {}) });
  delete ctx.s.veilLab;
}

export function vlVeil(ctx: Ctx, on: boolean) {
  const v = lab(ctx);
  if (v.veil === on) throw new GameError("E_ALREADY_DONE");
  v.veil = on;
  if (!on) v.lantern = false; // the lantern only matters in the Veil; it goes out when you lift the Spectacles
  emit(ctx, { type: "VL_VEIL", on, dark: on && scene(ctx, v).dark === true, sound: on ? scene(ctx, v).veilSound ?? null : null });
  settle(ctx, v);
}

export function vlLens(ctx: Ctx, lens: string) {
  const v = lab(ctx);
  if (!VL_LENSES.includes(lens as VlLens)) throw new GameError("E_BAD_ARGUMENT", `lens ${VL_LENSES.join("|")}`);
  if (v.lens === lens) throw new GameError("E_ALREADY_DONE");
  v.lens = lens as VlLens;
  emit(ctx, { type: "VL_LENS", lens });
  settle(ctx, v);
}

export function vlLantern(ctx: Ctx, on: boolean) {
  const v = lab(ctx);
  if (on && !v.veil) throw new GameError("E_NOT_AVAILABLE", "lower the Spectacles first");
  if (v.lantern === on) throw new GameError("E_ALREADY_DONE");
  v.lantern = on;
  emit(ctx, { type: "VL_LANTERN", on });
  settle(ctx, v);
}

export function vlAim(ctx: Ctx, x: number, y: number) {
  const v = lab(ctx);
  if (![x, y].every((n) => Number.isInteger(n) && n >= 0 && n <= 1000)) throw new GameError("E_BAD_ARGUMENT", "x y in 0..1000");
  v.aim = [x, y];
  emit(ctx, { type: "VL_AIM", x, y });
  settle(ctx, v);
}

function textFor(v: VeilLabState, o: Json, key: "text" | "small"): string | null {
  if (v.veil && o.lensText?.[v.lens] && key === "text") return o.lensText[v.lens];
  const f = formOf(v, o);
  return (f?.[key] ?? null) as string | null;
}

export function vlInspect(ctx: Ctx, id: string) {
  const v = lab(ctx);
  const o = objects(ctx, v).find((x) => x.id === id);
  if (!o) throw new GameError("E_UNKNOWN_ID", id);
  if (hiddenReason(ctx, v, o) !== null) throw new GameError("E_NOT_AVAILABLE", "you can't see that from here");
  addSorted(v.inspected, `${id}@${v.veil ? v.lens : "waking"}`);
  emit(ctx, { type: "VL_INSPECTED", id, lens: v.veil ? v.lens : null, text: textFor(v, o, "text") ?? "Nothing unusual." });
  settle(ctx, v);
}

export function vlUse(ctx: Ctx, instrument: string, id?: string) {
  const v = lab(ctx);
  if (!VL_INSTRUMENTS.includes(instrument as (typeof VL_INSTRUMENTS)[number])) throw new GameError("E_UNKNOWN_ID", instrument);
  if (instrument === "it.lantern") return vlLantern(ctx, !v.lantern);
  const all = objects(ctx, v);
  if (instrument === "it.compass") {
    // Points from the centre of your view to the nearest disturbance in the Veil you haven't seen yet.
    const c: [number, number] = [500, 500];
    const cands = all.filter((o) => o.veil && o.veil.kind !== "none" && !v.seen.includes(o.id) && formOf({ ...v, veil: true }, o))
      .map((o) => ({ o, d: dist(c, posOf(v, o)) })).sort((a, b) => a.d - b.d || (a.o.id < b.o.id ? -1 : 1));
    const t = cands[0];
    if (!t) { emit(ctx, { type: "VL_COMPASS", target: null }); settle(ctx, v); return; }
    const p = posOf(v, t.o);
    const bearing = Math.round(((Math.atan2(p[0] - 500, 500 - p[1]) * 180) / Math.PI + 360) % 360);
    emit(ctx, { type: "VL_COMPASS", target: t.o.id, bearing, strength: t.d < 200 ? "strong" : t.d < 400 ? "steady" : "faint", lens: t.o.lens ?? null });
    settle(ctx, v);
    return;
  }
  if (instrument === "it.watch") {
    v.ward = 3;
    for (const o of all) if (o.light === "approach" && v.pos[o.id]) delete v.pos[o.id];
    emit(ctx, { type: "VL_WARDED", turns: 3 });
    settle(ctx, v);
    return;
  }
  if (!id && instrument === "it.receiver") {
    // Listening without a target: whatever is nearest to where you point, within earshot.
    const near = all.filter((x) => x.audio && formOf(v, x) && dist(v.aim, posOf(v, x)) <= lightRadius(ctx) * 1.5)
      .sort((a, b) => dist(v.aim, posOf(v, a)) - dist(v.aim, posOf(v, b)) || (a.id < b.id ? -1 : 1))[0];
    emit(ctx, { type: "VL_HEARD", id: near?.id ?? null, text: near ? near.audio : null });
    settle(ctx, v);
    return;
  }
  if (!id) throw new GameError("E_BAD_ARGUMENT", "which object?");
  const o = all.find((x) => x.id === id);
  if (!o) throw new GameError("E_UNKNOWN_ID", id);
  if (instrument === "it.receiver") {
    // Hears what can't be seen: anything present in this reality near where you hold the light (or the centre).
    if (!formOf(v, o)) throw new GameError("E_NOT_AVAILABLE", "nothing there in this reality");
    if (dist(v.aim, posOf(v, o)) > lightRadius(ctx) * 1.5) throw new GameError("E_NOT_AVAILABLE", "too far from where you're pointing");
    if (!o.audio) { emit(ctx, { type: "VL_HEARD", id, text: null }); settle(ctx, v); return; }
    emit(ctx, { type: "VL_HEARD", id, text: o.audio });
    settle(ctx, v);
    return;
  }
  if (hiddenReason(ctx, v, o) !== null) throw new GameError("E_NOT_AVAILABLE", "you can't see that from here");
  if (instrument === "it.magnifier") {
    const small = textFor(v, o, "small");
    emit(ctx, { type: "VL_MAGNIFIED", id, text: small ?? "Nothing smaller to see." });
    settle(ctx, v);
    return;
  }
  if (instrument === "it.disruptor") {
    if (!o.creature) throw new GameError("E_NOT_AVAILABLE", "only works on creatures");
    delete v.pos[o.id];
    emit(ctx, { type: "VL_REPELLED", id });
    settle(ctx, v);
    return;
  }
  // Resonance fork (and anything else an object asks for): activates it.
  if (o.needs !== instrument) { emit(ctx, { type: "VL_NO_EFFECT", id, instrument }); settle(ctx, v); return; }
  if (!addSorted(v.activated, id)) throw new GameError("E_ALREADY_DONE");
  emit(ctx, { type: "VL_ACTIVATED", id, instrument, text: o.useText ?? null });
  settle(ctx, v);
}
