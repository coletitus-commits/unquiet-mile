// Port of the Android CaseEngine (app/.../story/CaseEngine.kt) onto the normalised web state.
// Same condition language, same effects, same tick loop. Deviations are listed in contract/RULES.md.

import { canonicalJson } from "./canonical";
import type { Bundle, CaseDef } from "./packages";
import { sha256U32 } from "./sha256";
import { dayNumber, localDate } from "./time";
import { kitMetresToMm } from "./units";
import { GameError, type CaseState, type GameEvent, type GameState, type Json, type Scope } from "./types";

export interface Ctx {
  bundle: Bundle;
  s: GameState;
  events: GameEvent[];
  /** Cumulative distance walked inside the current action, so events can be ordered by it. */
  atMm?: number;
  /** Content scope the current step addresses. Defaults to the case. */
  scope?: Scope;
}

const INTENSITIES = ["gentle", "standard", "intense"];

export function addSorted(list: string[], id: string): boolean {
  if (list.includes(id)) return false;
  list.push(id);
  list.sort();
  return true;
}

function removeFrom(list: string[], id: string) {
  const i = list.indexOf(id);
  if (i >= 0) list.splice(i, 1);
}

function only(o: Json): [string, Json] | null {
  if (!o || typeof o !== "object" || Array.isArray(o)) return null;
  const k = Object.keys(o);
  return k.length === 1 ? [k[0], o[k[0]]] : null;
}

export function emit(ctx: Ctx, e: GameEvent) {
  if (ctx.atMm !== undefined) e.atMm = ctx.atMm;
  if (ctx.scope === "explore") e.scope = "explore";
  ctx.events.push(e);
}

export function newCaseState(caseId: string, s: GameState): CaseState {
  return {
    caseId, status: "active", startedAt: s.clock.now, startDate: localDate(s.clock.now, s.clock.zone),
    lifetimeAtStartMm: s.expedition.creditedLifetimeMm,
    flags: [], evidence: [], proven: [], claims: [], hypotheses: [], anomalies: [], chapters: [], beats: [],
    puzzlesSolved: [], pendingPuzzles: [], puzzleAttempts: {}, hintLevel: {}, dialoguesDone: [], pendingDialogues: [],
    appliedNodeEffects: [], dialogueProgress: {}, autoResolved: [], encounters: [], hotspots: [], visits: {},
    letters: [], journal: [], placeStates: {}, reveals: {}, relationships: {}, rivalStages: [], chanceRolls: {},
    commendations: [], reputation: 0, currency: 0, conclusionOpen: false, verdict: null,
  };
}

export function activeCase(ctx: Ctx, scope: Scope = ctx.scope ?? "case"): { def: CaseDef; cs: CaseState } | null {
  if (scope === "explore") {
    const ex = ctx.s.explore;
    const def = ex ? ctx.bundle.cases.get(ex.packId) : undefined;
    return ex && def ? { def, cs: ex.cs } : null;
  }
  const cs = ctx.s.case;
  if (!cs || cs.status !== "active") return null;
  const def = ctx.bundle.cases.get(cs.caseId);
  if (!def) return null;
  return { def, cs };
}

export function requireCase(ctx: Ctx): { def: CaseDef; cs: CaseState } {
  const c = activeCase(ctx);
  if (!c) throw new GameError(ctx.scope === "explore" ? "E_NOT_AVAILABLE" : ctx.s.case?.status === "closed" ? "E_CASE_CLOSED" : "E_NO_CASE");
  return c;
}

// ------------------------------------------------------------ derived values

export function todayMm(s: GameState): number {
  return s.expedition.creditedByDate[localDate(s.clock.now, s.clock.zone)] ?? 0;
}

export function weekMm(s: GameState): number {
  const today = dayNumber(localDate(s.clock.now, s.clock.zone));
  const dow = (new Date(today * 86_400_000).getUTCDay() + 6) % 7;
  let sum = 0;
  for (const [date, mm] of Object.entries(s.expedition.creditedByDate)) {
    const n = dayNumber(date);
    if (n >= today - dow && n <= today) sum += mm;
  }
  return sum;
}

export function caseMm(s: GameState, cs: CaseState): number {
  return Math.max(0, s.expedition.creditedLifetimeMm - cs.lifetimeAtStartMm);
}

export function caseDay(s: GameState, cs: CaseState): number {
  return dayNumber(localDate(s.clock.now, s.clock.zone)) - dayNumber(cs.startDate) + 1;
}

function totalVisits(cs: CaseState): number {
  return Object.values(cs.visits).reduce((a, v) => a + v.count, 0);
}

