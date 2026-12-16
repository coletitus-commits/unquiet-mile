// Executable versions of the spec's Q20 acceptance tests that phase A can cover.
// Test IDs (P01...) match the spec so results can be reported against it.

import { describe, expect, it } from "vitest";
import { BundleError, Game, loadBundle, parseCommand } from "../src/engine";
import { cond, type Ctx } from "../src/engine/casework";
import { listActions } from "../src/engine/actions";
import { bundle, fixtureInput, newGame, run, tryCmd, types } from "./helpers";

const DETECTIVE_SCRIPT = [
  "case start case.qa-001",
  "talk dl.001", "choose 1", "continue", "continue",
  "walk 300", "safe on", "daylight on",
  "encounter en.001 live", "hotspot 1", "finish",
  "talk dl.002", "choose 1", "continue",
  "walk 400", "safe on",
  "encounter en.002 live", "hotspot 1", "finish",
  "puzzle pz.001 41", "hint pz.001", "puzzle pz.001 42",
  "theory q.01=a.002 q.02=a.004 cite ev.002",
];

const EXPEDITION_SCRIPT = [
  "mode expedition",
  "case start case.qa-001",
  "walk 1000", "walkto wp.p0",
  "encounter en.001 remote",
  "walkto wp.p2",
  "encounter en.002 remote",
  "theory q.01=a.002 q.02=a.004 cite ev.002",
];

function errorOf(g: Game, line: string) {
  const before = g.digest();
  const r = tryCmd(g, line);
  expect(r.ok, line).toBe(false);
  expect(g.digest(), `${line} must not change state`).toBe(before);
  return r.errorCode;
}

describe("P01 package import", () => {
  it("loads the valid fixture world and both cases", () => {
    const b = bundle();
    expect([...b.cases.keys()].sort()).toEqual(["case.qa-001", "case.qa-002"]);
  });

  const broken = (mut: (i: ReturnType<typeof fixtureInput>) => void) => {
    const i = fixtureInput();
    mut(i);
    try { loadBundle(i, { publicFixtureOnly: true }); } catch (e) { return (e as BundleError).problems; }
    throw new Error("expected rejection");
  };

  it("rejects a missing reference by neutral ID", () => {
    const p = broken((i) => { i.cases[0].case.beats[0].effects.push({ giveEvidence: "ev.099" }); });
    expect(p).toContainEqual({ code: "E_MISSING_REF", path: "b.001.effects[4]", id: "ev.099" });
  });
  it("rejects a duplicate ID", () => {
    const p = broken((i) => { i.cases[0].case.evidence.push({ ...i.cases[0].case.evidence[0] }); });
    expect(p.some((x) => x.code === "E_DUPLICATE_ID" && x.id === "ev.001")).toBe(true);
  });
  it("rejects an unsupported format version", () => {
    const p = broken((i) => { i.cases[1].cover.formatVersion = 2; });
    expect(p.some((x) => x.code === "E_UNSUPPORTED_VERSION")).toBe(true);
  });
  it("rejects unknown condition keys instead of silently unlocking", () => {
    const p = broken((i) => { i.cases[0].case.chapters[1].unlock = { teleported: true }; });
    expect(p.some((x) => x.code === "E_UNKNOWN_CONDITION")).toBe(true);
  });
  it("problem reports never contain story text", () => {
    const p = broken((i) => { i.cases[0].case.beats[0].effects.push({ playLine: "ln.999" }); });
    const blob = JSON.stringify(p);
    expect(blob).not.toMatch(/crate|tag|clerk|porter/i);
  });
  it("a rejected import leaves an existing game untouched", () => {
    const g = newGame();
    run(g, "case start case.qa-001");
    const d = g.digest();
    expect(() => loadBundle({ ...fixtureInput(), world: { ...fixtureInput().world, formatVersion: 9 } })).toThrow(BundleError);
    expect(g.digest()).toBe(d);
  });
});

