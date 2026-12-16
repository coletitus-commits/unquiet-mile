// Location Creator (browser developer tool): pick a place, add an ordinary photo and its Veil version,
// place hotspots and creatures, assign dialogue, puzzles and effects, preview it without visiting,
// and export a package for Android and browser testing. Everything stays in this browser (IndexedDB)
// until you export it. Private places are left out of exports unless you include them on purpose.

import { h, store, type Child } from "./dom";
import { opticsStage } from "./optics";
import { creatureLayer, type Placement } from "./creatures";
import { LENSES, type Json, type LensId } from "../engine";
import { unzip, zip } from "./zip";

export interface LcHotspot { x: number; y: number; w: number; h: number; animation: string; when: string; effect: string; target: string }
export interface LcCreature { puppet: string; x: number; y: number; h: number; character: string; dialogue: string; videoKey?: string }
export interface LcLocation {
  id: string; name: string; lat: number | null; lon: number | null; private: boolean; notes: string;
  narration: string; transition: string; puzzles: string[];
  hotspots: LcHotspot[]; creatures: LcCreature[];
  imageKey?: string; veilKey?: string; updated: string;
}

// ------------------------------------------------------------------ storage (IndexedDB, memory fallback)

const mem = new Map<string, unknown>();
let dbp: Promise<IDBDatabase | null> | null = null;
function db(): Promise<IDBDatabase | null> {
  dbp ??= new Promise((res) => {
    try {
      const r = indexedDB.open("um-sandbox-creator", 1);
      r.onupgradeneeded = () => { r.result.createObjectStore("kv"); };
      r.onsuccess = () => res(r.result);
      r.onerror = () => res(null);
    } catch { res(null); }
  });
  return dbp;
}
async function put(key: string, v: unknown) {
  const d = await db();
  if (!d) { mem.set(key, v); return; }
  await new Promise<void>((res, rej) => { const t = d.transaction("kv", "readwrite"); t.objectStore("kv").put(v, key); t.oncomplete = () => res(); t.onerror = () => rej(t.error); });
}
async function get<T>(key: string): Promise<T | undefined> {
  const d = await db();
  if (!d) return mem.get(key) as T | undefined;
  return new Promise((res) => { const r = d.transaction("kv").objectStore("kv").get(key); r.onsuccess = () => res(r.result as T); r.onerror = () => res(undefined); });
}
async function del(key: string) {
  const d = await db();
  if (!d) { mem.delete(key); return; }
  await new Promise<void>((res) => { const t = d.transaction("kv", "readwrite"); t.objectStore("kv").delete(key); t.oncomplete = () => res(); t.onerror = () => res(); });
}

// ------------------------------------------------------------------ state

interface Ui {
  list: LcLocation[]; loaded: boolean; sel: string | null; mode: "edit" | "preview"; tool: "select" | "hotspot" | "creature";
  item: { kind: "hotspot" | "creature"; i: number } | null; urls: Map<string, string>; veil: boolean; lens: LensId;
  includePrivate: boolean; msg: string; previewDlg: { creature: number; node: string } | null; previewNote: string;
}
const ui: Ui = { list: [], loaded: false, sel: null, mode: "edit", tool: "select", item: null, urls: new Map(), veil: false, lens: "observer", includePrivate: false, msg: "", previewDlg: null, previewNote: "" };
let rerender: () => void = () => {};
let pack: () => Json = () => ({});

async function loadAll() {
  const ids = JSON.parse(store.get("um-creator-index") ?? "[]") as string[];
  const out: LcLocation[] = [];
  for (const id of ids) { const l = await get<LcLocation>(`loc:${id}`); if (l) out.push(l); }
  ui.list = out; ui.loaded = true;
  for (const l of out) for (const k of [l.imageKey, l.veilKey, ...l.creatures.map((c) => c.videoKey)]) if (k) await blobUrl(k);
  rerender();
}
async function save(l: LcLocation) {
  l.updated = new Date().toISOString();
  await put(`loc:${l.id}`, l);
  store.set("um-creator-index", JSON.stringify(ui.list.map((x) => x.id)));
}
async function blobUrl(key: string): Promise<string | null> {
  if (ui.urls.has(key)) return ui.urls.get(key)!;
  const b = await get<Blob>(`blob:${key}`);
  if (!b) return null;
  const u = URL.createObjectURL(b);
  ui.urls.set(key, u);
  return u;
}
async function putBlob(b: Blob): Promise<string> {
  const key = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
  await put(`blob:${key}`, b);
  ui.urls.set(key, URL.createObjectURL(b));
  return key;
}
const cur = () => ui.list.find((l) => l.id === ui.sel) ?? null;
function touch() { const l = cur(); if (l) void save(l); rerender(); }

