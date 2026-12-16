// Mechanics Sandbox UI. Every control calls Game.step() through `act()`, exactly like the text
// command box, so clicking and typing always go through the same rules, checks and trace.

import "./style.css";
import {
  COMMANDS, Game, listActions, parseCommand,
  type Action, type ActionResult, type Bundle, type GameEvent, type Json,
} from "../engine";
import { activeCase, todayMm, visibleChoices, type Ctx } from "../engine/casework";
import { fixUsable, fixAgeS, entryRadiusMm } from "../engine/sim";
import { sceneHotspots } from "../engine/reducer";
import { assetUrl, BUILD, loadSandbox } from "./content";
import { h, svg, store, type Child } from "./dom";
import { COMPARE_METHODS, LENS_INFO, compareWidget, lensPicker, optics, opticsControls, opticsStage, opticsStyle, playTransition, type CompareMethod } from "./optics";
import { cond, weekMm } from "../engine/casework";
import { viewCreator } from "./creator";
import { viewVeilLab } from "./veillab";
let vlConsumed: ActionResult | null = null;
import { creatureLayer, keyedVideo, murmur, placementsOf, type Mood, type Placement } from "./creatures";
import { DEFAULT_TUNING, SCORE_PARTS, TUNING_LIMITS, creatures, items, leagueCfg, myParts, offerings, owned, rivalParts, scoreOf, sigils, walkGoalMm, type ScorePart, rivalWeekMm, rivals, spells, tuning, weekKey, type CombatTuning } from "../engine/mechanics";
import type { LensId } from "../engine";

// ------------------------------------------------------------------ state, saves

const SLOT_KEY = "um-sandbox-slot";
const PROFILE_KEY = "um-sandbox-profile";
const bundle: Bundle = loadSandbox();
let slot = Number(store.get(SLOT_KEY + "-active") ?? "1") || 1;
let game: Game = loadSlot(slot);
let lastResult: ActionResult | null = null;
let log: { text: string; kind: string }[] = [];
let notice = "";
let pendingTransition: "in" | "out" | null = null;
let reaction: { character: string; delta: number } | null = null;
let pendingBurst: number | null = null;
let pendingBurstShown: number | null = null;
let pendingConfirm = "";
// Combat presentation: one-shot animation classes from the last move, and the ending shown after it's over.
let fightFx: string[] = [];
let fightAftermath: { creatureId: string; outcome: string; via?: string } | null = null;
let riteDraft: string[] = [];
const profile: { name: string; address: string } = JSON.parse(store.get(PROFILE_KEY) ?? '{"name":"Investigator","address":"Detective"}');

function loadSlot(n: number): Game {
  const raw = store.get(`${SLOT_KEY}-${n}`);
  if (raw) {
    try { return Game.importSave(bundle, raw); } catch (e) { notice = `Slot ${n} was from an older build and could not be loaded (${(e as Error).message.split(":")[0]}). Started fresh.`; }
  }
  return new Game(bundle, undefined, { build: BUILD });
}

function persist() {
  store.set(`${SLOT_KEY}-${slot}`, game.exportSave());
}

function act(action: Action): ActionResult {
  notice = "";
  pendingConfirm = "";
  const r = game.step(action);
  lastResult = r;
  if (r.ok) {
    persist();
    if (action.type === "VEIL") pendingTransition = action.on ? "in" : "out";
    const rg = r.events.filter((e) => e.type === "REGARD_CHANGED").at(-1);
    reaction = rg ? { character: String(rg.character), delta: Number(rg.delta) } : action.type === "CHOOSE" || action.type === "CONTINUE" ? null : reaction;
    if (action.type === "HOTSPOT") pendingBurst = action.index;
    fightFx = [];
    for (const e of r.events) {
      const fx = ({ CREATURE_HIT: e.by === "spell-weakness" ? "fx-weak" : e.by === "spell" ? "fx-spell" : "fx-hit", CREATURE_STRUCK: "fx-struck", WARD_ABSORBED: "fx-ward", TELL_NOTICED: "fx-tell", RITE_FAILED: "fx-ritefail", SOOTHE_REFUSED: "fx-refused", LANTERN_LIT: "fx-lantern", DEFENDING: "fx-brace" } as Record<string, string>)[e.type];
      if (fx) fightFx.push(fx);
      if (e.type === "CONFRONTATION_ENDED" && (e.outcome === "banished" || e.outcome === "pacified")) fightAftermath = { creatureId: String(e.creature), outcome: String(e.outcome), via: e.via ? String(e.via) : undefined };
      if (e.type === "CONFRONTATION_STARTED") { fightAftermath = null; riteDraft = []; }
    }
    // Distance awards arrive per 5 m sample; show them as one line per action.
    const dist = r.events.filter((e) => e.type === "SOVEREIGNS_AWARDED" && e.source === "distance").reduce((a, e) => a + Number(e.amount), 0);
    for (const e of r.events) {
      if (e.type === "SOVEREIGNS_AWARDED" && e.source === "distance") continue;
      const t = describe(e);
      if (t) log.unshift({ text: t, kind: e.type });
    }
    if (dist) log.unshift({ text: `+${dist} sovereigns for distance walked`, kind: "reward" });
  } else {
    log.unshift({ text: `Not possible: ${explain(r.errorCode)}${r.detail ? ` (${r.detail})` : ""}`, kind: "error" });
  }
  log = log.slice(0, 60);
  render();
  return r;
}

// ------------------------------------------------------------------ text helpers

function ctx(): Ctx { return { bundle, s: game.state, events: [] }; }
function pack() { return bundle.cases.get(bundle.sandbox!.explorePackId)!; }
function text(v: Json): string {
  let raw = typeof v === "string" ? v : v && typeof v === "object" ? (v[game.state.profile.intensity] ?? v.standard ?? "") : "";
  raw = raw.replaceAll("{investigator.name}", profile.name).replaceAll("{investigator.address}", profile.address)
    .replaceAll("{investigator.title}", "Investigator").replace(/\{stats\.[a-z_]+\}|\{case\.day\}/g, "");
  return raw.replace(/ {2,}/g, " ").trim();
}
const line = (id: string) => text(pack().lines.get(id)?.text);
const charName = (id: string) => pack().characters.get(id)?.name ?? bundle.worldCharacters.get(id)?.name ?? "Someone";
const placeName = (id: string) => bundle.places.get(id)?.name ?? id;
const sbx = () => ctx();
const itemName = (id: string) => items(sbx()).find((i) => i.id === id)?.name ?? id;
const creatureName = (id: string) => creatures(sbx()).find((i) => i.id === id)?.name ?? id;
const spellName = (id: string) => spells(sbx()).find((i) => i.id === id)?.name ?? id;
const rivalName = (id: string) => rivals(sbx()).find((i) => i.id === id)?.name ?? id;
const compassDir = (deg: number) => ["north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"][Math.round(deg / 45) % 8];
const evName = (id: string) => pack().evidence.get(id)?.name ?? id;
const encTitle = (id: string) => {
  const t = bundle.sandbox?.json.titles?.[id];
  const en = pack().encounters.get(id);
  if (!en) return id;
  return typeof t === "string" ? t : placeName(en.place);
};
const m = (mm: number) => `${(mm / 1000).toLocaleString(undefined, { maximumFractionDigits: 1 })} m`;
const miles = (mm: number) => `${(mm / 1_609_344).toFixed(2)} mi`;

const ERRORS: Record<string, string> = {
  E_UNSAFE: "confirm you've stopped somewhere safe first",
  E_MOVING: "stop first; nothing opens while you're moving",
  E_NOT_NEARBY: "you're not close enough",
  E_POOR_FIX: "the location fix is too poor or too old; try the illustrated version",
  E_NOT_DAYLIGHT: "this place is daylight-only; try the illustrated version",
  E_PLACE_RESTRICTED: "this place can't be visited in person; use the illustrated version",
  E_ACTIVITY_REJECTED: "that movement source doesn't count (only walking, running or hiking)",
  E_ALREADY_COLLECTED: "already recorded",
  E_ALREADY_DONE: "already done",
  E_NOT_AVAILABLE: "not available right now",
  E_DISTANCE_LOCKED: "needs more distance first",
  E_OFF_ROUTE: "you're off the route; pick a route first",
  E_BAD_ARGUMENT: "that input isn't valid",
  E_INVALID_ACTION: "that can't be done right now",
  E_SCENE_OPEN: "finish or leave what's open first",
  E_STALE_STATE: "the state changed; try again",
  E_UNKNOWN_ID: "unknown ID",
};
const explain = (c: string | null) => (c ? ERRORS[c] ?? c : "");

function describe(e: GameEvent): string | null {
  const id = String(e.id ?? e.encounterId ?? "");
  switch (e.type) {
    case "DISTANCE_CREDITED": return null;
    case "SOVEREIGNS_AWARDED": return `+${e.amount} sovereigns (${e.source})`;
    case "REWARD_POSTED": return `+${e.amount} sovereigns (first time)`;
    case "PLACE_NEARBY": return `You're at ${placeName(String(e.place))}.`;
    case "PLACE_LEFT": return null;
    case "NEARBY_ALERT": return `Something may be nearby.`;
    case "ANOMALY_SPAWNED": return `${e.rarity === "rare" ? "Something rare has surfaced" : e.rarity === "uncommon" ? "Something unusual has surfaced" : "An anomaly has surfaced"}${e.forced ? " (developer spawn)" : ""}: ${encTitle(id)}.`;
    case "QUIET_STRETCH": return null;
    case "ANOMALY_DISMISSED": return "Anomaly dismissed. No penalty.";
    case "EVIDENCE_GRANTED": return `Recorded in your journal: ${evName(id)}.`;
    case "LETTER_RECEIVED": return `A letter has arrived.`;
    case "LINE_PLAYED": return `“${line(id)}”`;
    case "ANOMALY_REVEALED": return `Anomaly noted in your journal.`;
    case "CLAIM_RECORDED": return `${charName(String(e.by))} made a claim (journal).`;
    case "PUZZLE_OFFERED": return `A puzzle is waiting.`;
    case "DIALOGUE_OFFERED": return `Someone wants a word.`;
    case "PUZZLE_SOLVED": return `Puzzle solved.`;
    case "PUZZLE_INCORRECT": return `Not quite. Try again, or take a hint.`;
    case "ROUTE_END": return `End of the route. Only the distance actually walked counts.`;
    case "SCENE_SUSPENDED": return `Scene paused because you moved. Nothing lost.`;
    case "ENCOUNTER_COMPLETED": return null;
    case "TELEPORTED": return `Teleported (no distance credited).`;
    case "DEV_RESET": return `Developer reset: ${e.experiment}.`;
    case "EXPLORATION_SET": return `Free exploration ${e.on ? "on" : "off"}.`;
    case "VEIL_ENTERED": return `Spectacles lowered. You see the Veil (${LENS_INFO[e.lens as LensId]?.name ?? e.lens} lens).`;
    case "VEIL_EXITED": return `Spectacles lifted.`;
    case "ITEM_BOUGHT": return `Bought: ${itemName(String(e.item))} for ${e.price} sovereigns.`;
    case "ITEM_GRANTED": return `Developer unlock: ${itemName(String(e.item))}.`;
    case "COMPASS_READING": return e.kind === "anomaly" ? "The compass needle spins and points at your feet: something has surfaced right here." : e.kind === "place" ? `The compass points ${compassDir(Number(e.bearingDeg))} (${e.bearingDeg}°) to ${placeName(String(e.target))}, about ${e.distanceM} m.` : "The compass has nothing to point at.";
    case "CONFRONTATION_STARTED": return `${creatureName(String(e.creature))} confronts you${e.forced ? " (developer summon)" : ""}.`;
    case "CREATURE_HIT": return `You hit for ${e.damage}${e.by === "spell-weakness" ? " (its weakness!)" : ""}. Integrity ${e.integrity}.`;
    case "CREATURE_STRUCK": return `It strikes: resolve −${e.damage} (now ${e.resolve}).`;
    case "WARD_ABSORBED": return "Your protective watch chimes and the blow never lands.";
    case "LANTERN_LIT": return "You light the lantern. Its blows will land softer.";
    case "DEFENDING": return "You brace yourself.";
    case "WEAKNESS_FOUND": return `It fears the ${spellName(String(e.weakness))}.`;
    case "CREATURE_FALTERS": return "It falters. Now is the moment to banish it.";
    case "TELL_NOTICED": return `You notice: ${creatureTell(String(e.creature), Number(e.index))}`;
    case "RITE_FAILED": return `The rite falters. ${e.correctPlaces ? `${e.correctPlaces} sigil${e.correctPlaces === 1 ? " was" : "s were"} in the right place.` : "None of the sigils were in the right place."}`;
    case "SOOTHE_REFUSED": return `It is unmoved by that. (${offeringName(String(e.offer))})`;
    case "CONFRONTATION_ENDED": return ({ banished: e.via === "rite" ? "The rite holds. It unravels into the dark, and it's recorded in your bestiary." : "Banished. It's recorded in your bestiary.", pacified: "It settles, then wanders off, considerably happier. Recorded in your bestiary as befriended.", retreated: "You step back. Nothing lost.", withdrew: "You've had enough and withdraw. Nothing lost; try again any time.", interrupted: "You moved on, and so did it. Nothing lost." } as Record<string, string>)[String(e.outcome)] ?? "It's over.";
    case "TUNING_SET": return e.key === "reset" ? "Combat balance reset." : `Combat balance: ${e.key} = ${e.value}.`;
    case "COMMITMENT_SET": return `Weekly commitment set: ${Number(e.weeklyM).toLocaleString()} m.`;
    case "COMMITMENT_CLEARED": return "Weekly commitment cleared.";
    case "COMMITMENT_MET": return `You kept this week's commitment. +${e.bonus} sovereigns.`;
    case "LEAGUE_SET": return e.on ? "You've joined the league. Rivals will write." : "You've left the league.";
    case "RIVAL_LETTER": return `A letter from ${rivalName(String(e.rival))}.`;
    case "REGARD_CHANGED": return `${charName(String(e.character))} ${Number(e.delta) > 0 ? "warms to you" : "cools towards you"} (regard ${Number(e.value) >= 0 ? "+" : ""}${e.value}).`;
    case "LENS_SET": return `${LENS_INFO[e.lens as LensId]?.name ?? e.lens} lens fitted${e.functional ? "" : " (look only, reveals nothing yet)"}.`;
    default: return null;
  }
}