describe("P02 shared condition semantics", () => {
  it("handles missing flags, boundaries and AND/OR/NOT/default", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 300");
    const def = g.bundle.cases.get("case.qa-001")!;
    const ctx: Ctx = { bundle: g.bundle, s: g.state, events: [] };
    const c = (x: unknown) => cond(ctx, def, g.state.case!, x);
    expect(c({ flag: "f.009" })).toBe(false);
    expect(c({ distance: { scope: "case", atLeastM: 300 } })).toBe(true); // inclusive boundary
    expect(c({ distance: { scope: "case", atLeastM: 300.001 } })).toBe(false);
    expect(c({ all: [{ always: true }, { flag: "f.009" }] })).toBe(false);
    expect(c({ any: [{ flag: "f.009" }, { chapter: "ch.02" }] })).toBe(true);
    expect(c({ not: { flag: "f.009" } })).toBe(true);
    expect(c({ unknownKey: 1 })).toBe(false);
    expect(c({})).toBe(false);
    expect(c({ claimed: "st.001" })).toBe(false); // dialogue not played yet
    expect(c({ mode: "detective" })).toBe(true);
    expect(c({ daylight: true })).toBe(false); // unknown daylight is not daylight
  });

  it("chance is seeded: same seed and visits give the same roll", () => {
    const roll = (seed: number) => {
      const g = new Game(bundle(), undefined, { seed });
      run(g, "case start case.qa-001");
      const ctx: Ctx = { bundle: g.bundle, s: g.state, events: [] };
      return cond(ctx, g.bundle.cases.get("case.qa-001")!, g.state.case!, { chance: 0.5 });
    };
    expect(roll(42)).toBe(roll(42));
    const rolls = new Set(Array.from({ length: 16 }, (_, i) => roll(i)));
    expect(rolls.size).toBe(2);
  });
});

describe("P03-P05 simulated walking", () => {
  it("P03: walking 300 m credits exactly 300,000 mm, 18 sovereigns, and P1 only opens with its gates", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 260");
    expect(g.state.location.nearby).toContain("pl.qa-p1"); // 40 m away: nearby...
    expect(errorOf(g, "encounter en.001 live")).toBe("E_NOT_AVAILABLE"); // ...but the 300 m beat is locked
    run(g, "walk 40");
    expect(g.state.expedition.creditedLifetimeMm).toBe(300_000);
    expect(g.state.ledger.sovereigns).toBe(18);
    expect(errorOf(g, "encounter en.001 live")).toBe("E_UNSAFE");
    run(g, "safe on");
    expect(errorOf(g, "encounter en.001 live")).toBe("E_NOT_DAYLIGHT");
    run(g, "daylight on", "encounter en.001 live");
    expect(g.state.scene).toEqual({ encounterId: "en.001", via: "live" });
  });

  it("P04: teleporting gives proximity, never distance or currency", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "teleport wp.p2");
    expect(g.state.location.nearby).toContain("pl.qa-p2");
    expect(g.state.expedition.creditedLifetimeMm).toBe(0);
    expect(g.state.ledger.sovereigns).toBe(0);
    expect(g.state.case!.chapters).toEqual(["ch.01"]);
  });

  it("P05: gates fire in distance order and nothing is credited past the route end", () => {
    const g = newGame();
    const [, walk] = run(g, "case start case.qa-001", "walk 1200");
    expect(g.state.expedition.creditedLifetimeMm).toBe(1_000_000);
    const atMm = walk.events.filter((e) => e.atMm !== undefined).map((e) => e.atMm as number);
    expect(atMm).toEqual([...atMm].sort((a, b) => a - b));
    const ch2 = walk.events.find((e) => e.type === "CHAPTER_OPENED" && e.id === "ch.02");
    expect(ch2?.atMm).toBe(300_000);
    expect(walk.events.at(-1)).toMatchObject({ type: "ROUTE_END", requestedMm: 1_200_000, travelledMm: 1_000_000 });
    const [more] = run(g, "walk 50");
    expect(types(more)).toEqual(["ROUTE_END"]);
    expect(g.state.expedition.creditedLifetimeMm).toBe(1_000_000);
  });

  it("walking back along the route credits path length, not displacement", () => {
    const g = newGame();
    run(g, "walk 700", "walkto wp.p1");
    expect(g.state.expedition.creditedLifetimeMm).toBe(1_100_000);
  });
});

