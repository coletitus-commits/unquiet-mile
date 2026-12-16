// The one entry point for every input: buttons, the text command box and the JS bridge all
// call Game.step(), so they share validation, revision checks, de-duplication and tracing.

import { canonicalJson, digest } from "./canonical";
import { tick, type Ctx } from "./casework";
import type { Bundle } from "./packages";
import { reduce } from "./reducer";
import { tallyEvents } from "./mechanics";
import { positionOnRoute, updateProximity } from "./sim";
import { isValidZone } from "./time";
import { newExploreState } from "./exploration";
import {
  GameError, RULES_VERSION, SCHEMA_VERSION,
  type Action, type ActionRequest, type ActionResult, type GameState, type TraceEntry, type TraceHeader,
} from "./types";

export const SAVE_FORMAT = "unquiet-mile-web-save";
export const MAX_SAVE_BYTES = 5 * 1024 * 1024;

export interface NewGameOptions { seed?: number; clock?: string; zone?: string; build?: string }

export function packageList(bundle: Bundle) {
  return [
    { id: bundle.worldId, version: bundle.worldVersion, fingerprint: bundle.worldFingerprint },
    ...[...bundle.cases.values()].map((c) => ({ id: c.id, version: c.version, fingerprint: c.fingerprint })),
    { id: bundle.sim.id, version: String(bundle.sim.json.formatVersion), fingerprint: bundle.sim.fingerprint },
    ...(bundle.sandbox ? [{ id: "sandbox", version: String(bundle.sandbox.json.formatVersion), fingerprint: bundle.sandbox.fingerprint }] : []),
  ].sort((a, b) => (a.id < b.id ? -1 : 1));
}

export function initialState(bundle: Bundle, opts: NewGameOptions = {}): GameState {
  const d = bundle.sim.defaults;
  const zone = opts.zone ?? d.zone;
  if (!isValidZone(zone)) throw new GameError("E_BAD_ARGUMENT", "zone");
  const clock = new Date(Date.parse(opts.clock ?? d.clock)).toISOString();
  const route = bundle.sim.routes.get(d.route)!;
  const offset = route.offsetsMm[Math.max(0, route.points.indexOf(d.waypoint))];
  const s: GameState = {
    schemaVersion: SCHEMA_VERSION,
    rulesVersion: RULES_VERSION,
    mode: "SIMULATION",
    origin: "SIMULATED_WEB",
    scope: "FIXTURE_FULL",
    seed: opts.seed ?? d.seed,
    revision: 0,
    clock: { now: clock, zone },
    packages: packageList(bundle),
    profile: { gameplayMode: "detective", intensity: "standard" },
    location: {
      routeId: route.id, routeOffsetMm: offset, xMm: 0, yMm: 0, accuracyM: 8, headingDeg: 0, fixAt: clock,
      trackingLost: false, permissionDenied: false, stationary: true, safe: null, daylight: null, activity: "walk",
      nearby: [], alertZone: [], lastAlertAt: {},
    },
    expedition: { creditedLifetimeMm: 0, creditedByDate: {} },
    ledger: { sovereigns: 0, distanceAwardEntitlement: 0, rewardIds: [] },
    world: { worldFlags: [], completedCases: [], relationships: {}, commendations: [], archive: [], persistentPlaceStates: {}, reputation: 0, closedCases: {} },
    case: null,
    scene: null,
    dialogue: null,
    appliedActions: {},
  };
  const explore = newExploreState(bundle, s);
  if (explore) s.explore = explore;
  const ctx: Ctx = { bundle, s, events: [] };
  const p = positionOnRoute(ctx, route.id, offset);
  s.location.xMm = p.xMm;
  s.location.yMm = p.yMm;
  updateProximity(ctx);
  tick(ctx);
  return s;
}

/** Digest of the rule-relevant state: excludes the action-ID ledger (it holds digests itself). */
export function stateDigest(s: GameState): string {
  const { appliedActions: _ignored, ...rest } = s;
  return digest(rest);
}

export class Game {
  state: GameState;
  readonly header: TraceHeader;
  readonly trace: TraceEntry[] = [];
  /** Results of failed actions this session, so a retried failing ID answers the same. */
  private failed = new Map<string, ActionResult>();
  private autoId = 0;

  constructor(public readonly bundle: Bundle, state?: GameState, opts: NewGameOptions = {}) {
    this.state = state ?? initialState(bundle, opts);
    this.header = {
      format: "unquiet-mile-trace",
      formatVersion: 1,
      build: opts.build ?? "dev",
      schemaVersion: SCHEMA_VERSION,
      rulesVersion: RULES_VERSION,
      packages: this.state.packages,
      seed: this.state.seed,
      startClock: this.state.clock.now,
      zone: this.state.clock.zone,
      startDigest: stateDigest(this.state),
    };
  }

  digest(): string { return stateDigest(this.state); }

