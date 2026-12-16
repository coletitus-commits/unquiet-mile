// Sandbox mechanics from increment 4: equipment and shop, turn-based confrontations, personal walking
// commitments and the rival league. All deterministic: no randomness, the virtual clock only.
// Data comes from sandbox.json (kit v1.1 draft). Rules that hold everywhere:
//   distance only, never speed; resting or retreating never costs anything; fictional currency only.

import { addSorted, emit, weekMm, type Ctx } from "./casework";
import { sha256Hex } from "./sha256";
import { dayNumber, localDate, weekKey as weekOf } from "./time";
import { GameError, type Json } from "./types";

export interface CombatTuning {
  resolve: number; strike: number; spellHit: number; spellMiss: number; disruptor: number;
  defendPct: number; lanternPct: number; banishAtPct: number; attackPct: number;
}
export const DEFAULT_TUNING: CombatTuning = {
  resolve: 12, strike: 2, spellHit: 4, spellMiss: 1, disruptor: 4, defendPct: 50, lanternPct: 50, banishAtPct: 34, attackPct: 100,
};
export const TUNING_LIMITS: Record<keyof CombatTuning, [number, number]> = {
  resolve: [1, 99], strike: [0, 20], spellHit: [0, 20], spellMiss: [0, 20], disruptor: [0, 20],
  defendPct: [0, 100], lanternPct: [0, 100], banishAtPct: [1, 100], attackPct: [0, 300],
};

export interface FightState {
  creatureId: string;
  integrity: number; maxIntegrity: number;
  resolve: number; maxResolve: number;
  turn: number;
  identified: boolean;
  defending: boolean;
  lanternLit: boolean;
  wardReady: boolean;
  disruptorCharges: number;
  /** How many of the creature's tells you have noticed (observe), in order. */
  tells?: number;
}

export interface LeagueLetter { rival: string; week: string; kind: "overtaken" | "specialty"; quip: number }

/** This week's accomplishments, counted for the combined league score. Reset each Monday. */
export interface WeekTally { week: string; invest: number; puzzles: number; supernatural: number }

const sb = (ctx: Ctx): Json => ctx.bundle.sandbox?.json ?? {};
export const items = (ctx: Ctx): Json[] => (Array.isArray(sb(ctx).items) ? sb(ctx).items : []);
export const spells = (ctx: Ctx): Json[] => (Array.isArray(sb(ctx).spells) ? sb(ctx).spells : []);
export const creatures = (ctx: Ctx): Json[] => (Array.isArray(sb(ctx).creatures) ? sb(ctx).creatures : []);
export const rivals = (ctx: Ctx): Json[] => (Array.isArray(sb(ctx).league?.rivals) ? sb(ctx).league.rivals : []);
const item = (ctx: Ctx, id: string) => items(ctx).find((i) => i.id === id);
const creature = (ctx: Ctx, id: string) => creatures(ctx).find((c) => c.id === id);

export function tuning(ctx: Ctx): CombatTuning {
  return { ...DEFAULT_TUNING, ...(sb(ctx).combat ?? {}), ...(ctx.s.tuning ?? {}) };
}

export function owned(ctx: Ctx): string[] {
  const starters = items(ctx).filter((i) => i.starter).map((i) => i.id);
  return [...new Set([...starters, ...(ctx.s.gear?.owned ?? [])])].sort();
}

function requireSandbox(ctx: Ctx) {
  if (!ctx.bundle.sandbox) throw new GameError("E_NOT_AVAILABLE", "sandbox only");
}
function requireStill(ctx: Ctx) {
  if (ctx.s.location.stationary !== true) throw new GameError("E_MOVING");
}
function requireSafe(ctx: Ctx) {
  requireStill(ctx);
  if (ctx.s.location.safe !== true) throw new GameError("E_UNSAFE");
}
function award(ctx: Ctx, rewardId: string, amount: number) {
  if (!addSorted(ctx.s.ledger.rewardIds, rewardId)) return;
  ctx.s.ledger.sovereigns += amount;
  emit(ctx, { type: "REWARD_POSTED", rewardId, amount });
}

// ------------------------------------------------------------------ equipment