// ------------------------------------------------------------------ routing

type Route = "field" | "veillab" | "lab" | "map" | "scene" | "optics" | "kit" | "creator" | "journal" | "ledger" | "playtest" | "profile";
const ROUTES: [Route, string][] = [["field", "Field view"], ["lab", "Lab"], ["veillab", "Veil Lab"], ["map", "Map"], ["scene", "Scene"], ["optics", "Spectacles"], ["kit", "Field kit"], ["creator", "Creator"], ["journal", "Journal"], ["ledger", "Ledger"], ["playtest", "Playtest"], ["profile", "Profile"]];
function route(): Route {
  const r = location.hash.replace(/^#\/?/, "") as Route;
  if (!r) return matchMedia("(max-width: 700px)").matches ? "field" : "lab";
  return ROUTES.some(([k]) => k === r) ? r : "lab";
}
window.addEventListener("hashchange", () => render());

// ------------------------------------------------------------------ views

const EXPERIMENTS: { n: number; name: string; status: "ready" | "planned"; where?: Route; note: string }[] = [
  { n: 1, name: "Free Exploration", status: "ready", where: "map", note: "Walk the chart; every 250 m may surface an anomaly." },
  { n: 2, name: "Penumbral Spectacles", status: "ready", where: "optics", note: "Lower and lift the Spectacles. Five transition styles, goggles frame, fog, grain and tint sliders." },
  { n: 3, name: "Experimental Lenses", status: "ready", where: "optics", note: "All nine looks to compare. Observer, Victorian and Cipher reveal hidden details in scenes; the rest are look-only." },
  { n: 4, name: "Environmental Transformations", status: "ready", where: "optics", note: "Five ways to turn a photo dark (wipe, fade, hold, spotlight, ink bleed), painted art or filters only." },
  { n: 5, name: "AR Creatures", status: "ready", where: "kit", note: "Browser: a labelled 2D stand-in over a photo. Genuine AR (ARCore) comes with the Android build." },
  { n: 6, name: "Interactive Conversations", status: "ready", where: "map", note: "Grimsby on Willow Footpath remembers your visits: portrait mood, regard meter, transcript, choices that only appear once he knows you." },
  { n: 7, name: "AR Combat", status: "ready", where: "kit", note: "Turn-based and optional: strike, defend, identify weaknesses, spells, banish, retreat. Balance sliders included." },
  { n: 8, name: "Investigative Equipment", status: "ready", where: "kit", note: "Compass, storm lantern, disruptor, protective watch, field codex. Buy them or unlock them." },
  { n: 9, name: "Interactive Objects", status: "ready", where: "map", note: "Lamplighter's Plaza: a sealed letter, an artifact to turn over, hidden symbols for the Spectacles. Doorways appear as anomalies." },
  { n: 10, name: "Intellectual Challenges", status: "ready", where: "map", note: "Archive Steps: cipher (with a cipher wheel), riddle, logic, ordering and number puzzles. The cat has another." },
  { n: 11, name: "Antique Map", status: "ready", where: "map", note: "Places, radii, anomalies, distance." },
  { n: 12, name: "Field Journal", status: "ready", where: "journal", note: "Evidence, letters, claims, anomalies, conversations." },
  { n: 13, name: "Exercise Mechanics", status: "ready", where: "ledger", note: "Distance, sovereigns, the equipment shop and your own weekly commitment. Missing it never costs anything." },
  { n: 14, name: "Rival Detectives", status: "ready", where: "ledger", note: "Opt-in league of five fictional rivals with their own styles. Weekly score: walking 35 (capped at your own goal), investigation 30, puzzles 25, supernatural 10. They write when you pass them, or beat them at their specialty." },
  { n: 15, name: "Location Creator", status: "ready", where: "creator", note: "Developer tool: photos, Veil version, hotspots, creatures, dialogue and puzzles. Preview without visiting, export a package. Stays in your browser." },
  { n: 16, name: "Browser Companion", status: "ready", where: "playtest", note: "This page. Playtest tab has the command box, state and trace." },
  { n: 19, name: "Veil Lab", status: "ready", where: "veillab", note: "The Veil as a second reality: a dark alley to search by lantern light, and a square where things change between realities. Six lenses that each reveal something different, and instruments you use in the scene." },
  { n: 18, name: "Field View (mobile)", status: "ready", where: "field", note: "Camera-first, full screen: brass Spectacles button, lens dial, journal and kit shortcuts, dialogue over the scene, safety check before anything opens. The camera here is a browser stand-in, not AR." },
  { n: 17, name: "Developer Controls", status: "ready", where: "playtest", note: "Spawn anomalies, reset one experiment, move, set the clock." },
];

function viewLab() {
  return h("section", {},
    h("h2", {}, "Experiments"),
    h("p", { class: "muted" }, "Pick a mechanic to try. Anything marked planned isn't built yet. It's labelled, not faked."),
    h("div", { class: "grid" }, EXPERIMENTS.map((x) =>
      h("div", { class: `card ${x.status}` },
        h("div", { class: "card-head" }, h("span", { class: "num" }, `${x.n}`), h("strong", {}, x.name), h("span", { class: `tag ${x.status}` }, x.status === "ready" ? "Ready" : "Planned")),
        h("p", {}, x.note),
        x.where && x.status === "ready" ? h("a", { href: `#${x.where}`, class: "btn small" }, "Open") : null))),
  );
}

function tri(key: "stationary" | "safe" | "daylight", label: string) {
  const v = game.state.location[key];
  const opt = (val: boolean | null, txt: string) => h("button", { class: `seg ${v === val ? "on" : ""}`, "aria-pressed": v === val, onclick: () => act({ type: "SAFETY", key, value: val }) }, txt);
  return h("div", { class: "row" }, h("span", { class: "lbl" }, label), opt(true, "Yes"), opt(false, "No"), opt(null, "Unknown"));
}

function mapSvg() {
  const s = game.state, sim = bundle.sim;
  const active = s.location.routeId ? sim.routes.get(s.location.routeId) : undefined;
  const pts = [...(active ? active.points.map((p) => sim.waypoints.get(p)!) : [...sim.waypoints.values()]), ...sim.bindings.values()];
  const xs = pts.map((p) => p.xMm), ys = pts.map((p) => p.yMm);
  const pad = 140_000;
  const minX = Math.min(...xs, s.location.xMm) - pad, maxX = Math.max(...xs, s.location.xMm) + pad;
  const minY = Math.min(...ys, s.location.yMm) - pad, maxY = Math.max(...ys, s.location.yMm) + pad;
  const W = maxX - minX, H = maxY - minY;
  const X = (x: number) => ((x - minX) / W) * 1000, Y = (y: number) => ((y - minY) / H) * (1000 * H / W);
  const root = svg("svg", { viewBox: `0 0 1000 ${Math.round(1000 * H / W)}`, class: "chart", role: "img", "aria-label": "Antique test chart" });
  root.append(svg("rect", { x: 0, y: 0, width: 1000, height: Math.round(1000 * H / W), class: "chart-bg" }));
  for (const r of sim.routes.values()) {
    const d = r.points.map((p, i) => { const w = sim.waypoints.get(p)!; return `${i ? "L" : "M"}${X(w.xMm).toFixed(1)} ${Y(w.yMm).toFixed(1)}`; }).join(" ");
    root.append(svg("path", { d, class: `route ${s.location.routeId === r.id ? "active" : ""}` }));
  }
  const scale = 1000 / W;
  for (const [pid, b] of sim.bindings) {
    const p = bundle.places.get(pid);
    const near = s.location.nearby.includes(pid);
    const restricted = p?.private || !b.allowedAccess;
    root.append(svg("circle", { cx: X(b.xMm), cy: Y(b.yMm), r: 120_000 * scale, class: "ring-alert" }));
    root.append(svg("circle", { cx: X(b.xMm), cy: Y(b.yMm), r: entryRadiusMm(ctx(), pid) * scale, class: `ring ${near ? "near" : ""} ${restricted ? "restricted" : ""}` }));
    root.append(svg("circle", { cx: X(b.xMm), cy: Y(b.yMm), r: 7, class: `pin ${restricted ? "restricted" : ""}` }));
    root.append(svg("text", { x: X(b.xMm) + 10, y: Y(b.yMm) - 10, class: "pin-label" }, p?.name ?? pid));
  }
  root.append(svg("circle", { cx: X(s.location.xMm), cy: Y(s.location.yMm), r: 9, class: "me" }));
  if (s.explore?.pending) root.append(svg("text", { x: X(s.location.xMm) + 12, y: Y(s.location.yMm) + 22, class: "anomaly-mark" }, "✶ anomaly"));
  return root;
}

function encounterButtons() {
  const c = activeCase(ctx(), "explore");
  if (!c) return null;
  const spont = new Set(bundle.sandbox!.spontaneous);
  const rows: HTMLElement[] = [];
  for (const en of c.def.encounters.values()) {
    if (spont.has(en.id)) continue;
    const near = game.state.location.nearby.includes(en.place);
    const restricted = bundle.places.get(en.place)?.private || !bundle.sim.bindings.get(en.place)?.allowedAccess;
    rows.push(h("div", { class: `enc ${near ? "near" : ""}` },
      h("div", {}, h("strong", {}, placeName(en.place)), near ? h("span", { class: "tag ready" }, "here") : restricted ? h("span", { class: "tag planned" }, "no public access") : null),
      h("div", { class: "row" },
        h("button", { class: "btn small", onclick: () => openEncounter(en.id, "live") }, "Open on site"),
        en.fallback ? h("button", { class: "btn small ghost", onclick: () => openEncounter(en.id, "fallback") }, "Illustrated version") : null)));
  }
  return h("div", { class: "encs" }, rows);
}

function openEncounter(id: string, via: "live" | "fallback" | "remote") {
  const r = act({ type: "OPEN_ENCOUNTER", encounterId: id, via, scope: "explore" });
  if (r.ok && game.state.scene) location.hash = "#scene";
  else if (r.ok && (game.state.explore?.cs.pendingDialogues.length || game.state.explore?.cs.pendingPuzzles.length)) location.hash = "#scene";
}

function viewMap() {
  const s = game.state, l = s.location, ex = s.explore!;
  const routeObj = l.routeId ? bundle.sim.routes.get(l.routeId) : null;
  const age = fixAgeS(s);
  return h("section", { class: "map-layout" },
    h("div", { class: "map-col" },
      mapSvg(),
      h("p", { class: "muted small" }, "Test chart only. Not a real place, not navigation. Inner ring is the arrival radius; outer ring is the “something nearby” alert distance."),
      ex.pending ? h("div", { class: "anomaly" },
        h("strong", {}, "✶ ", encTitle(ex.pending.encounterId)), ex.pending.forced ? h("span", { class: "tag planned" }, "developer spawn, no rewards") : null,
        h("div", { class: "row" },
          h("button", { class: "btn", onclick: () => openEncounter(ex.pending!.encounterId, "live") }, "Investigate"),
          h("button", { class: "btn ghost", onclick: () => act({ type: "DISMISS_ANOMALY" }) }, "Dismiss"))) : null,
      h("h3", {}, "Places"), encounterButtons()),
    h("div", { class: "ctrl-col" },
      h("div", { class: "panel" },
        h("h3", {}, "Simulated walking"),
        h("div", { class: "stat" }, "Route: ", routeObj ? routeObj.name : "off route", " · ", routeObj && l.routeOffsetMm !== null ? `${m(l.routeOffsetMm)} along` : ""),
        h("div", { class: "row wrap" },
          [25, 100, 250, 500].map((n) => h("button", { class: "btn", onclick: () => act({ type: "WALK", meters: n }) }, `Walk ${n} m`))),
        h("div", { class: "row wrap" }, routeObj?.points.map((w) => h("button", { class: "btn small ghost", onclick: () => act({ type: "WALK_TO", waypointId: w }) }, `Walk to ${w.replace("wp.", "")}`))),
        h("div", { class: "row wrap" },
          h("span", { class: "lbl" }, "Route"),
          [...bundle.sim.routes.values()].map((r) => h("button", { class: `seg ${l.routeId === r.id ? "on" : ""}`, onclick: () => act({ type: "ROUTE", routeId: r.id }) }, r.name))),
        h("div", { class: "row wrap" },
          h("span", { class: "lbl" }, "Moving by"),
          (["walk", "run", "hike", "vehicle", "drift", "unavailable"] as const).map((a) => h("button", { class: `seg ${l.activity === a ? "on" : ""}`, onclick: () => act({ type: "ACTIVITY", activity: a }) }, a))),
        h("label", { class: "row" }, h("input", { type: "checkbox", checked: ex.on, onchange: () => act({ type: "EXPLORATION", on: !ex.on }) }), " Free exploration (anomalies every ", `${bundle.sandbox!.bucketMm / 1000} m`, ")"),
        h("div", { class: "stat" }, `Next anomaly check in ${m(bundle.sandbox!.bucketMm - ex.bucketMm)}`)),
      h("div", { class: "panel" },
        h("h3", {}, "Safety (simulated)"),
        h("p", { class: "muted small" }, "Unknown counts as unsafe. Walking sets “safe” back to unknown."),
        tri("stationary", "Stopped"), tri("safe", "Safe spot"), tri("daylight", "Daylight")),
      h("div", { class: "panel" },
        h("h3", {}, "GPS fix (simulated)"),
        h("div", { class: "stat" }, fixUsable(s) ? "Usable" : "Not usable", ` · accuracy ${l.accuracyM} m · age ${age ?? "-"} s`, l.trackingLost ? " · lost" : "", l.permissionDenied ? " · denied" : ""),
        h("div", { class: "row wrap" },
          h("button", { class: "btn small ghost", onclick: () => act({ type: "FIX", accuracyM: 8 }) }, "Good (8 m)"),
          h("button", { class: "btn small ghost", onclick: () => act({ type: "FIX", accuracyM: 40 }) }, "Poor (40 m)"),
          h("button", { class: "btn small ghost", onclick: () => act({ type: "FIX", stale: true }) }, "Stale"),
          h("button", { class: "btn small ghost", onclick: () => act({ type: "FIX", lost: true }) }, "Lost"),
          h("button", { class: "btn small ghost", onclick: () => act({ type: "FIX", restore: true }) }, "Restore"))),
      logPanel()));
}

function logPanel() {
  return h("div", { class: "panel log", "aria-live": "polite" }, h("h3", {}, "What happened"),
    notice ? h("p", { class: "notice" }, notice) : null,
    log.length ? h("ul", {}, log.slice(0, 14).map((x) => h("li", { class: x.kind === "error" ? "err" : "" }, x.text))) : h("p", { class: "muted" }, "Nothing yet. Try walking."));
}

function hotspotLayer(hs: [Json, number][], img: HTMLImageElement, wrap: HTMLElement, done: Set<number> = new Set()) {
  // Kit hotspots are centre-based x/y with w/h, normalised to the image. Place them over the image's
  // displayed rectangle (object-fit: contain), not the viewport.
  const place = () => {
    wrap.querySelectorAll(".hotspot").forEach((n) => n.remove());
    const cw = wrap.clientWidth, ch = wrap.clientHeight, iw = img.naturalWidth || 4, ih = img.naturalHeight || 3;
    const sc = (wrap.closest(".cover") ? Math.max : Math.min)(cw / iw, ch / ih), dw = iw * sc, dh = ih * sc, ox = (cw - dw) / 2, oy = (ch - dh) / 2;
    hs.forEach(([spot, i]) => {
      const w = Math.max((spot.w ?? 0.1) * dw, 44), hh = Math.max((spot.h ?? 0.1) * dh, 44);
      const b = h("button", { class: `hotspot anim-${spot.animation ?? "pulse"} ${done.has(i) ? "done" : ""} ${pendingBurstShown === i + 1 ? "burst" : ""}`, style: `left:${ox + spot.x * dw - w / 2}px;top:${oy + spot.y * dh - hh / 2}px;width:${w}px;height:${hh}px`, "aria-label": `Hotspot ${i + 1}`, onclick: () => act({ type: "HOTSPOT", index: i + 1 }) });
      wrap.append(b);
    });
  };
  const burst = pendingBurst; pendingBurst = null; pendingBurstShown = burst;
  setTimeout(() => { if (pendingBurstShown === burst) pendingBurstShown = null; }, 900);
  if (img.complete) requestAnimationFrame(place); else img.addEventListener("load", place);
  new ResizeObserver(place).observe(wrap);
}

/** The photo stage of the open scene, with hotspots and creatures. Shared by the Scene tab and the field view. */
function sceneStage(extraClass = "scene-stage"): { el: HTMLElement; hs: [Json, number][]; hiddenCount: number } | null {
  const s = game.state;
  if (!s.scene) return null;
  const c2 = ctx();
  const scope = s.scene.scope ?? "case";
  const c = activeCase(c2, scope)!;
  const en = c.def.encounters.get(s.scene.encounterId);
  const pr = s.scene.via === "fallback" && en.fallback ? en.fallback : en.presentation;
  const all = sceneHotspots(c2) as Json[];
  const hs: [Json, number][] = all.map((x, i) => [x, i] as [Json, number]).filter(([x]) => x.when === undefined || cond(c2, c.def, c.cs, x.when));
  const veil = s.veil?.state === "VEIL", lens = (s.veil?.lensId ?? "observer") as LensId;
  const url = assetUrl(typeof pr.image === "object" ? pr.image?.standard : pr.image);
  const { el, img } = opticsStage({ image: url, veilImage: assetUrl(pr.veilImage), veil, lens, label: "photo, simulated", extraClass });
  const inst = scope === "explore" ? (s.explore?.completions[en.id] ?? 0) : 0;
  const done = new Set(all.map((_x, i) => i).filter((i) => c.cs.hotspots.includes(inst > 0 ? `${en.id}@${inst}#${i}` : `${en.id}#${i}`)));
  if (img) hotspotLayer(hs, img, el, done);
  const pl = placementsOf(pr);
  if (pl.length) {
    backdrop = { encounterId: en.id, image: url, veilImage: assetUrl(pr.veilImage), placements: pl, scope };
    if (img) creatureLayer(el, img, pl.map(resolvePlacement), { moods: {}, names: charName, onTap: (p) => tapCreature(en, p) });
  }
  return { el, hs, hiddenCount: all.length - hs.length };
}

function viewScene() {
  const s = game.state;
  const parts: Child[] = [];
  const c2 = ctx();
  if (s.scene) {
    const scope = s.scene.scope ?? "case";
    const c = activeCase(c2, scope)!;
    const en = c.def.encounters.get(s.scene.encounterId);
    const pr = s.scene.via === "fallback" && en.fallback ? en.fallback : en.presentation;
    const all = sceneHotspots(c2) as Json[];
    // A hotspot with a condition (the Veil, a lens) only shows once the condition holds.
    const hs: [Json, number][] = all.map((x, i) => [x, i] as [Json, number]).filter(([x]) => x.when === undefined || cond(c2, c.def, c.cs, x.when));
    const hiddenCount = all.length - hs.length;
    const veil = s.veil?.state === "VEIL", lens = (s.veil?.lensId ?? "observer") as LensId;
    const url = assetUrl(typeof pr.image === "object" ? pr.image?.standard : pr.image);
    const head = h("div", { class: "scene-head" }, h("h2", {}, encTitle(en.id)),
      h("span", { class: "tag planned" }, s.scene.via === "live" ? "Photo scene (simulated, not live AR)" : "Illustrated version"));
    parts.push(head);
    if (pr.type === "compare") {
      const after = assetUrl(typeof pr.imageAfter === "object" ? pr.imageAfter?.standard : pr.imageAfter);
      const wrap = h("div", { class: "compare" });
      const top = h("div", { class: "compare-top", style: "width:50%" }, after ? h("img", { src: after, alt: "Transformed version" }) : null);
      wrap.append(url ? h("img", { src: url, alt: "Ordinary version" }) : h("div", { class: "noimg" }, "Missing image"), top);
      const slider = h("input", { type: "range", min: 0, max: 100, value: 50, "aria-label": "Reveal the dark version" }) as HTMLInputElement;
      slider.addEventListener("input", () => { top.style.width = `${slider.value}%`; });
      parts.push(wrap, h("label", { class: "row" }, "Ordinary ", slider, " Darker"));
    } else {
      parts.push(sceneStage()!.el);
    }
    parts.push(spectaclesBar(veil, lens, hiddenCount));
    if (pr.line) parts.push(h("p", { class: "caption" }, line(pr.line)));
    if (hs.length) parts.push(h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Hotspots"), hs.map(([, i]) => h("button", { class: "btn small ghost", onclick: () => act({ type: "HOTSPOT", index: i + 1 }) }, `Examine ${i + 1}`))));
    parts.push(h("div", { class: "row" },
      h("button", { class: "btn", onclick: () => act({ type: "FINISH_SCENE" }) }, "Done here"),
      h("button", { class: "btn ghost", onclick: () => act({ type: "LEAVE_SCENE" }) }, "Leave (nothing lost)")));
  }
  if (s.dialogue) parts.push(dialogueView());
  const ex = s.explore?.cs;
  if (ex && !s.dialogue && ex.pendingDialogues.length) {
    parts.push(h("div", { class: "panel" }, h("h3", {}, "Someone wants a word"),
      ex.pendingDialogues.map((d) => h("div", { class: "row" }, h("strong", {}, charName(pack().dialogues.get(d).with)),
        h("button", { class: "btn small", onclick: () => act({ type: "OPEN_DIALOGUE", dialogueId: d, scope: "explore" }) }, "Talk"),
        h("button", { class: "btn small ghost", onclick: () => act({ type: "SKIP_DIALOGUE", dialogueId: d, scope: "explore" }) }, "Just give me the gist")))));
  }
  if (ex && ex.pendingPuzzles.length) parts.push(puzzlesView());
  if (!parts.length) parts.push(h("p", { class: "muted" }, "Nothing open. Go to the ", h("a", { href: "#map" }, "Map"), ", walk somewhere, stop safely, and open a place or an anomaly."));
  parts.push(logPanel());
  return h("section", { class: "scene" }, parts);
}

// The scene behind a conversation, so the creatures stay on screen while you talk.
let backdrop: { encounterId: string; image: string | null; veilImage: string | null; placements: Placement[]; scope: string } | null = null;
let lastSpoken = "";
const resolvePlacement = (p: Placement): Placement => (p.video ? { ...p, video: assetUrl(p.video) ?? undefined } : p);

function tapCreature(en: Json, p: Placement) {
  const dlg = (en.onComplete ?? []).find((e: Json) => e.startDialogue)?.startDialogue;
  const d = dlg ? pack().dialogues.get(dlg) : null;
  if (p.character && d && (d.with === p.character || d.nodes.some((n: Json) => pack().lines.get(n.line)?.speaker === p.character))) {
    const r = act({ type: "FINISH_SCENE" });
    if (r.ok && game.state.explore?.cs.pendingDialogues.includes(dlg)) act({ type: "OPEN_DIALOGUE", dialogueId: dlg, scope: "explore" });
    return;
  }
  notice = p.character ? `${charName(p.character)} pretends not to notice you.` : `${p.label ?? "It"} drifts out of reach. (This one doesn't talk.)`;
  render();
}

function spectaclesBar(veil: boolean, lens: LensId, hidden: number) {
  const sel = h("select", { "aria-label": "Lens" }, (Object.keys(LENS_INFO) as LensId[]).map((l) => h("option", { value: l, selected: l === lens }, LENS_INFO[l].name))) as HTMLSelectElement;
  sel.addEventListener("change", () => act({ type: "LENS", lensId: sel.value as LensId }));
  return h("div", { class: "row wrap spectacles-bar" },
    h("button", { class: `btn small ${veil ? "" : "ghost"}`, "aria-pressed": veil, onclick: () => act({ type: "VEIL", on: !veil }) }, veil ? "Lift the Spectacles" : "Lower the Spectacles"),
    h("label", { class: "row" }, "Lens ", sel),
    hidden ? h("span", { class: "muted small" }, `${hidden} detail${hidden > 1 ? "s" : ""} here can't be seen with what you're wearing.`) : null);
}

let opticsPick = "en.001";
let compareMethod: CompareMethod = "wipe";
let comparePick = "en.003";

// Photos the player loads to try the Veil on. They stay in this tab only; nothing is uploaded anywhere.
const ownPhotos: { image: string | null; veilImage: string | null } = { image: null, veilImage: null };
function photoInput(label: string, key: "image" | "veilImage") {
  const inp = h("input", { type: "file", accept: "image/*", "aria-label": label }) as HTMLInputElement;
  inp.addEventListener("change", () => {
    const f = inp.files?.[0];
    if (!f) return;
    if (ownPhotos[key]) URL.revokeObjectURL(ownPhotos[key]!);
    ownPhotos[key] = URL.createObjectURL(f);
    opticsPick = "own"; comparePick = "own";
    render();
  });
  return h("label", { class: "row wrap" }, h("span", { class: "lbl" }, label), inp);
}

function pictures(): { id: string; image: string | null; veilImage: string | null; after: string | null }[] {
  const out: { id: string; image: string | null; veilImage: string | null; after: string | null }[] = [];
  if (ownPhotos.image) out.push({ id: "own", image: ownPhotos.image, veilImage: ownPhotos.veilImage, after: null });
  for (const en of pack().encounters.values()) {
    const pr = en.presentation;
    if (!pr?.image) continue;
    out.push({ id: en.id, image: assetUrl(pr.image), veilImage: assetUrl(pr.veilImage), after: assetUrl(pr.imageAfter) });
  }
  return out;
}

function viewOptics() {
  const s = game.state;
  const veil = s.veil?.state === "VEIL", lens = (s.veil?.lensId ?? "observer") as LensId;
  const pics = pictures();
  const pic = pics.find((p) => p.id === opticsPick) ?? pics[0];
  const { el } = opticsStage({ image: pic?.image ?? null, veilImage: pic?.veilImage ?? null, veil, lens, label: "photo, simulated, not live AR", extraClass: "lab-stage" });
  const live = () => document.querySelectorAll<HTMLElement>(".stage, .compare2").forEach((n) => n.setAttribute("style", opticsStyle()));
  const replay = () => {
    if (!veil) { notice = "Lower the Spectacles first, then replay."; render(); return; }
    playTransition(document.querySelector(".stage"), "in");
  };
  const picSel = h("select", { "aria-label": "Test picture" }, pics.map((p) => h("option", { value: p.id, selected: p.id === pic?.id }, `${p.id === "own" ? "Your photo" : encTitle(p.id)}${p.veilImage ? "" : " (no painted dark version)"}`))) as HTMLSelectElement;
  picSel.addEventListener("change", () => { opticsPick = picSel.value; render(); });
  const safe = s.location.stationary === true && s.location.safe === true;

  const cpics = pics.filter((p) => p.veilImage || p.after);
  const cp = cpics.find((p) => p.id === comparePick) ?? cpics[0];
  const cSel = h("select", { "aria-label": "Comparison picture" }, cpics.map((p) => h("option", { value: p.id, selected: p.id === cp?.id }, p.id === "own" ? "Your photo" : encTitle(p.id)))) as HTMLSelectElement;
  cSel.addEventListener("change", () => { comparePick = cSel.value; render(); });
  const filterOnly = optics.dark === "filter" || !(cp?.after ?? cp?.veilImage);
  const darkUrl = filterOnly ? cp?.image ?? null : cp?.after ?? cp?.veilImage ?? null;

  return h("section", { class: "optics" },
    h("h2", {}, "Penumbral Spectacles"),
    h("p", { class: "muted" }, "Everything here is a photo with filters and overlays. It is not live AR or a camera feed. Real AR comes with the Android build."),
    h("div", { class: "map-layout" },
      h("div", {},
        el,
        h("div", { class: "row wrap" },
          h("button", { class: `btn ${veil ? "" : "ghost"}`, "aria-pressed": veil, onclick: () => act({ type: "VEIL", on: !veil }) }, veil ? "Lift the Spectacles" : "Lower the Spectacles"),
          safe ? null : h("button", { class: "btn small ghost", onclick: () => { act({ type: "SAFETY", key: "stationary", value: true }); act({ type: "SAFETY", key: "safe", value: true }); } }, "I've stopped somewhere safe"),
          h("label", { class: "row" }, "Picture ", picSel)),
        safe ? null : h("p", { class: "muted small" }, "Lowering the Spectacles needs a safe stop, the same as in a walk. Walking or moving lifts them automatically."),
        h("details", { class: "tool", open: ownPhotos.image ? true : undefined }, h("summary", {}, "Try your own photos"),
          h("p", { class: "muted small" }, "Load an ordinary photo and, if you have one, its Veil version taken from the same spot. They stay in this browser tab and are never uploaded."),
          photoInput("Ordinary photo", "image"), photoInput("Veil version", "veilImage")),
        h("h3", {}, "Lenses"),
        lensPicker(lens, (l) => { if (l !== lens) act({ type: "LENS", lensId: l }); }),
        h("p", { class: "muted small" }, LENS_INFO[lens].look),
        h("p", { class: "muted small" }, "Try it in a scene: Lamplighter's Plaza hides one detail for the Cipher lens and one for the Victorian lens. The wisp anomaly has one only the Veil shows.")),
      opticsControls(live, () => render(), replay)),
    h("h2", {}, "Environmental transformations"),
    h("p", { class: "muted" }, "Compare ways of turning an ordinary photo into its darker counterpart."),
    h("div", { class: "row wrap" }, COMPARE_METHODS.map(([k, label]) => h("button", { class: `seg ${compareMethod === k ? "on" : ""}`, "aria-pressed": compareMethod === k, onclick: () => { compareMethod = k; render(); } }, label))),
    h("div", { class: "row wrap" }, h("label", { class: "row" }, "Picture ", cSel), h("span", { class: "muted small" }, filterOnly ? "Dark version: filters only" : "Dark version: painted image (switch in Dark version above)")),
    cp ? compareWidget(cp.image, darkUrl, compareMethod, filterOnly) : h("p", {}, "No pictures."),
    logPanel(),
  );
}

function regardMeter(v: number) {
  return h("span", { class: "regard", role: "img", "aria-label": `Regard ${v >= 0 ? "+" : ""}${v} of 3` },
    [-3, -2, -1, 0, 1, 2, 3].map((n) => h("i", { class: `${n === 0 ? "zero" : ""} ${(n > 0 && v >= n) || (n < 0 && v <= n) ? (n > 0 ? "pos" : "neg") : ""}` })));
}

function dialogueView() {
  const { stage, body } = dialogueParts();
  return h("div", { class: "panel dialogue" }, stage, body);
}

function dialogueParts(extraClass = "scene-stage dlg-stage"): { stage: HTMLElement | null; body: Child[] } {
  const s = game.state, dl = s.dialogue!;
  const c2 = ctx();
  const c = activeCase(c2, dl.scope ?? "case")!;
  const d = c.def.dialogues.get(dl.dialogueId);
  const node = d.nodes.find((n: Json) => n.id === dl.nodeId);
  const choices = visibleChoices(c2, c.def, c.cs, d.id, node);
  const ln = c.def.lines.get(node.line);
  const who = ln?.speaker ?? d.with;
  const rel = (c.cs.relationships[d.with] ?? 0) + (s.world.relationships[d.with] ?? 0);
  const talks = s.explore?.completions ? Object.entries(s.explore.completions).filter(([id]) => c.def.encounters.get(id)?.onComplete?.some((e: Json) => e.startDialogue === d.id)).reduce((a, [, n]) => a + n, 0) : 0;
  const mood = reaction && reaction.character === d.with ? (reaction.delta > 0 ? "pleased" : "cross") : rel >= 2 ? "fond" : rel <= -2 ? "wary" : "neutral";
  const earlier = dl.history.slice(0, -1).map((nid) => d.nodes.find((n: Json) => n.id === nid)).filter(Boolean);
  const lineMood = (ln?.mood as Mood | undefined) ?? "neutral";
  const speakerMood: Mood = reaction && reaction.character === who ? (reaction.delta > 0 ? "delighted" : "cross") : lineMood;
  const key = `${dl.dialogueId}/${dl.nodeId}`;
  let stageEl: HTMLElement | null = null;
  if (backdrop && backdrop.placements.some((p) => p.character === d.with)) {
    const veil = s.veil?.state === "VEIL", lens = (s.veil?.lensId ?? "observer") as LensId;
    const { el, img } = opticsStage({ image: backdrop.image, veilImage: backdrop.veilImage, veil, lens, label: "photo, simulated", extraClass });
    const moods: Record<string, Mood> = {};
    for (const p of backdrop.placements) if (p.character) moods[p.character] = p.character === who ? speakerMood : p.character === d.with ? (rel >= 2 ? "fond" : rel <= -2 ? "wary" : "neutral") : "neutral";
    if (img) creatureLayer(el, img, backdrop.placements.map(resolvePlacement), { speaker: who, moods, names: charName, onTap: () => {} });
    const sp = backdrop.placements.find((p) => p.character === who);
    el.append(h("div", { class: `bubble ${sp ? (sp.x > 0.5 ? "left" : "right") : "narrator"}`, style: sp ? `--bx:${Math.round(sp.x * 100)}%;--by:${Math.round((sp.y - sp.h / 2) * 100)}%` : "" },
      h("strong", {}, charName(who)), h("span", {}, text(ln?.text))));
    stageEl = el;
    if (optics.sound && key !== lastSpoken) murmur(sp?.puppet ?? "gargoyle", text(ln?.text));
  }
  lastSpoken = key;
  return { stage: stageEl, body: [
    h("div", { class: "dlg-head" },
      h("div", { class: `portrait mood-${mood}`, "aria-hidden": "true" }, charName(who).replace(/^The /, "").slice(0, 1)),
      h("div", {},
        h("div", { class: "speaker" }, charName(who)),
        h("div", { class: "row small" }, "Regard ", regardMeter(rel), h("span", { class: "muted" }, ` ${mood}`)),
        talks > 1 ? h("div", { class: "muted small" }, `Remembers you: you've met ${talks} times.`) : h("div", { class: "muted small" }, "First meeting."))),
    earlier.length ? h("details", { class: "transcript" }, h("summary", {}, `Earlier in this conversation (${earlier.length})`),
      h("ul", {}, earlier.map((n: Json) => h("li", {}, text(c.def.lines.get(n.line)?.text))))) : null,
    reaction && reaction.character === d.with ? h("p", { class: `reaction ${reaction.delta > 0 ? "up" : "down"}` }, `${charName(d.with)} ${reaction.delta > 0 ? "warms to you." : "cools noticeably."}`) : null,
    stageEl ? null : h("p", { class: "said" }, text(ln?.text)),
    choices.length
      ? h("ol", { class: "choices" }, choices.map((ch) => h("li", {}, h("button", { class: "choice", onclick: () => act({ type: "CHOOSE", choice: ch.id }) }, ch.choice.text,
          ch.choice.when ? h("span", { class: "tag ready" }, "Remembered") : null))))
      : h("button", { class: "btn", onclick: () => act({ type: "CONTINUE" }) }, node.end ? "End conversation" : "Continue"),
    h("button", { class: "btn ghost small", onclick: () => act({ type: "LEAVE_DIALOGUE" }) }, "Step away (resume later)")] };
}

const orderDraft: Record<string, number[]> = {};
function cipherWheel(prompt: string) {
  const words = (prompt.match(/\b[A-Z]{3,}\b/g) ?? []).join(" ");
  const input = h("input", { type: "text", value: words, "aria-label": "Cipher text" }) as HTMLInputElement;
  const out = h("output", { class: "decoded" });
  const shift = h("input", { type: "range", min: 0, max: 25, value: 0, "aria-label": "Shift back by" }) as HTMLInputElement;
  const lbl = h("span", {}, "0");
  const upd = () => {
    const k = Number(shift.value); lbl.textContent = String(k);
    out.textContent = input.value.toUpperCase().replace(/[A-Z]/g, (ch) => String.fromCharCode(((ch.charCodeAt(0) - 65 - k + 26) % 26) + 65));
  };
  shift.addEventListener("input", upd); input.addEventListener("input", upd); upd();
  return h("details", { class: "tool" }, h("summary", {}, "Cipher wheel (a helper, not the answer box)"),
    h("div", { class: "row" }, input), h("label", { class: "row" }, "Shift back ", shift, lbl), h("div", { class: "row" }, "Reads: ", out));
}

function puzzlesView() {
  const cs = game.state.explore!.cs;
  return h("div", { class: "panel" }, h("h3", {}, "Puzzles waiting"),
    cs.pendingPuzzles.map((pid) => {
      const p = pack().puzzles.get(pid);
      const level = cs.hintLevel[pid] ?? 0;
      const input = h("input", { type: "text", "aria-label": "Answer", placeholder: "Your answer" }) as HTMLInputElement;
      const submit = (ans: string) => act({ type: "PUZZLE", puzzleId: pid, answer: ans, scope: "explore" });
      return h("div", { class: "puzzle" },
        h("p", {}, text(p.prompt)),
        p.type === "choice" && Array.isArray(p.options)
          ? h("div", { class: "row wrap" }, p.options.map((o: string, i: number) => h("button", { class: "btn small ghost", onclick: () => submit(String(i)) }, o)))
          : p.type === "order" && Array.isArray(p.options)
          ? (() => {
              const ord = (orderDraft[pid] ??= p.options.map((_o: string, i: number) => i));
              const move = (i: number, d: number) => { const j = i + d; if (j < 0 || j >= ord.length) return; [ord[i], ord[j]] = [ord[j], ord[i]]; render(); };
              return h("div", {}, h("ol", { class: "order" }, ord.map((oi, i) => h("li", {}, h("span", {}, p.options[oi]),
                  h("button", { class: "btn small ghost", "aria-label": `Move ${p.options[oi]} up`, disabled: i === 0, onclick: () => move(i, -1) }, "↑"),
                  h("button", { class: "btn small ghost", "aria-label": `Move ${p.options[oi]} down`, disabled: i === ord.length - 1, onclick: () => move(i, 1) }, "↓")))),
                h("button", { class: "btn small", onclick: () => submit(ord.join(",")) }, "This order"));
            })()
          : h("form", { class: "row", onsubmit: (e: Event) => { e.preventDefault(); submit(input.value); } },
              p.type === "number" ? (input.setAttribute("inputmode", "numeric"), input) : input, h("button", { class: "btn small", type: "submit" }, "Answer")),
        p.type === "cipher" ? cipherWheel(text(p.prompt)) : null,
        level ? h("ul", { class: "hints" }, (p.hints ?? []).slice(0, level).map((x: string) => h("li", {}, x))) : null,
        h("div", { class: "row" },
          level < (p.hints?.length ?? 0) ? h("button", { class: "btn small ghost", onclick: () => act({ type: "HINT", puzzleId: pid, scope: "explore" }) }, "Hint") : null,
          h("button", { class: "btn small ghost", onclick: () => act({ type: "SKIP_PUZZLE", puzzleId: pid, scope: "explore" }) }, "Show me the answer"),
          cs.puzzleAttempts[pid] ? h("span", { class: "muted small" }, `${cs.puzzleAttempts[pid]} tries, no penalty`) : null));
    }));
}

const flipped = new Set<string>();
const openedKey = () => `um-sandbox-opened-${slot}`;
function openedLetters(): string[] { try { return JSON.parse(store.get(openedKey()) ?? "[]"); } catch { return []; } }

function viewJournal() {
  const cs = game.state.explore!.cs, p = pack();
  const sec = (title: string, items: Child[], empty: string) => h("div", { class: "panel" }, h("h3", {}, title), items.length ? h("ul", { class: "jlist" }, items) : h("p", { class: "muted" }, empty));
  return h("section", {},
    h("h2", {}, "Field journal"),
    h("div", { class: "panel" }, h("h3", {}, "Objects and evidence"),
      cs.evidence.length ? h("div", { class: "objects" }, cs.evidence.map((f) => {
        const e = p.evidence.get(f.id);
        const card = h("div", { class: `object ${flipped.has(f.id) ? "flipped" : ""}` },
          h("div", { class: "face front" }, h("div", { class: "glyph", "aria-hidden": "true" }, e.name.slice(0, 1)), h("strong", {}, e.name), h("p", { class: "small" }, text(e.description))),
          h("div", { class: "face back" }, h("strong", {}, "On closer inspection"), h("p", { class: "small" }, e.examine ? text(e.examine) : "Nothing more to see. (Placeholder.)")));
        return h("div", { class: "object-wrap" }, card,
          h("button", { class: "btn small ghost", "aria-pressed": flipped.has(f.id), onclick: () => { flipped.has(f.id) ? flipped.delete(f.id) : flipped.add(f.id); render(); } }, flipped.has(f.id) ? "Turn back" : "Examine"));
      })) : h("p", { class: "muted" }, "Nothing collected yet.")),
    h("div", { class: "panel" }, h("h3", {}, "Letters"),
      cs.letters.length ? h("div", { class: "letters" }, cs.letters.map((f) => {
        const l = p.letters.get(f.id);
        const open = openedLetters().includes(f.id);
        return open
          ? h("div", { class: "letter open" }, h("strong", {}, l.subject ?? "Letter"), h("pre", { class: "letter" }, text(l.body)))
          : h("button", { class: "envelope", onclick: () => { store.set(openedKey(), JSON.stringify([...openedLetters(), f.id])); render(); } },
              h("span", { class: "seal", "aria-hidden": "true" }, "✶"), h("span", {}, l.subject ?? "Letter"), h("span", { class: "muted small" }, "Break the seal"));
      })) : h("p", { class: "muted" }, "No letters yet.")),
    sec("Claims (what someone said, not proven)", cs.claims.map((c) => h("li", {}, `${charName(c.by)}: `, text(p.statements.get(c.statement)?.text))), "No claims recorded."),
    sec("Anomalies (unexplained)", cs.anomalies.map((a) => h("li", {}, text(p.statements.get(a)?.text))), "No anomalies noted."),
    sec("Encounters", Object.entries(game.state.explore!.completions).map(([id, n]) => h("li", {}, `${encTitle(id)} × ${n}`)), "None yet."),
    sec("Acquaintances", Object.entries(cs.relationships).map(([ch, v]) => h("li", {}, `${charName(ch)}: regard ${v >= 0 ? "+" : ""}${v}`)), "Nobody remembers you yet."),
    sec("Puzzles solved", cs.puzzlesSolved.map((x) => h("li", {}, `${x}${cs.autoResolved.includes(x) ? " (answer shown)" : ""}`)), "None yet."),
  );
}

function viewLedger() {
  const s = game.state;
  const c2 = ctx();
  return h("section", {},
    h("h2", {}, "Ledger"),
    h("div", { class: "panel" },
      h("p", { class: "tag planned" }, "Simulated distance. It never counts as real walking."),
      h("table", { class: "kv" },
        h("tr", {}, h("th", {}, "Credited, all time"), h("td", {}, `${m(s.expedition.creditedLifetimeMm)} (${miles(s.expedition.creditedLifetimeMm)})`)),
        h("tr", {}, h("th", {}, "Today (virtual clock)"), h("td", {}, m(todayOf(c2)))),
        h("tr", {}, h("th", {}, "Sovereigns (fictional)"), h("td", {}, String(s.ledger.sovereigns))),
        h("tr", {}, h("th", {}, "Distance award so far"), h("td", {}, `${s.ledger.distanceAwardEntitlement} (100 per mile, rounded down on the total)`)),
        h("tr", {}, h("th", {}, "First-time rewards"), h("td", {}, String(s.ledger.rewardIds.length))),
        h("tr", {}, h("th", {}, "Virtual time"), h("td", {}, `${new Date(s.clock.now).toLocaleString(undefined, { timeZone: s.clock.zone })} (${s.clock.zone})`)))),
    commitmentPanel(), leaguePanel(), logPanel());
}
const todayOf = (c: Ctx) => todayMm(c.s);

function commitmentPanel() {
  const s = game.state, c = s.commitment, week = weekMm(s);
  const input = h("input", { type: "number", min: 500, max: 100000, step: 100, value: c?.weeklyM ?? 5000, "aria-label": "Metres per week", class: "num-in" }) as HTMLInputElement;
  const pct = c ? Math.min(100, Math.round((week / (c.weeklyM * 1000)) * 100)) : 0;
  return h("div", { class: "panel" }, h("h3", {}, "Your weekly commitment"),
    h("p", { class: "muted small" }, "You choose the figure. Keep it and you earn a bonus once a week. Miss it and nothing happens. Rest days never count against you."),
    c ? h("div", {}, h("div", { class: "bar", role: "progressbar", "aria-valuenow": pct, "aria-valuemin": 0, "aria-valuemax": 100 }, h("span", { style: `width:${pct}%` })),
        h("p", {}, `${m(week)} of ${c.weeklyM.toLocaleString()} m this week (week of ${weekKey(ctx())}). ${c.paidWeeks.includes(weekKey(ctx())) ? "Kept. Bonus paid." : ""}`)) : null,
    h("form", { class: "row", onsubmit: (e: Event) => { e.preventDefault(); act({ type: "COMMITMENT", weeklyM: Math.round(Number(input.value)) }); } },
      input, h("span", {}, "m per week"), h("button", { class: "btn small", type: "submit" }, c ? "Change" : "Commit"),
      c ? h("button", { class: "btn small ghost", type: "button", onclick: () => act({ type: "COMMITMENT", weeklyM: null }) }, "Clear") : null));
}

const PART_LABEL: Record<ScorePart, string> = { walk: "Walking", invest: "Investigation", puzzles: "Puzzles", supernatural: "Supernatural" };
function partBars(parts: Record<ScorePart, number>, c2: Ctx) {
  const w = leagueCfg(c2).weights;
  return h("div", { class: "parts", "aria-hidden": "true" }, SCORE_PARTS.map((k) => h("span", { class: `part p-${k}`, style: `flex:${w[k]}`, title: `${PART_LABEL[k]} ${Math.round(parts[k] * 100)}%` }, h("i", { style: `width:${Math.round(parts[k] * 100)}%` }))));
}
function leaguePanel() {
  const s = game.state, on = s.league?.on === true, c2 = ctx(), cfg = leagueCfg(c2);
  const mine = myParts(c2);
  const rows = [{ id: "you", name: `${profile.address} ${profile.name} (you)`, parts: mine, r: null as Json | null },
    ...rivals(c2).map((r) => ({ id: r.id, name: r.name, parts: rivalParts(c2, r), r }))].map((x) => ({ ...x, score: scoreOf(c2, x.parts) })).sort((a, b) => b.score - a.score);
  const t = s.weekTally;
  return h("div", { class: "panel" }, h("h3", {}, "Rival league (fictional)"),
    h("p", { class: "muted small" }, `Weekly score out of 100: walking ${cfg.weights.walk}, investigation ${cfg.weights.invest}, puzzles ${cfg.weights.puzzles}, supernatural finds ${cfg.weights.supernatural}. Walking only counts up to your own weekly goal (${m(walkGoalMm(c2))}), so extra distance never helps and rest days cost nothing. Opt-in; it never changes what you can play. Resets every Monday.`),
    h("button", { class: `btn small ${on ? "ghost" : ""}`, onclick: () => act({ type: "LEAGUE", on: !on }) }, on ? "Leave the league" : "Join the league"),
    on ? h("div", { class: "legend small" }, SCORE_PARTS.map((k) => h("span", { class: `key p-${k}` }, PART_LABEL[k]))) : null,
    on ? h("ol", { class: "league" }, rows.map((x) => h("li", { class: x.id === "you" ? "you" : "" },
      h("div", { class: "league-row" }, h("span", {}, x.name), h("strong", {}, (x.score / 10).toFixed(1))),
      partBars(x.parts, c2),
      x.r ? h("div", { class: "muted small" }, `${x.r.title ?? ""}. ${x.r.approach ?? ""}${x.r.specialty ? ` Specialty: ${PART_LABEL[x.r.specialty as ScorePart]?.toLowerCase()}.` : ""}`)
        : h("div", { class: "muted small" }, `This week: ${m(weekMm(s))} walked, ${t?.week === weekKey(c2) ? t.invest : 0} investigative finds, ${t?.week === weekKey(c2) ? t.puzzles : 0} puzzles, ${t?.week === weekKey(c2) ? t.supernatural : 0} supernatural.`)))) : null,
    on && s.league!.letters.length ? h("div", {}, h("h3", {}, "Correspondence"),
      h("ul", { class: "jlist" }, s.league!.letters.slice().reverse().map((l) => {
        const r = rivals(c2).find((x) => x.id === l.rival);
        const list = l.kind === "specialty" ? r?.specialtyQuips : r?.quips;
        return h("li", {}, h("strong", {}, r?.name ?? l.rival), h("span", { class: "muted small" }, ` · week of ${l.week}${l.kind === "specialty" ? " · on their specialty" : ""}`), h("div", { class: "letter-quip" }, list?.[l.quip] ?? ""));
      }))) : null);
}

function bar(label: string, v: number, max: number, cls: string) {
  const pct = max ? Math.round((v / max) * 100) : 0;
  return h("div", { class: "row" }, h("span", { class: "lbl" }, label), h("div", { class: `bar ${cls}`, role: "progressbar", "aria-label": label, "aria-valuenow": v, "aria-valuemin": 0, "aria-valuemax": max }, h("span", { style: `width:${pct}%` })), h("span", { class: "small" }, `${v}/${max}`));
}

let practicePick = "cr.001";
function creatureTell(id: string, i: number): string { return String(creatures(ctx()).find((x) => x.id === id)?.tells?.[i] ?? ""); }
function offeringName(id: string): string { return String(offerings(ctx()).find((x) => x.id === id)?.name ?? id); }

function fightStage(creatureId: string, cls: string, veil: boolean, tag: string) {
  const pic = assetUrl("assets/img/0006.webp");
  return h("div", { class: `fight-stage ${cls}` },
    pic ? h("img", { src: pic, alt: "", class: "layer" }) : null,
    h("div", { class: `creature cr-${creatureId.slice(3)} ${veil ? "veil" : ""}`, "aria-hidden": "true" }, h("i"), h("i")),
    h("div", { class: "fx-layer", "aria-hidden": "true" }),
    h("span", { class: "stage-tag" }, tag));
}
function viewKit() {
  const s = game.state, c2 = ctx(), gear = owned(c2), f = s.fight, tn = tuning(c2);
  const lastCompass = [...log].find((x) => x.kind === "COMPASS_READING");
  const safe = s.location.stationary === true && s.location.safe === true;
  const parts: Child[] = [h("h2", {}, "Field kit")];
  if (!safe && !f) parts.push(h("div", { class: "row" }, h("button", { class: "btn small ghost", onclick: () => { act({ type: "SAFETY", key: "stationary", value: true }); act({ type: "SAFETY", key: "safe", value: true }); } }, "I've stopped somewhere safe"), h("span", { class: "muted small" }, "Shopping and confrontations need you stopped.")));
  if (f) {
    const cr = creatures(c2).find((x) => x.id === f.creatureId)!;
    const veil = s.veil?.state === "VEIL";
    const threshold = Math.ceil((f.maxIntegrity * tn.banishAtPct) / 100);
    const tells: string[] = Array.isArray(cr.tells) ? cr.tells : [];
    const noticed = tells.slice(0, f.tells ?? 0);
    const sg = sigils(c2), riteLen = Array.isArray(cr.rite?.order) ? cr.rite.order.length : 0;
    parts.push(h("div", { class: "panel fight" },
      fightStage(f.creatureId, fightFx.join(" "), veil, "2D stand-in over a photo. Not AR."),
      h("h3", {}, cr.name), h("p", { class: "muted small" }, cr.description ?? ""),
      bar("Its integrity", f.integrity, f.maxIntegrity, "foe"),
      bar("Your resolve", f.resolve, f.maxResolve, "you"),
      h("p", { class: "small" }, `Turn ${f.turn + 1}. Weakness: ${f.identified ? spellName(cr.weakness) : "unknown (identify it through the Veil or with the codex)"}. Banish once integrity is ${threshold} or less.`,
        f.wardReady ? " Watch ready." : "", f.lanternLit ? " Lantern lit." : "", gear.includes("it.disruptor") ? ` Disruptor charges: ${f.disruptorCharges}.` : ""),
      h("div", { class: "row wrap" },
        h("button", { class: "btn", onclick: () => act({ type: "CONFRONT", move: { kind: "strike" } }) }, "Strike"),
        h("button", { class: "btn ghost", onclick: () => act({ type: "CONFRONT", move: { kind: "defend" } }) }, "Defend"),
        h("button", { class: "btn ghost", onclick: () => act({ type: "CONFRONT", move: { kind: "identify" } }) }, "Identify weakness"),
        h("button", { class: "btn ghost", onclick: () => act({ type: "VEIL", on: !veil }) }, veil ? "Lift Spectacles" : "Lower Spectacles"),
        h("button", { class: `btn ${f.integrity <= threshold ? "" : "ghost"}`, onclick: () => act({ type: "CONFRONT", move: { kind: "banish" } }) }, "Banish"),
        h("button", { class: "btn ghost", onclick: () => act({ type: "CONFRONT", move: { kind: "retreat" } }) }, "Retreat (free)")),
      h("div", { class: "fight-notes" },
        h("div", { class: "row" }, h("strong", {}, "What you've noticed"),
          h("button", { class: "btn small ghost", disabled: noticed.length >= tells.length, onclick: () => act({ type: "CONFRONT", move: { kind: "observe" } }) }, noticed.length >= tells.length ? "Nothing more to see" : "Observe (takes a turn)")),
        noticed.length ? h("ul", { class: "tells" }, noticed.map((x) => h("li", {}, x))) : h("p", { class: "muted small" }, "Watch it before you act. What it does gives away how to end this, by force or otherwise.")),
      riteLen ? h("div", { class: "rite" },
        h("div", { class: "row" }, h("strong", {}, "Banishing rite"), h("span", { class: "muted small" }, `${riteLen} sigils, in order. Works at any strength.`)),
        h("div", { class: "row wrap" }, sg.map((g) => h("button", { class: "sigil", "aria-label": `Sigil: ${g.name}`, disabled: riteDraft.length >= riteLen, onclick: () => { riteDraft.push(g.id); render(); } }, h("span", { class: "glyph" }, g.glyph), h("span", { class: "small" }, g.name)))),
        h("div", { class: "row wrap" },
          h("span", { class: "rite-draft", "aria-live": "polite" }, riteDraft.length ? riteDraft.map((x) => sg.find((g) => g.id === x)?.glyph ?? "?").join("  ") : "No sigils yet"),
          h("button", { class: "btn small", disabled: riteDraft.length !== riteLen, onclick: () => { const order = riteDraft; riteDraft = []; act({ type: "CONFRONT", move: { kind: "rite", order } }); } }, "Perform the rite"),
          h("button", { class: "btn small ghost", disabled: !riteDraft.length, onclick: () => { riteDraft = []; render(); } }, "Clear"))) : null,
      h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Soothe"), offerings(c2).map((o) => h("button", { class: "btn small ghost", onclick: () => act({ type: "CONFRONT", move: { kind: "soothe", offer: o.id } }) }, o.name))),
      h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Spells"), spells(c2).map((sp) => h("button", { class: "btn small ghost", onclick: () => act({ type: "CONFRONT", move: { kind: "cast", spell: sp.id } }) }, sp.name))),
      h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Equipment"), ["it.lantern", "it.disruptor", "it.codex"].filter((i) => gear.includes(i)).map((i) => h("button", { class: "btn small ghost", onclick: () => act({ type: "CONFRONT", move: { kind: "item", item: i } }) }, itemName(i))),
        ["it.lantern", "it.disruptor", "it.codex"].some((i) => gear.includes(i)) ? null : h("span", { class: "muted small" }, "None that helps here yet."))));
  } else if (fightAftermath) {
    const a = fightAftermath, name = creatureName(a.creatureId);
    parts.push(h("div", { class: "panel fight" },
      fightStage(a.creatureId, a.outcome === "pacified" ? "fx-calm" : a.via === "rite" ? "fx-rite" : "fx-banish", false, "2D stand-in over a photo. Not AR."),
      h("h3", {}, a.outcome === "pacified" ? `${name}, befriended` : `${name}, banished`),
      h("p", {}, a.outcome === "pacified" ? "No one had offered it that in a very long time." : a.via === "rite" ? "The sigils hold. Whatever it was, it has gone somewhere else to be it." : "It thins to nothing with a sound like a page turning."),
      h("button", { class: "btn", onclick: () => { fightAftermath = null; render(); } }, "Carry on")));
  } else {
    const sel = h("select", { "aria-label": "Creature" }, creatures(c2).map((x) => h("option", { value: x.id, selected: x.id === practicePick }, `${x.name}${(s.bestiary ?? []).includes(x.id) ? " (banished before)" : ""}`))) as HTMLSelectElement;
    sel.addEventListener("change", () => { practicePick = sel.value; });
    parts.push(h("div", { class: "panel" }, h("h3", {}, "Practice confrontation"),
      h("p", { class: "muted small" }, "Always optional. Turn-based, so there's no hurry. Retreating, running out of resolve or walking away never costs anything."),
      h("div", { class: "row wrap" }, sel, h("button", { class: "btn", onclick: () => act({ type: "CONFRONT_START", creatureId: sel.value }) }, "Begin"),
        h("button", { class: "btn small ghost", onclick: () => act({ type: "DEV_CREATURE", creatureId: sel.value }) }, "Dev: summon"))));
  }
  parts.push(h("div", { class: "map-layout" },
    h("div", { class: "panel" }, h("h3", {}, "Equipment and shop"),
      h("p", { class: "muted small" }, `You have ${s.ledger.sovereigns} sovereigns. They're fictional and only come from walking and play.`),
      h("ul", { class: "shop" }, items(c2).map((it) => h("li", {},
        h("div", {}, h("strong", {}, it.name), h("div", { class: "muted small" }, it.description)),
        gear.includes(it.id) ? (it.id === "it.compass" ? h("button", { class: "btn small", onclick: () => act({ type: "COMPASS" }) }, "Read") : h("span", { class: "tag ready" }, "Owned"))
          : h("button", { class: "btn small", disabled: s.ledger.sovereigns < it.price, onclick: () => act({ type: "BUY", itemId: it.id }) }, `Buy · ${it.price}`)))),
      lastCompass ? h("p", { class: "notice" }, lastCompass.text) : null,
      h("button", { class: "btn small ghost", onclick: () => act({ type: "DEV_GRANT", itemId: "all" }) }, "Dev: unlock everything")),
    h("div", { class: "panel" }, h("h3", {}, "Combat balance (developer)"),
      h("p", { class: "muted small" }, "Changes go through the rules engine, so they replay exactly. Using them marks this save as a developer save."),
      (Object.keys(DEFAULT_TUNING) as (keyof CombatTuning)[]).map((k) => {
        const [lo, hi] = TUNING_LIMITS[k];
        const inp = h("input", { type: "number", min: lo, max: hi, value: tn[k], "aria-label": k, class: "num-in" }) as HTMLInputElement;
        inp.addEventListener("change", () => act({ type: "DEV_TUNE", key: k, value: Math.round(Number(inp.value)) }));
        return h("label", { class: "row" }, h("span", { class: "lbl" }, TUNE_LABEL[k]), inp);
      }),
      h("button", { class: "btn small ghost", onclick: () => act({ type: "DEV_TUNE", key: "reset", value: null }) }, "Reset balance"),
      h("h3", {}, "Bestiary"), (s.bestiary ?? []).length ? h("ul", {}, (s.bestiary ?? []).map((b) => h("li", {}, creatureName(b), (s.befriended ?? []).includes(b) ? h("span", { class: "tag ready" }, "befriended") : null))) : h("p", { class: "muted small" }, "Nothing banished yet."))));
  parts.push(creatureLab());
  parts.push(logPanel());
  return h("section", {}, parts);
}

// Try a creature clip over a photo. The clip stays in this tab; nothing is uploaded.
const clipLab = { url: null as string | null, key: { similarity: 0.42, smooth: 0.08 }, x: 50, size: 60 };
function creatureLab() {
  const inp = h("input", { type: "file", accept: "video/*", "aria-label": "Creature clip" }) as HTMLInputElement;
  inp.addEventListener("change", () => {
    const f = inp.files?.[0];
    if (!f) return;
    if (clipLab.url) URL.revokeObjectURL(clipLab.url);
    clipLab.url = URL.createObjectURL(f);
    render();
  });
  const src = clipLab.url ?? assetUrl("assets/video/0001.mp4");
  const bg = assetUrl("assets/img/0003.webp");
  const holder = h("div", { class: "clip-holder", style: `left:${clipLab.x}%;height:${clipLab.size}%` }, src ? keyedVideo(src, clipLab.key) : null);
  const range = (label: string, min: number, max: number, step: number, get: () => number, set: (v: number) => void) => {
    const r = h("input", { type: "range", min, max, step, value: get(), "aria-label": label }) as HTMLInputElement;
    r.addEventListener("input", () => { set(Number(r.value)); holder.style.left = `${clipLab.x}%`; holder.style.height = `${clipLab.size}%`; });
    return h("label", { class: "row" }, h("span", { class: "lbl" }, label), r);
  };
  return h("div", { class: "panel" }, h("h3", {}, "Creature lab: video creatures"),
    h("p", { class: "muted small" }, "Load a green-screen clip (for example from Higgsfield) and the green is removed live in the browser. It works in Chrome, Edge, Firefox and on Android. The clip stays in this tab and is never uploaded. This is a photo overlay, not AR."),
    h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Your clip"), inp, clipLab.url ? null : h("span", { class: "muted small" }, "Showing the built-in test clip.")),
    h("div", { class: "clip-stage" }, bg ? h("img", { src: bg, alt: "" }) : null, holder),
    range("Key strength", 0.1, 0.8, 0.01, () => clipLab.key.similarity, (v) => { clipLab.key.similarity = v; }),
    range("Edge softness", 0.01, 0.3, 0.01, () => clipLab.key.smooth, (v) => { clipLab.key.smooth = v; }),
    range("Position", 5, 95, 1, () => clipLab.x, (v) => { clipLab.x = v; }),
    range("Size", 10, 100, 1, () => clipLab.size, (v) => { clipLab.size = v; }));
}
const TUNE_LABEL: Record<keyof CombatTuning, string> = {
  resolve: "Your resolve", strike: "Strike damage", spellHit: "Spell on weakness", spellMiss: "Other spells", disruptor: "Disruptor damage",
  defendPct: "Defend cuts blow %", lanternPct: "Lantern cuts blow %", banishAtPct: "Banish at integrity %", attackPct: "Creature attack %",
};

function viewPlaytest() {
  const s = game.state;
  const input = h("input", { type: "text", class: "cmd", placeholder: "Type a command, e.g. walk 250 (help lists them all)", "aria-label": "Command", autocomplete: "off", spellcheck: "false" }) as HTMLInputElement;
  let out = "";
  const run = (e: Event) => {
    e.preventDefault();
    const v = input.value.trim();
    if (!v) return;
    try {
      const p = parseCommand(v);
      if (p.kind === "query") {
        out = p.query === "help" ? COMMANDS.map((c) => `${c.usage}\n    ${c.does}`).join("\n")
          : p.query === "actions" ? listActions(game).map((a) => `${a.enabled ? "✓" : "✗"} ${a.id}${a.reasonCode ? "  (" + a.reasonCode + ")" : ""}`).join("\n")
          : JSON.stringify(game.state, null, 2);
        resultBox.textContent = out;
      } else {
        const r = act(p.action);
        cmdHistory.unshift(`> ${v}\n${JSON.stringify({ ok: r.ok, errorCode: r.errorCode, detail: r.detail || undefined, revisionBefore: r.revisionBefore, revisionAfter: r.revisionAfter, events: r.events, stateDigest: r.stateDigest })}`);
        render();
        return;
      }
    } catch (err) {
      resultBox.textContent = `> ${v}\n${(err as Error).message}`;
    }
  };
  const resultBox = h("pre", { class: "out", tabindex: 0 }, cmdHistory.slice(0, 8).join("\n\n") || "Results appear here.");
  const actions = listActions(game);
  return h("section", { class: "playtest" },
    h("h2", {}, "Playtest"),
    h("p", { class: "muted" }, "Buttons and commands go through the same rules. Everything here is copyable plain text. Developer controls are flagged in the trace and pay no rewards."),
    h("div", { class: "panel" },
      h("div", { class: "stat" }, `build ${BUILD} · rules ${s.rulesVersion} · schema ${s.schemaVersion} · seed ${s.seed} · revision ${s.revision} · slot ${slot} · ${s.bypassUsed ? "DEBUG BYPASS USED" : "no bypass"}`),
      h("div", { class: "stat" }, `packages: ${s.packages.map((p) => `${p.id}@${p.version}`).join(", ")}`),
      h("form", { class: "row", onsubmit: run }, input, h("button", { class: "btn", type: "submit" }, "Run")),
      resultBox),
    h("div", { class: "panel" }, h("h3", {}, "Available actions"),
      h("div", { class: "row wrap" }, actions.map((a) => h("button", { class: `btn small ${a.enabled ? "" : "ghost"}`, title: a.reasonCode ?? "", onclick: () => act(a.action) }, a.id, a.enabled ? "" : ` (${a.reasonCode})`)))),
    h("div", { class: "panel" }, h("h3", {}, "Developer controls"),
      h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Spawn anomaly here"), bundle.sandbox!.spontaneous.map((id) => h("button", { class: "btn small ghost", onclick: () => act({ type: "DEV_SPAWN", encounterId: id }) }, encTitle(id).replace("Anomaly: ", "")))),
      h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Reset one experiment"), (["exploration", "location", "ledger"] as const).map((x) => h("button", { class: "btn small ghost", onclick: () => act({ type: "DEV_RESET", experiment: x }) }, x))),
      h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Clock"),
        h("button", { class: "btn small ghost", onclick: () => act({ type: "ADVANCE", seconds: 300 }) }, "+5 min"),
        h("button", { class: "btn small ghost", onclick: () => act({ type: "ADVANCE", seconds: 3600 }) }, "+1 hour"),
        h("button", { class: "btn small ghost", onclick: () => act({ type: "ADVANCE", seconds: 86_400 }) }, "+1 day")),
      h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Teleport (no distance)"), [...bundle.sim.waypoints.keys()].map((w) => h("button", { class: "btn small ghost", onclick: () => act({ type: "TELEPORT", waypointId: w }) }, w.replace("wp.", ""))))),
    h("div", { class: "panel" }, h("h3", {}, "Trace and saves"),
      h("div", { class: "row wrap" },
        h("button", { class: "btn small", onclick: () => copy(game.traceJsonl()) }, "Copy reproduction (trace)"),
        h("button", { class: "btn small ghost", onclick: () => download(`unquiet-mile-trace-r${s.revision}.jsonl`, game.traceJsonl()) }, "Download trace JSONL"),
        h("button", { class: "btn small ghost", onclick: () => copy(JSON.stringify(game.state, null, 2)) }, "Copy state JSON"),
        h("button", { class: "btn small ghost", onclick: () => download(`unquiet-mile-save-slot${slot}.json`, game.exportSave()) }, "Export save"),
        h("label", { class: "btn small ghost" }, "Import save", h("input", { type: "file", accept: "application/json,.json", class: "hidden", onchange: (e: Event) => importFile(e) }))),
      h("div", { class: "row wrap" }, h("span", { class: "lbl" }, "Slot"), [1, 2, 3].map((n) => h("button", { class: `seg ${slot === n ? "on" : ""}`, onclick: () => switchSlot(n) }, `${n}`)),
        h("button", { class: "btn small ghost", onclick: () => duplicateTo() }, "Duplicate to next slot"),
        h("button", { class: "btn small danger", onclick: () => resetSlot() }, "Reset this slot")),
      h("p", { class: "muted small" }, "Saves live in this browser only and can be cleared by it. Export anything you want to keep.")),
    h("details", { class: "panel" }, h("summary", {}, "State JSON"), h("pre", { class: "out" }, JSON.stringify(s, null, 2))),
  );
}
const cmdHistory: string[] = [];

function copy(t: string) {
  navigator.clipboard?.writeText(t).then(() => { notice = "Copied."; render(); }, () => { notice = "Copy failed; use Download instead."; render(); });
}
function download(name: string, t: string) {
  const a = h("a", { href: URL.createObjectURL(new Blob([t], { type: "application/octet-stream" })), download: name }) as HTMLAnchorElement;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 2000);
}
function importFile(e: Event) {
  const f = (e.target as HTMLInputElement).files?.[0];
  if (!f) return;
  if (f.size > 5 * 1024 * 1024) { notice = "That file is too large to be a save."; render(); return; }
  f.text().then((t) => {
    try {
      const g = Game.importSave(bundle, t);
      const target = nextFreeSlot();
      slot = target; game = g; persist(); store.set(SLOT_KEY + "-active", String(slot));
      notice = `Imported into slot ${slot}. Your other slots were not touched.`;
    } catch (err) { notice = `Import refused: ${(err as Error).message}. Nothing was changed.`; }
    render();
  });
}
function nextFreeSlot() { for (const n of [1, 2, 3]) if (!store.get(`${SLOT_KEY}-${n}`)) return n; return slot === 3 ? 1 : slot + 1; }
function switchSlot(n: number) { slot = n; store.set(SLOT_KEY + "-active", String(n)); game = loadSlot(n); log = []; render(); }
function duplicateTo() {
  const n = slot === 3 ? 1 : slot + 1;
  if (store.get(`${SLOT_KEY}-${n}`) && !confirmInline(`overwrite slot ${n}`)) return;
  store.set(`${SLOT_KEY}-${n}`, game.exportSave());
  notice = `Copied slot ${slot} to slot ${n}.`;
  render();
}
function confirmInline(what: string): boolean {
  // No browser dialogs: a second click within the same screen confirms.
  if (pendingConfirm === what) { pendingConfirm = ""; return true; }
  pendingConfirm = what; notice = `Click again to ${what}. Export first if you want to keep it.`; render();
  return false;
}
function resetSlot() {
  if (!confirmInline(`reset slot ${slot}`)) return;
  store.remove(`${SLOT_KEY}-${slot}`);
  game = new Game(bundle, undefined, { build: BUILD });
  persist(); log = []; notice = `Slot ${slot} reset.`;
  render();
}

