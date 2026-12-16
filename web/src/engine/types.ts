// Normalised runtime contract for the browser companion (spec Q15). Package content
// itself stays in the package-kit format and is read as plain JSON.

// eslint-disable-next-line @typescript-eslint/no-explicit-any
export type Json = any;

export const SCHEMA_VERSION = 1;
export const RULES_VERSION = "1.0";

export type Origin = "VERIFIED_ANDROID" | "SIMULATED_WEB" | "SIMULATED_ANDROID" | "DEBUG_OVERRIDE";
export type GameplayMode = "detective" | "expedition";
export type Intensity = "gentle" | "standard" | "intense";
export type Activity = "walk" | "run" | "hike" | "vehicle" | "standing" | "drift" | "unavailable";
export const QUALIFYING_ACTIVITIES: readonly Activity[] = ["walk", "run", "hike"];
export type Via = "live" | "fallback" | "remote";
/** Which content an action addresses: the active case, or the free-exploration pack. */
export type Scope = "case" | "explore";

export type ErrorCode =
  | "E_INVALID_ACTION"
  | "E_BAD_ARGUMENT"
  | "E_STALE_STATE"
  | "E_NOT_NEARBY"
  | "E_DISTANCE_LOCKED"
  | "E_UNSAFE"
  | "E_MOVING"
  | "E_POOR_FIX"
  | "E_NOT_DAYLIGHT"
  | "E_PLACE_RESTRICTED"
  | "E_NO_FALLBACK"
  | "E_NOT_AVAILABLE"
  | "E_ALREADY_COLLECTED"
  | "E_ALREADY_DONE"
  | "E_UNDISCOVERED_EVIDENCE"
  | "E_INCOMPLETE"
  | "E_NEED_CITATIONS"
  | "E_NO_CASE"
  | "E_CASE_ACTIVE"
  | "E_CASE_CLOSED"
  | "E_CASE_COMPLETED"
  | "E_REQUIRES_CASE"
  | "E_OFF_ROUTE"
  | "E_ACTIVITY_REJECTED"
  | "E_SCENE_OPEN"
  | "E_CONFIRM_REQUIRED"
  | "E_UNKNOWN_ID"
  | "E_INVALID_PACKAGE"
  | "E_SAVE_VERSION"
  | "E_SAVE_ORIGIN"
  | "E_SAVE_TOO_LARGE"
  | "E_SAVE_MALFORMED"
  | "E_SCOPE";

export class GameError extends Error {
  constructor(public code: ErrorCode, public detail: string = "") {
    super(`${code}${detail ? ": " + detail : ""}`);
  }
}

export interface GameEvent {
  type: string;
  /** Neutral IDs and numbers only. Never story text. */
  [k: string]: unknown;
}

// ------------------------------------------------------------------ persistent state

export interface Visit { count: number; lastAt: string | null }
export interface Claim { statement: string; by: string; at: string }
export interface Found { id: string; at: string }
export interface Reveal { place: string; method: string; searchRadiusM: number | null; at: string }
export interface Verdict { outcome: string; answers: Record<string, string>; cited: string[]; at: string }

export interface CaseState {
  caseId: string;
  status: "active" | "closed";
  startedAt: string;
  startDate: string;
  lifetimeAtStartMm: number;
  flags: string[];
  evidence: Found[];
  proven: string[];
  claims: Claim[];
  hypotheses: string[];
  anomalies: string[];
  chapters: string[];
  beats: string[];
  puzzlesSolved: string[];
  pendingPuzzles: string[];
  puzzleAttempts: Record<string, number>;
  hintLevel: Record<string, number>;
  dialoguesDone: string[];
  pendingDialogues: string[];
  /** dialogue node / choice keys whose effects have already been applied once. */
  appliedNodeEffects: string[];
  dialogueProgress: Record<string, string>;
  autoResolved: string[];
  encounters: string[];
  hotspots: string[];
  visits: Record<string, Visit>;
  letters: Found[];
  journal: Found[];
  placeStates: Record<string, string>;
  reveals: Record<string, Reveal>;
  relationships: Record<string, number>;
  rivalStages: string[];
  chanceRolls: Record<string, boolean>;
  commendations: string[];
  reputation: number;
  currency: number;
  conclusionOpen: boolean;
  verdict: Verdict | null;
}

