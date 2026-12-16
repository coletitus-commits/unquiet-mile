// Loads and checks a world pack, its cases and a simulation chart. Any problem rejects
// the whole bundle (atomic). Problems are reported by neutral ID and path only, never text.

import { digest } from "./canonical";
import type { Json } from "./types";

export interface PackageProblem { code: string; path: string; id?: string }

export interface CaseDef {
  id: string;
  version: string;
  cover: Json;
  json: Json;
  fingerprint: string;
  statements: Map<string, Json>;
  evidence: Map<string, Json>;
  characters: Map<string, Json>;
  lines: Map<string, Json>;
  letters: Map<string, Json>;
  dialogues: Map<string, Json>;
  puzzles: Map<string, Json>;
  encounters: Map<string, Json>;
  chapters: Json[];
  beats: Json[];
  proofs: Json[];
  placeStates: Json[];
  rivals: Json[];
  conclusion: Json | null;
  exports: Json | null;
  ambientLines: Json[];
}

export interface SimPoint { x: number; y: number }
export interface SimRoute { id: string; name: string; points: string[]; offsetsMm: number[]; lengthMm: number }
export interface SimBinding { xMm: number; yMm: number; allowedAccess: boolean; reviewed: boolean }

export interface SimDef {
  id: string;
  json: Json;
  fingerprint: string;
  bindings: Map<string, SimBinding>;
  waypoints: Map<string, { xMm: number; yMm: number }>;
  routes: Map<string, SimRoute>;
  defaults: { route: string; waypoint: string; zone: string; clock: string; seed: number };
}

export interface SandboxDef {
  json: Json;
  fingerprint: string;
  explorePackId: string;
  spontaneous: string[];
  bucketMm: number;
  cooldownS: number;
}

export interface Bundle {
  world: Json;
  worldId: string;
  worldVersion: string;
  worldFingerprint: string;
  places: Map<string, Json>;
  worldCharacters: Map<string, Json>;
  cases: Map<string, CaseDef>;
  sim: SimDef;
  sandbox: SandboxDef | null;
}

export interface BundleInput {
  world: Json;
  cases: { cover: Json; case: Json }[];
  sim: Json;
  /** Optional mechanics-sandbox config (kit v1.1 draft): exploration pack, spontaneous templates. */
  sandbox?: Json;
}

export interface LoadOptions {
  /** Public fixture build: refuse any package that is not marked as a test case. */
  publicFixtureOnly?: boolean;
}

const CONDITION_KEYS = new Set([
  "always", "all", "any", "not", "flag", "worldFlag", "evidence", "proven", "claimed", "beat", "chapter",
  "puzzle", "encounter", "distance", "visits", "daysSinceVisit", "caseDay", "mode", "intensity",
  "caseCompleted", "relationship", "daylight", "chance",
  // kit v1.1 draft
  "veil", "lens",
]);

const EFFECT_KEYS = new Set([
  "setFlag", "clearFlag", "giveEvidence", "assert", "prove", "pinHypothesis", "revealAnomaly", "playLine",
  "sendLetter", "startDialogue", "offerPuzzle", "completeBeat", "setPlaceState", "revealPlace", "relationship",
  "reputation", "currency", "commendation", "openConclusion",
]);

function arr(v: Json): Json[] { return Array.isArray(v) ? v : []; }
function only(o: Json): [string, Json] | null {
  if (!o || typeof o !== "object" || Array.isArray(o)) return null;
  const keys = Object.keys(o);
  return keys.length === 1 ? [keys[0], o[keys[0]]] : null;
}

export class BundleError extends Error {
  constructor(public problems: PackageProblem[]) {
    super("E_INVALID_PACKAGE: " + problems.map((p) => `${p.code}@${p.path}${p.id ? "(" + p.id + ")" : ""}`).join(", "));
  }
}

