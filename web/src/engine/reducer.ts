// action -> validate guards -> atomic reducer -> state + events (spec Q1 engine pattern).
// The reducer mutates a draft copy; Game discards the draft if anything throws.

import {
  activeCase, addSorted, applyEffects, autoResolveDialogue, autoResolvePuzzle, checkPuzzleAnswer, closeCase, completeEncounter,
  cond, encounterEligible, enterNode, finishDialogue, newCaseState, playLine, requireCase, tick, visibleAnswers,
  visibleChoices, type Ctx,
} from "./casework";
import { MAX_WALK_M, fixUsable, positionOnRoute, teleportTo, updateProximity, walkAlongRoute } from "./sim";
import { emit } from "./casework";
import { isValidZone, secondsBetween } from "./time";
import { metresToMm } from "./units";
import { isSpontaneous, newExploreState } from "./exploration";
import { vlAim, vlEnter, vlInspect, vlLantern, vlLeave, vlLens, vlUse, vlVeil } from "./veillab";
import { afterDistance, buy, compass, confront, grant, interruptOnMove, resetMechanic, setCommitment, setLeague, setTuning, startFight } from "./mechanics";
import { FUNCTIONAL_LENSES, GameError, LENSES, type Action, type Json, type Scope } from "./types";

export const CASE_CLOSE_AWARD = 50;
export const OPTIONAL_ENCOUNTER_AWARD = 20;
const MAX_ADVANCE_S = 400 * 86_400;

function award(ctx: Ctx, rewardId: string, amount: number) {
  if (!addSorted(ctx.s.ledger.rewardIds, rewardId)) return;
  ctx.s.ledger.sovereigns += amount;
  emit(ctx, { type: "REWARD_POSTED", rewardId, amount });
}

function finite(n: unknown, min: number, max: number, what: string): number {
  if (typeof n !== "number" || !Number.isFinite(n) || n < min || n > max) throw new GameError("E_BAD_ARGUMENT", what);
  return n;
}

function requireStationary(ctx: Ctx) {
  if (ctx.s.location.stationary !== true) throw new GameError("E_MOVING");
}

function requireSafeStop(ctx: Ctx) {
  requireStationary(ctx);
  if (ctx.s.location.safe !== true) throw new GameError("E_UNSAFE");
}

function noModal(ctx: Ctx) {
  if (ctx.s.scene) throw new GameError("E_SCENE_OPEN");
}

/** A place nobody may visit in person: private, not allowed, unreviewed or unbound. */
export function placeRestricted(ctx: Ctx, place: string): boolean {
  const p = ctx.bundle.places.get(place);
  const b = ctx.bundle.sim.bindings.get(place);
  return !p || p.private === true || !b || !b.allowedAccess || !b.reviewed;
}

function useScope(ctx: Ctx, scope: Scope | undefined) {
  if (scope !== undefined && scope !== "case" && scope !== "explore") throw new GameError("E_BAD_ARGUMENT", "scope");
  ctx.scope = scope ?? (activeCase(ctx, "case") || !ctx.s.explore ? "case" : "explore");
}

export function sceneHotspots(ctx: Ctx): Json[] {
  const sc = ctx.s.scene;
  const c = sc ? activeCase(ctx, sc.scope ?? "case") : null;
  if (!c || !sc) return [];
  const en = c.def.encounters.get(sc.encounterId);
  const pr = sc.via === "fallback" && en?.fallback ? en.fallback : en?.presentation;
  return Array.isArray(pr?.hotspots) ? pr.hotspots : [];
}

export function reduce(ctx: Ctx, a: Action) {
  reduceInner(ctx, a);
  // Fictional currency earned in free exploration is paid at once (no case to stage it in).
  const ex = ctx.s.explore;
  if (ex && ex.cs.currency > 0) {
    ctx.s.ledger.sovereigns += ex.cs.currency;
    emit({ ...ctx, scope: "explore" }, { type: "SOVEREIGNS_AWARDED", amount: ex.cs.currency, source: "exploration" });
    ex.cs.currency = 0;
  }
  ctx.scope = undefined;
}