export function buy(ctx: Ctx, itemId: string) {
  requireSandbox(ctx);
  requireStill(ctx);
  const it = item(ctx, itemId);
  if (!it) throw new GameError("E_UNKNOWN_ID", itemId);
  if (owned(ctx).includes(itemId)) throw new GameError("E_ALREADY_DONE", itemId);
  const price = Number(it.price) || 0;
  if (ctx.s.ledger.sovereigns < price) throw new GameError("E_NOT_AVAILABLE", "not enough sovereigns");
  ctx.s.ledger.sovereigns -= price;
  const g = ctx.s.gear ?? { owned: [] };
  addSorted(g.owned, itemId);
  ctx.s.gear = g;
  emit(ctx, { type: "ITEM_BOUGHT", item: itemId, price });
}

export function grant(ctx: Ctx, itemId: string) {
  requireSandbox(ctx);
  if (itemId === "all") { for (const i of items(ctx)) grant(ctx, i.id); return; }
  if (!item(ctx, itemId)) throw new GameError("E_UNKNOWN_ID", itemId);
  const g = ctx.s.gear ?? { owned: [] };
  if (addSorted(g.owned, itemId)) emit(ctx, { type: "ITEM_GRANTED", item: itemId });
  ctx.s.gear = g;
}

/** Compass outside a confrontation: nearest public place you are not already at. Private places never show. */
export function compass(ctx: Ctx) {
  requireSandbox(ctx);
  requireStill(ctx);
  if (!owned(ctx).includes("it.compass")) throw new GameError("E_NOT_AVAILABLE", "it.compass");
  const s = ctx.s, l = s.location;
  if (s.explore?.pending) {
    emit(ctx, { type: "COMPASS_READING", target: s.explore.pending.encounterId, kind: "anomaly", distanceM: 0, bearingDeg: null });
    return;
  }
  let best: { place: string; d: number; dx: number; dy: number } | null = null;
  for (const [place, b] of [...ctx.bundle.sim.bindings.entries()].sort((x, y) => (x[0] < y[0] ? -1 : 1))) {
    if (ctx.bundle.places.get(place)?.private || !b.allowedAccess || l.nearby.includes(place)) continue;
    const dx = b.xMm - l.xMm, dy = b.yMm - l.yMm, d = Math.hypot(dx, dy);
    if (!best || d < best.d) best = { place, d, dx, dy };
  }
  if (!best) { emit(ctx, { type: "COMPASS_READING", target: null, kind: "none", distanceM: null, bearingDeg: null }); return; }
  const bearing = Math.round(((Math.atan2(best.dx, best.dy) * 180) / Math.PI + 360) % 360);
  emit(ctx, { type: "COMPASS_READING", target: best.place, kind: "place", distanceM: Math.round(best.d / 10_000) * 10, bearingDeg: bearing });
}

// ------------------------------------------------------------------ confrontations

export function startFight(ctx: Ctx, creatureId: string, forced: boolean) {
  requireSandbox(ctx);
  requireSafe(ctx);
  if (ctx.s.scene || ctx.s.dialogue) throw new GameError("E_SCENE_OPEN");
  if (ctx.s.fight) throw new GameError("E_SCENE_OPEN", "confrontation");
  const c = creature(ctx, creatureId);
  if (!c) throw new GameError("E_UNKNOWN_ID", creatureId);
  const t = tuning(ctx), gear = owned(ctx);
  ctx.s.fight = {
    creatureId, integrity: c.integrity, maxIntegrity: c.integrity, resolve: t.resolve, maxResolve: t.resolve, turn: 0,
    identified: (ctx.s.bestiary ?? []).includes(creatureId), defending: false, lanternLit: false,
    wardReady: gear.includes("it.watch"), disruptorCharges: gear.includes("it.disruptor") ? 3 : 0,
  };
  emit(ctx, { type: "CONFRONTATION_STARTED", creature: creatureId, forced });
}

export type Move =
  | { kind: "strike" } | { kind: "defend" } | { kind: "identify" } | { kind: "cast"; spell: string }
  | { kind: "item"; item: string } | { kind: "banish" } | { kind: "retreat" }
  | { kind: "observe" } | { kind: "rite"; order: string[] } | { kind: "soothe"; offer: string };

/** Offerings for soothing a creature without fighting it. */
export function offerings(ctx: Ctx): Json[] { return Array.isArray(ctx.bundle.sandbox?.json.offerings) ? ctx.bundle.sandbox!.json.offerings : []; }
/** Sigils used in banishing rites. */
export function sigils(ctx: Ctx): Json[] { return Array.isArray(ctx.bundle.sandbox?.json.sigils) ? ctx.bundle.sandbox!.json.sigils : []; }

