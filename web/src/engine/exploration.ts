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
  const row = ctx.bundle.sandbox?.json?.spawn?.table?.[encounterId];
  const cd = typeof row?.cooldownH === "number" ? row.cooldownH * 3600 : ctx.bundle.sandbox?.cooldownS ?? 0;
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

export const RARITY_WEIGHT: Record<string, number> = { common: 60, uncommon: 25, rare: 12, legendary: 3 };

/** Spawn tuning from sandbox.json `spawn` (kit v1.1 draft). Absent means every bucket spawns, equal weights. */
function spawnCfg(ctx: Ctx): { chance: number; maxQuiet: number; table: Record<string, Json>; weights: Record<string, number> } {
  const s = ctx.bundle.sandbox?.json?.spawn ?? {};
  return {
    chance: typeof s.chance === "number" ? Math.max(0, Math.min(1, s.chance)) : 1,
    maxQuiet: Number.isInteger(s.maxQuiet) ? s.maxQuiet : 2,
    table: s.table ?? {},
    weights: { ...RARITY_WEIGHT, ...(s.weights ?? {}) },
  };
}

/** Weight of a candidate: its rarity, halved if seen recently, raised for inhabitants who like you. */
export function spawnWeight(ctx: Ctx, id: string): number {
  const cfg = spawnCfg(ctx), row = cfg.table[id] ?? {};
  let w = cfg.weights[row.rarity ?? "common"] ?? 1;
  const ex = ctx.s.explore!;
  if ((ex.recent ?? []).includes(id)) w = Math.max(1, Math.floor(w / 3));
  const who = row.inhabitant as string | undefined;
  if (who) {
    const rel = (ex.cs.relationships[who] ?? 0) + (ctx.s.world.relationships[who] ?? 0);
    if (rel > 0) w += rel * 10; // friends seek you out
    if (rel < 0) w = Math.max(1, w + rel * 5); // the offended keep their distance
  }
  return w;
}

export function explorationProgress(ctx: Ctx, mm: number) {
  const ex = ctx.s.explore, sb = ctx.bundle.sandbox;
  if (!ex || !sb || !ex.on) return;
  const cfg = spawnCfg(ctx);
  ex.bucketMm += mm;
  while (ex.bucketMm >= sb.bucketMm) {
    ex.bucketMm -= sb.bucketMm;
    ex.bucketIndex += 1;
    if (ex.pending) continue; // at most one waiting anomaly; never reroll it
    const prev = ctx.scope;
    ctx.scope = "explore";
    const pack = ctx.bundle.cases.get(ex.packId)!;
    const seedKey = `${pack.version}:${ctx.s.seed}:${ex.bucketIndex}`;
    const quiet = ex.quiet ?? 0;
    // Some stretches are quiet, but never more than maxQuiet in a row.
    const roll = (sha256U32(`chance:${seedKey}`) % 10_000) / 10_000;
    const candidates = spawnCandidates(ctx);
    if (candidates.length && (roll < cfg.chance || quiet >= cfg.maxQuiet)) {
      const weights = candidates.map((id) => spawnWeight(ctx, id));
      const total = weights.reduce((a, b) => a + b, 0);
      let r = sha256U32(seedKey) % total, i = 0;
      while (r >= weights[i]) { r -= weights[i]; i += 1; }
      const pick = candidates[i];
      ex.pending = { encounterId: pick, bucket: ex.bucketIndex, forced: false };
      ex.quiet = 0;
      ex.recent = [pick, ...(ex.recent ?? []).filter((x) => x !== pick)].slice(0, 3);
      emit(ctx, { type: "ANOMALY_SPAWNED", encounterId: pick, bucket: ex.bucketIndex, rarity: cfg.table[pick]?.rarity ?? "common" });
    } else if (candidates.length) {
      ex.quiet = quiet + 1;
      emit(ctx, { type: "QUIET_STRETCH", bucket: ex.bucketIndex });
    }
    ctx.scope = prev;
  }
}