describe("P06 radius, hysteresis and fix quality", () => {
  it("entry is inclusive at 40 m, drift does not spam, exit only beyond 60 m", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 300", "teleport 0 0");
    const [enter] = run(g, "teleport 260 0");
    expect(types(enter)).toContain("PLACE_NEARBY");
    for (const x of [261, 259, 261, 259]) expect(types(run(g, `teleport ${x} 0`)[0])).not.toContain("PLACE_NEARBY");
    const [stillNear] = run(g, "teleport 241 0"); // 59 m
    expect(types(stillNear)).not.toContain("PLACE_LEFT");
    const [left] = run(g, "teleport 239 0"); // 61 m
    expect(types(left)).toContain("PLACE_LEFT");
  });

  it("the nearby alert fires once per approach with a 5-minute cooldown", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 300", "teleport 0 0");
    const alerts = () => g.trace.flatMap((t) => t.events).filter((e) => e.type === "NEARBY_ALERT").length;
    run(g, "teleport 190 0");
    expect(alerts()).toBe(1);
    run(g, "teleport 150 0", "teleport 0 0", "teleport 190 0");
    expect(alerts()).toBe(1); // re-entered within 5 minutes
    run(g, "teleport 0 0", "advance 301", "teleport 190 0");
    expect(alerts()).toBe(2);
  });

  it("a stale or poor fix blocks the live scene but offers the fallback", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 300", "safe on", "daylight on", "fix stale");
    expect(errorOf(g, "encounter en.001 live")).toBe("E_POOR_FIX");
    run(g, "fix restore", "fix accuracy 40");
    expect(errorOf(g, "encounter en.001 live")).toBe("E_POOR_FIX");
    run(g, "encounter en.001 fallback");
    expect(g.state.scene?.via).toBe("fallback");
  });
});

describe("P07 safety guards and the illustrated alternative", () => {
  it("unsafe, moving, unknown, night and restricted all refuse the live scene", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 300");
    expect(errorOf(g, "encounter en.001 live")).toBe("E_UNSAFE"); // unknown = unsafe
    run(g, "safe on", "stationary off");
    expect(errorOf(g, "encounter en.001 live")).toBe("E_MOVING");
    run(g, "stationary on", "daylight off");
    expect(errorOf(g, "encounter en.001 live")).toBe("E_NOT_DAYLIGHT");
    // Night: the illustrated alternative is available without extra distance or time.
    const [fb] = run(g, "encounter en.001 fallback", "hotspot 1", "finish").slice(-1);
    expect(types(fb)).toContain("ENCOUNTER_COMPLETED");
    expect(g.state.case!.evidence.map((e) => e.id)).toEqual(["ev.001"]);
  });

  it("a restricted place can never be entered live but its alternative works from any safe stop", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 300", "safe on", "daylight on", "encounter en.001 live", "hotspot 1", "finish", "walk 400");
    expect(g.state.case!.chapters).toContain("ch.03");
    run(g, "teleport 500 300", "safe on");
    expect(errorOf(g, "encounter en.004 live")).toBe("E_PLACE_RESTRICTED");
    run(g, "teleport wp.p0", "safe on", "encounter en.004 fallback");
    expect(g.state.case!.encounters).toContain("en.004");
    expect(g.state.case!.anomalies).toContain("st.004");
  });

  it("opening any scene needs a stop; walking suspends an open scene without losing it", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 300", "safe on", "daylight on", "encounter en.001 live");
    const [w] = run(g, "walk 5");
    expect(types(w)).toContain("SCENE_SUSPENDED");
    expect(g.state.case!.encounters).not.toContain("en.001");
    run(g, "teleport wp.p1", "safe on", "encounter en.001 live");
    expect(g.state.scene).not.toBeNull();
  });
});