export function confront(ctx: Ctx, mv: Move) {
  const f = ctx.s.fight;
  if (!f) throw new GameError("E_INVALID_ACTION", "no confrontation");
  requireStill(ctx);
  const c = creature(ctx, f.creatureId)!;
  const t = tuning(ctx);
  const veil = ctx.s.veil?.state === "VEIL";
  f.defending = false;
  let creatureActs = true;
  switch (mv.kind) {
    case "retreat":
      emit(ctx, { type: "CONFRONTATION_ENDED", creature: f.creatureId, outcome: "retreated" });
      delete ctx.s.fight;
      return;
    case "strike": hit(ctx, f, t.strike, "strike"); break;
    case "defend": f.defending = true; emit(ctx, { type: "DEFENDING" }); break;
    case "identify": {
      // The Spectacles (in the Veil) or the codex show what a creature fears.
      if (!veil && !owned(ctx).includes("it.codex")) throw new GameError("E_NOT_AVAILABLE", "needs the Veil or the codex");
      if (f.identified) throw new GameError("E_ALREADY_DONE", "identified");
      f.identified = true;
      emit(ctx, { type: "WEAKNESS_FOUND", creature: f.creatureId, weakness: c.weakness });
      break;
    }
    case "cast": {
      if (!spells(ctx).some((s) => s.id === mv.spell)) throw new GameError("E_UNKNOWN_ID", mv.spell);
      const ok = mv.spell === c.weakness;
      hit(ctx, f, ok ? t.spellHit : t.spellMiss, ok ? "spell-weakness" : "spell");
      break;
    }
    case "item": {
      if (!owned(ctx).includes(mv.item)) throw new GameError("E_NOT_AVAILABLE", mv.item);
      if (mv.item === "it.disruptor") {
        if (f.disruptorCharges <= 0) throw new GameError("E_NOT_AVAILABLE", "no charges");
        f.disruptorCharges -= 1;
        hit(ctx, f, t.disruptor, "disruptor");
      } else if (mv.item === "it.lantern") {
        if (f.lanternLit) throw new GameError("E_ALREADY_DONE", "lantern");
        f.lanternLit = true;
        emit(ctx, { type: "LANTERN_LIT" });
      } else if (mv.item === "it.codex") {
        return confront(ctx, { kind: "identify" });
      } else throw new GameError("E_NOT_AVAILABLE", `${mv.item} has no use here`);
      break;
    }
    case "observe": {
      // Watching closely takes a turn, and shows the next thing it gives away. Nothing here rewards speed.
      const tells: Json[] = Array.isArray(c.tells) ? c.tells : [];
      const n = f.tells ?? 0;
      if (n >= tells.length) throw new GameError("E_ALREADY_DONE", "nothing more to notice");
      f.tells = n + 1;
      f.defending = true; // you watch from a careful distance, so its next blow lands as if you'd braced
      emit(ctx, { type: "TELL_NOTICED", creature: f.creatureId, index: n });
      break;
    }
    case "rite": {
      // Puzzle banishment: perform the creature's rite, sigils in the right order. Works at any integrity.
      const want: string[] = Array.isArray(c.rite?.order) ? c.rite.order : [];
      if (!want.length) throw new GameError("E_NOT_AVAILABLE", "this one has no rite");
      if (!Array.isArray(mv.order) || mv.order.some((x) => !sigils(ctx).some((g) => g.id === x))) throw new GameError("E_BAD_ARGUMENT", "sigils");
      if (mv.order.length === want.length && mv.order.every((x, i) => x === want[i])) {
        return endKindly(ctx, f, c, "banished", "rite");
      }
      emit(ctx, { type: "RITE_FAILED", creature: f.creatureId, correctPlaces: mv.order.filter((x, i) => x === want[i]).length });
      break;
    }
    case "soothe": {
      if (!offerings(ctx).some((o) => o.id === mv.offer)) throw new GameError("E_UNKNOWN_ID", mv.offer);
      if (c.soothe && mv.offer === c.soothe) return endKindly(ctx, f, c, "pacified", "soothe");
      emit(ctx, { type: "SOOTHE_REFUSED", creature: f.creatureId, offer: mv.offer });
      break;
    }
    case "banish": {
      const threshold = Math.ceil((f.maxIntegrity * t.banishAtPct) / 100);
      if (f.integrity > threshold) throw new GameError("E_NOT_AVAILABLE", `weaken it to ${threshold} first`);
      emit(ctx, { type: "CONFRONTATION_ENDED", creature: f.creatureId, outcome: "banished", turns: f.turn + 1 });
      const b = ctx.s.bestiary ?? [];
      addSorted(b, f.creatureId);
      ctx.s.bestiary = b;
      award(ctx, `banish:${f.creatureId}`, Number(c.reward) || 0);
      delete ctx.s.fight;
      return;
    }
    default: throw new GameError("E_BAD_ARGUMENT", "move");
  }
  f.turn += 1;
  if (creatureActs) creatureTurn(ctx, f, c, t);
}