function viewProfile() {
  const name = h("input", { type: "text", value: profile.name, "aria-label": "Your name", maxlength: 40 }) as HTMLInputElement;
  const addr = h("input", { type: "text", value: profile.address, "aria-label": "Form of address", maxlength: 20 }) as HTMLInputElement;
  return h("section", {},
    h("h2", {}, "Profile"),
    h("div", { class: "panel" },
      h("p", { class: "muted" }, "How letters and characters address you. Stays in this browser."),
      h("label", { class: "row" }, h("span", { class: "lbl" }, "Name"), name),
      h("label", { class: "row" }, h("span", { class: "lbl" }, "Address"), addr, h("span", { class: "muted small" }, "e.g. Detective, Mx., or leave blank")),
      h("button", { class: "btn", onclick: () => { profile.name = name.value.trim() || "Investigator"; profile.address = addr.value.trim(); store.set(PROFILE_KEY, JSON.stringify(profile)); notice = "Saved."; render(); } }, "Save")),
    h("div", { class: "panel" },
      h("h3", {}, "Content intensity"),
      h("div", { class: "row" }, (["gentle", "standard", "intense"] as const).map((i) => h("button", { class: `seg ${game.state.profile.intensity === i ? "on" : ""}`, onclick: () => act({ type: "INTENSITY", intensity: i }) }, i)))),
    h("div", { class: "panel" },
      h("h3", {}, "Play mode"),
      h("p", { class: "muted small" }, "Expedition gives you the gist of conversations and puzzles instead of playing them."),
      h("div", { class: "row" }, (["detective", "expedition"] as const).map((x) => h("button", { class: `seg ${game.state.profile.gameplayMode === x ? "on" : ""}`, onclick: () => act({ type: "MODE", mode: x }) }, x)))),
  );
}