export interface WorldProgress {
  worldFlags: string[];
  completedCases: string[];
  relationships: Record<string, number>;
  commendations: string[];
  archive: string[];
  persistentPlaceStates: Record<string, string>;
  reputation: number;
  closedCases: Record<string, CaseState>;
}

export interface LocationState {
  routeId: string | null;
  routeOffsetMm: number | null;
  xMm: number;
  yMm: number;
  accuracyM: number;
  headingDeg: number;
  fixAt: string | null;
  trackingLost: boolean;
  permissionDenied: boolean;
  /** Safety adapter booleans. null = unknown, which counts as unsafe. */
  stationary: boolean | null;
  safe: boolean | null;
  daylight: boolean | null;
  activity: Activity;
  nearby: string[];
  alertZone: string[];
  lastAlertAt: Record<string, string>;
}

export interface Ledger {
  sovereigns: number;
  distanceAwardEntitlement: number;
  rewardIds: string[];
}

export interface SceneState { encounterId: string; via: Via; scope?: "explore" }
export interface DialogueState { dialogueId: string; nodeId: string; history: string[]; scope?: "explore" }

export const LENSES = ["observer", "victorian", "cipher", "temporal", "spectral", "abyssal", "mechanist", "oneiric", "pursuer"] as const;
export type LensId = (typeof LENSES)[number];
/** Lenses whose reveal rules exist. The rest are look-only experiments until they get authored rules. */
export const FUNCTIONAL_LENSES: readonly LensId[] = ["observer", "victorian", "cipher"];

/** Penumbral Spectacles (spec Q4). Absent means Waking world, Observer lens. */
export interface VeilState { state: "WAKING" | "VEIL"; lensId: LensId; toggles: number }

/** Free exploration (spec Q9): runs with or without a case, from the sandbox's exploration pack. */
export interface ExploreState {
  packId: string;
  on: boolean;
  cs: CaseState;
  bucketIndex: number;
  bucketMm: number;
  pending: { encounterId: string; bucket: number; forced: boolean } | null;
  lastCompletedAt: Record<string, string>;
  completions: Record<string, number>;
  /** Buckets in a row with nothing, and the last few anomalies (to avoid repeats). Absent until used. */
  quiet?: number;
  recent?: string[];
}

export interface ActionRecord {
  ok: true;
  revisionBefore: number;
  revisionAfter: number;
  eventCount: number;
}

export interface GameState {
  schemaVersion: number;
  rulesVersion: string;
  mode: "SIMULATION";
  origin: Origin;
  scope: "FIXTURE_FULL" | "PLAYER_SAFE";
  seed: number;
  revision: number;
  clock: { now: string; zone: string };
  packages: { id: string; version: string; fingerprint: string }[];
  profile: { gameplayMode: GameplayMode; intensity: Intensity };
  location: LocationState;
  expedition: { creditedLifetimeMm: number; creditedByDate: Record<string, number> };
  ledger: Ledger;
  world: WorldProgress;
  case: CaseState | null;
  explore?: ExploreState;
  veil?: VeilState;
  /** Increment 4 sandbox mechanics. All absent until used. */
  gear?: { owned: string[] };
  fight?: import("./mechanics").FightState;
  /** Creatures you calmed instead of banishing. */
  befriended?: string[];
  tuning?: Partial<import("./mechanics").CombatTuning>;
  bestiary?: string[];
  commitment?: { weeklyM: number; paidWeeks: string[] };
  league?: { on: boolean; letters: import("./mechanics").LeagueLetter[]; passed: string[] };
  weekTally?: import("./mechanics").WeekTally;
  veilLab?: import("./veillab").VeilLabState;
  /** Set once any developer override is used; such saves are excluded from normal validation. */
  bypassUsed?: boolean;
  scene: SceneState | null;
  dialogue: DialogueState | null;
  /** Successful action IDs, kept for the life of the save so a replayed ID never re-applies. */
  appliedActions: Record<string, ActionRecord>;
}

// ------------------------------------------------------------------ actions