/** Ends a confrontation by rite or by kindness. Same reward as banishing; the creature goes in the bestiary. */
function endKindly(ctx: Ctx, f: FightState, c: Json, outcome: "banished" | "pacified", via: string) {
  emit(ctx, { type: "CONFRONTATION_ENDED", creature: f.creatureId, outcome, via, turns: f.turn + 1 });
  const b = ctx.s.bestiary ?? [];
  addSorted(b, f.creatureId);
  ctx.s.bestiary = b;
  if (outcome === "pacified") { const p = ctx.s.befriended ?? []; addSorted(p, f.creatureId); ctx.s.befriended = p; }
  award(ctx, `banish:${f.creatureId}`, Number(c.reward) || 0);
  delete ctx.s.fight;
}

function hit(ctx: Ctx, f: FightState, dmg: number, how: string) {
  const d = Math.max(0, Math.min(f.integrity, Math.round(dmg)));
  f.integrity -= d;
  emit(ctx, { type: "CREATURE_HIT", by: how, damage: d, integrity: f.integrity });
}

function creatureTurn(ctx: Ctx, f: FightState, c: Json, t: CombatTuning) {
  if (f.integrity <= 0) { emit(ctx, { type: "CREATURE_FALTERS" }); return; }
  let dmg = (Number(c.attack) || 0) * (t.attackPct / 100);
  if (f.wardReady && dmg > 0) {
    f.wardReady = false;
    emit(ctx, { type: "WARD_ABSORBED" });
    return;
  }
  if (f.defending) dmg *= 1 - t.defendPct / 100;
  if (f.lanternLit) dmg *= 1 - t.lanternPct / 100;
  const d = Math.max(0, Math.round(dmg));
  f.resolve = Math.max(0, f.resolve - d);
  emit(ctx, { type: "CREATURE_STRUCK", damage: d, resolve: f.resolve });
  if (f.resolve === 0) {
    // Running out of resolve just ends it. Nothing is lost, and you can try again whenever you like.
    emit(ctx, { type: "CONFRONTATION_ENDED", creature: f.creatureId, outcome: "withdrew" });
    delete ctx.s.fight;
  }
}

/** Moving ends a confrontation the same way retreating does: no penalty. */
export function interruptOnMove(ctx: Ctx, reason: string) {
  if (ctx.s.veilLab) { emit(ctx, { type: "VL_LEFT", scene: ctx.s.veilLab.scene, reason }); delete ctx.s.veilLab; }
  if (!ctx.s.fight) return;
  emit(ctx, { type: "CONFRONTATION_ENDED", creature: ctx.s.fight.creatureId, outcome: "interrupted", reason });
  delete ctx.s.fight;
}

export function setTuning(ctx: Ctx, key: string, value: number | null) {
  requireSandbox(ctx);
  if (key === "reset") { delete ctx.s.tuning; emit(ctx, { type: "TUNING_SET", key, value: null }); return; }
  const lim = TUNING_LIMITS[key as keyof CombatTuning];
  if (!lim) throw new GameError("E_BAD_ARGUMENT", "tuning key");
  if (typeof value !== "number" || !Number.isInteger(value) || value < lim[0] || value > lim[1]) throw new GameError("E_BAD_ARGUMENT", `${key} ${lim[0]}..${lim[1]}`);
  ctx.s.tuning = { ...(ctx.s.tuning ?? {}), [key]: value };
  emit(ctx, { type: "TUNING_SET", key, value });
}

// ------------------------------------------------------------------ commitments

/** Monday of the current week in the player's zone, as a date string. */
export function weekKey(ctx: Ctx): string {
  return weekOf(localDate(ctx.s.clock.now, ctx.s.clock.zone));
}