describe("P08 rejected input and duplicates", () => {
  it("vehicle, drift, standing and unavailable sources credit nothing", () => {
    for (const a of ["vehicle", "drift", "standing", "unavailable"]) {
      const g = newGame();
      run(g, `activity ${a}`);
      expect(errorOf(g, "walk 300")).toBe("E_ACTIVITY_REJECTED");
      expect(g.state.expedition.creditedLifetimeMm).toBe(0);
    }
  });
  it("invalid numbers are rejected", () => {
    const g = newGame();
    expect(() => parseCommand("walk abc")).toThrow();
    expect(errorOf(g, "walk 0")).toBe("E_BAD_ARGUMENT");
    expect(errorOf(g, "walk -5")).toBe("E_BAD_ARGUMENT");
    expect(errorOf(g, "walk 999999")).toBe("E_BAD_ARGUMENT");
    expect(g.step({ type: "WALK", meters: Number.NaN }).errorCode).toBe("E_BAD_ARGUMENT");
    expect(g.step({ type: "WALK", meters: Infinity }).errorCode).toBe("E_BAD_ARGUMENT");
  });
  it("a duplicate action ID applies at most once, even after a save round-trip", () => {
    const g = newGame();
    const req = { actionId: "qa-run-0001", action: { type: "WALK" as const, meters: 400 } };
    expect(g.step(req).ok).toBe(true);
    const dup = g.step(req);
    expect(dup.duplicate).toBe(true);
    expect(g.state.expedition.creditedLifetimeMm).toBe(400_000);
    const g2 = Game.importSave(g.bundle, g.exportSave());
    expect(g2.step(req).duplicate).toBe(true);
    expect(g2.state.expedition.creditedLifetimeMm).toBe(400_000);
  });
  it("a stale expected revision is refused", () => {
    const g = newGame();
    run(g, "walk 10");
    const r = g.step({ action: { type: "WALK", meters: 10 }, expectedRevision: 0 });
    expect(r.errorCode).toBe("E_STALE_STATE");
    expect(g.state.revision).toBe(1);
  });
});

describe("P10-P11 evidence, claims, proofs and puzzles", () => {
  it("P10: a hotspot grants one evidence item; a claim is not a fact; revisits are remembered", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 300", "safe on", "daylight on", "encounter en.001 live", "hotspot 1");
    expect(errorOf(g, "hotspot 1")).toBe("E_ALREADY_COLLECTED");
    run(g, "finish");
    expect(g.state.case!.evidence.map((e) => e.id)).toEqual(["ev.001"]);
    run(g, "talk dl.002");
    expect(g.state.case!.claims.map((c) => c.statement)).toContain("st.002");
    expect(g.state.case!.proven).not.toContain("st.002"); // witness claim only
    const shown = listActions(g).filter((a) => a.action.type === "CHOOSE").map((a) => a.id);
    expect(shown).toEqual(["choose dl.002/n.01/c1", "choose dl.002/n.01/c2"]); // evidence-gated choice visible
    run(g, "leave");
    run(g, "talk dl.002");
    expect(g.trace.at(-1)!.events.map((e) => e.type)).toContain("DIALOGUE_RESUMED");
    expect(g.state.case!.visits["pl.qa-p1"].count).toBe(1);
  });

  it("dialogue effects apply once even if a node is replayed", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 300", "safe on", "daylight on", "encounter en.001 live", "hotspot 1", "finish", "talk dl.002", "choose 1");
    expect(g.state.case!.relationships["cc.002"]).toBe(1);
    run(g, "continue");
    expect(g.state.case!.pendingDialogues).not.toContain("dl.002");
    expect(errorOf(g, "talk dl.002")).toBe("E_ALREADY_DONE");
    expect(g.state.case!.relationships["cc.002"]).toBe(1);
  });

  it("P11: undiscovered evidence and wrong answers are recoverable; proof only when its rule holds", () => {
    const g = newGame();
    const script = DETECTIVE_SCRIPT.slice(0, -4); // stop before the puzzle
    run(g, ...script);
    expect(g.state.case!.proven).toEqual(["st.002", "st.003"]);
    expect(g.state.case!.conclusionOpen).toBe(false);
    expect(errorOf(g, "theory q.01=a.002 q.02=a.005 cite ev.002")).toBe("E_NOT_AVAILABLE");
    const [wrong] = run(g, "puzzle pz.001 41");
    expect(types(wrong)).toEqual(["PUZZLE_INCORRECT"]);
    run(g, "hint pz.001", "puzzle pz.001 42");
    expect(g.state.case!.proven).toEqual(["st.002", "st.003", "st.005"]);
    expect(g.state.case!.conclusionOpen).toBe(true);
    expect(errorOf(g, "theory q.01=a.002 q.02=a.004 cite ev.003")).toBe("E_UNDISCOVERED_EVIDENCE");
    expect(errorOf(g, "theory q.01=a.002 q.02=a.004")).toBe("E_NEED_CITATIONS");
    expect(errorOf(g, "theory q.01=a.002 cite ev.002")).toBe("E_INCOMPLETE");
    run(g, "theory q.01=a.002 q.02=a.004 cite ev.002");
    expect(g.state.case!.verdict?.outcome).toBe("oc.01");
  });
});