// ------------------------------------------------------------------ shell

function render() {
  const r = route();
  const app = document.getElementById("app")!;
  const focusedId = (document.activeElement as HTMLElement | null)?.getAttribute("aria-label");
  document.body.classList.toggle("field-mode", r === "field");
  if (r === "field") {
    app.replaceChildren(viewField());
    // On a tall phone the goggles fit the width instead of filling the height, so both eyepieces stay round and whole.
    app.querySelectorAll(".field .goggles-frame").forEach((g) => g.setAttribute("preserveAspectRatio", innerWidth < innerHeight ? "xMidYMid meet" : "xMidYMid slice"));
    if (pendingTransition) { playTransition(app.querySelector(".field-stage"), pendingTransition); pendingTransition = null; }
    return;
  }
  const view = r === "veillab" ? viewVeilLab({ act, ctx, rerender: render, lastEvents: () => { const res = lastResult; if (!res || vlConsumed === res) return []; vlConsumed = res; return res.events; } }) : r === "lab" ? viewLab() : r === "map" ? viewMap() : r === "scene" ? viewScene() : r === "optics" ? viewOptics() : r === "kit" ? viewKit() : r === "creator" ? viewCreator({ rerender: render, pack }) : r === "journal" ? viewJournal() : r === "ledger" ? viewLedger() : r === "playtest" ? viewPlaytest() : viewProfile();
  const busy = game.state.scene || game.state.dialogue || game.state.explore?.cs.pendingPuzzles.length || game.state.explore?.cs.pendingDialogues.length;
  app.replaceChildren(
    h("header", {},
      h("div", { class: "brand" }, h("span", { class: "goggles", "aria-hidden": "true" }, "◎◎"), h("div", {}, h("h1", {}, "Unquiet Mile"), h("div", { class: "sub" }, "Mechanics Sandbox"))),
      h("nav", { "aria-label": "Sections" }, ROUTES.map(([k, label]) => h("a", { href: `#${k}`, class: r === k ? "on" : "", "aria-current": r === k ? "page" : undefined }, label, k === "scene" && busy ? " •" : "")))),
    h("main", {}, view),
    h("footer", { role: "status" }, h("strong", {}, "SIMULATION, not real AR or GPS."), " Test content only. No real places, cases or progress. ",
      h("span", { class: "muted" }, `${m(game.state.expedition.creditedLifetimeMm)} · ${game.state.ledger.sovereigns} sovereigns · rev ${game.state.revision}`)),
  );
  if (focusedId) (app.querySelector(`[aria-label="${CSS.escape(focusedId)}"]`) as HTMLElement | null)?.focus();
  if (pendingTransition) { playTransition(app.querySelector(".stage"), pendingTransition); pendingTransition = null; }
}