function newLocation(): LcLocation {
  const n = ui.list.length + 1;
  return { id: `lc${Date.now().toString(36)}`, name: `Test location ${n}`, lat: null, lon: null, private: false, notes: "", narration: "", transition: "", puzzles: [], hotspots: [], creatures: [], updated: new Date().toISOString() };
}

// ------------------------------------------------------------------ view

export function viewCreator(opts: { rerender: () => void; pack: () => Json }): HTMLElement {
  rerender = opts.rerender; pack = opts.pack;
  if (!ui.loaded) { setTimeout(() => void loadAll(), 0); return h("section", {}, h("p", {}, "Opening the Location Creator…")); }
  const l = cur();
  return h("section", { class: "creator" },
    h("h2", {}, "Location Creator"),
    h("p", { class: "muted" }, "A developer tool. Everything you add stays in this browser until you export it. Private places are left out of exports unless you tick the box."),
    ui.msg ? h("p", { class: "notice" }, ui.msg) : null,
    h("div", { class: "creator-layout" },
      h("div", { class: "panel" }, h("h3", {}, "Locations"),
        ui.list.length ? h("ul", { class: "lc-list" }, ui.list.map((x) => h("li", {},
          h("button", { class: `seg ${x.id === ui.sel ? "on" : ""}`, onclick: () => { ui.sel = x.id; ui.item = null; ui.previewDlg = null; rerender(); } }, x.name, x.private ? " (private)" : "")))) : h("p", { class: "muted small" }, "None yet."),
        h("div", { class: "row wrap" },
          h("button", { class: "btn small", onclick: async () => { const n = newLocation(); ui.list.push(n); ui.sel = n.id; await save(n); rerender(); } }, "New location"),
          importButton()),
        h("hr"),
        h("label", { class: "row" }, (() => { const c = h("input", { type: "checkbox", "aria-label": "Include private locations" }) as HTMLInputElement; c.checked = ui.includePrivate; c.addEventListener("change", () => { ui.includePrivate = c.checked; rerender(); }); return c; })(), " Include private locations"),
        h("button", { class: "btn small", disabled: !ui.list.length, onclick: () => void exportPack() }, "Export package (.zip)")),
      l ? editor(l) : h("div", { class: "panel" }, h("p", { class: "muted" }, "Create or pick a location to start."))));
}

function field(label: string, input: HTMLElement) { return h("label", { class: "row wrap" }, h("span", { class: "lbl" }, label), input); }
function textIn(v: string, on: (s: string) => void, label: string, area = false) {
  const i = h(area ? "textarea" : "input", area ? { "aria-label": label, rows: 2 } : { type: "text", "aria-label": label, value: v }) as HTMLInputElement;
  if (area) i.value = v;
  i.addEventListener("change", () => { on(i.value); touch(); });
  return i;
}
function numIn(v: number | null, on: (n: number | null) => void, label: string, step = "any") {
  const i = h("input", { type: "number", step, "aria-label": label, value: v ?? "", class: "num-in" }) as HTMLInputElement;
  i.addEventListener("change", () => { on(i.value === "" ? null : Number(i.value)); touch(); });
  return i;
}
function select(v: string, options: [string, string][], on: (s: string) => void, label: string) {
  const s = h("select", { "aria-label": label }, options.map(([k, t]) => h("option", { value: k, selected: k === v }, t))) as HTMLSelectElement;
  s.addEventListener("change", () => { on(s.value); touch(); });
  return s;
}
function fileIn(label: string, accept: string, on: (key: string) => void) {
  const i = h("input", { type: "file", accept, "aria-label": label }) as HTMLInputElement;
  i.addEventListener("change", async () => { const f = i.files?.[0]; if (!f) return; on(await putBlob(f)); touch(); });
  return i;
}

