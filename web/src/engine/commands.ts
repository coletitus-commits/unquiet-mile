// Text command grammar for the Playtest box (spec Q16). A finite, known command list; every
// argument is treated as a literal ID, number or label. No eval, no shell, no "set any flag".

import { GameError, type Action, type Activity, type Via } from "./types";

export interface CommandHelp { usage: string; does: string }

export const COMMANDS: CommandHelp[] = [
  { usage: "help", does: "List the commands that exist in this build" },
  { usage: "state", does: "Show the current state (read-only)" },
  { usage: "actions", does: "List currently available actions (read-only)" },
  { usage: "route <routeId>", does: "Pick a fixture route and stand at its start (no distance)" },
  { usage: "walk <metres>", does: "Walk along the route; credits exactly what is travelled" },
  { usage: "walkto <waypointId>", does: "Walk along the route to a waypoint; credits path length" },
  { usage: "teleport <waypointId> | teleport <x> <y>", does: "Move without credit" },
  { usage: "fix accuracy <m> | fix heading <deg> | fix stale | fix lost | fix denied | fix restore", does: "Simulate GPS fix quality" },
  { usage: "activity walk|run|hike|vehicle|standing|drift|unavailable", does: "Set the simulated movement source" },
  { usage: "stationary on|off|unknown", does: "Safety adapter: stopped?" },
  { usage: "safe on|off|unknown", does: "Safety adapter: safe, permitted place to stop?" },
  { usage: "daylight on|off|unknown", does: "Safety adapter: daylight?" },
  { usage: "mode detective|expedition", does: "Switch play mode" },
  { usage: "intensity gentle|standard|intense", does: "Set content intensity" },
  { usage: "advance <seconds>", does: "Advance the virtual clock" },
  { usage: "time <ISO UTC instant>", does: "Set the virtual clock forward" },
  { usage: "case start <caseId>", does: "Start a case" },
  { usage: "case abandon confirm", does: "Abandon the active case (discards staged effects)" },
  { usage: "encounter <encounterId> [live|fallback|remote]", does: "Open an encounter" },
  { usage: "hotspot <n>", does: "Tap hotspot n (1-based) in the open scene" },
  { usage: "finish", does: "Finish the open scene" },
  { usage: "leave", does: "Leave the open scene or conversation without losing anything" },
  { usage: "talk <dialogueId>", does: "Open a waiting conversation" },
  { usage: "choose <n|choiceId>", does: "Pick the n-th shown choice, or by ID" },
  { usage: "continue", does: "Advance a conversation node with no choices" },
  { usage: "skip <dialogueId|puzzleId>", does: "Expedition-style recap instead of playing it" },
  { usage: "puzzle <puzzleId> <answer>", does: "Submit an answer" },
  { usage: "hint <puzzleId>", does: "Reveal the next hint" },
  { usage: "pin <statementId>", does: "Pin a claim or fact as a hypothesis" },
  { usage: "theory q.01=a.002 q.02=a.004 cite ev.002 [ev.001 ...]", does: "Submit the final theory" },
  { usage: "veil on|off", does: "Lower or lift the Penumbral Spectacles (lowering needs a safe stop)" },
  { usage: "lens observer|victorian|cipher|temporal|spectral|abyssal|mechanist|oneiric|pursuer", does: "Choose a lens; only the first three reveal anything yet" },
  { usage: "exploration on|off", does: "Free exploration: let walking surface anomalies" },
  { usage: "dismiss", does: "Dismiss the waiting anomaly without penalty" },
  { usage: "... @explore | @case", does: "Suffix for encounter/talk/skip/puzzle/hint: which content to address" },
  { usage: "buy <itemId>", does: "Buy equipment with sovereigns (fictional currency)" },
  { usage: "compass", does: "Read the brass compass: nearest public place, or a waiting anomaly" },
  { usage: "confront <creatureId>", does: "Start a practice confrontation (needs a safe stop; always optional)" },
  { usage: "strike | defend | identify | banish | retreat", does: "Confrontation moves. Retreat is always free" },
  { usage: "cast <spellId>", does: "Cast a spell in a confrontation" },
  { usage: "vl enter <sceneId> | vl leave", does: "Veil Lab: open a scene (needs a safe stop) or leave it" },
  { usage: "vl veil on|off | vl lens <penumbral|spectral|cipher|residual|aetheric|chronoscopic>", does: "Veil Lab: lower or lift the Spectacles, change lens" },
  { usage: "vl lantern on|off | vl aim <x> <y>", does: "Veil Lab: light the lantern, point it (0..1000 across and down the photo)" },
  { usage: "vl inspect <objectId> | vl use <instrumentId> [objectId]", does: "Veil Lab: look closely, or use compass, fork, watch, magnifier, receiver, disruptor" },
  { usage: "observe", does: "Watch the creature for a turn and notice its next tell" },
  { usage: "rite <sigil> <sigil> ...", does: "Perform a banishing rite: sigils in order (puzzle banishment, any time)" },
  { usage: "soothe <offeringId>", does: "Try to calm the creature instead (nonviolent ending)" },
  { usage: "use <itemId>", does: "Use equipment in a confrontation (lantern, disruptor, codex)" },
  { usage: "commit <metres>|off", does: "Set or clear your own weekly walking commitment" },
  { usage: "league on|off", does: "Join or leave the rival league (fictional rivals)" },
  { usage: "dev spawn <encounterId>", does: "DEBUG: spawn an anomaly here (pays no rewards, flags the save)" },
  { usage: "dev creature <creatureId>", does: "DEBUG: summon a creature (flags the save)" },
  { usage: "dev grant <itemId>|all", does: "DEBUG: unlock equipment (flags the save)" },
  { usage: "dev tune <key> <value>|reset", does: "DEBUG: change combat balance (flags the save)" },
  { usage: "dev reset exploration|location|ledger|spectacles|gear|combat|commitment|league|veillab|case", does: "DEBUG: reset one experiment (flags the save)" },
];

