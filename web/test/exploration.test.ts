// Free exploration in the Mechanics Sandbox (spec Q9 and P18).

import { describe, expect, it } from "vitest";
import { Game, parseCommand } from "../src/engine";
import { sandboxGame, run, tryCmd } from "./helpers";

// Buckets can be quiet now, but never more than maxQuiet in a row, so a spawn appears within maxQuiet+1 buckets.
const walkUntilSpawn = (g: Game) => { for (let i = 0; i < 4 && !g.state.explore!.pending; i++) run(g, "walk 250"); };
const spawns = (g: Game) => g.trace.flatMap((t) => t.events).filter((e) => e.type === "ANOMALY_SPAWNED");

describe("free exploration without a case", () => {
  it("starts with exploration on and no case", () => {
    const g = sandboxGame();
    expect(g.state.case).toBeNull();
    expect(g.state.explore?.on).toBe(true);
  });

  it("P18: one check per 250 m bucket, at most one waiting anomaly", () => {
    const g = sandboxGame();
    run(g, "walk 249");
    expect(spawns(g)).toHaveLength(0);
    run(g, "walk 1");
    expect(spawns(g)).toHaveLength(1);
    expect(spawns(g)[0].atMm).toBe(1_000); // the bucket boundary, inside the second walk
    run(g, "walk 700");
    expect(spawns(g)).toHaveLength(1); // still waiting, so no reroll and no second anomaly
    expect(g.state.explore!.bucketIndex).toBe(3);
  });

  it("P18: the pick is deterministic for a seed, and differs across seeds", () => {
    const pick = (seed: number) => { const g = sandboxGame(seed); walkUntilSpawn(g); return g.state.explore!.pending!.encounterId; };
    expect(pick(1897)).toBe(pick(1897));
    expect(new Set(Array.from({ length: 20 }, (_, i) => pick(i))).size).toBeGreaterThan(1);
  });

  it("anomalies open at any safe stop, pay once, then cool down for 24 h", () => {
    const g = sandboxGame(5);
    run(g, "walk 250");
    const id = g.state.explore!.pending!.encounterId;
    expect(tryCmd(g, `encounter ${id}`).errorCode).toBe("E_UNSAFE");
    run(g, "safe on", `encounter ${id}`);
    if (g.state.scene) run(g, ...((g.state.scene && id !== "en.011") ? ["hotspot 1"].filter(() => id === "en.010" || id === "en.013") : []), "finish");
    expect(g.state.explore!.pending).toBeNull();
    const sov = g.state.ledger.sovereigns;
    expect(g.state.ledger.rewardIds).toContain(`explore:case.sandbox-explore/${id}`);
    // Same template is on cooldown: it can't be picked again until 24 h pass.
    for (let i = 0; i < 12; i++) run(g, "walk 250", ...(g.state.explore!.pending ? ["dismiss"] : []));
    const again = spawns(g).slice(1).map((e) => e.encounterId);
    expect(again).not.toContain(id);
    expect(g.state.ledger.sovereigns).toBeGreaterThanOrEqual(sov);
  });

  it("dismissing costs nothing and frees the slot", () => {
    const g = sandboxGame();
    walkUntilSpawn(g);
    const before = { sov: g.state.ledger.sovereigns, mm: g.state.expedition.creditedLifetimeMm };
    run(g, "dismiss");
    expect(g.state.explore!.pending).toBeNull();
    expect(g.state.ledger.sovereigns).toBe(before.sov);
    expect(g.state.expedition.creditedLifetimeMm).toBe(before.mm);
    walkUntilSpawn(g);
    expect(g.state.explore!.pending).not.toBeNull();
  });

  it("variety: quiet stretches happen but never more than maxQuiet in a row", () => {
    const g = sandboxGame(42);
    let quietRun = 0, maxRun = 0, quiets = 0;
    for (let i = 0; i < 60; i++) {
      const before = g.trace.length;
      run(g, "walk 250");
      const evs = g.trace.slice(before).flatMap((t) => t.events);
      if (evs.some((e) => e.type === "QUIET_STRETCH")) { quiets++; quietRun++; maxRun = Math.max(maxRun, quietRun); } else quietRun = 0;
      if (g.state.explore!.pending) run(g, "dismiss");
    }
    expect(quiets).toBeGreaterThan(0);
    expect(maxRun).toBeLessThanOrEqual(2);
  });

  it("variety: rare encounters turn up less often than common ones", () => {
    const counts: Record<string, number> = {};
    for (let s = 0; s < 40; s++) {
      const g = sandboxGame(s);
      for (let i = 0; i < 20; i++) { run(g, "walk 250"); if (g.state.explore!.pending) run(g, "dismiss"); }
      for (const e of spawns(g)) counts[(e as any).rarity] = (counts[(e as any).rarity] ?? 0) + 1;
    }
    expect(counts.common ?? 0).toBeGreaterThan(counts.rare ?? 0);
    expect((counts.rare ?? 0) + (counts.uncommon ?? 0)).toBeGreaterThan(0);
  });

  it("exploration off means walking surfaces nothing", () => {
    const g = sandboxGame();
    run(g, "exploration off", "walk 1000");
    expect(spawns(g)).toHaveLength(0);
    expect(g.state.expedition.creditedLifetimeMm).toBe(1_000_000);
  });

  it("developer spawns are flagged and pay nothing", () => {
    const g = sandboxGame();
    run(g, "safe on", "dev spawn en.013", "encounter en.013", "hotspot 1", "finish");
    expect(g.state.bypassUsed).toBe(true);
    expect(g.trace.find((t) => t.action.type === "DEV_SPAWN")!.bypass).toBe(true);
    expect(g.state.ledger.sovereigns).toBe(0);
    expect(g.state.ledger.rewardIds).toEqual([]);
    expect(g.state.explore!.cs.evidence.map((e) => e.id)).toContain("ev.012"); // the experiment itself still works
    const rep = Game.replay(g.bundle, g.traceJsonl());
    expect(rep.ok).toBe(true);
    expect(rep.bypass).toBe(true);
  });

  it("repeatable encounters replay with fresh hotspots but no repeat rewards", () => {
    const g = sandboxGame();
    run(g, "walkto wp.plaza", "safe on", "encounter en.001", "hotspot 1", "hotspot 2", "lens cipher", "veil on", "hotspot 3", "finish");
    const sov = g.state.ledger.sovereigns;
    run(g, "encounter en.001", "hotspot 2", "finish");
    expect(g.state.ledger.sovereigns).toBe(sov);
    expect(g.state.explore!.completions["en.001"]).toBe(2);
    expect(g.state.explore!.cs.letters.map((l) => l.id)).toEqual(["lt.001"]);
  });

  it("conversations remember you: a second visit unlocks a new choice and effects apply once", () => {
    const g = sandboxGame();
    run(g, "walkto wp.footpath", "safe on", "encounter en.002", "finish", "talk dl.001", "continue", "continue", "choose 1", "continue", "continue");
    expect(g.state.explore!.cs.relationships["cc.001"]).toBe(1);
    run(g, "walkto wp.archive", "walkto wp.footpath", "safe on", "encounter en.002", "finish", "talk dl.001", "continue", "continue");
    const choices = () => g.trace.at(-1);
    expect(choices()).toBeDefined();
    const r = tryCmd(g, "choose dl.001/n.01/c3"); // "Back again" needs two visits
    expect(r.ok).toBe(true);
    run(g, "continue", "continue");
    expect(g.state.explore!.cs.relationships["cc.001"]).toBe(2);
    run(g, "walkto wp.archive", "walkto wp.footpath", "safe on", "encounter en.002", "finish", "talk dl.001", "continue", "continue", "choose dl.001/n.01/c4");
    expect(g.state.explore!.cs.claims.map((c) => c.statement)).toEqual(["st.002"]);
  });

  it("puzzles: wrong answers are free, hints step through, solving pays once", () => {
    const g = sandboxGame();
    run(g, "walkto wp.plaza", "walkto wp.footpath", "walkto wp.archive", "safe on", "encounter en.004", "finish");
    expect(g.state.explore!.cs.pendingPuzzles).toEqual(["pz.001", "pz.002", "pz.003", "pz.005", "pz.006"]);
    const sov = g.state.ledger.sovereigns;
    run(g, "puzzle pz.001 HULLO", "hint pz.001", "puzzle pz.001 hello", "puzzle pz.002 Clock", "puzzle pz.003 1");
    expect(g.state.explore!.cs.puzzlesSolved).toEqual(["pz.001", "pz.002", "pz.003"]);
    expect(g.state.ledger.sovereigns).toBe(sov + 20);
  });

  it("a sealed place offers its alternative from any safe stop", () => {
    const g = sandboxGame();
    run(g, "teleport 650 150", "safe on");
    expect(tryCmd(g, "encounter en.005 live").errorCode).toBe("E_PLACE_RESTRICTED");
    run(g, "teleport wp.rooms", "safe on", "encounter en.005 fallback");
    expect(g.state.explore!.cs.letters.map((l) => l.id)).toContain("lt.002");
  });

  it("@scope suffix only applies to content commands", () => {
    expect(parseCommand("encounter en.001 live @explore")).toMatchObject({ action: { scope: "explore" } });
    expect(() => parseCommand("walk 10 @explore")).toThrow();
  });

  it("dev resets touch one experiment only", () => {
    const g = sandboxGame();
    run(g, "walk 600", "safe on", "dev reset exploration");
    expect(g.state.explore!.bucketIndex).toBe(0);
    expect(g.state.expedition.creditedLifetimeMm).toBe(600_000);
    run(g, "dev reset ledger");
    expect(g.state.expedition.creditedLifetimeMm).toBe(0);
    expect(g.state.location.routeOffsetMm).toBe(600_000);
    run(g, "dev reset location");
    expect(g.state.location.routeOffsetMm).toBe(0);
  });
});