function reduceInner(ctx: Ctx, a: Action) {
  const s = ctx.s;
  switch (a.type) {
    // ------------------------------------------------------------ movement and sensors
    case "ROUTE": {
      const r = ctx.bundle.sim.routes.get(a.routeId);
      if (!r) throw new GameError("E_UNKNOWN_ID", a.routeId);
      const p = positionOnRoute(ctx, r.id, 0);
      teleportTo(ctx, p.xMm, p.yMm, r.id, 0);
      return;
    }
    case "WALK": {
      const m = finite(a.meters, 0.001, MAX_WALK_M, "meters");
      interruptOnMove(ctx, "moving");
      walkAlongRoute(ctx, metresToMm(m));
      afterDistance(ctx);
      return;
    }
    case "WALK_TO": {
      const l = s.location;
      if (!l.routeId || l.routeOffsetMm === null) throw new GameError("E_OFF_ROUTE");
      const r = ctx.bundle.sim.routes.get(l.routeId)!;
      const i = r.points.indexOf(a.waypointId);
      if (i < 0) throw new GameError(ctx.bundle.sim.waypoints.has(a.waypointId) ? "E_OFF_ROUTE" : "E_UNKNOWN_ID", a.waypointId);
      const delta = r.offsetsMm[i] - l.routeOffsetMm;
      if (delta === 0) throw new GameError("E_INVALID_ACTION", "already there");
      interruptOnMove(ctx, "moving");
      walkAlongRoute(ctx, delta);
      afterDistance(ctx);
      return;
    }
    case "TELEPORT": {
      const w = ctx.bundle.sim.waypoints.get(a.waypointId);
      if (!w) throw new GameError("E_UNKNOWN_ID", a.waypointId);
      let routeId: string | null = null, offset: number | null = null;
      const cur = s.location.routeId ? ctx.bundle.sim.routes.get(s.location.routeId) : undefined;
      const candidates = [...(cur ? [cur] : []), ...[...ctx.bundle.sim.routes.values()].sort((x, y) => (x.id < y.id ? -1 : 1))];
      for (const r of candidates) {
        const i = r.points.indexOf(a.waypointId);
        if (i >= 0) { routeId = r.id; offset = r.offsetsMm[i]; break; }
      }
      teleportTo(ctx, w.xMm, w.yMm, routeId, offset);
      return;
    }
    case "TELEPORT_XY": {
      const x = finite(a.xM, -1_000_000, 1_000_000, "x"), y = finite(a.yM, -1_000_000, 1_000_000, "y");
      teleportTo(ctx, metresToMm(x), metresToMm(y), null, null);
      return;
    }
    case "FIX": {
      const l = s.location;
      if (a.accuracyM !== undefined) l.accuracyM = finite(a.accuracyM, 0, 10_000, "accuracy");
      if (a.headingDeg !== undefined) l.headingDeg = finite(a.headingDeg, 0, 360, "heading");
      if (a.stale) l.fixAt = l.fixAt ? new Date(Date.parse(s.clock.now) - 120_000).toISOString() : null;
      if (a.lost) l.trackingLost = true;
      if (a.denied) l.permissionDenied = true;
      if (a.restore) { l.trackingLost = false; l.permissionDenied = false; l.fixAt = s.clock.now; }
      updateProximity(ctx);
      ctx.events.push({ type: "FIX_SET", usable: fixUsable(s) });
      return;
    }
    case "ACTIVITY": {
      if (!["walk", "run", "hike", "vehicle", "standing", "drift", "unavailable"].includes(a.activity)) throw new GameError("E_BAD_ARGUMENT", "activity");
      s.location.activity = a.activity;
      return;
    }
    case "SAFETY": {
      if (!["stationary", "safe", "daylight"].includes(a.key)) throw new GameError("E_BAD_ARGUMENT", "key");
      s.location[a.key] = a.value;
      if (a.key === "stationary" && a.value !== true && s.scene) {
        ctx.events.push({ type: "SCENE_SUSPENDED", encounterId: s.scene.encounterId, reason: "moving" });
        s.scene = null;
      }
      if (a.value !== true && a.key === "stationary") interruptOnMove(ctx, "moving");
      if (a.value !== true && (a.key === "stationary" || a.key === "safe") && s.veil?.state === "VEIL") {
        s.veil.state = "WAKING";
        ctx.events.push({ type: "VEIL_EXITED", lens: s.veil.lensId, reason: a.key === "stationary" ? "moving" : "unsafe" });
      }
      if (a.key === "safe" && a.value !== true && s.scene) {
        ctx.events.push({ type: "SCENE_SUSPENDED", encounterId: s.scene.encounterId, reason: "unsafe" });
        s.scene = null;
      }
      tick(ctx);
      return;
    }

    // ------------------------------------------------------------ profile and clock
    case "MODE": {
      if (a.mode !== "detective" && a.mode !== "expedition") throw new GameError("E_BAD_ARGUMENT", "mode");
      s.profile.gameplayMode = a.mode;
      const c = activeCase(ctx);
      if (c && a.mode === "expedition") {
        // Expedition resolves anything waiting, with recaps, never fabricating an independent deduction.
        s.dialogue = null;
        for (const id of [...c.cs.pendingDialogues].sort()) autoResolveDialogue(ctx, c.def, c.cs, id);
        for (const id of [...c.cs.pendingPuzzles].sort()) autoResolvePuzzle(ctx, c.def, c.cs, id);
      }
      tick(ctx);
      return;
    }
    case "INTENSITY": {
      if (!["gentle", "standard", "intense"].includes(a.intensity)) throw new GameError("E_BAD_ARGUMENT", "intensity");
      s.profile.intensity = a.intensity;
      tick(ctx);
      return;
    }
    case "ADVANCE": {
      const sec = finite(a.seconds, 1, MAX_ADVANCE_S, "seconds");
      if (!Number.isInteger(sec)) throw new GameError("E_BAD_ARGUMENT", "seconds");
      s.clock.now = new Date(Date.parse(s.clock.now) + sec * 1000).toISOString();
      ctx.events.push({ type: "CLOCK_SET", now: s.clock.now });
      tick(ctx);
      return;
    }
    case "TIME": {
      const t = Date.parse(a.iso);
      if (!Number.isFinite(t) || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?Z$/.test(a.iso)) throw new GameError("E_BAD_ARGUMENT", "iso");
      const iso = new Date(t).toISOString();
      if (secondsBetween(s.clock.now, iso) < 0) throw new GameError("E_BAD_ARGUMENT", "time cannot go backwards");
      s.clock.now = iso;
      ctx.events.push({ type: "CLOCK_SET", now: iso });
      tick(ctx);
      return;
    }

    // ------------------------------------------------------------ case lifecycle
    case "START_CASE": {
      const def = ctx.bundle.cases.get(a.caseId);
      if (!def) throw new GameError("E_UNKNOWN_ID", a.caseId);
      if (def.cover.kind === "exploration") throw new GameError("E_INVALID_ACTION", "exploration pack");
      if (s.case && s.case.status === "active") throw new GameError("E_CASE_ACTIVE", s.case.caseId);
      if (s.world.completedCases.includes(def.id)) throw new GameError("E_CASE_COMPLETED", def.id);
      for (const req of def.cover.requires ?? []) if (!s.world.completedCases.includes(req)) throw new GameError("E_REQUIRES_CASE", req);
      if (s.case && s.case.status === "closed") s.world.closedCases[s.case.caseId] = s.case;
      s.case = newCaseState(def.id, s);
      s.scene = null;
      s.dialogue = null;
      ctx.events.push({ type: "CASE_STARTED", caseId: def.id });
      updateProximity(ctx);
      tick(ctx);
      return;
    }
    case "ABANDON_CASE": {
      if (!a.confirm) throw new GameError("E_CONFIRM_REQUIRED");
      const { def } = requireCase(ctx);
      // Staged case effects are discarded. World state, distance credit and earned sovereigns are untouched.
      s.case = null;
      s.scene = null;
      s.dialogue = null;
      ctx.events.push({ type: "CASE_ABANDONED", caseId: def.id });
      return;
    }

    // ------------------------------------------------------------ encounters and scenes
    case "OPEN_ENCOUNTER": {
      useScope(ctx, a.scope);
      const { def, cs } = requireCase(ctx);
      noModal(ctx);
      if (s.dialogue) throw new GameError("E_SCENE_OPEN", "dialogue");
      const en = def.encounters.get(a.encounterId);
      if (!en) throw new GameError("E_UNKNOWN_ID", a.encounterId);
      if (ctx.scope === "explore" && !s.explore!.on) throw new GameError("E_NOT_AVAILABLE", "exploration off");
      if (ctx.scope === "explore" && isSpontaneous(ctx, en.id)) {
        // A spontaneous anomaly surfaces where you are: it needs a safe stop, never a particular place.
        if (s.explore!.pending?.encounterId !== en.id) throw new GameError("E_NOT_AVAILABLE", en.id);
        if (a.via === "remote") throw new GameError("E_NO_FALLBACK", en.id);
        requireSafeStop(ctx);
        s.scene = { encounterId: en.id, via: a.via, scope: "explore" };
        emit(ctx, { type: "SCENE_OPENED", encounterId: en.id, via: a.via });
        const pr0 = a.via === "fallback" && en.fallback ? en.fallback : en.presentation;
        if ((!Array.isArray(pr0?.hotspots) || pr0.hotspots.length === 0) && (pr0?.type === "letter" || pr0?.type === "audio")) {
          s.scene = null;
          completeEncounterWithRewards(ctx, en.id, a.via);
        }
        tick(ctx);
        return;
      }
      if (!encounterEligible(ctx, def, cs, en)) throw new GameError(cs.encounters.includes(en.id) ? "E_ALREADY_DONE" : "E_NOT_AVAILABLE", en.id);
      const place: string = en.place;
      const restricted = placeRestricted(ctx, place);
      const daylightBlocked = ctx.bundle.places.get(place)?.daylightOnly === true && s.location.daylight !== true;
      if (a.via === "live") {
        if (restricted) throw new GameError("E_PLACE_RESTRICTED", place);
        if (!s.location.nearby.includes(place)) throw new GameError("E_NOT_NEARBY", place);
        if (!fixUsable(s)) throw new GameError("E_POOR_FIX");
        requireSafeStop(ctx);
        if (daylightBlocked) throw new GameError("E_NOT_DAYLIGHT", place);
      } else if (a.via === "fallback") {
        if (!en.fallback) throw new GameError("E_NO_FALLBACK", en.id);
        requireSafeStop(ctx);
        // The illustrated alternative needs no extra distance or time when the place itself can't be used.
        if (!s.location.nearby.includes(place) && !restricted && !daylightBlocked) throw new GameError("E_NOT_NEARBY", place);
      } else if (a.via === "remote") {
        if (!en.remote) throw new GameError("E_NO_FALLBACK", en.id);
        requireStationary(ctx);
        if (!cond(ctx, def, cs, en.remote.when)) throw new GameError("E_DISTANCE_LOCKED", en.id);
        completeEncounterWithRewards(ctx, en.id, "remote");
        tick(ctx);
        return;
      } else throw new GameError("E_BAD_ARGUMENT", "via");
      s.scene = ctx.scope === "explore" ? { encounterId: en.id, via: a.via, scope: "explore" } : { encounterId: en.id, via: a.via };
      emit(ctx, { type: "SCENE_OPENED", encounterId: en.id, via: a.via });
      const pr = a.via === "fallback" ? en.fallback : en.presentation;
      // Scenes with nothing to tap and no line resolve immediately on opening (letters, audio).
      if (!Array.isArray(pr?.hotspots) || pr.hotspots.length === 0) {
        if (pr?.type === "letter" || pr?.type === "audio") {
          s.scene = null;
          completeEncounterWithRewards(ctx, en.id, a.via);
        }
      }
      tick(ctx);
      return;
    }
    case "HOTSPOT": {
      const sc = s.scene;
      if (!sc) throw new GameError("E_INVALID_ACTION", "no scene");
      ctx.scope = sc.scope ?? "case";
      const { def, cs } = requireCase(ctx);
      requireStationary(ctx);
      const hs = sceneHotspots(ctx);
      const i = Number.isInteger(a.index) ? a.index - 1 : -1;
      const h = hs[i];
      if (!h) throw new GameError("E_UNKNOWN_ID", `hotspot ${a.index}`);
      if (h.when !== undefined && !cond(ctx, def, cs, h.when)) throw new GameError("E_NOT_AVAILABLE", `hotspot ${a.index}`);
      const ex = s.explore;
      const instance = ctx.scope === "explore" && ex ? (ex.completions[sc.encounterId] ?? 0) : 0;
      // Repeatable exploration encounters get fresh hotspots each time; rewards still pay once.
      const key = instance > 0 ? `${sc.encounterId}@${instance}#${i}` : `${sc.encounterId}#${i}`;
      if (!addSorted(cs.hotspots, key)) throw new GameError("E_ALREADY_COLLECTED", key);
      emit(ctx, { type: "HOTSPOT_TAPPED", encounterId: sc.encounterId, index: a.index });
      const forced = ctx.scope === "explore" && ex?.pending?.encounterId === sc.encounterId && ex.pending.forced;
      const effects = instance > 0 || forced ? (h.effects ?? []).filter((e: Json) => !NO_REPEAT_REWARD.has(Object.keys(e)[0])) : h.effects;
      applyEffects(ctx, def, cs, effects);
      tick(ctx);
      return;
    }
    case "FINISH_SCENE": {
      const sc = s.scene;
      if (!sc) throw new GameError("E_INVALID_ACTION", "no scene");
      ctx.scope = sc.scope ?? "case";
      requireCase(ctx);
      s.scene = null;
      completeEncounterWithRewards(ctx, sc.encounterId, sc.via);
      tick(ctx);
      return;
    }
    case "LEAVE": {
      // Whatever is open closes; nothing is lost and resuming is free.
      if (s.dialogue) return reduce(ctx, { type: "LEAVE_DIALOGUE" });
      return reduce(ctx, { type: "LEAVE_SCENE" });
    }
    case "LEAVE_SCENE": {
      const sc = s.scene;
      if (!sc) throw new GameError("E_INVALID_ACTION", "no scene");
      s.scene = null;
      emit({ ...ctx, scope: sc.scope ?? "case" }, { type: "SCENE_LEFT", encounterId: sc.encounterId });
      return;
    }

    // ------------------------------------------------------------ dialogue
    case "OPEN_DIALOGUE": {
      useScope(ctx, a.scope);
      const { def, cs } = requireCase(ctx);
      noModal(ctx);
      requireStationary(ctx);
      if (s.dialogue) throw new GameError("E_SCENE_OPEN", "dialogue");
      const d = def.dialogues.get(a.dialogueId);
      if (!d) throw new GameError("E_UNKNOWN_ID", a.dialogueId);
      if (!cs.pendingDialogues.includes(d.id)) throw new GameError(cs.dialoguesDone.includes(d.id) ? "E_ALREADY_DONE" : "E_NOT_AVAILABLE", d.id);
      const resumeAt: string = cs.dialogueProgress[d.id] ?? d.start;
      const node = d.nodes.find((n: Json) => n.id === resumeAt);
      s.dialogue = ctx.scope === "explore" ? { dialogueId: d.id, nodeId: node.id, history: [], scope: "explore" } : { dialogueId: d.id, nodeId: node.id, history: [] };
      if (cs.dialogueProgress[d.id]) emit(ctx, { type: "DIALOGUE_RESUMED", dialogue: d.id, node: node.id });
      else enterDialogueNode(ctx, d, node);
      tick(ctx);
      return;
    }
    case "CHOOSE": {
      const dl = s.dialogue;
      if (!dl) throw new GameError("E_INVALID_ACTION", "no dialogue");
      ctx.scope = dl.scope ?? "case";
      const { def, cs } = requireCase(ctx);
      const d = def.dialogues.get(dl.dialogueId);
      const node = d.nodes.find((n: Json) => n.id === dl.nodeId);
      const choices = visibleChoices(ctx, def, cs, d.id, node);
      const picked = typeof a.choice === "number" ? choices[a.choice - 1] : choices.find((c) => c.id === a.choice);
      if (!picked) throw new GameError("E_INVALID_ACTION", "choice not available");
      emit(ctx, { type: "CHOICE_MADE", choiceId: picked.id });
      if (addSorted(cs.appliedNodeEffects, picked.id)) {
        applyEffects(ctx, def, cs, picked.choice.effects);
      }
      if (picked.choice.end === true || !picked.choice.next) endDialogue(ctx, d.id);
      else enterDialogueNode(ctx, d, d.nodes.find((n: Json) => n.id === picked.choice.next));
      tick(ctx);
      return;
    }
    case "CONTINUE": {
      const dl = s.dialogue;
      if (!dl) throw new GameError("E_INVALID_ACTION", "no dialogue");
      ctx.scope = dl.scope ?? "case";
      const { def, cs } = requireCase(ctx);
      const d = def.dialogues.get(dl.dialogueId);
      const node = d.nodes.find((n: Json) => n.id === dl.nodeId);
      if (visibleChoices(ctx, def, cs, d.id, node).length > 0) throw new GameError("E_INVALID_ACTION", "choose first");
      if (node.next && node.end !== true) enterDialogueNode(ctx, d, d.nodes.find((n: Json) => n.id === node.next));
      else endDialogue(ctx, d.id);
      tick(ctx);
      return;
    }
    case "LEAVE_DIALOGUE": {
      const dl = s.dialogue;
      if (!dl) throw new GameError("E_INVALID_ACTION", "no dialogue");
      s.dialogue = null;
      emit({ ...ctx, scope: dl.scope ?? "case" }, { type: "DIALOGUE_LEFT", dialogue: dl.dialogueId, node: dl.nodeId });
      return;
    }
    case "SKIP_DIALOGUE": {
      useScope(ctx, a.scope);
      const { def, cs } = requireCase(ctx);
      if (!cs.pendingDialogues.includes(a.dialogueId)) throw new GameError("E_NOT_AVAILABLE", a.dialogueId);
      if (s.dialogue?.dialogueId === a.dialogueId && (s.dialogue.scope ?? "case") === ctx.scope) s.dialogue = null;
      autoResolveDialogue(ctx, def, cs, a.dialogueId);
      tick(ctx);
      return;
    }

    // ------------------------------------------------------------ puzzles, notebook, theory
    case "PUZZLE": {
      useScope(ctx, a.scope);
      const { def, cs } = requireCase(ctx);
      if (!cs.pendingPuzzles.includes(a.puzzleId)) throw new GameError(cs.puzzlesSolved.includes(a.puzzleId) ? "E_ALREADY_DONE" : "E_NOT_AVAILABLE", a.puzzleId);
      if (typeof a.answer !== "string" || a.answer.length > 200) throw new GameError("E_BAD_ARGUMENT", "answer");
      const p = def.puzzles.get(a.puzzleId);
      cs.puzzleAttempts[p.id] = (cs.puzzleAttempts[p.id] ?? 0) + 1;
      if (checkPuzzleAnswer(p, a.answer)) {
        addSorted(cs.puzzlesSolved, p.id);
        cs.pendingPuzzles.splice(cs.pendingPuzzles.indexOf(p.id), 1);
        emit(ctx, { type: "PUZZLE_SOLVED", id: p.id });
        applyEffects(ctx, def, cs, p.onSolve);
        tick(ctx);
      } else {
        emit(ctx, { type: "PUZZLE_INCORRECT", id: p.id, attempts: cs.puzzleAttempts[p.id] });
      }
      return;
    }
    case "HINT": {
      useScope(ctx, a.scope);
      const { def, cs } = requireCase(ctx);
      if (!cs.pendingPuzzles.includes(a.puzzleId)) throw new GameError("E_NOT_AVAILABLE", a.puzzleId);
      const hints = def.puzzles.get(a.puzzleId).hints ?? [];
      const level = cs.hintLevel[a.puzzleId] ?? 0;
      if (level >= hints.length) throw new GameError("E_INVALID_ACTION", "no more hints");
      cs.hintLevel[a.puzzleId] = level + 1;
      emit(ctx, { type: "HINT_SHOWN", id: a.puzzleId, level: level + 1 });
      return;
    }
    case "SKIP_PUZZLE": {
      useScope(ctx, a.scope);
      const { def, cs } = requireCase(ctx);
      if (!cs.pendingPuzzles.includes(a.puzzleId)) throw new GameError("E_NOT_AVAILABLE", a.puzzleId);
      autoResolvePuzzle(ctx, def, cs, a.puzzleId);
      tick(ctx);
      return;
    }
    case "PIN": {
      ctx.scope = "case";
      const { cs } = requireCase(ctx);
      const known = cs.proven.includes(a.statement) || cs.claims.some((c) => c.statement === a.statement) || cs.anomalies.includes(a.statement);
      if (!known) throw new GameError("E_NOT_AVAILABLE", a.statement);
      if (!addSorted(cs.hypotheses, a.statement)) throw new GameError("E_ALREADY_DONE", a.statement);
      ctx.events.push({ type: "HYPOTHESIS_PINNED", statement: a.statement });
      return;
    }
    case "THEORY": {
      ctx.scope = "case";
      const { def, cs } = requireCase(ctx);
      const c = def.conclusion;
      if (!cs.conclusionOpen || !c) throw new GameError("E_NOT_AVAILABLE", "conclusion");
      if (!a.answers || typeof a.answers !== "object" || !Array.isArray(a.cited)) throw new GameError("E_BAD_ARGUMENT", "theory");
      for (const q of c.questions) {
        const ans = a.answers[q.id];
        if (!ans) throw new GameError("E_INCOMPLETE", q.id);
        if (!visibleAnswers(ctx, def, cs, q).some((x: Json) => x.id === ans)) throw new GameError("E_INVALID_ACTION", `${q.id}=${ans}`);
      }
      for (const k of Object.keys(a.answers)) if (!c.questions.some((q: Json) => q.id === k)) throw new GameError("E_BAD_ARGUMENT", k);
      const cited = [...new Set(a.cited)].sort();
      for (const e of cited) if (!cs.evidence.some((f) => f.id === e)) throw new GameError("E_UNDISCOVERED_EVIDENCE", e);
      if (cited.length < (c.minimumCitations ?? 0)) throw new GameError("E_NEED_CITATIONS");
      const outcome = c.outcomes.find((o: Json) => {
        const answersOk = Object.entries(o.match ?? {}).every(([q, acc]) => (acc as string[]).includes(a.answers[q]));
        const citedOk = (o.requireCited ?? []).every((e: string) => cited.includes(e));
        return answersOk && citedOk;
      });
      if (!outcome) throw new GameError("E_INVALID_PACKAGE", "no outcome matched");
      applyEffects(ctx, def, cs, outcome.effects);
      for (const st of c.lingering ?? []) addSorted(cs.anomalies, st);
      if (c.epilogue) playLine(ctx, def, cs, c.epilogue);
      cs.verdict = { outcome: outcome.id, answers: { ...a.answers }, cited, at: s.clock.now };
      ctx.events.push({ type: "THEORY_SUBMITTED", outcome: outcome.id });
      closeCase(ctx, def, cs);
      // Fictional sovereigns: case currency staged during play, plus the first-closure award.
      if (cs.currency > 0) award(ctx, `case-currency:${def.id}`, cs.currency);
      award(ctx, `case-close:${def.id}`, CASE_CLOSE_AWARD);
      s.scene = null;
      s.dialogue = null;
      ctx.events.push({ type: "CASE_CLOSED", caseId: def.id, outcome: outcome.id });
      return;
    }
    // ------------------------------------------------------------ Penumbral Spectacles
    case "VEIL": {
      if (typeof a.on !== "boolean") throw new GameError("E_BAD_ARGUMENT", "on");
      const v = s.veil ?? { state: "WAKING" as const, lensId: "observer" as const, toggles: 0 };
      if ((v.state === "VEIL") === a.on) throw new GameError("E_ALREADY_DONE");
      // Lowering them needs a safe stop. Lifting them is always allowed, even mid-scene.
      if (a.on) requireSafeStop(ctx);
      v.state = a.on ? "VEIL" : "WAKING";
      v.toggles += 1;
      s.veil = v;
      ctx.events.push({ type: a.on ? "VEIL_ENTERED" : "VEIL_EXITED", lens: v.lensId });
      tick(ctx);
      return;
    }
    case "LENS": {
      if (!(LENSES as readonly string[]).includes(a.lensId)) throw new GameError("E_BAD_ARGUMENT", "lens");
      const v = s.veil ?? { state: "WAKING" as const, lensId: "observer" as const, toggles: 0 };
      if (v.lensId === a.lensId) throw new GameError("E_ALREADY_DONE");
      v.lensId = a.lensId;
      s.veil = v;
      ctx.events.push({ type: "LENS_SET", lens: a.lensId, functional: FUNCTIONAL_LENSES.includes(a.lensId) });
      tick(ctx);
      return;
    }

    // ------------------------------------------------------------ free exploration
    case "EXPLORATION": {
      if (!s.explore) throw new GameError("E_NOT_AVAILABLE", "no sandbox");
      if (typeof a.on !== "boolean") throw new GameError("E_BAD_ARGUMENT", "on");
      if (s.explore.on === a.on) throw new GameError("E_ALREADY_DONE");
      s.explore.on = a.on;
      if (!a.on && s.scene?.scope === "explore") s.scene = null;
      if (!a.on && s.dialogue?.scope === "explore") s.dialogue = null;
      ctx.events.push({ type: "EXPLORATION_SET", on: a.on });
      return;
    }
    case "DISMISS_ANOMALY": {
      const ex = s.explore;
      if (!ex?.pending) throw new GameError("E_NOT_AVAILABLE", "no anomaly");
      if (s.scene?.scope === "explore" && s.scene.encounterId === ex.pending.encounterId) s.scene = null;
      emit({ ...ctx, scope: "explore" }, { type: "ANOMALY_DISMISSED", encounterId: ex.pending.encounterId });
      ex.pending = null;
      return;
    }

    // ------------------------------------------------------------ developer overrides (always flagged)
    case "DEV_SPAWN": {
      const ex = s.explore;
      if (!ex) throw new GameError("E_NOT_AVAILABLE", "no sandbox");
      const pack = ctx.bundle.cases.get(ex.packId)!;
      if (!pack.encounters.has(a.encounterId) || !isSpontaneous(ctx, a.encounterId)) throw new GameError("E_UNKNOWN_ID", a.encounterId);
      if (s.scene?.scope === "explore") s.scene = null;
      ex.pending = { encounterId: a.encounterId, bucket: ex.bucketIndex, forced: true };
      s.bypassUsed = true;
      emit({ ...ctx, scope: "explore" }, { type: "ANOMALY_SPAWNED", encounterId: a.encounterId, bucket: ex.bucketIndex, forced: true });
      return;
    }
    case "BUY": buy(ctx, a.itemId); return;
    case "COMPASS": compass(ctx); return;
    case "CONFRONT_START": startFight(ctx, a.creatureId, false); return;
    case "DEV_CREATURE": startFight(ctx, a.creatureId, true); return;
    case "CONFRONT": confront(ctx, a.move); return;
    case "COMMITMENT": setCommitment(ctx, a.weeklyM); return;
    case "LEAGUE": setLeague(ctx, a.on); return;
    case "VL_ENTER": vlEnter(ctx, a.sceneId); return;
    case "VL_LEAVE": vlLeave(ctx); return;
    case "VL_VEIL": vlVeil(ctx, a.on); return;
    case "VL_LENS": vlLens(ctx, a.lens); return;
    case "VL_LANTERN": vlLantern(ctx, a.on); return;
    case "VL_AIM": vlAim(ctx, a.x, a.y); return;
    case "VL_INSPECT": vlInspect(ctx, a.objectId); return;
    case "VL_USE": vlUse(ctx, a.instrument, a.objectId); return;
    case "DEV_GRANT": grant(ctx, a.itemId); return;
    case "DEV_TUNE": setTuning(ctx, a.key, a.value); return;
    case "DEV_RESET": {
      s.bypassUsed = true;
      switch (a.experiment) {
        case "exploration": {
          const on = s.explore?.on ?? true;
          s.explore = newExploreState(ctx.bundle, s);
          if (s.explore) s.explore.on = on;
          if (s.scene?.scope === "explore") s.scene = null;
          if (s.dialogue?.scope === "explore") s.dialogue = null;
          break;
        }
        case "location": {
          const d = ctx.bundle.sim.defaults;
          const r = ctx.bundle.sim.routes.get(d.route)!;
          const off = r.offsetsMm[Math.max(0, r.points.indexOf(d.waypoint))];
          const p = positionOnRoute(ctx, r.id, off);
          s.location.nearby = [];
          s.location.alertZone = [];
          teleportTo(ctx, p.xMm, p.yMm, r.id, off);
          break;
        }
        case "ledger":
          s.ledger = { sovereigns: 0, distanceAwardEntitlement: 0, rewardIds: [] };
          s.expedition = { creditedLifetimeMm: 0, creditedByDate: {} };
          break;
        case "spectacles":
          delete s.veil;
          break;
        case "gear": case "combat": case "commitment": case "league":
          resetMechanic(ctx, a.experiment);
          break;
        case "veillab":
          delete s.veilLab;
          break;
        case "case":
          s.case = null;
          if ((s.scene?.scope ?? "case") === "case") s.scene = null;
          if ((s.dialogue?.scope ?? "case") === "case") s.dialogue = null;
          break;
        default:
          throw new GameError("E_BAD_ARGUMENT", "experiment");
      }
      ctx.events.push({ type: "DEV_RESET", experiment: a.experiment });
      tick(ctx);
      return;
    }

    default:
      throw new GameError("E_INVALID_ACTION", (a as { type?: string }).type ?? "unknown");
  }
}

