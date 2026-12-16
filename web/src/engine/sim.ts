// Simulated position, fix quality, safety and distance credit (spec Q10-Q12).
// Nothing here reads a real sensor. Every metre credited is tagged SIMULATED_WEB.

import { interruptOnMove } from "./mechanics";
import { activeCase, emit, encounterEligible, recordVisit, tick, type Ctx } from "./casework";
import { explorationProgress } from "./exploration";
import { localDate, secondsBetween } from "./time";
import { distanceEntitlement } from "./units";
import { GameError, QUALIFYING_ACTIVITIES, type GameState } from "./types";

export const DEFAULT_ENTRY_RADIUS_M = 40;
export const NEARBY_ALERT_M = 120;
export const NEARBY_ALERT_EXIT_M = 140;
export const NEARBY_ALERT_COOLDOWN_S = 300;
export const FIX_MAX_ACCURACY_M = 25;
export const FIX_MAX_AGE_S = 30;
export const SAMPLE_MM = 5_000;
export const MAX_WALK_M = 50_000;

export function entryRadiusMm(ctx: Ctx, place: string): number {
  const r = ctx.bundle.places.get(place)?.arrivalRadiusM;
  return (Number.isInteger(r) ? r : DEFAULT_ENTRY_RADIUS_M) * 1000;
}

/** Leave radius: 1.5 x entry (40 m -> 60 m), for hysteresis. */
export function leaveRadiusMm(ctx: Ctx, place: string): number {
  return Math.round(entryRadiusMm(ctx, place) * 1.5);
}

function dist2(ax: number, ay: number, bx: number, by: number): number {
  const dx = ax - bx, dy = ay - by;
  return dx * dx + dy * dy;
}

export function fixAgeS(s: GameState): number | null {
  return s.location.fixAt ? secondsBetween(s.location.fixAt, s.clock.now) : null;
}

export function fixUsable(s: GameState): boolean {
  const l = s.location;
  const age = fixAgeS(s);
  return !l.trackingLost && !l.permissionDenied && age !== null && age <= FIX_MAX_AGE_S && l.accuracyM <= FIX_MAX_ACCURACY_M;
}

/** Recomputes which places are nearby, with entry/leave hysteresis and alert cooldown. */
export function updateProximity(ctx: Ctx) {
  const s = ctx.s, l = s.location;
  if (l.trackingLost || l.permissionDenied) return; // keep last known state; nothing new can be inferred
  const ids = [...ctx.bundle.sim.bindings.keys()].sort();
  for (const place of ids) {
    const b = ctx.bundle.sim.bindings.get(place)!;
    const d2 = dist2(l.xMm, l.yMm, b.xMm, b.yMm);
    const entry = entryRadiusMm(ctx, place), leave = leaveRadiusMm(ctx, place);
    const isNear = l.nearby.includes(place);
    if (!isNear && d2 <= entry * entry) {
      l.nearby.push(place); l.nearby.sort();
      ctx.events.push({ type: "PLACE_NEARBY", place, ...(ctx.atMm !== undefined ? { atMm: ctx.atMm } : {}) });
      if (!ctx.bundle.places.get(place)?.private) recordVisit(ctx, place);
    } else if (isNear && d2 > leave * leave) {
      l.nearby.splice(l.nearby.indexOf(place), 1);
      ctx.events.push({ type: "PLACE_LEFT", place, ...(ctx.atMm !== undefined ? { atMm: ctx.atMm } : {}) });
    }
    // Generic "something may be nearby" alert: once per entry into 120 m, 5-minute cooldown, eligible places only.
    const inZone = l.alertZone.includes(place);
    const a = NEARBY_ALERT_M * 1000, ax = NEARBY_ALERT_EXIT_M * 1000;
    if (!inZone && d2 <= a * a) {
      l.alertZone.push(place); l.alertZone.sort();
      const last = l.lastAlertAt[place];
      const cooled = !last || secondsBetween(last, s.clock.now) >= NEARBY_ALERT_COOLDOWN_S;
      if (cooled && hasEligibleEncounterAt(ctx, place)) {
        l.lastAlertAt[place] = s.clock.now;
        ctx.events.push({ type: "NEARBY_ALERT", place, ...(ctx.atMm !== undefined ? { atMm: ctx.atMm } : {}) });
      }
    } else if (inZone && d2 > ax * ax) {
      l.alertZone.splice(l.alertZone.indexOf(place), 1);
    }
  }
}

export function hasEligibleEncounterAt(ctx: Ctx, place: string): boolean {
  const spontaneous = new Set(ctx.bundle.sandbox?.spontaneous ?? []);
  for (const scope of ["case", "explore"] as const) {
    const c = activeCase(ctx, scope);
    if (!c) continue;
    if (scope === "explore" && !ctx.s.explore?.on) continue;
    for (const en of c.def.encounters.values()) {
      if (scope === "explore" && spontaneous.has(en.id)) continue;
      if (en.place === place && encounterEligible(ctx, c.def, c.cs, en)) return true;
    }
  }
  return false;
}