export type Action =
  | { type: "ROUTE"; routeId: string }
  | { type: "WALK"; meters: number }
  | { type: "WALK_TO"; waypointId: string }
  | { type: "TELEPORT"; waypointId: string }
  | { type: "TELEPORT_XY"; xM: number; yM: number }
  | { type: "FIX"; accuracyM?: number; headingDeg?: number; stale?: boolean; lost?: boolean; denied?: boolean; restore?: boolean }
  | { type: "ACTIVITY"; activity: Activity }
  | { type: "SAFETY"; key: "stationary" | "safe" | "daylight"; value: boolean | null }
  | { type: "MODE"; mode: GameplayMode }
  | { type: "INTENSITY"; intensity: Intensity }
  | { type: "ADVANCE"; seconds: number }
  | { type: "TIME"; iso: string }
  | { type: "START_CASE"; caseId: string }
  | { type: "ABANDON_CASE"; confirm: boolean }
  | { type: "OPEN_ENCOUNTER"; encounterId: string; via: Via; scope?: Scope }
  | { type: "HOTSPOT"; index: number }
  | { type: "FINISH_SCENE" }
  | { type: "LEAVE_SCENE" }
  | { type: "LEAVE" }
  | { type: "OPEN_DIALOGUE"; dialogueId: string; scope?: Scope }
  | { type: "CHOOSE"; choice: number | string }
  | { type: "CONTINUE" }
  | { type: "LEAVE_DIALOGUE" }
  | { type: "SKIP_DIALOGUE"; dialogueId: string; scope?: Scope }
  | { type: "PUZZLE"; puzzleId: string; answer: string; scope?: Scope }
  | { type: "HINT"; puzzleId: string; scope?: Scope }
  | { type: "SKIP_PUZZLE"; puzzleId: string; scope?: Scope }
  | { type: "PIN"; statement: string }
  | { type: "THEORY"; answers: Record<string, string>; cited: string[] }
  | { type: "EXPLORATION"; on: boolean }
  | { type: "VEIL"; on: boolean }
  | { type: "LENS"; lensId: LensId }
  | { type: "DISMISS_ANOMALY" }
  | { type: "BUY"; itemId: string }
  | { type: "COMPASS" }
  | { type: "CONFRONT_START"; creatureId: string }
  | { type: "CONFRONT"; move: import("./mechanics").Move }
  | { type: "COMMITMENT"; weeklyM: number | null }
  | { type: "LEAGUE"; on: boolean }
  | { type: "VL_ENTER"; sceneId: string } | { type: "VL_LEAVE" } | { type: "VL_VEIL"; on: boolean } | { type: "VL_LENS"; lens: string }
  | { type: "VL_LANTERN"; on: boolean } | { type: "VL_AIM"; x: number; y: number } | { type: "VL_INSPECT"; objectId: string }
  | { type: "VL_USE"; instrument: string; objectId?: string }
  | { type: "DEV_SPAWN"; encounterId: string }
  | { type: "DEV_CREATURE"; creatureId: string }
  | { type: "DEV_GRANT"; itemId: string }
  | { type: "DEV_TUNE"; key: string; value: number | null }
  | { type: "DEV_RESET"; experiment: "exploration" | "location" | "ledger" | "spectacles" | "gear" | "combat" | "commitment" | "league" | "case" | "veillab" };

export interface ActionRequest {
  actionId?: string;
  action: Action;
  expectedRevision?: number;
}

export interface ActionResult {
  actionId: string;
  ok: boolean;
  duplicate: boolean;
  revisionBefore: number;
  revisionAfter: number;
  events: GameEvent[];
  errorCode: ErrorCode | null;
  detail: string;
  stateDigest: string;
}

export interface TraceEntry {
  actionId: string;
  action: Action;
  origin: Origin;
  bypass: boolean;
  now: string;
  ok: boolean;
  duplicate: boolean;
  revisionBefore: number;
  revisionAfter: number;
  errorCode: ErrorCode | null;
  events: GameEvent[];
  stateDigest: string;
}

export interface TraceHeader {
  format: "unquiet-mile-trace";
  formatVersion: 1;
  build: string;
  schemaVersion: number;
  rulesVersion: string;
  packages: { id: string; version: string; fingerprint: string }[];
  seed: number;
  startClock: string;
  zone: string;
  startDigest: string;
}
