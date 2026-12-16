// Increment 4: equipment and shop, confrontations, commitments, rival league.

import { describe, expect, it } from "vitest";
import { Game } from "../src/engine";
import { myParts, scoreOf } from "../src/engine/mechanics";
import { weekMm } from "../src/engine/casework";
import { sandboxGame, run, tryCmd } from "./helpers";

const events = (g: Game, type: string) => g.trace.flatMap((t) => t.events).filter((e) => e.type === type);

describe("equipment and shop", () => {
  it("buying spends fictional sovereigns; you can't buy what you can't afford or already own", () => {
    const g = sandboxGame();
    expect(tryCmd(g, "buy it.codex").errorCode).toBe("E_NOT_AVAILABLE");
    run(g, "walk 1000");
    const before = g.state.ledger.sovereigns;
    expect(before).toBeGreaterThanOrEqual(30);
    run(g, "safe on", "buy it.codex");
    expect(g.state.ledger.sovereigns).toBe(before - 30);
    expect(tryCmd(g, "buy it.codex").errorCode).toBe("E_ALREADY_DONE");
    expect(tryCmd(g, "buy it.compass").errorCode).toBe("E_ALREADY_DONE"); // starter
  });

  it("the compass points to the nearest public place and never to a private one", () => {
    const g = sandboxGame();
    run(g, "safe on", "compass");
    const r = events(g, "COMPASS_READING").at(-1)!;
    expect(r.kind).toBe("place");
    expect(r.target).not.toBe("pl.sb-rooms");
    expect(typeof r.bearingDeg).toBe("number");
  });
});

describe("confrontations", () => {
  it("strike, identify through the Veil, cast the weakness, banish, paid once", () => {
    const g = sandboxGame();
    run(g, "safe on", "confront cr.001");
    expect(tryCmd(g, "identify").errorCode).toBe("E_NOT_AVAILABLE"); // no Veil, no codex
    expect(tryCmd(g, "banish").errorCode).toBe("E_NOT_AVAILABLE");
    run(g, "veil on", "identify");
    expect(events(g, "WEAKNESS_FOUND").at(-1)!.weakness).toBe("sp.chime");
    run(g, "cast sp.chime");
    expect(g.state.fight!.integrity).toBe(4);
    run(g, "strike");
    expect(g.state.fight!.integrity).toBe(2);
    const sov = g.state.ledger.sovereigns;
    run(g, "banish");
    expect(g.state.fight).toBeUndefined();
    expect(g.state.ledger.sovereigns).toBe(sov + 10);
    expect(g.state.bestiary).toEqual(["cr.001"]);
    run(g, "confront cr.001", "strike", "strike", "strike", "banish");
    expect(g.state.ledger.sovereigns).toBe(sov + 10); // no repeat reward
  });

  it("observing reveals tells in order, one per turn, and then there's nothing more to notice", () => {
    const g = sandboxGame();
    run(g, "safe on", "confront cr.002", "observe", "observe", "observe");
    expect(events(g, "TELL_NOTICED").map((e) => e.index)).toEqual([0, 1, 2]);
    expect(g.state.fight!.tells).toBe(3);
    expect(tryCmd(g, "observe").errorCode).toBe("E_ALREADY_DONE");
  });

  it("puzzle banishment: the right rite works at full strength, a wrong one only costs a turn", () => {
    const g = sandboxGame();
    run(g, "safe on", "confront cr.002", "rite sg.key sg.moon sg.salt");
    expect(events(g, "RITE_FAILED").at(-1)!.correctPlaces).toBe(1);
    expect(g.state.fight!.turn).toBe(1);
    expect(tryCmd(g, "rite sg.nope").errorCode).toBe("E_BAD_ARGUMENT");
    const sov = g.state.ledger.sovereigns;
    run(g, "rite sg.moon sg.key sg.salt");
    expect(g.state.fight).toBeUndefined();
    const end = events(g, "CONFRONTATION_ENDED").at(-1)!;
    expect([end.outcome, end.via]).toEqual(["banished", "rite"]);
    expect(g.state.ledger.sovereigns).toBe(sov + 20);
    expect(g.state.bestiary).toEqual(["cr.002"]);
  });

  it("nonviolent ending: the right offering calms it, pays the same, and it's remembered as befriended", () => {
    const g = sandboxGame();
    run(g, "safe on", "confront cr.003", "soothe of.biscuit");
    expect(events(g, "SOOTHE_REFUSED")).toHaveLength(1);
    expect(tryCmd(g, "soothe of.nothing").errorCode).toBe("E_UNKNOWN_ID");
    run(g, "soothe of.name");
    expect(events(g, "CONFRONTATION_ENDED").at(-1)!.outcome).toBe("pacified");
    expect(g.state.befriended).toEqual(["cr.003"]);
    expect(g.state.ledger.sovereigns).toBe(30);
  });

  it("running out of resolve, retreating or walking away all end it with no penalty", () => {
    const g = sandboxGame();
    run(g, "safe on", "confront cr.003");
    const sov = g.state.ledger.sovereigns;
    for (let i = 0; i < 3; i++) run(g, "strike");
    expect(g.state.fight).toBeUndefined();
    expect(events(g, "CONFRONTATION_ENDED").at(-1)!.outcome).toBe("withdrew");
    run(g, "confront cr.003", "retreat");
    expect(events(g, "CONFRONTATION_ENDED").at(-1)!.outcome).toBe("retreated");
    run(g, "confront cr.003", "walk 10");
    expect(events(g, "CONFRONTATION_ENDED").at(-1)!.outcome).toBe("interrupted");
    expect(g.state.ledger.sovereigns).toBeGreaterThanOrEqual(sov);
  });

  it("the watch absorbs the first blow, the lantern and defending soften the rest", () => {
    const g = sandboxGame();
    run(g, "dev grant all", "safe on", "dev creature cr.003", "strike");
    expect(events(g, "WARD_ABSORBED")).toHaveLength(1);
    expect(g.state.fight!.resolve).toBe(12);
    run(g, "use it.lantern");
    expect(g.state.fight!.resolve).toBe(10);
    run(g, "defend");
    expect(g.state.fight!.resolve).toBe(9);
    run(g, "use it.disruptor");
    expect(g.state.fight!.integrity).toBe(20 - 2 - 4);
  });

  it("balance can be tuned, and tuning replays deterministically", () => {
    const g = sandboxGame();
    run(g, "dev tune strike 10", "safe on", "confront cr.001", "strike", "banish");
    expect(events(g, "CONFRONTATION_ENDED").at(-1)!.outcome).toBe("banished");
    expect(tryCmd(g, "dev tune strike 99").errorCode).toBe("E_BAD_ARGUMENT");
    const rep = Game.replay(g.bundle, g.traceJsonl());
    expect(rep.ok).toBe(true);
    expect(rep.bypass).toBe(true);
  });
});