function editor(l: LcLocation): HTMLElement {
  const p = pack();
  const ids = (m: Map<string, Json> | undefined) => [...(m?.keys() ?? [])].sort();
  const coordsText = l.lat !== null && l.lon !== null ? `${l.lat.toFixed(6)}, ${l.lon.toFixed(6)}` : "not set";
  const geo = () => navigator.geolocation?.getCurrentPosition((pos) => { l.lat = +pos.coords.latitude.toFixed(6); l.lon = +pos.coords.longitude.toFixed(6); touch(); }, () => { ui.msg = "Couldn't get your position. Type the coordinates instead."; rerender(); });
  const paste = h("input", { type: "text", "aria-label": "Paste coordinates or a map link", placeholder: "38.4034, -122.8296 or a map link" }) as HTMLInputElement;
  paste.addEventListener("change", () => {
    const m = /(-?\d{1,3}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)/.exec(paste.value) ?? /@(-?\d{1,3}\.\d+),(-?\d{1,3}\.\d+)/.exec(paste.value);
    if (m) { l.lat = +m[1]; l.lon = +m[2]; touch(); } else { ui.msg = "Couldn't find coordinates in that."; rerender(); }
  });
  const mapUrl = l.lat !== null && l.lon !== null ? `https://www.openstreetmap.org/?mlat=${l.lat}&mlon=${l.lon}#map=19/${l.lat}/${l.lon}` : null;

  return h("div", {},
    h("div", { class: "panel" }, h("h3", {}, "Place"),
      field("Name", textIn(l.name, (v) => { l.name = v; }, "Location name")),
      field("Position", h("span", {}, coordsText, " ", mapUrl ? h("a", { href: mapUrl, target: "_blank", rel: "noopener" }, "view on map") : null)),
      field("Set position", h("span", { class: "row wrap" }, paste, h("button", { class: "btn small ghost", onclick: geo }, "Use where I am"))),
      field("Private", (() => { const c = h("input", { type: "checkbox", "aria-label": "Private location" }) as HTMLInputElement; c.checked = l.private; c.addEventListener("change", () => { l.private = c.checked; touch(); }); return c; })()),
      h("p", { class: "muted small" }, "Mark homes and anywhere not open to the public as private. A private place never needs a visit: the game shows its illustrated version from any safe stop."),
      field("Notes", textIn(l.notes, (v) => { l.notes = v; }, "Notes", true))),
    h("div", { class: "panel" }, h("h3", {}, "Photos"),
      field("Ordinary photo", fileIn("Ordinary photo", "image/*", (k) => { l.imageKey = k; })),
      field("Veil version", fileIn("Veil version", "image/*", (k) => { l.veilKey = k; })),
      h("p", { class: "muted small" }, "For the Veil version, start from the same photo (for example with an image-to-image tool) so the perspective lines up.")),
    stageEditor(l),
    h("div", { class: "panel" }, h("h3", {}, "Encounter"),
      field("Narration", textIn(l.narration, (v) => { l.narration = v; }, "Narration line", true)),
      field("Veil transition", select(l.transition, [["", "Player's setting"], ["creep", "Creeping shadow"], ["ripple", "Ripple"], ["fogwipe", "Rising fog"], ["iris", "Iris"], ["flicker", "Gaslight flicker"]], (v) => { l.transition = v; }, "Veil transition")),
      field("Offer puzzles", h("span", { class: "row wrap" }, ids(p.puzzles).map((pid) => {
        const c = h("input", { type: "checkbox", "aria-label": pid }) as HTMLInputElement;
        c.checked = l.puzzles.includes(pid);
        c.addEventListener("change", () => { l.puzzles = c.checked ? [...l.puzzles, pid].sort() : l.puzzles.filter((x) => x !== pid); touch(); });
        return h("label", { class: "row" }, c, ` ${pid}`);
      }))),
      h("div", { class: "row" }, h("button", { class: "btn small danger", onclick: async () => {
        if (!confirmDelete(l.id)) { ui.msg = `Press Delete again to remove "${l.name}".`; rerender(); return; }
        ui.list = ui.list.filter((x) => x.id !== l.id); ui.sel = null; await del(`loc:${l.id}`); store.set("um-creator-index", JSON.stringify(ui.list.map((x) => x.id))); ui.msg = "Deleted."; rerender();
      } }, "Delete location"))));
}
let pendingDelete = "";
function confirmDelete(id: string) { if (pendingDelete === id) { pendingDelete = ""; return true; } pendingDelete = id; return false; }