describe("P12-P13 modes, closure and abandonment", () => {
  const finish = (script: string[]) => { const g = newGame(); run(g, ...script); return g; };

  it("P12: Detective and Expedition both finish with the same essential facts", () => {
    const d = finish(DETECTIVE_SCRIPT), e = finish(EXPEDITION_SCRIPT);
    for (const g of [d, e]) {
      expect(g.state.case!.status).toBe("closed");
      expect(g.state.case!.verdict?.outcome).toBe("oc.01");
      expect(g.state.world.worldFlags).toEqual(["w.qa-001.001"]);
    }
    expect(e.state.case!.proven).toEqual(d.state.case!.proven);
    expect(e.state.case!.evidence.map((x) => x.id).sort()).toEqual(d.state.case!.evidence.map((x) => x.id).sort());
    expect(d.state.case!.autoResolved).toEqual([]);
    expect(e.state.case!.autoResolved).toEqual(["dl.001", "dl.002", "pz.001"]); // recaps, not independent deductions
  });

  it("P12: switching to Expedition mid-case resolves what is waiting without duplicate grants", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "talk dl.001", "choose 1");
    const claims = g.state.case!.claims.length;
    run(g, "mode expedition");
    expect(g.state.dialogue).toBeNull();
    expect(g.state.case!.dialoguesDone).toContain("dl.001");
    expect(g.state.case!.claims.length).toBe(claims); // already-made claims are not duplicated
  });

  it("P13: closing twice is refused; staged effects commit exactly once", () => {
    const g = finish(DETECTIVE_SCRIPT);
    expect(errorOf(g, "theory q.01=a.002 q.02=a.004 cite ev.002")).toBe("E_CASE_CLOSED");
    expect(g.state.world.archive).toEqual(["case.qa-001/ev.001", "case.qa-001/ev.002"]);
    expect(g.state.world.persistentPlaceStates).toEqual({ "pl.qa-p2": "ps.001" });
    expect(g.state.ledger.rewardIds).toEqual(["case-close:case.qa-001"]);
    expect(g.state.ledger.sovereigns).toBe(43 + 50); // 700 m of distance + first closure
    expect(errorOf(g, "case start case.qa-001")).toBe("E_CASE_COMPLETED");
  });

  it("P13: abandoning discards staged effects and leaves the world and earned distance alone", () => {
    const g = finish(DETECTIVE_SCRIPT);
    const world = JSON.stringify(g.state.world.worldFlags);
    run(g, "case start case.qa-002", "teleport wp.p0", "route rt.main", "walk 1000", "safe on", "encounter en.001 live");
    const credited = g.state.expedition.creditedLifetimeMm, sov = g.state.ledger.sovereigns;
    expect(() => parseCommand("case abandon")).toThrow(/E_BAD_ARGUMENT/);
    expect(errorOf(g, "case abandon nope")).toBe("E_CONFIRM_REQUIRED");
    run(g, "case abandon confirm");
    expect(g.state.case).toBeNull();
    expect(JSON.stringify(g.state.world.worldFlags)).toBe(world);
    expect(g.state.world.completedCases).toEqual(["case.qa-001"]);
    expect(g.state.world.closedCases["case.qa-001"].status).toBe("closed");
    expect(g.state.expedition.creditedLifetimeMm).toBe(credited);
    expect(g.state.ledger.sovereigns).toBe(sov);
  });
});

describe("P19 distance economy", () => {
  it("entitlement is 100 then 200 across exact miles", () => {
    const g = newGame();
    run(g, "route rt.long", "walk 1609.344");
    expect(g.state.ledger.distanceAwardEntitlement).toBe(100);
    run(g, "walk 1609.344");
    expect(g.state.expedition.creditedLifetimeMm).toBe(3_218_688);
    expect(g.state.ledger.distanceAwardEntitlement).toBe(200);
    expect(g.state.ledger.sovereigns).toBe(200);
  });
  it("optional encounters award once; replays award nothing", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "walk 1000", "safe on", "encounter en.003 live", "finish");
    expect(g.state.ledger.rewardIds).toEqual(["encounter:case.qa-001/en.003"]);
    expect(errorOf(g, "encounter en.003 live")).toBe("E_ALREADY_DONE");
  });
});

