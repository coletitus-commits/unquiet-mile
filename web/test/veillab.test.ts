// Veil Lab: the Veil as a second reality, lenses with purposes, lantern light, instruments in the scene.

import { describe, expect, it } from "vitest";
import { Game } from "../src/engine";
import { sandboxGame, run, tryCmd } from "./helpers";

const ev = (g: Game, type: string) => g.trace.flatMap((t) => t.events).filter((e) => e.type === type);
const visible = (g: Game) => g.state.veilLab!.visible;

describe("Veil Lab", () => {
  it("needs a safe stop, and walking away ends it with nothing lost", () => {
    const g = sandboxGame();
    expect(tryCmd(g, "vl enter vs.001").errorCode).toMatch(/E_MOVING|E_UNSAFE/);
    run(g, "safe on", "vl enter vs.001");
    expect(g.state.veilLab!.scene).toBe("vs.001");
    run(g, "walk 10");
    expect(g.state.veilLab).toBeUndefined();
    expect(ev(g, "VL_LEFT").at(-1)!.reason).toBe("moving");
  });

  it("paired realities: things change, appear and disappear when you switch, and switch back", () => {
    const g = sandboxGame();
    run(g, "safe on", "vl enter vs.002");
    const waking = visible(g).slice();
    expect(waking).toEqual(["vo.201", "vo.203", "vo.204", "vo.206"]);
    run(g, "vl veil on");
    expect(visible(g)).toEqual(["vo.201", "vo.202", "vo.203", "vo.204", "vo.205", "vo.206"]);
    expect(tryCmd(g, "vl inspect vo.201").ok).toBe(true);
    expect(ev(g, "VL_INSPECTED").at(-1)!.text).toMatch(/newspaper/);
    run(g, "vl veil off");
    expect(visible(g)).toEqual(waking);
    run(g, "vl inspect vo.201");
    expect(ev(g, "VL_INSPECTED").at(-1)!.text).toBe("An empty bench.");
  });

  it("each lens shows its own category of things", () => {
    const g = sandboxGame();
    run(g, "safe on", "vl enter vs.002", "vl veil on");
    const seen: Record<string, string[]> = {};
    for (const l of ["spectral", "cipher", "residual", "aetheric", "chronoscopic"]) { run(g, `vl lens ${l}`); seen[l] = visible(g).filter((id) => !["vo.201", "vo.202", "vo.203", "vo.204", "vo.205", "vo.206"].includes(id)); }
    expect(seen).toEqual({ spectral: [], cipher: ["vo.210"], residual: ["vo.207"], aetheric: ["vo.209"], chronoscopic: ["vo.208"] });
    run(g, "vl lens aetheric", "vl inspect vo.203");
    expect(ev(g, "VL_INSPECTED").at(-1)!.text).toMatch(/weakness/);
    expect(tryCmd(g, "vl lens rose-tinted").errorCode).toBe("E_BAD_ARGUMENT");
  });

  it("darkness experiment: dark Veil, lantern reveals what it points at, eyes flee, the moth comes", () => {
    const g = sandboxGame();
    run(g, "safe on", "vl enter vs.001");
    expect(visible(g)).toEqual(["vo.101", "vo.105"]);
    expect(tryCmd(g, "vl lantern on").errorCode).toBe("E_NOT_AVAILABLE"); // only in the Veil
    run(g, "vl veil on");
    expect(ev(g, "VL_VEIL").at(-1)).toMatchObject({ dark: true, sound: "drone" });
    expect(visible(g)).toEqual(["vo.103", "vo.105"]); // just the eyes and the guttering lamp
    run(g, "vl lantern on", "vl aim 170 380");
    expect(visible(g)).toContain("vo.102");
    expect(visible(g)).not.toContain("vo.101");
    run(g, "vl lens cipher", "vl inspect vo.102");
    expect(ev(g, "VL_INSPECTED").at(-1)!.text).toMatch(/STRIKE THE STONE/);
    run(g, "vl lens penumbral", "vl aim 850 430");
    expect(ev(g, "VL_REACTED").at(-1)).toMatchObject({ id: "vo.103", how: "retreats" });
    expect(visible(g)).not.toContain("vo.103");
    run(g, "vl aim 330 700");
    const before = g.state.veilLab!.pos["vo.104"];
    expect(ev(g, "VL_REACTED").some((e) => e.id === "vo.104" && e.how === "approaches")).toBe(true);
    expect(before).toBeDefined();
    run(g, "vl use it.watch");
    expect(g.state.veilLab!.pos["vo.104"]).toBeUndefined();
  });

  it("instruments: the fork opens the arch and reveals what it hid; receiver and magnifier", () => {
    const g = sandboxGame();
    run(g, "safe on", "vl enter vs.001", "vl veil on", "vl lantern on", "vl aim 500 520");
    run(g, "vl use it.magnifier vo.101");
    expect(ev(g, "VL_MAGNIFIED").at(-1)!.text).toBe("Nothing smaller to see.");
    expect(g.state.veilLab!.visible).not.toContain("vo.106");
    run(g, "vl use it.fork vo.101");
    expect(ev(g, "VL_ACTIVATED").at(-1)!.id).toBe("vo.101");
    run(g, "vl aim 500 620");
    expect(visible(g)).toContain("vo.106");
    run(g, "vl aim 700 640", "vl use it.receiver vo.108");
    expect(ev(g, "VL_HEARD").at(-1)!.text).toMatch(/arch/);
    run(g, "vl aim 500 520");
    expect(tryCmd(g, "vl use it.fork vo.101").errorCode).toBe("E_ALREADY_DONE");
    expect(g.state.weekTally?.supernatural).toBe(1);
  });

  it("the compass points at the nearest unseen disturbance", () => {
    const g = sandboxGame();
    run(g, "safe on", "vl enter vs.001", "vl veil on", "vl use it.compass");
    const c = ev(g, "VL_COMPASS").at(-1)!;
    expect(c.target).toBeTruthy();
    expect(typeof c.bearing).toBe("number");
  });
});