  step(req: ActionRequest | Action, expectedRevision?: number): ActionResult {
    const r: ActionRequest = "action" in req ? req : { action: req, expectedRevision };
    const actionId = r.actionId ?? `auto-${this.state.revision}-${++this.autoId}`;
    const before = this.state.revision;

    const prior = this.state.appliedActions[actionId];
    if (prior) {
      return { actionId, ok: true, duplicate: true, revisionBefore: before, revisionAfter: before, events: [], errorCode: null, detail: "duplicate action id; not reapplied", stateDigest: this.digest() };
    }
    const priorFail = this.failed.get(actionId);
    if (priorFail) return { ...priorFail, duplicate: true };

    let result: ActionResult;
    if (r.expectedRevision !== undefined && r.expectedRevision !== before) {
      result = this.fail(actionId, before, new GameError("E_STALE_STATE", `expected ${r.expectedRevision}, at ${before}`));
    } else {
      const draft: GameState = JSON.parse(JSON.stringify(this.state));
      const ctx: Ctx = { bundle: this.bundle, s: draft, events: [] };
      try {
        reduce(ctx, r.action);
        tallyEvents(ctx, r.action.type);
        draft.revision = before + 1;
        draft.appliedActions[actionId] = { ok: true, revisionBefore: before, revisionAfter: draft.revision, eventCount: ctx.events.length };
        this.state = draft;
        result = { actionId, ok: true, duplicate: false, revisionBefore: before, revisionAfter: draft.revision, events: ctx.events, errorCode: null, detail: "", stateDigest: this.digest() };
      } catch (e) {
        if (!(e instanceof GameError)) throw e;
        result = this.fail(actionId, before, e);
      }
    }
    this.trace.push({
      actionId, action: r.action, origin: r.action.type.startsWith("DEV_") ? "DEBUG_OVERRIDE" : "SIMULATED_WEB", bypass: r.action.type.startsWith("DEV_"), now: this.state.clock.now, ok: result.ok,
      duplicate: false, revisionBefore: result.revisionBefore, revisionAfter: result.revisionAfter, errorCode: result.errorCode,
      events: result.events, stateDigest: result.stateDigest,
    });
    return result;
  }

  private fail(actionId: string, before: number, e: GameError): ActionResult {
    const res: ActionResult = { actionId, ok: false, duplicate: false, revisionBefore: before, revisionAfter: before, events: [], errorCode: e.code, detail: e.detail, stateDigest: this.digest() };
    this.failed.set(actionId, res);
    return res;
  }

  /** JSONL: header line, then one line per action. IDs and numbers only. */
  traceJsonl(): string {
    return [canonicalJson(this.header), ...this.trace.map((t) => canonicalJson(t))].join("\n") + "\n";
  }

  exportSave(): string {
    return JSON.stringify({ format: SAVE_FORMAT, formatVersion: 1, schemaVersion: SCHEMA_VERSION, rulesVersion: RULES_VERSION, origin: "SIMULATED_WEB", packages: this.state.packages, state: this.state });
  }

  static importSave(bundle: Bundle, text: string): Game {
    if (typeof text !== "string" || new TextEncoder().encode(text).length > MAX_SAVE_BYTES) throw new GameError("E_SAVE_TOO_LARGE");
    let doc: any;
    try { doc = JSON.parse(text); } catch { throw new GameError("E_SAVE_MALFORMED", "json"); }
    if (!doc || doc.format !== SAVE_FORMAT || doc.formatVersion !== 1) throw new GameError("E_SAVE_MALFORMED", "format");
    if (doc.schemaVersion !== SCHEMA_VERSION || doc.rulesVersion !== RULES_VERSION) throw new GameError("E_SAVE_VERSION");
    // A browser save is always simulation. Anything claiming real progress is refused, never upgraded.
    if (doc.origin !== "SIMULATED_WEB" || doc.state?.origin !== "SIMULATED_WEB" || doc.state?.mode !== "SIMULATION") throw new GameError("E_SAVE_ORIGIN");
    const want = canonicalJson(packageList(bundle));
    if (canonicalJson(doc.packages) !== want || canonicalJson(doc.state?.packages) !== want) throw new GameError("E_SAVE_VERSION", "packages");
    const s = doc.state as GameState;
    const okShape =
      Number.isSafeInteger(s.revision) && s.revision >= 0 && Number.isSafeInteger(s.seed) &&
      typeof s.clock?.now === "string" && Number.isFinite(Date.parse(s.clock.now)) && isValidZone(s.clock?.zone) &&
      Number.isSafeInteger(s.expedition?.creditedLifetimeMm) && s.expedition.creditedLifetimeMm >= 0 &&
      Number.isSafeInteger(s.ledger?.sovereigns) && s.ledger.sovereigns >= 0 && Array.isArray(s.ledger?.rewardIds) &&
      typeof s.location === "object" && typeof s.world === "object" && typeof s.appliedActions === "object" &&
      (s.case === null || (typeof s.case === "object" && bundle.cases.has(s.case.caseId)));
    if (!okShape) throw new GameError("E_SAVE_MALFORMED", "state");
    return new Game(bundle, JSON.parse(JSON.stringify(s)));
  }

  /** Re-runs a trace from a clean start and reports whether every digest matches. */
  /** `ok` means every digest matched. `bypass` flags a trace that used developer overrides: it can be
   *  replayed, but it never counts as a normal validation run. */
  static replay(bundle: Bundle, jsonl: string): { ok: boolean; bypass: boolean; game: Game; firstMismatch: number | null } {
    const lines = jsonl.trim().split("\n").map((l) => JSON.parse(l));
    const header = lines[0] as TraceHeader;
    if (header.format !== "unquiet-mile-trace") throw new GameError("E_SAVE_MALFORMED", "trace");
    if (canonicalJson(header.packages) !== canonicalJson(packageList(bundle))) throw new GameError("E_SAVE_VERSION", "packages");
    const game = new Game(bundle, undefined, { seed: header.seed, clock: header.startClock, zone: header.zone, build: header.build });
    const bypass = lines.slice(1).some((t: TraceEntry) => t.bypass);
    if (game.digest() !== header.startDigest) return { ok: false, bypass, game, firstMismatch: 0 };
    for (let i = 1; i < lines.length; i++) {
      const t = lines[i] as TraceEntry;
      const res = game.step({ actionId: t.actionId, action: t.action });
      if (res.stateDigest !== t.stateDigest || res.ok !== t.ok || res.errorCode !== t.errorCode) return { ok: false, bypass, game, firstMismatch: i };
    }
    return { ok: true, bypass, game, firstMismatch: null };
  }
}