describe("P24-P26 saves, command parity and replay", () => {
  it("P24: export/import resumes the same state, mid-dialogue", () => {
    const g = newGame();
    run(g, "case start case.qa-001", "talk dl.001");
    const g2 = Game.importSave(g.bundle, g.exportSave());
    expect(g2.digest()).toBe(g.digest());
    run(g2, "choose 1");
    expect(g.state.dialogue?.nodeId).toBe("n.01"); // the clone is isolated
  });

  it("P24/P28: corrupt, oversized, wrong-version and forged saves are refused", () => {
    const g = newGame();
    run(g, "walk 100");
    const good = JSON.parse(g.exportSave());
    const bad = (mut: (d: any) => void) => { const d = structuredClone(good); mut(d); return () => Game.importSave(g.bundle, JSON.stringify(d)); };
    expect(() => Game.importSave(g.bundle, "{not json")).toThrow(/E_SAVE_MALFORMED/);
    expect(() => Game.importSave(g.bundle, "x".repeat(5 * 1024 * 1024 + 1))).toThrow(/E_SAVE_TOO_LARGE/);
    expect(bad((d) => { d.schemaVersion = 99; })).toThrow(/E_SAVE_VERSION/);
    expect(bad((d) => { d.origin = "VERIFIED_ANDROID"; })).toThrow(/E_SAVE_ORIGIN/);
    expect(bad((d) => { d.state.origin = "VERIFIED_ANDROID"; })).toThrow(/E_SAVE_ORIGIN/);
    expect(bad((d) => { d.packages[0].fingerprint = "0000"; })).toThrow(/E_SAVE_VERSION/);
    expect(bad((d) => { d.state.expedition.creditedLifetimeMm = -1; })).toThrow(/E_SAVE_MALFORMED/);
  });

  it("P25: the click path and the command path reach the same state", () => {
    const a = newGame(), b = newGame();
    run(a, ...DETECTIVE_SCRIPT);
    for (const line of DETECTIVE_SCRIPT) {
      const p = parseCommand(line);
      if (p.kind === "action") b.step(JSON.parse(JSON.stringify(p.action)));
    }
    expect(b.digest()).toBe(a.digest());
  });

  it("P26: a trace replays from a clean start to the same digest; tampering is detected", () => {
    const g = newGame();
    run(g, ...DETECTIVE_SCRIPT);
    tryCmd(g, "walk -1");
    const jsonl = g.traceJsonl();
    const rep = Game.replay(g.bundle, jsonl);
    expect(rep.ok).toBe(true);
    expect(rep.game.digest()).toBe(g.digest());
    const tampered = jsonl.replace('"meters":300', '"meters":301');
    expect(Game.replay(g.bundle, tampered).ok).toBe(false);
  });

  it("traces carry IDs and numbers, never story text", () => {
    const g = newGame();
    run(g, ...DETECTIVE_SCRIPT);
    expect(g.traceJsonl()).not.toMatch(/crate|clerk|porter|receipt|lamp/i);
  });
});

describe("P28 public-build scope", () => {
  it("a package not marked as a test case cannot be loaded into the public build", () => {
    const i = fixtureInput();
    i.cases[0].cover.testCase = false;
    expect(() => loadBundle(i, { publicFixtureOnly: true })).toThrow(/E_SCOPE/);
  });
});

describe("P31-P32 accessibility of the essential path and package reuse", () => {
  it("P31: the whole case finishes with zero currency, no optional encounters and no live AR", () => {
    const g = newGame();
    run(g, ...EXPEDITION_SCRIPT);
    expect(g.state.case!.status).toBe("closed");
    expect(g.state.case!.encounters.every((id) => ["en.001", "en.002"].includes(id))).toBe(true);
  });

  it("P32: the second fixture package runs on the same engine without code changes", () => {
    const g = newGame();
    run(g, "case start case.qa-002", "walk 1000", "safe on", "encounter en.001 live", "finish");
    run(g, "puzzle pz.001 1");
    expect(g.state.case!.conclusionOpen).toBe(true);
    run(g, "theory q.01=a.001");
    expect(g.state.case!.verdict?.outcome).toBe("oc.01");
  });
});