/** Credits distance and posts any newly owed distance sovereigns (aggregate rounding, spec Q7). */
export function creditDistance(ctx: Ctx, mm: number) {
  const s = ctx.s;
  if (!QUALIFYING_ACTIVITIES.includes(s.location.activity)) throw new GameError("E_ACTIVITY_REJECTED", s.location.activity);
  if (!Number.isSafeInteger(mm) || mm <= 0) return;
  s.expedition.creditedLifetimeMm += mm;
  const date = localDate(s.clock.now, s.clock.zone);
  s.expedition.creditedByDate[date] = (s.expedition.creditedByDate[date] ?? 0) + mm;
  const owed = distanceEntitlement(s.expedition.creditedLifetimeMm);
  const delta = owed - s.ledger.distanceAwardEntitlement;
  if (delta > 0) {
    s.ledger.distanceAwardEntitlement = owed;
    s.ledger.sovereigns += delta;
    ctx.events.push({ type: "SOVEREIGNS_AWARDED", amount: delta, entitlement: owed, source: "distance", ...(ctx.atMm !== undefined ? { atMm: ctx.atMm } : {}) });
  }
}

export function positionOnRoute(ctx: Ctx, routeId: string, offsetMm: number): { xMm: number; yMm: number } {
  const r = ctx.bundle.sim.routes.get(routeId)!;
  const o = Math.max(0, Math.min(r.lengthMm, offsetMm));
  for (let i = 1; i < r.points.length; i++) {
    if (o <= r.offsetsMm[i] || i === r.points.length - 1) {
      const a = ctx.bundle.sim.waypoints.get(r.points[i - 1])!, b = ctx.bundle.sim.waypoints.get(r.points[i])!;
      const seg = r.offsetsMm[i] - r.offsetsMm[i - 1];
      const t = seg === 0 ? 0 : (o - r.offsetsMm[i - 1]) / seg;
      return { xMm: Math.round(a.xMm + (b.xMm - a.xMm) * t), yMm: Math.round(a.yMm + (b.yMm - a.yMm) * t) };
    }
  }
  return { xMm: 0, yMm: 0 };
}

function refreshFix(s: GameState) {
  if (!s.location.permissionDenied) { s.location.fixAt = s.clock.now; s.location.trackingLost = false; }
}

/**
 * Walks along the current route by up to `requestMm` (negative = backwards). Processes <= 5 m samples so
 * every distance gate and radius crossing is evaluated in order of cumulative distance. Never credits
 * beyond the end of the route. Returns the distance actually travelled.
 */
export function walkAlongRoute(ctx: Ctx, requestMm: number): number {
  const s = ctx.s, l = s.location;
  if (!l.routeId || l.routeOffsetMm === null) throw new GameError("E_OFF_ROUTE");
  if (!QUALIFYING_ACTIVITIES.includes(l.activity)) throw new GameError("E_ACTIVITY_REJECTED", l.activity);
  const r = ctx.bundle.sim.routes.get(l.routeId)!;
  const dir = Math.sign(requestMm);
  const target = Math.max(0, Math.min(r.lengthMm, l.routeOffsetMm + requestMm));
  const total = Math.abs(target - l.routeOffsetMm);
  if (s.scene) {
    ctx.events.push({ type: "SCENE_SUSPENDED", encounterId: s.scene.encounterId, reason: "moving" });
    s.scene = null;
  }
  l.stationary = false;
  l.safe = null;
  if (s.veil?.state === "VEIL") {
    // Never look through the Spectacles while walking. Lifting them costs nothing.
    s.veil.state = "WAKING";
    ctx.events.push({ type: "VEIL_EXITED", lens: s.veil.lensId, reason: "moving" });
  }
  let walked = 0;
  while (walked < total) {
    const step = Math.min(SAMPLE_MM, total - walked);
    walked += step;
    l.routeOffsetMm += dir * step;
    const p = positionOnRoute(ctx, l.routeId, l.routeOffsetMm);
    l.xMm = p.xMm; l.yMm = p.yMm;
    refreshFix(s);
    ctx.atMm = walked;
    creditDistance(ctx, step);
    explorationProgress(ctx, step);
    updateProximity(ctx);
    tick(ctx);
  }
  ctx.atMm = undefined;
  if (Math.abs(requestMm) > total) ctx.events.push({ type: "ROUTE_END", requestedMm: Math.abs(requestMm), travelledMm: total });
  // The simulated walker ends stopped. Safety stays unknown until confirmed again.
  l.stationary = true;
  return total;
}

export function teleportTo(ctx: Ctx, xMm: number, yMm: number, routeId: string | null, offsetMm: number | null) {
  const s = ctx.s, l = s.location;
  if (s.scene) {
    ctx.events.push({ type: "SCENE_SUSPENDED", encounterId: s.scene.encounterId, reason: "moved" });
    s.scene = null;
  }
  if (s.veil?.state === "VEIL") { s.veil.state = "WAKING"; ctx.events.push({ type: "VEIL_EXITED", lens: s.veil.lensId, reason: "moved" }); }
  interruptOnMove(ctx, "moved");
  l.xMm = xMm; l.yMm = yMm; l.routeId = routeId; l.routeOffsetMm = offsetMm;
  l.stationary = true;
  l.safe = null;
  refreshFix(s);
  ctx.events.push({ type: "TELEPORTED", xMm, yMm, creditedMm: 0 });
  updateProximity(ctx);
  tick(ctx);
}