function stageEditor(l: LcLocation): HTMLElement {
  const p = pack();
  const img = l.imageKey ? ui.urls.get(l.imageKey) ?? null : null;
  const veilImg = l.veilKey ? ui.urls.get(l.veilKey) ?? null : null;
  const { el, img: imgEl } = opticsStage({ image: img, veilImage: veilImg, veil: ui.veil, lens: ui.lens, label: ui.mode === "edit" ? "editing" : "preview, simulated", extraClass: "creator-stage" });
  const preview = ui.mode === "preview";
  const visible = (hs: LcHotspot) => !preview || hs.when === "always" || (hs.when === "veil" && ui.veil) || (hs.when.startsWith("lens:") && ui.veil && ui.lens === hs.when.slice(5));
  const rect = () => {
    const cw = el.clientWidth, ch = el.clientHeight, iw = imgEl?.naturalWidth || 4, ih = imgEl?.naturalHeight || 3;
    const sc = Math.min(cw / iw, ch / ih), dw = iw * sc, dh = ih * sc;
    return { ox: (cw - dw) / 2, oy: (ch - dh) / 2, dw, dh };
  };
  // Hotspots
  const boxes: [LcHotspot, HTMLElement][] = [];
  l.hotspots.forEach((hs, i) => {
    if (!visible(hs)) return;
    const b = h("button", { class: `hotspot lc-hs anim-${hs.animation} ${!preview && ui.item?.kind === "hotspot" && ui.item.i === i ? "sel" : ""}`, "aria-label": `Hotspot ${i + 1}` }, preview ? null : String(i + 1));
    if (preview) b.addEventListener("click", () => { ui.previewNote = `Hotspot ${i + 1}: ${describeEffect(hs)}`; rerender(); });
    else drag(b, el, rect, (x, y) => { hs.x = x; hs.y = y; }, () => { ui.item = { kind: "hotspot", i }; touch(); });
    el.append(b); boxes.push([hs, b]);
  });
  const place = () => {
    const r = rect();
    for (const [hs, b] of boxes) { const w = Math.max(hs.w * r.dw, 44), hh = Math.max(hs.h * r.dh, 44); b.style.cssText = `left:${r.ox + hs.x * r.dw - w / 2}px;top:${r.oy + hs.y * r.dh - hh / 2}px;width:${w}px;height:${hh}px`; }
  };
  if (imgEl) { if (imgEl.complete) requestAnimationFrame(place); else imgEl.addEventListener("load", place); new ResizeObserver(place).observe(el); }
  // Creatures
  if (imgEl && l.creatures.length) {
    const pl: Placement[] = l.creatures.map((c) => ({ puppet: c.puppet, x: c.x, y: c.y, h: c.h, character: c.character || undefined, video: c.videoKey ? ui.urls.get(c.videoKey) : undefined, label: c.character ? p.characters?.get(c.character)?.name : "Creature" }));
    const dlg = ui.previewDlg;
    const speaking = dlg ? lineOf(l.creatures[dlg.creature], dlg.node)?.speaker : undefined;
    creatureLayer(el, imgEl, pl, { speaker: speaking, moods: speaking ? { [speaking]: (lineOf(l.creatures[dlg!.creature], dlg!.node)?.mood ?? "neutral") } : {}, names: (c) => p.characters?.get(c)?.name ?? c, onTap: (pp) => {
      const i = pl.indexOf(pp);
      if (preview) { const d = p.dialogues?.get(l.creatures[i].dialogue); ui.previewDlg = d ? { creature: i, node: d.start } : null; ui.previewNote = d ? "" : "This creature has no dialogue assigned."; rerender(); }
      else { ui.item = { kind: "creature", i }; rerender(); }
    } });
    if (!preview) el.querySelectorAll<HTMLElement>(".creature-btn").forEach((b, i) => drag(b, el, rect, (x, y) => { l.creatures[i].x = x; l.creatures[i].y = y; }, () => { ui.item = { kind: "creature", i }; touch(); }));
  }
  if (preview && ui.previewDlg) el.append(previewBubble(l));
  if (!preview && img) {
    el.addEventListener("click", (e) => {
      if (e.target !== el && !(e.target as HTMLElement).classList.contains("layer") && !(e.target as HTMLElement).classList.contains("veil-canvas")) return;
      if (ui.tool === "select") return;
      const r = rect(), bb = el.getBoundingClientRect();
      const x = (e.clientX - bb.left - r.ox) / r.dw, y = (e.clientY - bb.top - r.oy) / r.dh;
      if (x < 0 || x > 1 || y < 0 || y > 1) return;
      if (ui.tool === "hotspot") { l.hotspots.push({ x: +x.toFixed(3), y: +y.toFixed(3), w: 0.12, h: 0.12, animation: "pulse", when: "always", effect: "note", target: "" }); ui.item = { kind: "hotspot", i: l.hotspots.length - 1 }; }
      else { l.creatures.push({ puppet: "gargoyle", x: +x.toFixed(3), y: +y.toFixed(3), h: 0.4, character: "", dialogue: "" }); ui.item = { kind: "creature", i: l.creatures.length - 1 }; }
      ui.tool = "select";
      touch();
    });
  }
  const tools: [Ui["tool"], string][] = [["select", "Select / move"], ["hotspot", "Add hotspot"], ["creature", "Add creature"]];
  return h("div", { class: "panel" }, h("h3", {}, preview ? "Preview" : "Scene editor"),
    h("div", { class: "row wrap" },
      h("button", { class: `seg ${!preview ? "on" : ""}`, onclick: () => { ui.mode = "edit"; ui.previewDlg = null; rerender(); } }, "Edit"),
      h("button", { class: `seg ${preview ? "on" : ""}`, onclick: () => { ui.mode = "preview"; ui.item = null; ui.previewNote = ""; rerender(); } }, "Preview"),
      h("button", { class: `btn small ${ui.veil ? "" : "ghost"}`, onclick: () => { ui.veil = !ui.veil; rerender(); } }, ui.veil ? "Lift Spectacles" : "Lower Spectacles"),
      select(ui.lens, LENSES.map((x) => [x, x] as [string, string]), (v) => { ui.lens = v as LensId; }, "Preview lens")),
    !preview ? h("div", { class: "row wrap" }, tools.map(([k, t]) => h("button", { class: `seg ${ui.tool === k ? "on" : ""}`, onclick: () => { ui.tool = k; rerender(); } }, t)),
      h("span", { class: "muted small" }, ui.tool === "select" ? "Drag things to move them." : "Click the photo to place it.")) : null,
    img ? el : h("p", { class: "muted" }, "Add an ordinary photo first."),
    preview && ui.previewNote ? h("p", { class: "notice" }, ui.previewNote) : null,
    preview ? h("p", { class: "muted small" }, "Preview is a dry run: tap hotspots to see what they would do and creatures to read their dialogue. Nothing is recorded.") : itemPanel(l));
}