const ID = /^[a-z][a-z0-9-]*(\.[a-z0-9-]+)+$/;

function id(tok: string | undefined, what: string): string {
  if (!tok || !ID.test(tok) || tok.length > 80) throw new GameError("E_BAD_ARGUMENT", what);
  return tok;
}

function num(tok: string | undefined, what: string): number {
  if (tok === undefined || !/^-?\d+(\.\d+)?$/.test(tok)) throw new GameError("E_BAD_ARGUMENT", what);
  return Number(tok);
}

function onOff(tok: string | undefined): boolean | null {
  if (tok === "on") return true;
  if (tok === "off") return false;
  if (tok === "unknown") return null;
  throw new GameError("E_BAD_ARGUMENT", "on|off|unknown");
}

function arity(t: string[], n: number) {
  if (t.length !== n) throw new GameError("E_BAD_ARGUMENT", "wrong number of arguments");
}

export type Parsed = { kind: "action"; action: Action } | { kind: "query"; query: "help" | "state" | "actions" };

export function parseCommand(line: string): Parsed {
  const t = line.trim().split(/\s+/).filter(Boolean);
  let scope: "case" | "explore" | undefined;
  if (t.length > 1 && (t[t.length - 1] === "@explore" || t[t.length - 1] === "@case")) scope = t.pop()!.slice(1) as "case";
  const p = parseTokens(t);
  if (scope) {
    if (p.kind !== "action" || !["OPEN_ENCOUNTER", "OPEN_DIALOGUE", "SKIP_DIALOGUE", "PUZZLE", "HINT", "SKIP_PUZZLE"].includes(p.action.type)) {
      throw new GameError("E_BAD_ARGUMENT", "@scope not valid here");
    }
    (p.action as { scope?: string }).scope = scope;
  }
  return p;
}