export function setCommitment(ctx: Ctx, weeklyM: number | null) {
  requireSandbox(ctx);
  const cfg = sb(ctx).commitment ?? {};
  if (weeklyM === null) { delete ctx.s.commitment; emit(ctx, { type: "COMMITMENT_CLEARED" }); return; }
  const min = Number(cfg.minM ?? 500), max = Number(cfg.maxM ?? 100_000);
  if (!Number.isInteger(weeklyM) || weeklyM < min || weeklyM > max) throw new GameError("E_BAD_ARGUMENT", `metres ${min}..${max}`);
  ctx.s.commitment = { weeklyM, paidWeeks: ctx.s.commitment?.paidWeeks ?? [] };
  emit(ctx, { type: "COMMITMENT_SET", weeklyM });
  checkCommitment(ctx);
}

/** Meeting your own weekly figure pays a bonus once per week. Missing it costs nothing. */
export function checkCommitment(ctx: Ctx) {
  const c = ctx.s.commitment;
  if (!c) return;
  const wk = weekKey(ctx);
  if (c.paidWeeks.includes(wk)) return;
  if (weekMm(ctx.s) >= c.weeklyM * 1000) {
    addSorted(c.paidWeeks, wk);
    const bonus = Number(sb(ctx).commitment?.bonus ?? 25);
    ctx.s.ledger.sovereigns += bonus;
    emit(ctx, { type: "COMMITMENT_MET", week: wk, bonus });
  }
}

// ------------------------------------------------------------------ rival league

/** How far through the week we are, 0..1, on the virtual clock. */
function weekFrac(ctx: Ctx): number {
  const today = localDate(ctx.s.clock.now, ctx.s.clock.zone);
  const dow = dayNumber(today) - dayNumber(weekOf(today));
  const [hh, mm] = new Intl.DateTimeFormat("en-GB", { timeZone: ctx.s.clock.zone, hour: "2-digit", minute: "2-digit", hourCycle: "h23" })
    .format(new Date(ctx.s.clock.now)).split(":").map(Number);
  return Math.min(1, (dow + (hh * 60 + mm) / 1440) / 7);
}

/** A rival's distance so far this week: their weekly pace spread evenly over the week. Never speed-based. */
export function rivalWeekMm(ctx: Ctx, r: Json): number {
  return Math.floor(Number(r.weeklyM) * 1000 * weekFrac(ctx));
}

// Combined score, in tenths of a point out of 1000 (100.0). Weights: walking 35, investigation 30,
// intellectual challenges 25, supernatural discoveries 10. Each part is capped at its target, and walking
// is capped at your own weekly goal, so extra distance never helps and resting never costs anything.
export const SCORE_PARTS = ["walk", "invest", "puzzles", "supernatural"] as const;
export type ScorePart = (typeof SCORE_PARTS)[number];
export function leagueCfg(ctx: Ctx) {
  const lg = sb(ctx).league ?? {};
  const w = lg.weights ?? {}, tg = lg.targets ?? {};
  return {
    weights: { walk: Number(w.walk ?? 35), invest: Number(w.invest ?? 30), puzzles: Number(w.puzzles ?? 25), supernatural: Number(w.supernatural ?? 10) } as Record<ScorePart, number>,
    targets: { invest: Number(tg.invest ?? 12), puzzles: Number(tg.puzzles ?? 4), supernatural: Number(tg.supernatural ?? 5) },
    defaultGoalM: Number(lg.defaultGoalM ?? 5000),
  };
}
/** Your walking goal for the league: your own weekly commitment if you set one. */
export function walkGoalMm(ctx: Ctx): number { return (ctx.s.commitment?.weeklyM ?? leagueCfg(ctx).defaultGoalM) * 1000; }

function tally(ctx: Ctx): WeekTally {
  const wk = weekKey(ctx);
  const t = ctx.s.weekTally;
  return t && t.week === wk ? t : { week: wk, invest: 0, puzzles: 0, supernatural: 0 };
}

/** Fractions (0..1, capped) of each part for you this week. */
export function myParts(ctx: Ctx): Record<ScorePart, number> {
  const t = tally(ctx), cfg = leagueCfg(ctx);
  const cap = (v: number, of: number) => (of > 0 ? Math.min(1, v / of) : 0);
  return { walk: cap(weekMm(ctx.s), walkGoalMm(ctx)), invest: cap(t.invest, cfg.targets.invest), puzzles: cap(t.puzzles, cfg.targets.puzzles), supernatural: cap(t.supernatural, cfg.targets.supernatural) };
}
/** A rival's parts so far: their own end-of-week profile, spread evenly over the week. */
export function rivalParts(ctx: Ctx, r: Json): Record<ScorePart, number> {
  const f = weekFrac(ctx), p = r.profile ?? {};
  const g = (k: ScorePart) => Math.max(0, Math.min(1, Number(p[k] ?? 0.5))) * f;
  return { walk: g("walk"), invest: g("invest"), puzzles: g("puzzles"), supernatural: g("supernatural") };
}
export function scoreOf(ctx: Ctx, parts: Record<ScorePart, number>): number {
  const w = leagueCfg(ctx).weights;
  return SCORE_PARTS.reduce((a, k) => a + Math.floor(parts[k] * w[k] * 10), 0);
}