function lineOf(c: LcCreature | undefined, node: string): Json | undefined {
  const p = pack();
  const d = c ? p.dialogues?.get(c.dialogue) : null;
  const n = d?.nodes.find((x: Json) => x.id === node);
  return n ? p.lines?.get(n.line) : undefined;
}

function previewBubble(l: LcLocation): HTMLElement {
  const p = pack(), dlg = ui.previewDlg!, c = l.creatures[dlg.creature];
  const d = p.dialogues.get(c.dialogue), n = d.nodes.find((x: Json) => x.id === dlg.node), ln = p.lines.get(n.line);
  const go = (next: string | undefined) => { ui.previewDlg = next ? { ...dlg, node: next } : null; rerender(); };
  return h("div", { class: "bubble narrator lc-bubble" }, h("strong", {}, p.characters?.get(ln?.speaker)?.name ?? "Narrator"), h("span", {}, String(ln?.text ?? "")),
    h("div", { class: "row wrap" }, (n.choices ?? []).length
      ? n.choices.map((ch: Json) => h("button", { class: "btn small ghost", onclick: () => go(ch.end ? undefined : ch.next) }, ch.text, ch.when ? " (needs memory)" : ""))
      : h("button", { class: "btn small", onclick: () => go(n.end ? undefined : n.next) }, n.end ? "End" : "Continue")));
}