// ------------------------------------------------------------------ field view (camera-first, mobile)

// The live camera is a browser stand-in for the Android camera: nothing is recorded, stored or uploaded,
// and nothing is anchored in the world. Genuine AR (ARCore) belongs to the Android build.
let camStream: MediaStream | null = null;
let camVideo: HTMLVideoElement | null = null;
let camError = "";
let fieldSheet: "" | "walk" | "safety" | "lens" = "";
let safetyThen: (() => void) | null = null;

async function toggleCamera() {
  if (camStream) { camStream.getTracks().forEach((tr) => tr.stop()); camStream = null; camVideo = null; render(); return; }
  try {
    camStream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: "environment" }, audio: false });
    camVideo = h("video", { muted: true, playsinline: true, autoplay: true, class: "layer cam" }) as HTMLVideoElement;
    camVideo.srcObject = camStream; camVideo.muted = true; void camVideo.play().catch(() => {});
    camError = "";
  } catch { camError = "The camera isn't available here, so the field view uses the place photo."; }
  render();
}

/** Asks for the same safety confirmation the rules require, then carries on. Never skips it. */
function needSafeStop(then: () => void) {
  const l = game.state.location;
  if (l.stationary === true && l.safe === true) { then(); return; }
  safetyThen = then; fieldSheet = "safety"; render();
}