// ------------------------------------------------------------ conditions

export function cond(ctx: Ctx, def: CaseDef, cs: CaseState, c: Json): boolean {
  const kv = only(c);
  if (!kv) return false;
  const [k, v] = kv;
  const s = ctx.s;
  switch (k) {
    case "always": return true;
    case "all": return Array.isArray(v) && v.every((x) => cond(ctx, def, cs, x));
    case "any": return Array.isArray(v) && v.some((x) => cond(ctx, def, cs, x));
    case "not": return !cond(ctx, def, cs, v);
    case "flag": return cs.flags.includes(v);
    case "worldFlag": return s.world.worldFlags.includes(v);
    case "evidence": return cs.evidence.some((f) => f.id === v);
    case "proven": return cs.proven.includes(v);
    case "claimed": return cs.proven.includes(v) || cs.claims.some((cl) => cl.statement === v) || cs.anomalies.includes(v);
    case "beat": return cs.beats.includes(v);
    case "chapter": return cs.chapters.includes(v);
    case "puzzle": return cs.puzzlesSolved.includes(v);
    case "encounter": return cs.encounters.includes(v);
    case "distance": {
      const have = v?.scope === "today" ? todayMm(s) : v?.scope === "week" ? weekMm(s) : v?.scope === "lifetime" ? s.expedition.creditedLifetimeMm : caseMm(s, cs);
      return have >= kitMetresToMm(Number(v?.atLeastM ?? 0));
    }
    case "visits": {
      const n = cs.visits[v?.place]?.count ?? 0;
      return n >= (v?.atLeast ?? 0) && n <= (v?.atMost ?? Number.MAX_SAFE_INTEGER);
    }
    case "daysSinceVisit": {
      const last = cs.visits[v?.place]?.lastAt;
      if (!last) return false;
      const days = Math.floor((Date.parse(s.clock.now) - Date.parse(last)) / 86_400_000);
      return days >= (v?.atLeast ?? 0) && days <= (v?.atMost ?? Number.MAX_SAFE_INTEGER);
    }
    case "caseDay": {
      const d = caseDay(s, cs);
      return d >= (v?.atLeast ?? 1) && d <= (v?.atMost ?? Number.MAX_SAFE_INTEGER);
    }
    case "mode": return v === s.profile.gameplayMode;
    case "intensity": return INTENSITIES.indexOf(s.profile.intensity) >= INTENSITIES.indexOf(v?.atLeast ?? "gentle");
    case "caseCompleted": return s.world.completedCases.includes(v);
    case "relationship": {
      const ch = v?.character;
      if (!ch) return false;
      const n = (cs.relationships[ch] ?? 0) + (s.world.relationships[ch] ?? 0);
      return n >= (v?.atLeast ?? Number.MIN_SAFE_INTEGER) && n <= (v?.atMost ?? Number.MAX_SAFE_INTEGER);
    }
    case "daylight": return (v ?? true) === (s.location.daylight === true);
    case "chance": {
      // Deterministic, seeded, rolled once per (condition, total visit count) like Android's cache key.
      const key = `${canonicalJson(c)}@${totalVisits(cs)}`;
      if (!(key in cs.chanceRolls)) {
        const u = sha256U32(`${def.version}:${s.seed}:${key}`);
        cs.chanceRolls[key] = u / 0x1_0000_0000 < Number(v);
      }
      return cs.chanceRolls[key];
    }
    case "veil": return (ctx.s.veil?.state === "VEIL") === (v === true);
    // A lens only reveals while the Spectacles are lowered.
    case "lens": return ctx.s.veil?.state === "VEIL" && ctx.s.veil.lensId === v;
    default: return false;
  }
}

// ------------------------------------------------------------ effects

export function applyEffects(ctx: Ctx, def: CaseDef, cs: CaseState, effects: Json) {
  if (!Array.isArray(effects)) return;
  for (const e of effects) applyOne(ctx, def, cs, e);
}

