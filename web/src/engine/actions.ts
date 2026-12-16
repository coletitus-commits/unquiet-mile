// Derived list of actions the player could take right now, each with enabled/reasonCode.
// Built by dry-running the real reducer on a copy, so it can never disagree with step().

import { activeCase, visibleChoices, type Ctx } from "./casework";
import type { Game } from "./game";
import { reduce, sceneHotspots } from "./reducer";
import { GameError, type Action, type ErrorCode, type GameState } from "./types";

export interface AvailableAction { id: string; action: Action; enabled: boolean; reasonCode: ErrorCode | null }

export function probe(game: Game, action: Action): ErrorCode | null {
  const draft: GameState = JSON.parse(JSON.stringify(game.state));
  try {
    reduce({ bundle: game.bundle, s: draft, events: [] }, action);
    return null;
  } catch (e) {
    if (e instanceof GameError) return e.code;
    throw e;
  }
}

export function listActions(game: Game): AvailableAction[] {
  const s = game.state;
  const ctx: Ctx = { bundle: game.bundle, s: JSON.parse(JSON.stringify(s)), events: [] };
  const out: Action[] = [];
  const c = activeCase(ctx);
  if (!c) {
    for (const id of [...game.bundle.cases.keys()].sort()) out.push({ type: "START_CASE", caseId: id });
  }
  if (s.location.routeId) {
    const r = game.bundle.sim.routes.get(s.location.routeId)!;
    for (const wp of r.points) out.push({ type: "WALK_TO", waypointId: wp });
  }
  if (c) {
    const { def, cs } = c;
    for (const en of [...def.encounters.values()].sort((a, b) => (a.id < b.id ? -1 : 1))) {
      if (cs.encounters.includes(en.id) && (en.once ?? true)) continue;
      out.push({ type: "OPEN_ENCOUNTER", encounterId: en.id, via: "live" });
      if (en.fallback) out.push({ type: "OPEN_ENCOUNTER", encounterId: en.id, via: "fallback" });
      if (en.remote) out.push({ type: "OPEN_ENCOUNTER", encounterId: en.id, via: "remote" });
    }
    if (s.scene) {
      sceneHotspots(ctx).forEach((_h, i) => out.push({ type: "HOTSPOT", index: i + 1 }));
      out.push({ type: "FINISH_SCENE" }, { type: "LEAVE_SCENE" });
    }
    for (const d of [...cs.pendingDialogues].sort()) out.push({ type: "OPEN_DIALOGUE", dialogueId: d }, { type: "SKIP_DIALOGUE", dialogueId: d });
    if (s.dialogue) {
      const d = def.dialogues.get(s.dialogue.dialogueId);
      const node = d.nodes.find((n: { id: string }) => n.id === s.dialogue!.nodeId);
      const ch = visibleChoices(ctx, def, cs, d.id, node);
      ch.forEach((x) => out.push({ type: "CHOOSE", choice: x.id }));
      if (ch.length === 0) out.push({ type: "CONTINUE" });
      out.push({ type: "LEAVE_DIALOGUE" });
    }
    for (const p of [...cs.pendingPuzzles].sort()) out.push({ type: "HINT", puzzleId: p }, { type: "SKIP_PUZZLE", puzzleId: p });
    out.push({ type: "ABANDON_CASE", confirm: true });
  }
  out.push({ type: "VEIL", on: s.veil?.state !== "VEIL" });
  return out.map((action) => {
    const reasonCode = probe(game, action);
    return { id: actionLabel(action), action, enabled: reasonCode === null, reasonCode };
  });
}

export function actionLabel(a: Action): string {
  switch (a.type) {
    case "START_CASE": return `case start ${a.caseId}`;
    case "WALK_TO": return `walkto ${a.waypointId}`;
    case "OPEN_ENCOUNTER": return `encounter ${a.encounterId} ${a.via}`;
    case "HOTSPOT": return `hotspot ${a.index}`;
    case "FINISH_SCENE": return "finish";
    case "LEAVE_SCENE": return "leave";
    case "LEAVE": return "leave";
    case "OPEN_DIALOGUE": return `talk ${a.dialogueId}`;
    case "SKIP_DIALOGUE": return `skip ${a.dialogueId}`;
    case "CHOOSE": return `choose ${a.choice}`;
    case "CONTINUE": return "continue";
    case "LEAVE_DIALOGUE": return "leave";
    case "HINT": return `hint ${a.puzzleId}`;
    case "SKIP_PUZZLE": return `skip ${a.puzzleId}`;
    case "ABANDON_CASE": return "case abandon confirm";
    case "VEIL": return `veil ${a.on ? "on" : "off"}`;
    case "LENS": return `lens ${a.lensId}`;
    default: return a.type.toLowerCase();
  }
}
