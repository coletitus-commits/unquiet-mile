// Penumbral Spectacles and lenses in the Mechanics Sandbox (increment 2).

import { describe, expect, it } from "vitest";
import { FUNCTIONAL_LENSES, Game, LENSES } from "../src/engine";
import { sandboxGame, run, tryCmd } from "./helpers";

const evidence = (g: ReturnType<typeof sandboxGame>) => g.state.explore!.cs.evidence.map((e) => e.id).sort();

describe("Penumbral Spectacles", () => {
  it("lowering needs a safe stop; lifting is always allowed", () => {
    const g = sandboxGame();
    expect(tryCmd(g, "veil on").errorCode).toBe("E_UNSAFE");
    run(g, "safe on", "veil on");
    expect(g.state.veil?.state).toBe("VEIL");
    expect(tryCmd(g, "veil on").errorCode).toBe("E_ALREADY_DONE");
    run(g, "veil off");
    expect(g.state.veil?.state).toBe("WAKING");
    expect(g.state.veil?.toggles).toBe(2);
  });

  it("walking, teleporting or marking the stop unsafe lifts them", () => {
    const g = sandboxGame();
    run(g, "safe on", "veil on", "walk 5");
    expect(g.state.veil?.state).toBe("WAKING");
    run(g, "safe on", "veil on", "teleport wp.plaza");
    expect(g.state.veil?.state).toBe("WAKING");
    run(g, "safe on", "veil on", "safe off");
    expect(g.state.veil?.state).toBe("WAKING");
  });

  it("all nine lenses can be chosen; three are functional", () => {
    const g = sandboxGame();
    for (const l of LENSES.filter((x) => x !== "observer")) run(g, `lens ${l}`);
    expect(FUNCTIONAL_LENSES).toEqual(["observer", "victorian", "cipher"]);
    expect(tryCmd(g, "lens monocle").errorCode).toBe("E_BAD_ARGUMENT");
    const ev = g.trace.flatMap((t) => t.events).filter((e) => e.type === "LENS_SET");
    expect(ev.filter((e) => e.functional).map((e) => e.lens)).toEqual(["victorian", "cipher"]);
  });

  it("hidden hotspots answer only to the Veil and the right lens", () => {
    const g = sandboxGame();
    run(g, "walkto wp.plaza", "safe on", "encounter en.001");
    expect(tryCmd(g, "hotspot 3").errorCode).toBe("E_NOT_AVAILABLE");
    expect(tryCmd(g, "hotspot 4").errorCode).toBe("E_NOT_AVAILABLE");
    run(g, "veil on");
    expect(tryCmd(g, "hotspot 3").errorCode).toBe("E_NOT_AVAILABLE"); // observer lens
    run(g, "lens cipher", "hotspot 3");
    expect(g.state.explore!.cs.anomalies).toContain("st.001");
    expect(tryCmd(g, "hotspot 4").errorCode).toBe("E_NOT_AVAILABLE");
    run(g, "lens victorian", "hotspot 4", "finish");
    expect(evidence(g)).toContain("ev.014");
  });

  it("a Veil-only detail appears in a spontaneous anomaly", () => {
    const g = sandboxGame();
    run(g, "safe on", "dev spawn en.010", "encounter en.010");
    expect(tryCmd(g, "hotspot 2").errorCode).toBe("E_NOT_AVAILABLE");
    run(g, "veil on", "hotspot 2", "hotspot 1", "finish");
    expect(evidence(g)).toEqual(expect.arrayContaining(["ev.010", "ev.013"]));
  });

  it("veil state survives save, load and replay; dev reset clears only it", () => {
    const g = sandboxGame();
    run(g, "safe on", "lens cipher", "veil on");
    const rep = Game.replay(g.bundle, g.traceJsonl());
    expect(rep.ok).toBe(true);
    expect(rep.game.state.veil).toEqual(g.state.veil);
    run(g, "dev reset spectacles");
    expect(g.state.veil).toBeUndefined();
    expect(g.state.location.safe).toBe(true);
  });
});

describe("increment 3: puzzles and regard", () => {
  it("order and number puzzles accept the kit's answer forms", () => {
    const g = sandboxGame();
    run(g, "walkto wp.plaza", "walkto wp.footpath", "walkto wp.archive", "safe on", "encounter en.004", "finish");
    run(g, "puzzle pz.005 0,2,1");
    expect(g.state.explore!.cs.puzzlesSolved).not.toContain("pz.005");
    run(g, "puzzle pz.005 2,0,1", "puzzle pz.006 12", "puzzle pz.006 11");
    expect(g.state.explore!.cs.puzzlesSolved).toEqual(["pz.005", "pz.006"]);
  });

  it("a change in regard is reported as an event", () => {
    const g = sandboxGame();
    run(g, "walkto wp.footpath", "safe on", "encounter en.002", "finish", "talk dl.001", "continue", "continue", "choose 1");
    const ev = g.trace.flatMap((t) => t.events).filter((e) => e.type === "REGARD_CHANGED");
    expect(ev).toEqual([{ type: "REGARD_CHANGED", scope: "explore", character: "cc.001", delta: 1, value: 1 }]);
  });
});

describe("phase 2: creatures", () => {
  it("the gargoyles bicker before Grimsby notices you", () => {
    const g = sandboxGame();
    run(g, "walkto wp.footpath", "safe on", "encounter en.002", "finish", "talk dl.001");
    expect(g.state.dialogue!.nodeId).toBe("n.b1");
    expect(tryCmd(g, "choose 1").ok).toBe(false);
    run(g, "continue", "continue");
    expect(g.state.dialogue!.nodeId).toBe("n.01");
  });

  it("the Tall Listener remembers how you behaved", () => {
    const g = sandboxGame();
    run(g, "safe on", "dev spawn en.014", "encounter en.014", "finish", "talk dl.003", "choose 2");
    expect(g.state.explore!.cs.relationships["cc.004"]).toBe(1);
  });
});