export function loadBundle(input: BundleInput, opts: LoadOptions = {}): Bundle {
  const problems: PackageProblem[] = [];
  const bad = (code: string, path: string, id?: string) => problems.push({ code, path, id });

  // ----------------------------------------------------------- world
  const world = input.world;
  if (!world || world.format !== "unquiet-mile-world") bad("E_FORMAT", "world.format");
  else if (world.formatVersion !== 1) bad("E_UNSUPPORTED_VERSION", "world.formatVersion");
  const places = new Map<string, Json>();
  const worldCharacters = new Map<string, Json>();
  const worldIds = new Set<string>();
  for (const [kind, list] of [["districts", world?.districts], ["places", world?.places], ["characters", world?.characters], ["institutions", world?.institutions], ["commendations", world?.commendations]] as const) {
    for (const item of arr(list)) {
      const id = item?.id;
      if (typeof id !== "string") { bad("E_MISSING_ID", `world.${kind}`); continue; }
      if (worldIds.has(id)) bad("E_DUPLICATE_ID", `world.${kind}`, id);
      worldIds.add(id);
      if (kind === "places") places.set(id, item);
      if (kind === "characters") worldCharacters.set(id, item);
    }
  }
  for (const p of places.values()) if (p.district && !worldIds.has(p.district)) bad("E_MISSING_REF", `world.places.${p.id}.district`, p.district);

  // ----------------------------------------------------------- cases
  const cases = new Map<string, CaseDef>();
  input.cases.forEach((pkg, i) => {
    const before = problems.length;
    const cover = pkg.cover, json = pkg.case;
    const where = `case[${i}]`;
    if (!cover || cover.format !== "unquiet-mile-case") { bad("E_FORMAT", `${where}.cover.format`); return; }
    if (cover.formatVersion !== 1) { bad("E_UNSUPPORTED_VERSION", `${where}.cover.formatVersion`); return; }
    if (!json || json.id !== cover.id) { bad("E_ID_MISMATCH", `${where}.case.id`, cover.id); return; }
    if (cover.world !== world?.id) bad("E_WORLD_MISMATCH", `${where}.cover.world`, cover.world);
    if (opts.publicFixtureOnly && cover.testCase !== true) { bad("E_SCOPE", `${where}.cover.testCase`, cover.id); return; }
    if (cases.has(cover.id)) bad("E_DUPLICATE_ID", `${where}`, cover.id);

    const ids = new Set<string>();
    const index = (kind: string, list: Json): Map<string, Json> => {
      const m = new Map<string, Json>();
      for (const item of arr(list)) {
        const id = item?.id;
        if (typeof id !== "string") { bad("E_MISSING_ID", `${cover.id}.${kind}`); continue; }
        if (ids.has(id) || m.has(id)) bad("E_DUPLICATE_ID", `${cover.id}.${kind}`, id);
        ids.add(id);
        m.set(id, item);
      }
      return m;
    };
    const def: CaseDef = {
      id: cover.id,
      version: String(cover.version ?? ""),
      cover,
      json,
      fingerprint: digest({ cover, json }),
      statements: index("statements", json.statements),
      evidence: index("evidence", json.evidence),
      characters: index("characters", arr(json.characters).filter((c: Json) => !String(c?.id).startsWith("c."))),
      lines: index("lines", json.lines),
      letters: index("letters", json.letters),
      dialogues: index("dialogues", json.dialogues),
      puzzles: index("puzzles", json.puzzles),
      encounters: index("encounters", json.encounters),
      chapters: arr(json.chapters),
      beats: arr(json.beats),
      proofs: arr(json.proofs),
      placeStates: arr(json.placeStates),
      rivals: arr(json.rivals),
      conclusion: json.conclusion ?? null,
      exports: json.exports ?? null,
      ambientLines: [],
    };
    const chapterIds = index("chapters", json.chapters);
    const beatIds = index("beats", json.beats);
    const placeStateIds = index("placeStates", json.placeStates);

    const has = {
      statement: (id: string) => def.statements.has(id),
      evidence: (id: string) => def.evidence.has(id),
      line: (id: string) => def.lines.has(id),
      letter: (id: string) => def.letters.has(id),
      dialogue: (id: string) => def.dialogues.has(id),
      puzzle: (id: string) => def.puzzles.has(id),
      encounter: (id: string) => def.encounters.has(id),
      chapter: (id: string) => chapterIds.has(id),
      beat: (id: string) => beatIds.has(id),
      place: (id: string) => places.has(id),
      placeState: (id: string) => placeStateIds.has(id),
      character: (id: string) => def.characters.has(id) || worldCharacters.has(id),
    };
    const ref = (ok: boolean, path: string, id: Json) => { if (!ok) bad("E_MISSING_REF", path, String(id)); };

    const checkCond = (c: Json, path: string) => {
      if (c === undefined || c === null) return;
      const kv = only(c);
      if (!kv) { bad("E_BAD_CONDITION", path); return; }
      const [k, v] = kv;
      if (!CONDITION_KEYS.has(k)) { bad("E_UNKNOWN_CONDITION", path, k); return; }
      switch (k) {
        case "all": case "any":
          if (!Array.isArray(v) || v.length === 0) bad("E_BAD_CONDITION", `${path}.${k}`);
          else v.forEach((x: Json, j: number) => checkCond(x, `${path}.${k}[${j}]`));
          break;
        case "not": checkCond(v, `${path}.not`); break;
        case "evidence": ref(has.evidence(v), path, v); break;
        case "proven": case "claimed": ref(has.statement(v), path, v); break;
        case "beat": ref(has.beat(v), path, v); break;
        case "chapter": ref(has.chapter(v), path, v); break;
        case "puzzle": ref(has.puzzle(v), path, v); break;
        case "encounter": ref(has.encounter(v), path, v); break;
        case "visits": case "daysSinceVisit": ref(has.place(v?.place), path, v?.place); break;
        case "relationship": ref(has.character(v?.character), path, v?.character); break;
        case "distance":
          if (!v || !["case", "today", "week", "lifetime"].includes(v.scope) || typeof v.atLeastM !== "number" || !(v.atLeastM >= 0)) bad("E_BAD_CONDITION", path);
          break;
        case "chance":
          if (typeof v !== "number" || !(v > 0 && v <= 1)) bad("E_BAD_CONDITION", path);
          break;
        case "veil":
          if (typeof v !== "boolean") bad("E_BAD_CONDITION", path);
          break;
        case "lens":
          if (!["observer", "victorian", "cipher", "temporal", "spectral", "abyssal", "mechanist", "oneiric", "pursuer"].includes(v)) bad("E_BAD_CONDITION", path);
          break;
      }
    };
    const checkEffects = (es: Json, path: string) => {
      if (es === undefined) return;
      if (!Array.isArray(es)) { bad("E_BAD_EFFECTS", path); return; }
      es.forEach((e: Json, j: number) => {
        const p = `${path}[${j}]`;
        const kv = only(e);
        if (!kv) { bad("E_BAD_EFFECT", p); return; }
        const [k, v] = kv;
        if (!EFFECT_KEYS.has(k)) { bad("E_UNKNOWN_EFFECT", p, k); return; }
        switch (k) {
          case "giveEvidence": ref(has.evidence(v), p, v); break;
          case "assert": ref(has.statement(v?.statement), p, v?.statement); ref(has.character(v?.by), p, v?.by); break;
          case "prove": case "pinHypothesis": case "revealAnomaly": ref(has.statement(v), p, v); break;
          case "playLine": ref(has.line(v), p, v); break;
          case "sendLetter": ref(has.letter(v), p, v); break;
          case "startDialogue": ref(has.dialogue(v), p, v); break;
          case "offerPuzzle": ref(has.puzzle(v), p, v); break;
          case "completeBeat": ref(has.beat(v), p, v); break;
          case "setPlaceState": ref(has.place(v?.place), p, v?.place); ref(has.placeState(v?.state), p, v?.state); break;
          case "revealPlace": ref(has.place(v?.place), p, v?.place); break;
          case "relationship": ref(has.character(v?.character), p, v?.character); if (!Number.isInteger(v?.delta)) bad("E_BAD_EFFECT", p); break;
          case "reputation": case "currency": if (!Number.isInteger(v)) bad("E_BAD_EFFECT", p); break;
        }
      });
    };

    def.chapters.forEach((c: Json) => checkCond(c.unlock, `${c.id}.unlock`));
    def.beats.forEach((b: Json) => {
      ref(has.chapter(b.chapter), `${b.id}.chapter`, b.chapter);
      checkCond(b.unlock, `${b.id}.unlock`);
      checkEffects(b.effects, `${b.id}.effects`);
    });
    def.proofs.forEach((p: Json, j: number) => { ref(has.statement(p.statement), `proofs[${j}]`, p.statement); checkCond(p.when, `proofs[${j}].when`); });
    for (const l of def.lines.values()) { ref(has.character(l.speaker), `${l.id}.speaker`, l.speaker); checkCond(l.when, `${l.id}.when`); }
    for (const l of def.letters.values()) { ref(has.character(l.from), `${l.id}.from`, l.from); checkEffects(l.effects, `${l.id}.effects`); }
    for (const d of def.dialogues.values()) {
      ref(has.character(d.with), `${d.id}.with`, d.with);
      const nodes = new Set(arr(d.nodes).map((n: Json) => n.id));
      ref(nodes.has(d.start), `${d.id}.start`, d.start);
      for (const n of arr(d.nodes)) {
        ref(has.line(n.line), `${d.id}.${n.id}.line`, n.line);
        checkEffects(n.effects, `${d.id}.${n.id}.effects`);
        if (n.next) ref(nodes.has(n.next), `${d.id}.${n.id}.next`, n.next);
        arr(n.choices).forEach((c: Json, j: number) => {
          checkCond(c.when, `${d.id}.${n.id}.choices[${j}].when`);
          checkEffects(c.effects, `${d.id}.${n.id}.choices[${j}].effects`);
          if (c.next) ref(nodes.has(c.next), `${d.id}.${n.id}.choices[${j}].next`, c.next);
        });
      }
      ref(has.line(d.autoResolve?.recap), `${d.id}.autoResolve.recap`, d.autoResolve?.recap);
      checkEffects(d.autoResolve?.effects, `${d.id}.autoResolve.effects`);
    }
    for (const p of def.puzzles.values()) {
      checkEffects(p.onSolve, `${p.id}.onSolve`);
      ref(has.line(p.autoResolve?.recap), `${p.id}.autoResolve.recap`, p.autoResolve?.recap);
      checkEffects(p.autoResolve?.effects, `${p.id}.autoResolve.effects`);
    }
    def.placeStates.forEach((ps: Json) => { ref(has.place(ps.place), `${ps.id}.place`, ps.place); checkCond(ps.when, `${ps.id}.when`); });
    for (const en of def.encounters.values()) {
      ref(has.place(en.place), `${en.id}.place`, en.place);
      checkCond(en.when, `${en.id}.when`);
      checkEffects(en.onComplete, `${en.id}.onComplete`);
      for (const which of ["presentation", "fallback"]) {
        const pr = en[which];
        if (!pr) continue;
        if (pr.line) ref(has.line(pr.line), `${en.id}.${which}.line`, pr.line);
        if (pr.letter) ref(has.letter(pr.letter), `${en.id}.${which}.letter`, pr.letter);
        arr(pr.hotspots).forEach((h: Json, j: number) => {
          checkCond(h.when, `${en.id}.${which}.hotspots[${j}].when`);
          checkEffects(h.effects, `${en.id}.${which}.hotspots[${j}].effects`);
        });
      }
      if (en.remote) {
        checkCond(en.remote.when, `${en.id}.remote.when`);
        if (en.remote.line) ref(has.line(en.remote.line), `${en.id}.remote.line`, en.remote.line);
        if (en.remote.letter) ref(has.letter(en.remote.letter), `${en.id}.remote.letter`, en.remote.letter);
      }
      if (en.essential && (!en.fallback || !en.remote)) bad("E_ESSENTIAL_NEEDS_ALTERNATIVES", en.id, en.id);
    }
    def.rivals.forEach((r: Json, j: number) => {
      ref(has.character(r.character), `rivals[${j}].character`, r.character);
      arr(r.stages).forEach((s: Json) => {
        checkCond(s.when, `${s.id}.when`);
        if (s.letter) ref(has.letter(s.letter), `${s.id}.letter`, s.letter);
        if (s.line) ref(has.line(s.line), `${s.id}.line`, s.line);
      });
    });
    const c = def.conclusion;
    const isExploration = cover.kind === "exploration";
    if (!c && !isExploration) bad("E_MISSING_CONCLUSION", cover.id);
    else if (!c) { /* exploration packs have no final theory */ }
    else {
      checkCond(c.available, "conclusion.available");
      if (c.intro) ref(has.line(c.intro), "conclusion.intro", c.intro);
      if (c.epilogue) ref(has.line(c.epilogue), "conclusion.epilogue", c.epilogue);
      const answerIds = new Set<string>();
      const questionIds = new Set<string>();
      arr(c.questions).forEach((q: Json) => {
        questionIds.add(q.id);
        arr(q.answers).forEach((a: Json) => { answerIds.add(a.id); checkCond(a.visibleWhen, `${q.id}.${a.id}.visibleWhen`); });
      });
      const outs = arr(c.outcomes);
      outs.forEach((o: Json) => {
        for (const [q, list] of Object.entries(o.match ?? {})) {
          ref(questionIds.has(q), `${o.id}.match`, q);
          for (const a of arr(list)) ref(answerIds.has(a), `${o.id}.match.${q}`, a);
        }
        for (const e of arr(o.requireCited)) ref(has.evidence(e), `${o.id}.requireCited`, e);
        checkEffects(o.effects, `${o.id}.effects`);
      });
      if (outs.length === 0 || Object.keys(outs[outs.length - 1].match ?? {}).length !== 0) bad("E_NO_CATCH_ALL", "conclusion.outcomes");
      for (const s of arr(c.lingering)) ref(has.statement(s), "conclusion.lingering", s);
    }
    for (const wf of arr(def.exports?.worldFlags)) checkCond(wf.when, `exports.${wf.id}.when`);

    // Lines nobody references but that carry a `when` play as ambience (same rule as Android).
    const referenced = new Set<string>();
    const scan = (el: Json, inLines: boolean) => {
      if (typeof el === "string") { if (!inLines && def.lines.has(el)) referenced.add(el); }
      else if (Array.isArray(el)) el.forEach((x) => scan(x, inLines));
      else if (el && typeof el === "object") for (const [k, v] of Object.entries(el)) scan(v, inLines || k === "lines");
    };
    scan(json, false);
    def.ambientLines = [...def.lines.values()].filter((l) => l.when !== undefined && !referenced.has(l.id));

    if (problems.length === before) cases.set(def.id, def);
  });

  // ----------------------------------------------------------- simulation chart
  const s = input.sim;
  let sim: SimDef | null = null;
  if (!s || s.format !== "unquiet-mile-sim") bad("E_FORMAT", "sim.format");
  else if (s.formatVersion !== 1) bad("E_UNSUPPORTED_VERSION", "sim.formatVersion");
  else {
    if (s.world !== world?.id) bad("E_WORLD_MISMATCH", "sim.world", s.world);
    const toMm = (m: Json, path: string) => {
      if (typeof m !== "number" || !Number.isFinite(m) || Math.abs(m) > 1_000_000) { bad("E_BAD_COORDINATE", path); return 0; }
      return Math.round(m * 1000);
    };
    const bindings = new Map<string, SimBinding>();
    for (const [pid, b] of Object.entries<Json>(s.bindings ?? {})) {
      if (!places.has(pid)) bad("E_MISSING_REF", `sim.bindings`, pid);
      bindings.set(pid, { xMm: toMm(b.x, `sim.bindings.${pid}.x`), yMm: toMm(b.y, `sim.bindings.${pid}.y`), allowedAccess: b.allowedAccess === true, reviewed: b.reviewed === true });
    }
    const waypoints = new Map<string, { xMm: number; yMm: number }>();
    for (const [wid, w] of Object.entries<Json>(s.waypoints ?? {})) waypoints.set(wid, { xMm: toMm(w.x, `sim.waypoints.${wid}.x`), yMm: toMm(w.y, `sim.waypoints.${wid}.y`) });
    const routes = new Map<string, SimRoute>();
    for (const r of arr(s.routes)) {
      const pts: string[] = arr(r.points);
      if (pts.length < 2) { bad("E_BAD_ROUTE", `sim.routes.${r.id}`); continue; }
      const offsets = [0];
      for (let j = 1; j < pts.length; j++) {
        const a = waypoints.get(pts[j - 1]), b = waypoints.get(pts[j]);
        if (!a || !b) { bad("E_MISSING_REF", `sim.routes.${r.id}.points`, pts[j]); offsets.push(offsets[j - 1]); continue; }
        offsets.push(offsets[j - 1] + Math.round(Math.hypot(b.xMm - a.xMm, b.yMm - a.yMm)));
      }
      routes.set(r.id, { id: r.id, name: String(r.name ?? r.id), points: pts, offsetsMm: offsets, lengthMm: offsets[offsets.length - 1] });
    }
    const d = s.defaults ?? {};
    if (!routes.has(d.route)) bad("E_MISSING_REF", "sim.defaults.route", d.route);
    if (!waypoints.has(d.waypoint)) bad("E_MISSING_REF", "sim.defaults.waypoint", d.waypoint);
    sim = {
      id: s.id, json: s, fingerprint: digest(s), bindings, waypoints, routes,
      defaults: { route: d.route, waypoint: d.waypoint, zone: d.zone ?? "UTC", clock: d.clock ?? "2026-01-05T17:00:00Z", seed: Number.isInteger(d.seed) ? d.seed : 1 },
    };
  }

  // ----------------------------------------------------------- sandbox
  let sandbox: SandboxDef | null = null;
  const sb = input.sandbox;
  if (sb !== undefined) {
    if (!sb || sb.format !== "unquiet-mile-sandbox") bad("E_FORMAT", "sandbox.format");
    else if (sb.formatVersion !== 1) bad("E_UNSUPPORTED_VERSION", "sandbox.formatVersion");
    else {
      if (sb.world !== world?.id) bad("E_WORLD_MISMATCH", "sandbox.world", sb.world);
      const pack = cases.get(sb.explorationPack);
      if (!pack) bad("E_MISSING_REF", "sandbox.explorationPack", sb.explorationPack);
      else if (pack.cover.kind !== "exploration") bad("E_NOT_EXPLORATION_PACK", "sandbox.explorationPack", sb.explorationPack);
      const spontaneous: string[] = arr(sb.spontaneous).map(String).sort();
      for (const id of spontaneous) if (pack && !pack.encounters.has(id)) bad("E_MISSING_REF", "sandbox.spontaneous", id);
      const bucketM = Number(sb.bucketM ?? 250), cooldownH = Number(sb.cooldownH ?? 24);
      if (!(bucketM >= 10 && bucketM <= 10_000)) bad("E_BAD_VALUE", "sandbox.bucketM");
      if (!(cooldownH >= 0 && cooldownH <= 24 * 30)) bad("E_BAD_VALUE", "sandbox.cooldownH");
      const ids = new Set<string>();
      const uniq = (id: unknown, path: string, re: RegExp) => {
        if (typeof id !== "string" || !re.test(id)) bad("E_BAD_ID", path, String(id));
        else if (ids.has(id)) bad("E_DUPLICATE_ID", path, id);
        else ids.add(id);
      };
      arr(sb.items).forEach((it: Json, i: number) => { uniq(it?.id, `sandbox.items[${i}]`, /^it\.[a-z0-9-]+$/); if (!(Number.isInteger(it?.price) && it.price >= 0)) bad("E_BAD_VALUE", `sandbox.items[${i}].price`); });
      arr(sb.spells).forEach((x: Json, i: number) => uniq(x?.id, `sandbox.spells[${i}]`, /^sp\.[a-z0-9-]+$/));
      arr(sb.sigils).forEach((x: Json, i: number) => uniq(x?.id, `sandbox.sigils[${i}]`, /^sg\.[a-z0-9-]+$/));
      arr(sb.offerings).forEach((x: Json, i: number) => uniq(x?.id, `sandbox.offerings[${i}]`, /^of\.[a-z0-9-]+$/));
      arr(sb.creatures).forEach((c: Json, i: number) => {
        uniq(c?.id, `sandbox.creatures[${i}]`, /^cr\.[0-9]{3}$/);
        if (!(Number.isInteger(c?.integrity) && c.integrity > 0) || !(Number.isInteger(c?.attack) && c.attack >= 0)) bad("E_BAD_VALUE", `sandbox.creatures[${i}]`);
        if (!arr(sb.spells).some((x: Json) => x?.id === c?.weakness)) bad("E_MISSING_REF", `sandbox.creatures[${i}].weakness`, c?.weakness);
        if (c?.soothe !== undefined && !arr(sb.offerings).some((x: Json) => x?.id === c.soothe)) bad("E_MISSING_REF", `sandbox.creatures[${i}].soothe`, c.soothe);
        if (c?.rite !== undefined) arr(c.rite?.order).forEach((g: Json) => { if (!arr(sb.sigils).some((x: Json) => x?.id === g)) bad("E_MISSING_REF", `sandbox.creatures[${i}].rite`, g); });
        if (c?.tells !== undefined && !arr(c.tells).every((x: Json) => typeof x === "string")) bad("E_BAD_VALUE", `sandbox.creatures[${i}].tells`);
      });
      {
        const lenses = ["penumbral", "spectral", "cipher", "residual", "aetheric", "chronoscopic"];
        const inst = arr(sb.veilLab?.instruments).map((x: Json) => x?.id);
        arr(sb.veilLab?.scenes).forEach((sc: Json, i: number) => {
          uniq(sc?.id, `sandbox.veilLab.scenes[${i}]`, /^vs\.[0-9]{3}$/);
          const ids = new Set(arr(sc?.objects).map((o: Json) => o?.id));
          arr(sc?.objects).forEach((o: Json, j: number) => {
            const at = `sandbox.veilLab.scenes[${i}].objects[${j}]`;
            uniq(o?.id, at, /^vo\.[0-9]{3}$/);
            if (![o?.x, o?.y].every((n) => Number.isInteger(n) && n >= 0 && n <= 1000)) bad("E_BAD_VALUE", `${at}.x/y`);
            if (o?.lens !== undefined && !lenses.includes(o.lens)) bad("E_BAD_VALUE", `${at}.lens`, o.lens);
            if (o?.needs !== undefined && !inst.includes(o.needs)) bad("E_MISSING_REF", `${at}.needs`, o.needs);
            arr(o?.revealedBy).forEach((r: Json) => { if (!ids.has(r)) bad("E_MISSING_REF", `${at}.revealedBy`, r); });
            if (o?.light !== undefined && o.light !== "approach" && o.light !== "retreat") bad("E_BAD_VALUE", `${at}.light`, o.light);
          });
        });
      }
      arr(sb.league?.rivals).forEach((r: Json, i: number) => { uniq(r?.id, `sandbox.league.rivals[${i}]`, /^rv\.[0-9]{3}$/); if (!(Number(r?.weeklyM) > 0)) bad("E_BAD_VALUE", `sandbox.league.rivals[${i}].weeklyM`); });
      sandbox = { json: sb, fingerprint: digest(sb), explorePackId: sb.explorationPack, spontaneous, bucketMm: Math.round(bucketM * 1000), cooldownS: Math.round(cooldownH * 3600) };
    }
  }
  for (const c of cases.values()) {
    if (c.cover.kind === "exploration" && sandbox?.explorePackId !== c.id) bad("E_UNUSED_EXPLORATION_PACK", c.id, c.id);
  }

  if (problems.length) throw new BundleError(problems);
  return {
    world, worldId: world.id, worldVersion: String(world.version ?? ""), worldFingerprint: digest(world),
    places, worldCharacters, cases, sim: sim!, sandbox,
  };
}