function walkingBackdrop(): { image: string | null; veilImage: string | null } {
  const c = activeCase(ctx(), "explore");
  const spont = new Set(bundle.sandbox!.spontaneous);
  const ens = c ? [...c.def.encounters.values()].filter((e) => !spont.has(e.id)) : [];
  const near = ens.find((e) => game.state.location.nearby.includes(e.place)) ?? ens[0];
  const pr = near?.presentation ?? {};
  return { image: assetUrl(typeof pr.image === "object" ? pr.image?.standard : pr.image), veilImage: assetUrl(pr.veilImage) };
}

// Landscape screens fill and crop. Tall phones show the whole photo (so creatures and hotspots stay in view)
// over a blurred copy of itself; Hank's own photos can be shot in portrait to fill the screen.
const fieldFit = () => (innerWidth >= innerHeight ? "field-stage cover" : "field-stage");

function viewField() {
  const s = game.state, ex = s.explore!;
  const veil = s.veil?.state === "VEIL", lens = (s.veil?.lensId ?? "observer") as LensId;
  let stage: HTMLElement;
  const sheet: Child[] = [];
  const dp = s.dialogue ? dialogueParts(fieldFit()) : null;
  if (dp?.stage) stage = dp.stage;
  else if (s.scene) {
    const ss = sceneStage(fieldFit())!;
    stage = ss.el;
    if (ss.hiddenCount) stage.append(h("div", { class: "field-hint" }, `${ss.hiddenCount} detail${ss.hiddenCount > 1 ? "s" : ""} need other optics.`));
  } else if (camVideo) {
    stage = h("div", { class: `stage field-stage cam-stage ${veil ? "veil-on" : "waking-on"}`, style: opticsStyle() },
      camVideo,
      h("div", { class: "veil-layer filter-only", "aria-hidden": "true" }, h("div", { class: `lens-overlay lens-${lens}` }), h("div", { class: "fog" }), h("div", { class: "grain" }), h("div", { class: "vignette" })),
      h("span", { class: "stage-tag" }, veil ? "Veil (camera tint only)" : "Live camera", " · browser simulation, not AR"));
  } else {
    const b = walkingBackdrop();
    stage = opticsStage({ image: b.image, veilImage: b.veilImage, veil, lens, label: "photo, simulated", extraClass: fieldFit() }).el;
  }

  // What's in front of you, as a card over the view.
  if (dp) sheet.push(...dp.body);
  else if (s.scene) {
    sheet.push(h("div", { class: "field-row" },
      h("strong", {}, encTitle(s.scene.encounterId)),
      h("button", { class: "btn small", onclick: () => act({ type: "FINISH_SCENE" }) }, "Done here"),
      h("button", { class: "btn small ghost", onclick: () => act({ type: "LEAVE_SCENE" }) }, "Leave")));
  } else if (ex.cs.pendingDialogues.length) {
    const d = ex.cs.pendingDialogues[0];
    sheet.push(h("div", { class: "field-row" }, h("strong", {}, `${charName(pack().dialogues.get(d).with)} wants a word.`),
      h("button", { class: "btn small", onclick: () => act({ type: "OPEN_DIALOGUE", dialogueId: d, scope: "explore" }) }, "Talk"),
      h("button", { class: "btn small ghost", onclick: () => act({ type: "SKIP_DIALOGUE", dialogueId: d, scope: "explore" }) }, "Gist")));
  } else if (ex.cs.pendingPuzzles.length) {
    sheet.push(puzzlesView());
  } else if (ex.pending) {
    const id = ex.pending.encounterId;
    sheet.push(h("div", { class: "field-anomaly" },
      h("div", {}, h("span", { class: "spark", "aria-hidden": "true" }, "✶"), " ", h("strong", {}, encTitle(id))),
      h("div", { class: "muted small" }, "It will wait until you've stopped somewhere safe."),
      h("div", { class: "field-row" },
        h("button", { class: "btn", onclick: () => needSafeStop(() => openEncounter(id, "live")) }, "Investigate"),
        h("button", { class: "btn ghost", onclick: () => act({ type: "DISMISS_ANOMALY" }) }, "Not now"))));
  }

  if (fieldSheet === "safety") {
    sheet.length = 0;
    sheet.push(h("div", { class: "field-safety", role: "dialog", "aria-label": "Safety check" },
      h("strong", {}, "Stop first"),
      h("p", {}, "Are you stopped, off the road and somewhere safe to look at your screen?"),
      h("div", { class: "field-row" },
        h("button", { class: "btn", onclick: () => { fieldSheet = ""; act({ type: "SAFETY", key: "stationary", value: true }); act({ type: "SAFETY", key: "safe", value: true }); const f = safetyThen; safetyThen = null; f?.(); } }, "I've stopped somewhere safe"),
        h("button", { class: "btn ghost", onclick: () => { fieldSheet = ""; safetyThen = null; render(); } }, "Not yet"))));
  } else if (fieldSheet === "walk") {
    sheet.push(h("div", { class: "field-drawer" },
      h("div", { class: "muted small" }, "Simulated walking (the phone uses GPS)"),
      h("div", { class: "field-row" }, [25, 100, 250].map((n) => h("button", { class: "btn small", onclick: () => act({ type: "WALK", meters: n }) }, `+${n} m`)),
        h("button", { class: "btn small ghost", onclick: () => { fieldSheet = ""; render(); } }, "Close"))));
  } else if (fieldSheet === "lens") {
    sheet.push(h("div", { class: "field-drawer" },
      h("div", { class: "field-row wrap" }, (Object.keys(LENS_INFO) as LensId[]).map((l) =>
        h("button", { class: `seg ${l === lens ? "on" : ""}`, onclick: () => { fieldSheet = ""; act({ type: "LENS", lensId: l }); } }, LENS_INFO[l].name)))));
  }

  const last = log[0];
  const toNext = bundle.sandbox!.bucketMm - ex.bucketMm;
  const gauge = Math.max(0, Math.min(1, ex.bucketMm / bundle.sandbox!.bucketMm));
  const top = h("div", { class: "field-top" },
    h("a", { class: "field-btn", href: "#lab", "aria-label": "Leave the field view" }, "✕"),
    h("div", { class: "field-stats" },
      h("span", {}, m(s.expedition.creditedLifetimeMm)), h("span", {}, `${s.ledger.sovereigns} sov`),
      h("span", { class: "field-gauge", title: `Next anomaly check in ${m(toNext)}` }, h("i", { style: `width:${Math.round(gauge * 100)}%` }))),
    h("button", { class: `field-btn ${camStream ? "on" : ""}`, "aria-label": camStream ? "Use the place photo" : "Use the camera", "aria-pressed": !!camStream, onclick: () => void toggleCamera() }, "◉"));
  const bottom = h("div", { class: "field-bottom" },
    h("a", { class: "field-btn", href: "#journal", "aria-label": "Journal" }, "✎"),
    h("a", { class: "field-btn", href: "#kit", "aria-label": "Field kit" }, "⚒"),
    h("button", { class: `spectacles-btn ${veil ? "lowered" : ""}`, "aria-pressed": veil, "aria-label": veil ? "Lift the Spectacles" : "Lower the Spectacles", onclick: () => act({ type: "VEIL", on: !veil }) },
      h("span", { class: "lens l" }), h("span", { class: "lens r" }), h("span", { class: "cap" }, veil ? "Lift" : "Lower")),
    h("button", { class: "field-btn", "aria-label": `Lens: ${LENS_INFO[lens].name}`, onclick: () => { fieldSheet = fieldSheet === "lens" ? "" : "lens"; render(); } }, "◐"),
    h("button", { class: "field-btn", "aria-label": "Simulated walking", onclick: () => { fieldSheet = fieldSheet === "walk" ? "" : "walk"; render(); } }, "⇡"));
  const src = (stage.querySelector("img.layer") as HTMLImageElement | null)?.getAttribute("src");
  return h("section", { class: `field ${veil ? "veil" : ""}` },
    src && !stage.classList.contains("cover") ? h("div", { class: "field-blur", style: `background-image:url("${src}")`, "aria-hidden": "true" }) : null,
    stage, top,
    camError ? h("div", { class: "field-toast" }, camError) : last && !sheet.length ? h("div", { class: `field-toast ${last.kind === "error" ? "err" : ""}`, "aria-live": "polite" }, last.text) : null,
    notice ? h("div", { class: "field-toast" }, notice) : null,
    sheet.length ? h("div", { class: "field-sheet" }, sheet) : null,
    bottom,
    h("div", { class: "field-sim" }, "SIMULATION · test content only"));
}

render();