function applyOne(ctx: Ctx, def: CaseDef, cs: CaseState, e: Json) {
  const kv = only(e);
  if (!kv) return;
  const [k, v] = kv;
  const now = ctx.s.clock.now;
  switch (k) {
    case "setFlag": addSorted(cs.flags, v); break;
    case "clearFlag": removeFrom(cs.flags, v); break;
    case "giveEvidence":
      if (def.evidence.has(v) && !cs.evidence.some((f) => f.id === v)) {
        cs.evidence.push({ id: v, at: now });
        emit(ctx, { type: "EVIDENCE_GRANTED", id: v });
      }
      break;
    case "assert": {
      const st = v?.statement, by = v?.by;
      if (!st || !by) return;
      if (!cs.claims.some((c) => c.statement === st && c.by === by)) {
        cs.claims.push({ statement: st, by, at: now });
        emit(ctx, { type: "CLAIM_RECORDED", statement: st, by });
      }
      break;
    }
    case "prove": if (addSorted(cs.proven, v)) emit(ctx, { type: "FACT_PROVEN", statement: v }); break;
    case "pinHypothesis": addSorted(cs.hypotheses, v); break;
    case "revealAnomaly": if (addSorted(cs.anomalies, v)) emit(ctx, { type: "ANOMALY_REVEALED", statement: v }); break;
    case "playLine": playLine(ctx, def, cs, v); break;
    case "sendLetter": sendLetter(ctx, def, cs, v); break;
    case "startDialogue": {
      const d = def.dialogues.get(v);
      // Exploration conversations can be had again; node effects still apply only once (memory, no farming).
      if (d && ctx.scope === "explore" && cs.dialoguesDone.includes(v) && !cs.pendingDialogues.includes(v)) removeFrom(cs.dialoguesDone, v);
      if (!d || cs.dialoguesDone.includes(v) || cs.pendingDialogues.includes(v)) return;
      if (ctx.s.profile.gameplayMode === "detective") {
        cs.pendingDialogues.push(v);
        emit(ctx, { type: "DIALOGUE_OFFERED", id: v });
      } else autoResolveDialogue(ctx, def, cs, v);
      break;
    }
    case "offerPuzzle": {
      const p = def.puzzles.get(v);
      if (!p || cs.puzzlesSolved.includes(v) || cs.pendingPuzzles.includes(v)) return;
      if (ctx.s.profile.gameplayMode === "detective") {
        cs.pendingPuzzles.push(v);
        emit(ctx, { type: "PUZZLE_OFFERED", id: v });
      } else autoResolvePuzzle(ctx, def, cs, v);
      break;
    }
    case "completeBeat": if (addSorted(cs.beats, v)) emit(ctx, { type: "BEAT_COMPLETED", id: v }); break;
    case "setPlaceState": if (v?.place && v?.state) cs.placeStates[v.place] = v.state; break;
    case "revealPlace": {
      const place = v?.place;
      if (!place) return;
      if (!cs.reveals[place]) emit(ctx, { type: "PLACE_REVEALED", place, method: v.method ?? "marker" });
      cs.reveals[place] = { place, method: v.method ?? "marker", searchRadiusM: Number.isInteger(v.searchRadiusM) ? v.searchRadiusM : null, at: now };
      break;
    }
    case "relationship": {
      const ch = v?.character;
      if (!ch) return;
      // Spec Q5: relationship values live in -3..+3.
      const world = ctx.s.world.relationships[ch] ?? 0;
      const next = Math.max(-3, Math.min(3, world + (cs.relationships[ch] ?? 0) + (Number(v.delta) || 0)));
      const before = world + (cs.relationships[ch] ?? 0);
      cs.relationships[ch] = next - world;
      if (next !== before) emit(ctx, { type: "REGARD_CHANGED", character: ch, delta: next - before, value: next });
      break;
    }
    case "reputation": cs.reputation += Number.isInteger(v) ? v : 0; break;
    case "currency": cs.currency += Number.isInteger(v) && v > 0 ? v : 0; break;
    case "commendation": addSorted(cs.commendations, v); break;
    case "openConclusion": openConclusion(ctx, def, cs); break;
  }
}

export function playLine(ctx: Ctx, def: CaseDef, cs: CaseState, id: string) {
  if (!def.lines.has(id)) return;
  cs.journal.push({ id, at: ctx.s.clock.now });
  emit(ctx, { type: "LINE_PLAYED", id });
}

export function sendLetter(ctx: Ctx, def: CaseDef, cs: CaseState, id: string) {
  const l = def.letters.get(id);
  if (!l || cs.letters.some((x) => x.id === id)) return;
  cs.letters.push({ id, at: ctx.s.clock.now });
  emit(ctx, { type: "LETTER_RECEIVED", id });
  applyEffects(ctx, def, cs, l.effects);
}

function openConclusion(ctx: Ctx, def: CaseDef, cs: CaseState) {
  if (cs.conclusionOpen) return;
  cs.conclusionOpen = true;
  emit(ctx, { type: "CONCLUSION_OPENED" });
  if (def.conclusion?.intro) playLine(ctx, def, cs, def.conclusion.intro);
}

// ------------------------------------------------------------ the loop