function parseTokens(t: string[]): Parsed {
  if (t.length === 0) throw new GameError("E_INVALID_ACTION", "empty");
  const [cmd, a1, a2] = t;
  const act = (action: Action): Parsed => ({ kind: "action", action });
  switch (cmd.toLowerCase()) {
    case "help": case "state": case "actions": arity(t, 1); return { kind: "query", query: cmd.toLowerCase() as "help" };
    case "route": arity(t, 2); return act({ type: "ROUTE", routeId: id(a1, "routeId") });
    case "walk": arity(t, 2); return act({ type: "WALK", meters: num(a1, "metres") });
    case "walkto": arity(t, 2); return act({ type: "WALK_TO", waypointId: id(a1, "waypointId") });
    case "teleport":
      if (t.length === 2) return act({ type: "TELEPORT", waypointId: id(a1, "waypointId") });
      arity(t, 3);
      return act({ type: "TELEPORT_XY", xM: num(a1, "x"), yM: num(a2, "y") });
    case "fix":
      switch (a1) {
        case "accuracy": arity(t, 3); return act({ type: "FIX", accuracyM: num(a2, "accuracy") });
        case "heading": arity(t, 3); return act({ type: "FIX", headingDeg: num(a2, "heading") });
        case "stale": arity(t, 2); return act({ type: "FIX", stale: true });
        case "lost": arity(t, 2); return act({ type: "FIX", lost: true });
        case "denied": arity(t, 2); return act({ type: "FIX", denied: true });
        case "restore": arity(t, 2); return act({ type: "FIX", restore: true });
      }
      throw new GameError("E_BAD_ARGUMENT", "fix");
    case "activity": arity(t, 2); return act({ type: "ACTIVITY", activity: a1 as Activity });
    case "stationary": case "safe": case "daylight": arity(t, 2); return act({ type: "SAFETY", key: cmd as "safe", value: onOff(a1) });
    case "mode": arity(t, 2); return act({ type: "MODE", mode: a1 as "detective" });
    case "intensity": arity(t, 2); return act({ type: "INTENSITY", intensity: a1 as "standard" });
    case "advance": arity(t, 2); return act({ type: "ADVANCE", seconds: num(a1, "seconds") });
    case "time": arity(t, 2); return act({ type: "TIME", iso: a1 });
    case "case":
      if (a1 === "start") { arity(t, 3); return act({ type: "START_CASE", caseId: id(a2, "caseId") }); }
      if (a1 === "abandon") { arity(t, 3); return act({ type: "ABANDON_CASE", confirm: a2 === "confirm" }); }
      throw new GameError("E_BAD_ARGUMENT", "case start|abandon");
    case "encounter": {
      if (t.length !== 2 && t.length !== 3) throw new GameError("E_BAD_ARGUMENT", "wrong number of arguments");
      const via = (a2 ?? "live") as Via;
      if (!["live", "fallback", "remote"].includes(via)) throw new GameError("E_BAD_ARGUMENT", "via");
      return act({ type: "OPEN_ENCOUNTER", encounterId: id(a1, "encounterId"), via });
    }
    case "hotspot": arity(t, 2); return act({ type: "HOTSPOT", index: num(a1, "n") });
    case "finish": arity(t, 1); return act({ type: "FINISH_SCENE" });
    case "leave": arity(t, 1); return act({ type: "LEAVE" });
    case "talk": arity(t, 2); return act({ type: "OPEN_DIALOGUE", dialogueId: id(a1, "dialogueId") });
    case "choose": arity(t, 2); return act({ type: "CHOOSE", choice: /^\d+$/.test(a1) ? Number(a1) : a1 });
    case "continue": arity(t, 1); return act({ type: "CONTINUE" });
    case "skip": {
      arity(t, 2);
      const x = id(a1, "id");
      return act(x.startsWith("dl.") ? { type: "SKIP_DIALOGUE", dialogueId: x } : { type: "SKIP_PUZZLE", puzzleId: x });
    }
    case "puzzle": {
      if (t.length < 3) throw new GameError("E_BAD_ARGUMENT", "puzzle <id> <answer>");
      return act({ type: "PUZZLE", puzzleId: id(a1, "puzzleId"), answer: t.slice(2).join(" ") });
    }
    case "hint": arity(t, 2); return act({ type: "HINT", puzzleId: id(a1, "puzzleId") });
    case "pin": arity(t, 2); return act({ type: "PIN", statement: id(a1, "statementId") });
    case "theory": {
      const answers: Record<string, string> = {};
      const cited: string[] = [];
      let citing = false;
      for (const tok of t.slice(1)) {
        if (tok === "cite") { citing = true; continue; }
        if (citing) { cited.push(id(tok, "evidenceId")); continue; }
        const m = /^(q\.\d{2})=(a\.\d{3})$/.exec(tok);
        if (!m) throw new GameError("E_BAD_ARGUMENT", "q.NN=a.NNN");
        answers[m[1]] = m[2];
      }
      return act({ type: "THEORY", answers, cited });
    }
    case "exploration": arity(t, 2); return act({ type: "EXPLORATION", on: onOff(a1) === true ? true : (onOff(a1) === false ? false : (() => { throw new GameError("E_BAD_ARGUMENT", "on|off"); })()) });
    case "veil": arity(t, 2); if (a1 !== "on" && a1 !== "off") throw new GameError("E_BAD_ARGUMENT", "on|off"); return act({ type: "VEIL", on: a1 === "on" });
    case "lens": arity(t, 2); return act({ type: "LENS", lensId: a1 as "observer" });
    case "dismiss": arity(t, 1); return act({ type: "DISMISS_ANOMALY" });
    case "buy": arity(t, 2); return act({ type: "BUY", itemId: id(a1, "itemId") });
    case "compass": arity(t, 1); return act({ type: "COMPASS" });
    case "confront": arity(t, 2); return act({ type: "CONFRONT_START", creatureId: id(a1, "creatureId") });
    case "strike": case "defend": case "identify": case "banish": case "retreat":
      arity(t, 1); return act({ type: "CONFRONT", move: { kind: t[0] } as { kind: "strike" } });
    case "cast": arity(t, 2); return act({ type: "CONFRONT", move: { kind: "cast", spell: id(a1, "spellId") } });
    case "vl": {
      const sub = a1;
      if (sub === "enter") { arity(t, 3); return act({ type: "VL_ENTER", sceneId: id(a2, "sceneId") }); }
      if (sub === "leave") { arity(t, 2); return act({ type: "VL_LEAVE" }); }
      if (sub === "veil" || sub === "lantern") { arity(t, 3); if (a2 !== "on" && a2 !== "off") throw new GameError("E_BAD_ARGUMENT", "on|off"); return act(sub === "veil" ? { type: "VL_VEIL", on: a2 === "on" } : { type: "VL_LANTERN", on: a2 === "on" }); }
      if (sub === "lens") { arity(t, 3); return act({ type: "VL_LENS", lens: String(a2) }); }
      if (sub === "aim") { arity(t, 4); return act({ type: "VL_AIM", x: num(a2, "x"), y: num(t[3], "y") }); }
      if (sub === "inspect") { arity(t, 3); return act({ type: "VL_INSPECT", objectId: id(a2, "objectId") }); }
      if (sub === "use") { if (t.length !== 3 && t.length !== 4) throw new GameError("E_BAD_ARGUMENT", "vl use <instrumentId> [objectId]"); return act({ type: "VL_USE", instrument: id(a2, "instrumentId"), ...(t[3] ? { objectId: id(t[3], "objectId") } : {}) }); }
      throw new GameError("E_BAD_ARGUMENT", "vl enter|leave|veil|lens|lantern|aim|inspect|use");
    }
    case "observe": arity(t, 1); return act({ type: "CONFRONT", move: { kind: "observe" } });
    case "rite": if (t.length < 2) throw new GameError("E_BAD_ARGUMENT", "rite <sigil> ..."); return act({ type: "CONFRONT", move: { kind: "rite", order: t.slice(1) } });
    case "soothe": arity(t, 2); return act({ type: "CONFRONT", move: { kind: "soothe", offer: id(a1, "offeringId") } });
    case "use": arity(t, 2); return act({ type: "CONFRONT", move: { kind: "item", item: id(a1, "itemId") } });
    case "commit": arity(t, 2); return act({ type: "COMMITMENT", weeklyM: a1 === "off" ? null : num(a1, "metres") });
    case "league": arity(t, 2); if (a1 !== "on" && a1 !== "off") throw new GameError("E_BAD_ARGUMENT", "on|off"); return act({ type: "LEAGUE", on: a1 === "on" });
    case "dev":
      if (a1 === "spawn") { arity(t, 3); return act({ type: "DEV_SPAWN", encounterId: id(a2, "encounterId") }); }
      if (a1 === "creature") { arity(t, 3); return act({ type: "DEV_CREATURE", creatureId: id(a2, "creatureId") }); }
      if (a1 === "grant") { arity(t, 3); return act({ type: "DEV_GRANT", itemId: a2 === "all" ? "all" : id(a2, "itemId") }); }
      if (a1 === "tune") {
        if (a2 === "reset") { arity(t, 3); return act({ type: "DEV_TUNE", key: "reset", value: null }); }
        arity(t, 4); return act({ type: "DEV_TUNE", key: String(a2), value: num(t[3], "value") });
      }
      if (a1 === "reset") {
        arity(t, 3);
        if (!["exploration", "location", "ledger", "spectacles", "gear", "combat", "commitment", "league", "veillab", "case"].includes(a2)) throw new GameError("E_BAD_ARGUMENT", "experiment");
        return act({ type: "DEV_RESET", experiment: a2 as "case" });
      }
      throw new GameError("E_BAD_ARGUMENT", "dev spawn|creature|grant|tune|reset");
  }
  throw new GameError("E_INVALID_ACTION", "unknown command");
}
