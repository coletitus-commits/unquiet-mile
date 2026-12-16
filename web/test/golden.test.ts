// Golden traces in contract/traces are the shared fixture for parity: the Android engine will
// replay the same files (P33). If a rule changes on purpose, regenerate with UPDATE_TRACES=1
// and explain the change in the pull request.

import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { Game } from "../src/engine";
import { bundle, newGame, run } from "./helpers";

const DIR = fileURLToPath(new URL("../../contract/traces/", import.meta.url));

const SCRIPTS: Record<string, string[]> = {
  "qa-001-detective": [
    "case start case.qa-001", "talk dl.001", "choose 1", "continue", "continue",
    "walk 260", "walk 40", "encounter en.001 live", "safe on", "daylight on",
    "encounter en.001 live", "hotspot 1", "hotspot 1", "finish",
    "talk dl.002", "choose 1", "continue", "walk 400", "safe on",
    "encounter en.002 live", "hotspot 1", "finish",
    "puzzle pz.001 41", "hint pz.001", "puzzle pz.001 42",
    "theory q.01=a.002 q.02=a.004 cite ev.003", "theory q.01=a.002 q.02=a.004 cite ev.002",
  ],
  "qa-001-expedition": [
    "mode expedition", "case start case.qa-001", "walk 1000", "walkto wp.p0",
    "encounter en.001 remote", "walkto wp.p2", "encounter en.002 remote",
    "theory q.01=a.002 q.02=a.004 cite ev.002",
  ],
  "qa-002-standalone": [
    "case start case.qa-002", "activity vehicle", "walk 1000", "activity walk", "walk 1000", "safe on",
    "encounter en.001 live", "finish", "puzzle pz.001 1", "theory q.01=a.001",
  ],
};

function record(lines: string[]): string {
  const g = newGame();
  for (const line of lines) {
    try { run(g, line); } catch { /* expected failures stay in the trace */ }
  }
  return g.traceJsonl();
}

describe("golden traces", () => {
  for (const [name, lines] of Object.entries(SCRIPTS)) {
    it(`${name} replays to the committed digests`, () => {
      const file = `${DIR}${name}.jsonl`;
      const fresh = record(lines);
      if (process.env.UPDATE_TRACES || !existsSync(file)) writeFileSync(file, fresh);
      const committed = readFileSync(file, "utf8");
      expect(fresh).toBe(committed);
      expect(Game.replay(bundle(), committed).ok).toBe(true);
    });
  }
});