/** Fires everything whose conditions now hold, until nothing changes. Ordered by package order, like Android. */
export function tick(ctx: Ctx) {
  const prev = ctx.scope;
  for (const scope of ["case", "explore"] as const) {
    const c = activeCase(ctx, scope);
    if (!c) continue;
    ctx.scope = scope;
    tickScope(ctx, c.def, c.cs);
  }
  ctx.scope = prev;
}

function tickScope(ctx: Ctx, def: CaseDef, cs: CaseState) {
  for (let pass = 0; pass < 200; pass++) {
    let changed = false;
    for (const ch of def.chapters) {
      if (!cs.chapters.includes(ch.id) && cond(ctx, def, cs, ch.unlock)) {
        addSorted(cs.chapters, ch.id);
        emit(ctx, { type: "CHAPTER_OPENED", id: ch.id });
        changed = true;
      }
    }
    for (const b of def.beats) {
      if (cs.beats.includes(b.id) || !cs.chapters.includes(b.chapter)) continue;
      if (cond(ctx, def, cs, b.unlock)) {
        addSorted(cs.beats, b.id);
        emit(ctx, { type: "BEAT_COMPLETED", id: b.id });
        applyEffects(ctx, def, cs, b.effects);
        changed = true;
      }
    }
    for (const p of def.proofs) {
      if (!cs.proven.includes(p.statement) && cond(ctx, def, cs, p.when)) {
        addSorted(cs.proven, p.statement);
        emit(ctx, { type: "FACT_PROVEN", statement: p.statement });
        changed = true;
      }
    }
    for (const r of def.rivals) for (const stage of r.stages ?? []) {
      if (cs.rivalStages.includes(stage.id) || !cond(ctx, def, cs, stage.when)) continue;
      cs.rivalStages.push(stage.id);
      emit(ctx, { type: "RIVAL_STAGE", id: stage.id });
      if (stage.letter) sendLetter(ctx, def, cs, stage.letter);
      if (stage.line) playLine(ctx, def, cs, stage.line);
      changed = true;
    }
    const conc = def.conclusion;
    if (conc && !cs.conclusionOpen && conc.available && cond(ctx, def, cs, conc.available)) {
      openConclusion(ctx, def, cs);
      changed = true;
    }
    for (const l of def.ambientLines) {
      if (!cs.journal.some((j) => j.id === l.id) && cond(ctx, def, cs, l.when)) { playLine(ctx, def, cs, l.id); changed = true; }
    }
    if (!changed) return;
  }
}

// ------------------------------------------------------------ encounters

export function encounterOpen(cs: CaseState, en: Json): boolean {
  const once = en.once ?? true;
  return !(once && cs.encounters.includes(en.id));
}

export function encounterEligible(ctx: Ctx, def: CaseDef, cs: CaseState, en: Json): boolean {
  return encounterOpen(cs, en) && cond(ctx, def, cs, en.when);
}

export function recordVisit(ctx: Ctx, place: string) {
  const prev = ctx.scope;
  for (const scope of ["case", "explore"] as const) {
    const c = activeCase(ctx, scope);
    if (!c) continue;
    ctx.scope = scope;
    const v = c.cs.visits[place] ?? { count: 0, lastAt: null };
    v.count += 1;
    v.lastAt = ctx.s.clock.now;
    c.cs.visits[place] = v;
    emit(ctx, { type: "VISIT_RECORDED", place, count: v.count });
  }
  ctx.scope = prev;
}

export function completeEncounter(ctx: Ctx, def: CaseDef, cs: CaseState, id: string, via: "live" | "fallback" | "remote") {
  const en = def.encounters.get(id);
  if (!en) return;
  addSorted(cs.encounters, id);
  if (via === "remote") {
    if (en.remote?.line) playLine(ctx, def, cs, en.remote.line);
    if (en.remote?.letter) sendLetter(ctx, def, cs, en.remote.letter);
  } else {
    const pr = via === "fallback" && en.fallback ? en.fallback : en.presentation;
    if (pr?.line) playLine(ctx, def, cs, pr.line);
    if (pr?.letter) sendLetter(ctx, def, cs, pr.letter);
  }
  applyEffects(ctx, def, cs, en.onComplete);
  emit(ctx, { type: "ENCOUNTER_COMPLETED", id, via });
}

// ------------------------------------------------------------ dialogues and puzzles

export function autoResolveDialogue(ctx: Ctx, def: CaseDef, cs: CaseState, id: string) {
  const d = def.dialogues.get(id);
  if (!d) return;
  addSorted(cs.dialoguesDone, id);
  removeFrom(cs.pendingDialogues, id);
  addSorted(cs.autoResolved, id);
  delete cs.dialogueProgress[id];
  if (d.autoResolve?.recap) playLine(ctx, def, cs, d.autoResolve.recap);
  applyEffects(ctx, def, cs, d.autoResolve?.effects);
  emit(ctx, { type: "DIALOGUE_AUTO_RESOLVED", id });
}