/** Counts this step's accomplishments for the weekly tally. Developer actions never count. */
export function tallyEvents(ctx: Ctx, actionType: string) {
  if (!ctx.bundle.sandbox || actionType.startsWith("DEV_")) return;
  const spont = new Set(ctx.bundle.sandbox.spontaneous);
  let inv = 0, puz = 0, sup = 0;
  for (const e of ctx.events) {
    if (e.type === "ENCOUNTER_COMPLETED") { if (spont.has(String(e.id))) sup++; else inv++; }
    else if (e.type === "HOTSPOT_TAPPED" || e.type === "EVIDENCE_GRANTED" || e.type === "DIALOGUE_FINISHED") inv++;
    else if (e.type === "PUZZLE_SOLVED") puz++;
    else if (e.type === "CONFRONTATION_ENDED" && e.via === "rite") { puz++; sup++; }
    else if (e.type === "VL_ACTIVATED") sup++;
    else if (e.type === "CONFRONTATION_ENDED" && (e.outcome === "banished" || e.outcome === "pacified")) sup++;
  }
  if (!(inv || puz || sup)) return;
  const t = tally(ctx);
  ctx.s.weekTally = { week: t.week, invest: t.invest + inv, puzzles: t.puzzles + puz, supernatural: t.supernatural + sup };
  checkLeague(ctx);
}

export function setLeague(ctx: Ctx, on: boolean) {
  requireSandbox(ctx);
  const lg = ctx.s.league ?? { on: false, letters: [], passed: [] };
  if (lg.on === on) throw new GameError("E_ALREADY_DONE");
  lg.on = on;
  ctx.s.league = lg;
  emit(ctx, { type: "LEAGUE_SET", on });
  if (on) checkLeague(ctx);
}

/** A humorous letter from each rival you pass on the combined score, once per rival per week, and another
 *  when you beat them at their specialty. Letters never ask you to walk more or faster. */
export function checkLeague(ctx: Ctx) {
  const lg = ctx.s.league;
  if (!lg?.on) return;
  const wk = weekKey(ctx), mineP = myParts(ctx), mine = scoreOf(ctx, mineP);
  const send = (r: Json, kind: "overtaken" | "specialty", key: string, list: unknown) => {
    addSorted(lg.passed, key);
    const quips: string[] = Array.isArray(list) ? list : [];
    const quip = quips.length ? parseInt(sha256Hex(key).slice(0, 8), 16) % quips.length : 0;
    lg.letters.push({ rival: r.id, week: wk, kind, quip });
    emit(ctx, { type: "RIVAL_LETTER", rival: r.id, kind, quip });
  };
  for (const r of rivals(ctx)) {
    const rp = rivalParts(ctx, r);
    const key = `${r.id}@${wk}`;
    if (!lg.passed.includes(key) && mine > 0 && mine > scoreOf(ctx, rp)) send(r, "overtaken", key, r.quips);
    const sp = r.specialty as ScorePart | undefined, skey = `${r.id}#${sp}@${wk}`;
    if (sp && SCORE_PARTS.includes(sp) && !lg.passed.includes(skey) && mineP[sp] > 0 && mineP[sp] > rp[sp]) send(r, "specialty", skey, r.specialtyQuips);
  }
}

/** Everything that should react to distance being credited. */
export function afterDistance(ctx: Ctx) {
  checkCommitment(ctx);
  checkLeague(ctx);
}

export function resetMechanic(ctx: Ctx, what: "gear" | "combat" | "commitment" | "league") {
  if (what === "gear") delete ctx.s.gear;
  if (what === "combat") { delete ctx.s.fight; delete ctx.s.tuning; delete ctx.s.bestiary; delete ctx.s.befriended; }
  if (what === "commitment") delete ctx.s.commitment;
  if (what === "league") { delete ctx.s.league; delete ctx.s.weekTally; }
}