const EFFECTS: [string, string][] = [["note", "Just look"], ["giveEvidence", "Give an object"], ["sendLetter", "Send a letter"], ["playLine", "Play a line"], ["revealAnomaly", "Note an anomaly"], ["offerPuzzle", "Offer a puzzle"]];
function describeEffect(hs: LcHotspot): string {
  const p = pack();
  switch (hs.effect) {
    case "giveEvidence": return `gives "${p.evidence?.get(hs.target)?.name ?? hs.target}".`;
    case "sendLetter": return `sends the letter "${p.letters?.get(hs.target)?.subject ?? hs.target}".`;
    case "playLine": return `plays: "${p.lines?.get(hs.target)?.text ?? hs.target}"`;
    case "revealAnomaly": return `notes an anomaly: "${p.statements?.get(hs.target)?.text ?? hs.target}"`;
    case "offerPuzzle": return `offers puzzle ${hs.target}.`;
    default: return "nothing happens, it's just interesting to look at.";
  }
}

function itemPanel(l: LcLocation): HTMLElement | null {
  const p = pack(), it = ui.item;
  if (!it) return h("p", { class: "muted small" }, "Select a hotspot or creature to edit it.");
  const opts = (m: Map<string, Json> | undefined, label: (v: Json) => string): [string, string][] => [["", "(none)"], ...[...(m?.entries() ?? [])].map(([k, v]) => [k, `${k} · ${label(v)}`] as [string, string])];
  const remove = h("button", { class: "btn small danger", onclick: () => { if (it.kind === "hotspot") l.hotspots.splice(it.i, 1); else l.creatures.splice(it.i, 1); ui.item = null; touch(); } }, "Remove");
  if (it.kind === "hotspot") {
    const hs = l.hotspots[it.i];
    if (!hs) return null;
    const targets: Record<string, [string, string][]> = {
      giveEvidence: opts(p.evidence, (v) => v.name), sendLetter: opts(p.letters, (v) => v.subject ?? "letter"), playLine: opts(p.lines, (v) => String(v.text).slice(0, 40)),
      revealAnomaly: opts(p.statements, (v) => String(v.text).slice(0, 40)), offerPuzzle: opts(p.puzzles, (v) => v.type),
    };
    return h("div", { class: "lc-item" }, h("h3", {}, `Hotspot ${it.i + 1}`),
      field("Width", numIn(hs.w, (v) => { hs.w = Math.max(0.03, Math.min(1, v ?? 0.12)); }, "Width", "0.01")),
      field("Height", numIn(hs.h, (v) => { hs.h = Math.max(0.03, Math.min(1, v ?? 0.12)); }, "Height", "0.01")),
      field("Animation", select(hs.animation, [["pulse", "Pulse"], ["shimmer", "Shimmer"], ["flicker", "Flicker"], ["drift", "Drift"]], (v) => { hs.animation = v; }, "Animation")),
      field("Visible", select(hs.when, [["always", "Always"], ["veil", "Only in the Veil"], ...LENSES.map((x) => [`lens:${x}`, `Only with the ${x} lens`] as [string, string])], (v) => { hs.when = v; }, "Visible when")),
      field("When tapped", select(hs.effect, EFFECTS, (v) => { hs.effect = v; hs.target = ""; }, "Effect")),
      targets[hs.effect] ? field("Which", select(hs.target, targets[hs.effect], (v) => { hs.target = v; }, "Effect target")) : null,
      remove);
  }
  const c = l.creatures[it.i];
  if (!c) return null;
  return h("div", { class: "lc-item" }, h("h3", {}, `Creature ${it.i + 1}`),
    field("Look", select(c.puppet, [["gargoyle", "Gargoyle puppet"], ["drainpipe", "Drainpipe puppet"], ["cat", "Cat puppet"], ["tall", "Tall shadow"], ["video", "Green-screen video"]], (v) => { c.puppet = v; }, "Creature look")),
    c.puppet === "video" ? field("Video clip", fileIn("Creature clip", "video/*", (k) => { c.videoKey = k; })) : null,
    field("Size", numIn(c.h, (v) => { c.h = Math.max(0.05, Math.min(1.2, v ?? 0.4)); }, "Size (fraction of photo height)", "0.01")),
    field("Character", select(c.character, opts(p.characters, (v) => v.name), (v) => { c.character = v; }, "Character")),
    field("Dialogue", select(c.dialogue, opts(p.dialogues, (v) => `with ${p.characters?.get(v.with)?.name ?? v.with}`), (v) => { c.dialogue = v; }, "Dialogue")),
    remove);
}