export function autoResolvePuzzle(ctx: Ctx, def: CaseDef, cs: CaseState, id: string) {
  const p = def.puzzles.get(id);
  if (!p) return;
  addSorted(cs.puzzlesSolved, id);
  removeFrom(cs.pendingPuzzles, id);
  addSorted(cs.autoResolved, id);
  if (p.autoResolve?.recap) playLine(ctx, def, cs, p.autoResolve.recap);
  applyEffects(ctx, def, cs, p.autoResolve?.effects);
  emit(ctx, { type: "PUZZLE_AUTO_RESOLVED", id });
}

export function finishDialogue(ctx: Ctx, cs: CaseState, id: string) {
  addSorted(cs.dialoguesDone, id);
  removeFrom(cs.pendingDialogues, id);
  delete cs.dialogueProgress[id];
  emit(ctx, { type: "DIALOGUE_FINISHED", id });
}

/** Enters a dialogue node. Its effects apply only the first time it is ever entered (no farming). */
export function enterNode(ctx: Ctx, def: CaseDef, cs: CaseState, dialogueId: string, node: Json) {
  cs.journal.push({ id: node.line, at: ctx.s.clock.now });
  emit(ctx, { type: "DIALOGUE_NODE", dialogue: dialogueId, node: node.id });
  const key = `${dialogueId}/${node.id}`;
  if (addSorted(cs.appliedNodeEffects, key)) applyEffects(ctx, def, cs, node.effects);
  cs.dialogueProgress[dialogueId] = node.id;
}

export function visibleChoices(ctx: Ctx, def: CaseDef, cs: CaseState, dialogueId: string, node: Json): { id: string; index: number; choice: Json }[] {
  const out: { id: string; index: number; choice: Json }[] = [];
  (node.choices ?? []).forEach((ch: Json, i: number) => {
    if (ch.when === undefined || cond(ctx, def, cs, ch.when)) out.push({ id: `${dialogueId}/${node.id}/c${i + 1}`, index: i, choice: ch });
  });
  return out;
}

export function checkPuzzleAnswer(p: Json, answer: string): boolean {
  const expected = p.answer;
  const norm = (s: string) => s.toUpperCase().replace(/[^\p{L}\p{N}]/gu, "");
  switch (p.type) {
    case "number": {
      const want = typeof expected === "number" ? expected : Number(expected);
      const got = Number(answer.trim().replace(/,/g, ""));
      return Number.isFinite(want) && answer.trim() !== "" && Number.isFinite(got) && Math.abs(want - got) < 1e-6;
    }
    case "choice": return Number.isInteger(expected) && String(expected) === answer.trim();
    case "order": return Array.isArray(expected) && expected.join(",") === answer.replace(/\s/g, "");
    default: return norm(String(expected ?? "")) === norm(answer) && norm(answer) !== "";
  }
}

// ------------------------------------------------------------ the final theory

export function visibleAnswers(ctx: Ctx, def: CaseDef, cs: CaseState, q: Json): Json[] {
  return (q.answers ?? []).filter((a: Json) => a.visibleWhen === undefined || cond(ctx, def, cs, a.visibleWhen));
}

export function closeCase(ctx: Ctx, def: CaseDef, cs: CaseState) {
  const w = ctx.s.world;
  addSorted(w.completedCases, def.id);
  const ex = def.exports;
  if (ex) {
    for (const wf of ex.worldFlags ?? []) if (cond(ctx, def, cs, wf.when)) addSorted(w.worldFlags, wf.id);
    if (ex.relationships === true) {
      for (const [k, d] of Object.entries(cs.relationships)) {
        if (k.startsWith("c.")) w.relationships[k] = Math.max(-3, Math.min(3, (w.relationships[k] ?? 0) + d));
      }
    }
  }
  for (const ps of def.placeStates) if (ps.persist === true && cond(ctx, def, cs, ps.when)) w.persistentPlaceStates[ps.place] = ps.id;
  for (const f of cs.evidence) if (def.evidence.get(f.id)?.archival === true) addSorted(w.archive, `${def.id}/${f.id}`);
  w.reputation += cs.reputation;
  for (const cm of cs.commendations) addSorted(w.commendations, cm);
  cs.status = "closed";
  emit(ctx, { type: "WORLD_EFFECTS_COMMITTED", caseId: def.id });
}