function enterDialogueNode(ctx: Ctx, d: Json, node: Json) {
  const { def, cs } = requireCase(ctx);
  const history = [...(ctx.s.dialogue?.history ?? []), node.id];
  ctx.s.dialogue = ctx.scope === "explore" ? { dialogueId: d.id, nodeId: node.id, history, scope: "explore" } : { dialogueId: d.id, nodeId: node.id, history };
  enterNode(ctx, def, cs, d.id, node);
}

function endDialogue(ctx: Ctx, id: string) {
  const { cs } = requireCase(ctx);
  ctx.s.dialogue = null;
  finishDialogue(ctx, cs, id);
}

const NO_REPEAT_REWARD = new Set(["currency", "reputation", "relationship", "commendation"]);

function completeEncounterWithRewards(ctx: Ctx, id: string, via: "live" | "fallback" | "remote") {
  const { def, cs } = requireCase(ctx);
  const en = def.encounters.get(id);
  const ex = ctx.s.explore;
  if (ctx.scope === "explore" && ex) {
    const forced = ex.pending?.encounterId === id && ex.pending.forced;
    const repeat = (ex.completions[id] ?? 0) > 0;
    if (forced || repeat) {
      // Replays and developer spawns show everything again but pay nothing (no farming).
      const filtered = { ...en, onComplete: (en.onComplete ?? []).filter((e: Json) => !NO_REPEAT_REWARD.has(Object.keys(e)[0])) };
      def.encounters.set(id, filtered);
      try { completeEncounter(ctx, def, cs, id, via); } finally { def.encounters.set(id, en); }
    } else {
      completeEncounter(ctx, def, cs, id, via);
      if (!en.essential) award(ctx, `explore:${def.id}/${id}`, OPTIONAL_ENCOUNTER_AWARD);
    }
    if (ex.pending?.encounterId === id) ex.pending = null;
    ex.lastCompletedAt[id] = ctx.s.clock.now;
    ex.completions[id] = (ex.completions[id] ?? 0) + 1;
    return;
  }
  completeEncounter(ctx, def, cs, id, via);
  if (en?.channel === "optional" && !en.essential) award(ctx, `encounter:${def.id}/${id}`, OPTIONAL_ENCOUNTER_AWARD);
}
