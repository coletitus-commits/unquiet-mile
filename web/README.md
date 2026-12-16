# Unquiet Mile browser companion (simulation)

Phase A of the browser companion and AI playtest harness: a deterministic TypeScript port of the
Android case engine, plus a simulated walker and the playtest command grammar. There is no UI yet;
that arrives in phase B.

**Simulation only. Not real AR or GPS.** Nothing here reads a sensor or awards real progress. The
public build only ever loads test packages (`cover.testCase: true`).

```
cd web
npm install
npm test              # 47 tests: acceptance checks P01-P32 that phase A covers, plus golden traces
npm run typecheck
npm run validate:fixtures   # runs the package-kit validator on the QA fixtures (needs python3 + jsonschema)
```

- `src/engine/` contains the rule engine. `Game.step()` is the single entry point for buttons, text
  commands and automation.
- `../contract/RULES.md` lists the exact rule conventions both engines must follow.
- `../contract/MAPPING.md` maps the spec onto the package kit, and proposes the kit v1.1 additions.
- `../contract/fixtures/` holds the test-only world, two test cases and the synthetic route chart.
- `../contract/traces/` holds the golden traces. Regenerate them with `UPDATE_TRACES=1 npm test` only
  when a rule changes on purpose.

## Using the engine

```ts
import { loadBundle, Game, parseCommand } from "./src/engine";
const game = new Game(loadBundle({ world, cases, sim }, { publicFixtureOnly: true }));
game.step(parseCommand("case start case.qa-001").action);
game.step({ actionId: "run-1", action: { type: "WALK", meters: 300 }, expectedRevision: 1 });
game.traceJsonl();   // header line, then one line per action: IDs and numbers only
```
