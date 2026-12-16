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
import { cond } from "../engine/casework";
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
    case "ANOMALY_SPAWNED": return `An anomaly has surfaced${e.forced ? " (developer spawn)" : ""}: ${encTitle(id)}.`;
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
    case "REGARD_CHANGED": return `${charName(String(e.character))} ${Number(e.delta) > 0 ? "warms to you" : "cools towards you"} (regard ${Number(e.value) >= 0 ? "+" : ""}${e.value}).`;
    case "LENS_SET": return `${LENS_INFO[e.lens as LensId]?.name ?? e.lens} lens fitted${e.functional ? "" : " (look only, reveals nothing yet)"}.`;
    default: return null;
  }
}

// ------------------------------------------------------------------ routing

type Route = "lab" | "map" | "scene" | "optics" | "journal" | "ledger" | "playtest" | "profile";
const ROUTES: [Route, string][] = [["lab", "Lab"], ["map", "Map"], ["scene", "Scene"], ["optics", "Spectacles"], ["journal", "Journal"], ["ledger", "Ledger"], ["playtest", "Playtest"], ["profile", "Profile"]];
function route(): Route {
  const r = location.hash.replace(/^#\/?/, "") as Route;
  return ROUTES.some(([k]) => k === r) ? r : "lab";
}
window.addEventListener("hashchange", () => render());

// ------------------------------------------------------------------ views

const EXPERIMENTS: { n: number; name: string; status: "ready" | "planned"; where?: Route; note: string }[] = [
  { n: 1, name: "Free Exploration", status: "ready", where: "map", note: "Walk the chart; every 250 m may surface an anomaly." },
  { n: 2, name: "Penumbral Spectacles", status: "ready", where: "optics", note: "Lower and lift the Spectacles. Five transition styles, goggles frame, fog, grain and tint sliders." },
  { n: 3, name: "Experimental Lenses", status: "ready", where: "optics", note: "All nine looks to compare. Observer, Victorian and Cipher reveal hidden details in scenes; the rest are look-only." },
  { n: 4, name: "Environmental Transformations", status: "ready", where: "optics", note: "Five ways to turn a photo dark (wipe, fade, hold, spotlight, ink bleed), painted art or filters only." },
  { n: 5, name: "AR Creatures", status: "planned", note: "Android (ARCore) is genuine AR. Browser gets a labelled 2D stand-in." },
  { n: 6, name: "Interactive Conversations", status: "ready", where: "map", note: "Grimsby on Willow Footpath remembers your visits: portrait mood, regard meter, transcript, choices that only appear once he knows you." },
  { n: 7, name: "AR Combat", status: "planned", note: "Increment 4: turn-based, stationary, always optional." },
  { n: 8, name: "Investigative Equipment", status: "planned", note: "Increment 4: compass, lantern, disruptor, watch, codex." },
  { n: 9, name: "Interactive Objects", status: "ready", where: "map", note: "Lamplighter's Plaza: a sealed letter, an artifact to turn over, hidden symbols for the Spectacles. Doorways appear as anomalies." },
  { n: 10, name: "Intellectual Challenges", status: "ready", where: "map", note: "Archive Steps: cipher (with a cipher wheel), riddle, logic, ordering and number puzzles. The cat has another." },
  { n: 11, name: "Antique Map", status: "ready", where: "map", note: "Places, radii, anomalies, distance." },
  { n: 12, name: "Field Journal", status: "ready", where: "journal", note: "Evidence, letters, claims, anomalies, conversations." },
  { n: 13, name: "Exercise Mechanics", status: "ready", where: "ledger", note: "Distance and sovereigns now; shop and commitments in increment 4." },
  { n: 14, name: "Rival Detectives", status: "planned", note: "Increment 4: fictional league, opt-in, rest-friendly." },
  { n: 15, name: "Location Creator", status: "planned", note: "Android: assign test encounters to your own saved locations." },
  { n: 16, name: "Browser Companion", status: "ready", where: "playtest", note: "This page. Playtest tab has the command box, state and trace." },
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
    const sc = Math.min(cw / iw, ch / ih), dw = iw * sc, dh = ih * sc, ox = (cw - dw) / 2, oy = (ch - dh) / 2;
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
      const { el, img } = opticsStage({ image: url, veilImage: assetUrl(pr.veilImage), veil, lens, label: "photo, simulated", extraClass: "scene-stage" });
      const inst = scope === "explore" ? (s.explore?.completions[en.id] ?? 0) : 0;
      const done = new Set(all.map((_x, i) => i).filter((i) => c.cs.hotspots.includes(inst > 0 ? `${en.id}@${inst}#${i}` : `${en.id}#${i}`)));
      if (img) hotspotLayer(hs, img, el, done);
      parts.push(el);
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

function pictures(): { id: string; image: string | null; veilImage: string | null; after: string | null }[] {
  const out = [];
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
  const picSel = h("select", { "aria-label": "Test picture" }, pics.map((p) => h("option", { value: p.id, selected: p.id === pic?.id }, `${encTitle(p.id)}${p.veilImage ? "" : " (no painted dark version)"}`))) as HTMLSelectElement;
  picSel.addEventListener("change", () => { opticsPick = picSel.value; render(); });
  const safe = s.location.stationary === true && s.location.safe === true;

  const cpics = pics.filter((p) => p.veilImage || p.after);
  const cp = cpics.find((p) => p.id === comparePick) ?? cpics[0];
  const cSel = h("select", { "aria-label": "Comparison picture" }, cpics.map((p) => h("option", { value: p.id, selected: p.id === cp?.id }, encTitle(p.id)))) as HTMLSelectElement;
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
  return h("div", { class: "panel dialogue" },
    h("div", { class: "dlg-head" },
      h("div", { class: `portrait mood-${mood}`, "aria-hidden": "true" }, charName(who).replace(/^The /, "").slice(0, 1)),
      h("div", {},
        h("div", { class: "speaker" }, charName(who)),
        h("div", { class: "row small" }, "Regard ", regardMeter(rel), h("span", { class: "muted" }, ` ${mood}`)),
        talks > 1 ? h("div", { class: "muted small" }, `Remembers you: you've met ${talks} times.`) : h("div", { class: "muted small" }, "First meeting."))),
    earlier.length ? h("details", { class: "transcript" }, h("summary", {}, `Earlier in this conversation (${earlier.length})`),
      h("ul", {}, earlier.map((n: Json) => h("li", {}, text(c.def.lines.get(n.line)?.text))))) : null,
    reaction && reaction.character === d.with ? h("p", { class: `reaction ${reaction.delta > 0 ? "up" : "down"}` }, `${charName(d.with)} ${reaction.delta > 0 ? "warms to you." : "cools noticeably."}`) : null,
    h("p", { class: "said" }, text(ln?.text)),
    choices.length
      ? h("ol", { class: "choices" }, choices.map((ch) => h("li", {}, h("button", { class: "choice", onclick: () => act({ type: "CHOOSE", choice: ch.id }) }, ch.choice.text,
          ch.choice.when ? h("span", { class: "tag ready" }, "Remembered") : null))))
      : h("button", { class: "btn", onclick: () => act({ type: "CONTINUE" }) }, node.end ? "End conversation" : "Continue"),
    h("button", { class: "btn ghost small", onclick: () => act({ type: "LEAVE_DIALOGUE" }) }, "Step away (resume later)"));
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
    h("div", { class: "panel" }, h("h3", {}, "Coming in increment 4"), h("p", { class: "muted" }, "Equipment shop, personal walking commitments (rest days never count against you), and the fictional rival league.")));
}
const todayOf = (c: Ctx) => todayMm(c.s);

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
  const view = r === "lab" ? viewLab() : r === "map" ? viewMap() : r === "scene" ? viewScene() : r === "optics" ? viewOptics() : r === "journal" ? viewJournal() : r === "ledger" ? viewLedger() : r === "playtest" ? viewPlaytest() : viewProfile();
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

render();