function drag(b: HTMLElement, host: HTMLElement, rect: () => { ox: number; oy: number; dw: number; dh: number }, set: (x: number, y: number) => void, done: () => void) {
  let moved = false;
  b.addEventListener("pointerdown", (e) => {
    e.preventDefault(); b.setPointerCapture(e.pointerId); moved = false;
    const move = (ev: PointerEvent) => {
      const r = rect(), bb = host.getBoundingClientRect();
      const x = Math.max(0, Math.min(1, (ev.clientX - bb.left - r.ox) / r.dw)), y = Math.max(0, Math.min(1, (ev.clientY - bb.top - r.oy) / r.dh));
      set(+x.toFixed(3), +y.toFixed(3)); moved = true;
      b.style.left = `${r.ox + x * r.dw - b.offsetWidth / 2}px`; b.style.top = `${r.oy + y * r.dh - b.offsetHeight / 2}px`;
    };
    const up = () => { b.removeEventListener("pointermove", move); b.removeEventListener("pointerup", up); done(); };
    b.addEventListener("pointermove", move); b.addEventListener("pointerup", up);
  });
  b.addEventListener("click", (e) => { e.stopPropagation(); if (!moved) done(); });
}

// ------------------------------------------------------------------ export / import

const enc = new TextEncoder();
const ext = (b: Blob) => (b.type.split("/")[1] ?? "bin").replace("jpeg", "jpg").replace("quicktime", "mov");

