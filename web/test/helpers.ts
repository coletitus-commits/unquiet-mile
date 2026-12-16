import { readFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { loadBundle, Game, parseCommand, type ActionResult, type BundleInput } from "../src/engine";

const FIX = fileURLToPath(new URL("../../contract/fixtures/", import.meta.url));
const read = (p: string) => JSON.parse(readFileSync(join(FIX, p), "utf8"));

export function fixtureInput(): BundleInput {
  return {
    world: read("world-qa-chart/world.json"),
    cases: [
      { cover: read("case-qa-001/cover.json"), case: read("case-qa-001/case.json") },
      { cover: read("case-qa-002/cover.json"), case: read("case-qa-002/case.json") },
    ],
    sim: read("sim/qa-chart.json"),
  };
}

export function sandboxInput(): BundleInput {
  return {
    world: read("sandbox/world.json"),
    cases: [{ cover: read("sandbox/explore-pack/cover.json"), case: read("sandbox/explore-pack/case.json") }],
    sim: read("sandbox/sim.json"),
    sandbox: read("sandbox/sandbox.json"),
  };
}

export function sandboxGame(seed?: number): Game {
  return new Game(loadBundle(sandboxInput(), { publicFixtureOnly: true }), undefined, seed === undefined ? {} : { seed });
}

export function bundle() {
  return loadBundle(fixtureInput(), { publicFixtureOnly: true });
}

export function newGame(): Game {
  return new Game(bundle());
}

/** Runs text commands; throws on the first unexpected failure so traces read like scripts. */
export function run(g: Game, ...lines: string[]): ActionResult[] {
  return lines.map((line) => {
    const p = parseCommand(line);
    if (p.kind !== "action") throw new Error("query in script");
    const r = g.step(p.action);
    if (!r.ok) throw new Error(`"${line}" failed: ${r.errorCode} ${r.detail}`);
    return r;
  });
}

export function tryCmd(g: Game, line: string): ActionResult {
  const p = parseCommand(line);
  if (p.kind !== "action") throw new Error("query");
  return g.step(p.action);
}

export const types = (r: ActionResult) => r.events.map((e) => e.type);
