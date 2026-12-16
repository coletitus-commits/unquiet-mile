// Free exploration (spec Q9). Distance is split into fixed buckets (250 m by default). Each fresh
// bucket may surface at most one spontaneous anomaly, and only if none is already waiting. The pick
// is a SHA-256 of packVersion:seed:bucket over the eligible templates sorted by ID, so the same
// seed and route always produce the same anomalies. Nothing essential ever depends on it.

import { activeCase, cond, emit, newCaseState, type Ctx } from "./casework";
import type { Bundle } from "./packages";
import { sha256U32 } from "./sha256";
import { secondsBetween } from "./time";
import type { ExploreState, GameState, Json } from "./types";

export function newExploreState(bundle: Bundle, s: GameState): ExploreState | undefined {
  const sb = bundle.sandbox;
  if (!sb) return undefined;
  return {
    packId: sb.explorePackId, on: true, cs: newCaseState(sb.explorePackId, s),
    bucketIndex: 0, bucketMm: 0, pending: null, lastCompletedAt: {}, completions: {},
  };
}

export function isSpontaneous(ctx: Ctx, encounterId: string): boolean {
  return ctx.bundle.sandbox?.spontaneous.includes(encounterId) ?? false;
}

export function onCooldown(ctx: Ctx, encounterId: string): boolean {
  const last = ctx.s.explore?.lastCompletedAt[encounterId];
  const cd = ctx.bundle.sandbox?.cooldownS ?? 0;
  return !!last && secondsBetween(last, ctx.s.clock.now) < cd;
}

export function spawnCandidates(ctx: Ctx): string[] {
  const c = activeCase(ctx, "explore");
  if (!c) return [];
  return (ctx.bundle.sandbox?.spontaneous ?? []).filter((id) => {
    const en: Json = c.def.encounters.get(id);
    const once = en.once ?? true;
    if (once && c.cs.encounters.includes(id)) return false;
    if (onCooldown(ctx, id)) return false;
    return cond(ctx, c.def, c.cs, en.when);
  });
}

export function explorationProgress(ctx: Ctx, mm: number) {
  const ex = ctx.s.explore, sb = ctx.bundle.sandbox;
  if (!ex || !sb || !ex.on) return;
  ex.bucketMm += mm;
  while (ex.bucketMm >= sb.bucketMm) {
    ex.bucketMm -= sb.bucketMm;
    ex.bucketIndex += 1;
    if (ex.pending) continue; // at most one waiting anomaly; never reroll it
    const prev = ctx.scope;
    ctx.scope = "explore";
    const candidates = spawnCandidates(ctx);
    if (candidates.length) {
      const pack = ctx.bundle.cases.get(ex.packId)!;
      const pick = candidates[sha256U32(`${pack.version}:${ctx.s.seed}:${ex.bucketIndex}`) % candidates.length];
      ex.pending = { encounterId: pick, bucket: ex.bucketIndex, forced: false };
      emit(ctx, { type: "ANOMALY_SPAWNED", encounterId: pick, bucket: ex.bucketIndex });
    }
    ctx.scope = prev;
  }
}