export async function buildPackage(list: LcLocation[], includePrivate: boolean, blobOf: (k: string) => Promise<Blob | undefined>): Promise<{ files: { name: string; data: Uint8Array }[]; skipped: number }> {
  const files: { name: string; data: Uint8Array }[] = [];
  let n = 0, skipped = 0;
  const places: Json[] = [], encounters: Json[] = [], creatorState: Json[] = [];
  const addAsset = async (key: string | undefined, dir: "img" | "video") => {
    if (!key) return undefined;
    const b = await blobOf(key);
    if (!b) return undefined;
    n += 1;
    const name = `assets/${dir}/${String(n).padStart(4, "0")}.${ext(b)}`;
    files.push({ name, data: new Uint8Array(await b.arrayBuffer()) });
    return name;
  };
  let idx = 500;
  for (const l of list) {
    if (l.private && !includePrivate) { skipped += 1; continue; }
    idx += 1;
    const placeId = `pl.lc-${idx}`, encId = `en.${idx}`;
    const image = await addAsset(l.imageKey, "img"), veilImage = await addAsset(l.veilKey, "img");
    const creatures: Json[] = [];
    for (const c of l.creatures) {
      const video = c.puppet === "video" ? await addAsset(c.videoKey, "video") : undefined;
      creatures.push({ puppet: c.puppet, x: c.x, y: c.y, h: c.h, ...(c.character ? { character: c.character } : {}), ...(c.dialogue ? { dialogue: c.dialogue } : {}), ...(video ? { video } : {}) });
    }
    const hotspots = l.hotspots.map((hs) => ({
      x: hs.x, y: hs.y, w: hs.w, h: hs.h, animation: hs.animation,
      ...(hs.when === "veil" ? { when: { veil: true } } : hs.when.startsWith("lens:") ? { when: { lens: hs.when.slice(5) } } : {}),
      effects: hs.effect !== "note" && hs.target ? [{ [hs.effect]: hs.target }] : [],
    }));
    places.push({ id: placeId, name: l.name, private: l.private, ...(l.lat !== null && l.lon !== null && !l.private ? { lat: l.lat, lon: l.lon } : {}), ...(l.private && includePrivate && l.lat !== null ? { lat: l.lat, lon: l.lon } : {}) });
    const presentation: Json = { type: hotspots.length ? "preparedScene" : "scene", ...(image ? { image } : {}), ...(veilImage ? { veilImage } : {}), ...(l.narration ? { narration: l.narration } : {}), ...(hotspots.length ? { hotspots } : {}), ...(creatures.length ? { creatures } : {}), ...(l.transition ? { veilTransition: l.transition } : {}) };
    encounters.push({ id: encId, place: placeId, once: false, channel: "optional", when: { always: true }, presentation, fallback: { ...presentation, type: "scene" },
      onComplete: [...l.puzzles.map((pz) => ({ offerPuzzle: pz })), ...l.creatures.filter((c) => c.dialogue).slice(0, 1).map((c) => ({ startDialogue: c.dialogue }))] });
    creatorState.push({ ...l, imageKey: image, veilKey: veilImage, creatures: l.creatures.map((c, i) => ({ ...c, videoKey: creatures[i].video })) });
  }
  const manifest = { format: "unquiet-mile-encounter-pack", formatVersion: 1, note: "Kit v1.1 draft. Test encounters made with the browser Location Creator. Dialogue, puzzle and object IDs refer to the sandbox exploration pack.", createdAt: new Date().toISOString(), places, encounters, creator: creatorState };
  files.unshift({ name: "manifest.json", data: enc.encode(JSON.stringify(manifest, null, 2)) });
  return { files, skipped };
}

async function exportPack() {
  const { files, skipped } = await buildPackage(ui.list, ui.includePrivate, (k) => get<Blob>(`blob:${k}`));
  const blob = zip(files);
  const a = h("a", { href: URL.createObjectURL(blob), download: "unquiet-mile-encounters.zip" }) as HTMLAnchorElement;
  document.body.append(a); a.click(); a.remove();
  ui.msg = `Exported ${files.length - 1} asset file(s) and ${ui.list.length - skipped} location(s).${skipped ? ` ${skipped} private location(s) left out.` : ""}`;
  rerender();
}

function importButton(): Child {
  const i = h("input", { type: "file", accept: ".zip,application/zip", "aria-label": "Import package", class: "hidden" }) as HTMLInputElement;
  i.addEventListener("change", async () => {
    const f = i.files?.[0];
    if (!f) return;
    try {
      const entries = unzip(await f.arrayBuffer());
      const man = JSON.parse(new TextDecoder().decode(entries.find((e) => e.name === "manifest.json")?.data ?? new Uint8Array()));
      if (man.format !== "unquiet-mile-encounter-pack") throw new Error("not an encounter package");
      const blobKey = async (name: string | undefined) => {
        const e = name ? entries.find((x) => x.name === name) : undefined;
        if (!e) return undefined;
        const type = name!.endsWith(".mp4") ? "video/mp4" : name!.endsWith(".webm") ? "video/webm" : name!.endsWith(".png") ? "image/png" : name!.endsWith(".webp") ? "image/webp" : "image/jpeg";
        return putBlob(new Blob([e.data as BlobPart], { type }));
      };
      let added = 0;
      for (const l of man.creator ?? []) {
        const loc: LcLocation = { ...l, id: `lc${Date.now().toString(36)}${added}`, imageKey: await blobKey(l.imageKey), veilKey: await blobKey(l.veilKey), creatures: [] };
        for (const c of l.creatures ?? []) loc.creatures.push({ ...c, videoKey: await blobKey(c.videoKey) });
        ui.list.push(loc); await save(loc); added += 1;
      }
      ui.msg = `Imported ${added} location(s).`;
    } catch (e) { ui.msg = `Couldn't import: ${(e as Error).message}`; }
    rerender();
  });
  return h("label", { class: "btn small ghost" }, "Import package", i);
}