describe("walking commitments", () => {
  it("meeting your own weekly figure pays once per week; missing it costs nothing", () => {
    const g = sandboxGame();
    run(g, "commit 1000", "walk 600");
    expect(events(g, "COMMITMENT_MET")).toHaveLength(0);
    const sov = g.state.ledger.sovereigns;
    run(g, "walk 500");
    expect(events(g, "COMMITMENT_MET")).toHaveLength(1);
    expect(g.state.ledger.sovereigns).toBeGreaterThanOrEqual(sov + 25);
    run(g, "walk 900");
    expect(events(g, "COMMITMENT_MET")).toHaveLength(1);
    expect(tryCmd(g, "commit 10").errorCode).toBe("E_BAD_ARGUMENT");
  });
});

describe("rival league", () => {
  const score = (g: Game) => { const ctx = { bundle: g.bundle, s: g.state, events: [] }; return scoreOf(ctx, myParts(ctx)); };

  it("combined score: walking counts only up to your own weekly goal, so extra distance never helps", () => {
    const g = sandboxGame();
    run(g, "commit 1000", "walk 500");
    expect(weekMm(g.state)).toBe(500_000);
    expect(score(g)).toBe(175); // 35 x 1/2, in tenths
    run(g, "walk 500");
    expect(score(g)).toBe(350);
    run(g, "walk 500");
    expect(weekMm(g.state)).toBe(1_500_000);
    expect(score(g)).toBe(350); // capped at your goal
  });

  it("combined score: investigation, puzzles and supernatural finds count; developer actions don't; rest costs nothing", () => {
    const g = sandboxGame();
    run(g, "safe on", "confront cr.002", "rite sg.moon sg.key sg.salt");
    expect(g.state.weekTally).toMatchObject({ puzzles: 1, supernatural: 1, invest: 0 });
    const s1 = score(g);
    expect(s1).toBe(Math.floor((1 / 4) * 250) + Math.floor((1 / 5) * 100));
    run(g, "dev creature cr.001", "retreat", "dev grant all");
    expect(score(g)).toBe(s1);
    // Resting: time passes, nothing is walked, and nothing earned this week goes down.
    run(g, `time ${new Date(Date.parse(g.state.clock.now) + 3_600_000).toISOString()}`);
    expect(score(g)).toBe(s1);
  });

  it("beating a rival at their specialty brings a second, different letter", () => {
    const g = sandboxGame();
    run(g, "league on", "safe on", "confront cr.003", "soothe of.name");
    const kinds = events(g, "RIVAL_LETTER").filter((e) => e.rival === "rv.004").map((e) => e.kind);
    expect(kinds).toContain("specialty");
  });

  it("passing a rival sends one letter per rival per week, on the combined score", () => {
    const g = sandboxGame();
    run(g, "league on");
    expect(events(g, "RIVAL_LETTER")).toHaveLength(0);
    run(g, "walk 1500");
    const first = events(g, "RIVAL_LETTER").map((e) => e.rival);
    expect(first.length).toBeGreaterThan(0);
    run(g, "walk 100");
    expect(events(g, "RIVAL_LETTER").length).toBe(first.length);
    expect(g.state.league!.letters.length).toBe(first.length);
  });
});
