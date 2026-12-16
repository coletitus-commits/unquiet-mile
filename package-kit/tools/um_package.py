#!/usr/bin/env python3
"""
The Unquiet Mile package tool, format version 1.

    python um_package.py validate-world  WORLD_DIR_OR_.umworld
    python um_package.py validate        CASE_DIR_OR_.umcase  --world WORLD_DIR_OR_.umworld
    python um_package.py seal            CASE_DIR  OUT.umcase  --world WORLD_DIR_OR_.umworld
    python um_package.py pack-world      WORLD_DIR OUT.umworld
    python um_package.py unseal          IN.umcase OUT_DIR      (test cases only)

Needs Python 3.9+ and the 'jsonschema' package (pip install jsonschema).
Pillow is optional; with it, image sizes are checked too.

SPOILER SAFETY: every message this tool prints names things only by ID
(st.014, b.003, assets/aud/0031.ogg) and field path. It never prints story
text, names or descriptions, so the report is safe for the player to read.
Sealing is obfuscation against accidental peeking, not real encryption.
"""
import argparse
import hashlib
import io
import json
import os
import re
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
SCHEMA_CANDIDATES = [HERE / "unquiet-mile.schema.json", HERE.parent / "schema" / "unquiet-mile.schema.json"]
SEAL_MAGIC = b"UMSEAL1\n"
SEAL_KEY = b"unquiet-mile/accidental-spoiler-guard/v1 (not a secret)"
PLACEHOLDERS = {
    "investigator.name", "investigator.address", "investigator.title",
    "stats.today_miles", "stats.week_miles", "stats.case_miles", "stats.lifetime_miles", "case.day",
}
SIZE_LIMITS = {"img": 3_000_000, "aud": 8_000_000, "mdl": 8_000_000, "vid": 25_000_000}
INTENSITIES = ["gentle", "standard", "intense"]


# ---------------------------------------------------------------- utilities

class Report:
    def __init__(self):
        self.errors, self.warnings, self.notes = [], [], []

    def error(self, where, msg):
        self.errors.append(f"ERROR   [{where}] {msg}")

    def warn(self, where, msg):
        self.warnings.append(f"WARNING [{where}] {msg}")

    def note(self, where, msg):
        self.notes.append(f"NOTE    [{where}] {msg}")

    def print(self, title):
        print(f"== {title} ==")
        for line in self.errors + self.warnings + self.notes:
            print(line)
        status = "PASS" if not self.errors else "FAIL"
        print(f"-- {status}: {len(self.errors)} error(s), {len(self.warnings)} warning(s), {len(self.notes)} note(s)")
        return not self.errors


def keystream_xor(data: bytes) -> bytes:
    out = bytearray(len(data))
    block = 0
    for start in range(0, len(data), 32):
        ks = hashlib.sha256(SEAL_KEY + block.to_bytes(8, "big")).digest()
        chunk = data[start:start + 32]
        out[start:start + len(chunk)] = bytes(a ^ b for a, b in zip(chunk, ks))
        block += 1
    return bytes(out)


class Source:
    """A package as a mapping of relative path -> bytes, from a folder or a zip."""

    def __init__(self, files):
        self.files = files

    @staticmethod
    def open(path):
        p = Path(path)
        if p.is_dir():
            files = {}
            for f in p.rglob("*"):
                if f.is_file() and not any(part.startswith(".") for part in f.relative_to(p).parts):
                    files[f.relative_to(p).as_posix()] = f.read_bytes()
            return Source(files)
        with zipfile.ZipFile(p) as z:
            files = {n: z.read(n) for n in z.namelist() if not n.endswith("/")}
        if "sealed.bin" in files:
            blob = files.pop("sealed.bin")
            if not blob.startswith(SEAL_MAGIC):
                raise SystemExit("sealed.bin is not a recognised sealed payload")
            inner = keystream_xor(blob[len(SEAL_MAGIC):])
            with zipfile.ZipFile(io.BytesIO(inner)) as z:
                for n in z.namelist():
                    if not n.endswith("/"):
                        files[n] = z.read(n)
        return Source(files)

    def json(self, name, report):
        if name not in self.files:
            report.error(name, "file missing")
            return None
        try:
            return json.loads(self.files[name].decode("utf-8"))
        except Exception as e:  # message may quote content; keep only the position
            pos = getattr(e, "pos", None)
            report.error(name, f"not valid JSON (UTF-8) near character {pos}")
            return None


def load_schema():
    for c in SCHEMA_CANDIDATES:
        if c.exists():
            return json.loads(c.read_text("utf-8"))
    raise SystemExit("unquiet-mile.schema.json not found next to the tool or in ../schema/")


def schema_check(doc, defname, schema, report, label):
    try:
        from jsonschema import Draft202012Validator
    except ImportError:
        raise SystemExit("Please install jsonschema:  pip install jsonschema")
    root = dict(schema)
    root["$ref"] = f"#/$defs/{defname}"
    v = Draft202012Validator(root)
    for err in sorted(v.iter_errors(doc), key=lambda e: list(e.absolute_path)):
        path = "/".join(str(x) for x in err.absolute_path) or "(root)"
        # Never echo the offending value: describe the rule that failed.
        rule = err.validator
        detail = {
            "required": "a required field is missing",
            "additionalProperties": "has a field that the format does not allow",
            "pattern": "ID or path does not follow the naming rule",
            "enum": "value is not one of the allowed options",
            "const": "value must be exactly the documented constant",
            "type": "wrong type of value",
            "oneOf": "does not match any allowed shape (check text variants or asset paths)",
            "anyOf": "does not match any allowed shape",
            "minItems": "list is too short",
            "maxLength": "text is too long",
            "minProperties": "a condition/effect object must have exactly one key",
            "maxProperties": "a condition/effect object must have exactly one key",
        }.get(rule, f"fails rule '{rule}'")
        report.error(f"{label}:{path}", detail)


def walk_text(value, fn):
    if isinstance(value, str):
        fn(value)
    elif isinstance(value, dict):
        for v in value.values():
            walk_text(v, fn)
    elif isinstance(value, list):
        for v in value:
            walk_text(v, fn)


def assets_in(value, out):
    if isinstance(value, str):
        if value.startswith("assets/"):
            out.add(value)
    elif isinstance(value, dict):
        for v in value.values():
            assets_in(v, out)
    elif isinstance(value, list):
        for v in value:
            assets_in(v, out)


def check_assets(src, referenced, report, label, case_mode):
    present = {p for p in src.files if p.startswith("assets/")}
    for a in sorted(referenced - present):
        report.error(label, f"missing asset {a}")
    for a in sorted(present - referenced):
        report.warn(label, f"asset not referenced anywhere: {a}")
    for a in sorted(present):
        kind = a.split("/")[1] if a.count("/") >= 2 else "?"
        if kind not in SIZE_LIMITS:
            report.error(label, f"asset in unknown folder: {a}")
            continue
        if case_mode and not re.match(r"^assets/(img|aud|mdl|vid)/[0-9]{4}\.(webp|png|jpg|ogg|glb|mp4)$", a):
            report.error(label, f"case asset filename must be numbered, e.g. assets/{kind}/0007.ext: {a}")
        size = len(src.files[a])
        if size > SIZE_LIMITS[kind]:
            report.error(label, f"{a} is {size // 1000} KB; limit for {kind} is {SIZE_LIMITS[kind] // 1000} KB")
        if kind == "img":
            try:
                from PIL import Image
                with Image.open(io.BytesIO(src.files[a])) as im:
                    if max(im.size) > 4096:
                        report.error(label, f"{a} is {im.size[0]}x{im.size[1]}; longest side must be <= 4096")
            except ImportError:
                pass
            except Exception:
                report.error(label, f"{a} could not be read as an image")
        if kind == "mdl" and not src.files[a][:4] == b"glTF":
            report.error(label, f"{a} is not a binary glTF (GLB) file")
        if kind == "aud" and a.endswith(".ogg") and not src.files[a][:4] == b"OggS":
            report.error(label, f"{a} is not an Ogg file")


# ---------------------------------------------------------------- world

def validate_world(path, report, schema):
    src = Source.open(path)
    world = src.json("world.json", report)
    if world is None:
        return None, src
    schema_check(world, "world", schema, report, "world.json")
    if report.errors:
        return world, src
    seen = set()
    for group in ("districts", "places", "characters", "institutions", "commendations"):
        for item in world.get(group, []):
            if item["id"] in seen:
                report.error(item["id"], "duplicate ID")
            seen.add(item["id"])
    districts = {d["id"] for d in world["districts"]}
    places = {p["id"] for p in world["places"]}
    for p in world["places"]:
        if p["district"] not in districts:
            report.error(p["id"], f"unknown district {p['district']}")
        if p.get("locationId") is None:
            report.note(p["id"], "not bound to a Location Creator location yet")
    for i in world.get("institutions", []):
        if i.get("place") and i["place"] not in places:
            report.error(i["id"], f"unknown place {i['place']}")
    roles = [c["role"] for c in world["characters"]]
    if "narrator" not in roles:
        report.warn("characters", "no character with role 'narrator'")
    refs = set()
    assets_in(world, refs)
    check_assets(src, refs, report, "assets", case_mode=False)
    return world, src


# ---------------------------------------------------------------- conditions & effects

def cond_refs(c, out):
    """Collect (kind, id) references from a condition."""
    if not isinstance(c, dict):
        return
    for k, v in c.items():
        if k in ("all", "any"):
            for x in v:
                cond_refs(x, out)
        elif k == "not":
            cond_refs(v, out)
        elif k in ("flag", "evidence", "proven", "claimed", "beat", "chapter", "puzzle", "encounter", "caseCompleted", "worldFlag"):
            out.append((k, v))
        elif k in ("visits", "daysSinceVisit"):
            out.append(("place", v["place"]))
        elif k == "relationship":
            out.append(("character", v["character"]))


def effect_refs(e, out):
    (k, v), = e.items()
    simple = {"setFlag": "flag", "clearFlag": "flag", "giveEvidence": "evidence", "prove": "statement",
              "pinHypothesis": "statement", "revealAnomaly": "statement", "playLine": "line", "sendLetter": "letter", "startDialogue": "dialogue",
              "offerPuzzle": "puzzle", "completeBeat": "beat", "commendation": "commendation"}
    if k in simple:
        out.append((simple[k], v))
    elif k == "assert":
        out += [("statement", v["statement"]), ("character", v["by"])]
    elif k == "setPlaceState":
        out += [("place", v["place"]), ("placeState", v["state"])]
    elif k == "revealPlace":
        out.append(("place", v["place"]))
    elif k == "relationship":
        out.append(("character", v["character"]))


class Sim:
    """Optimistic play-through used to prove that essential content is reachable."""

    def __init__(self, case, mode, can_visit):
        self.case, self.mode, self.can_visit = case, mode, can_visit
        self.flags, self.evidence, self.proven, self.claimed = set(), set(), set(), set()
        self.beats, self.chapters, self.puzzles, self.encounters = set(), set(), set(), set()
        self.visits, self.day, self.lines, self.letters = {}, 1, set(), set()
        self.dialogues = {d["id"]: d for d in case.get("dialogues", [])}
        self.puzzle_defs = {p["id"]: p for p in case.get("puzzles", [])}
        self.letter_defs = {l["id"]: l for l in case.get("letters", [])}

    def cond(self, c):
        (k, v), = c.items()
        if k == "all": return all(self.cond(x) for x in v)
        if k == "any": return any(self.cond(x) for x in v)
        if k == "not": return not self.cond(v)
        if k == "always": return True
        if k == "flag": return v in self.flags
        if k == "worldFlag": return False
        if k == "evidence": return v in self.evidence
        if k == "proven": return v in self.proven
        if k == "claimed": return v in self.claimed or v in self.proven
        if k == "beat": return v in self.beats
        if k == "chapter": return v in self.chapters
        if k == "puzzle": return v in self.puzzles
        if k == "encounter": return v in self.encounters
        if k == "distance": return True
        if k == "visits":
            n = self.visits.get(v["place"], 0)
            return n >= v.get("atLeast", 0) and n <= v.get("atMost", 10**9)
        if k == "daysSinceVisit": return self.visits.get(v["place"], 0) > 0
        if k == "caseDay": return v.get("atLeast", 1) <= self.day <= v.get("atMost", 10**9)
        if k == "mode": return v == self.mode
        if k == "intensity": return INTENSITIES.index(v["atLeast"]) <= INTENSITIES.index("standard")
        if k == "caseCompleted": return False
        if k == "relationship": return True
        if k in ("daylight", "chance"): return True
        return False

    def apply(self, effects):
        for e in effects or []:
            (k, v), = e.items()
            if k == "setFlag": self.flags.add(v)
            elif k == "clearFlag": self.flags.discard(v)
            elif k == "giveEvidence": self.evidence.add(v)
            elif k == "assert": self.claimed.add(v["statement"])
            elif k == "prove": self.proven.add(v)
            elif k == "revealAnomaly": self.claimed.add(v)
            elif k == "completeBeat": self.beats.add(v)
            elif k == "playLine": self.lines.add(v)
            elif k == "openConclusion": self.flags.add("__conclusion")
            elif k == "sendLetter" and v not in self.letters:
                self.letters.add(v)
                self.apply(self.letter_defs.get(v, {}).get("effects"))
            elif k == "startDialogue" and v in self.dialogues:
                d = self.dialogues[v]
                if self.mode == "expedition":
                    self.apply(d["autoResolve"]["effects"])
                else:
                    for n in d["nodes"]:
                        self.apply(n.get("effects"))
                        for ch in n.get("choices", []):
                            self.apply(ch.get("effects"))
            elif k == "offerPuzzle" and v in self.puzzle_defs and v not in self.puzzles:
                p = self.puzzle_defs[v]
                self.puzzles.add(v)
                self.apply(p["autoResolve"]["effects"] if self.mode == "expedition" else p["onSolve"])

    def snapshot(self):
        return (len(self.flags), len(self.evidence), len(self.proven), len(self.claimed), len(self.beats),
                len(self.chapters), len(self.puzzles), len(self.encounters), sum(self.visits.values()), self.day)

    def run(self):
        case = self.case
        places = sorted({e["place"] for e in case.get("encounters", [])})
        for _ in range(400):
            before = self.snapshot()
            for ch in case["chapters"]:
                if ch["id"] not in self.chapters and self.cond(ch["unlock"]):
                    self.chapters.add(ch["id"])
            for b in case["beats"]:
                if b["id"] not in self.beats and b["chapter"] in self.chapters and self.cond(b["unlock"]):
                    self.beats.add(b["id"])
                    self.apply(b.get("effects"))
            for p in case.get("proofs", []):
                if self.cond(p["when"]):
                    self.proven.add(p["statement"])
            for en in case.get("encounters", []):
                if en["id"] in self.encounters:
                    continue
                fire = False
                if self.can_visit:
                    fire = self.cond(en["when"])
                elif en.get("remote"):
                    fire = self.cond(en["remote"]["when"])
                if fire:
                    self.encounters.add(en["id"])
                    self.apply(en.get("onComplete"))
                    for h in en["presentation"].get("hotspots", []):
                        self.apply(h.get("effects"))
            if self.can_visit:
                for pl in places:
                    if self.visits.get(pl, 0) < 6:
                        self.visits[pl] = self.visits.get(pl, 0) + 1
            if self.day < 30:
                self.day += 1
            if self.snapshot() == before:
                break
        return self


# ---------------------------------------------------------------- case

def validate_case(path, world_path, report, schema):
    wrep = Report()
    world, _ = validate_world(world_path, wrep, schema)
    if wrep.errors or world is None:
        report.error("world", "the world pack has errors; run validate-world first")
        return None, None
    src = Source.open(path)
    cover = src.json("cover.json", report)
    case = src.json("case.json", report)
    if cover is None or case is None:
        return cover, case
    schema_check(cover, "cover", schema, report, "cover.json")
    schema_check(case, "case", schema, report, "case.json")
    if report.errors:
        return cover, case

    if cover["id"] != case["id"]:
        report.error("cover.json", "cover id and case id differ")
    if cover["world"] != world["id"]:
        report.error("cover.json", "case targets a different world pack")

    world_places = {p["id"] for p in world["places"]}
    world_chars = {c["id"] for c in world["characters"]}
    world_comm = {c["id"] for c in world.get("commendations", [])}

    # ---- ID registry
    reg = {}
    def register(kind, items, key="id"):
        reg.setdefault(kind, set())
        for it in items:
            i = it[key]
            if i in reg[kind]:
                report.error(i, "duplicate ID")
            reg[kind].add(i)
    register("statement", case["statements"])
    register("evidence", case["evidence"])
    register("chapter", case["chapters"])
    register("beat", case["beats"])
    register("line", case["lines"])
    register("letter", case.get("letters", []))
    register("dialogue", case.get("dialogues", []))
    register("puzzle", case.get("puzzles", []))
    register("placeState", case.get("placeStates", []))
    register("encounter", case.get("encounters", []))
    register("rivalStage", [s for r in case.get("rivals", []) for s in r["stages"]])
    register("question", case["conclusion"]["questions"])
    register("answer", [a for q in case["conclusion"]["questions"] for a in q["answers"]])
    register("outcome", case["conclusion"]["outcomes"])
    register("foreshadow", case.get("foreshadow", []))
    case_chars = {c["id"] for c in case.get("characters", [])}
    for c in case.get("characters", []):
        if c["id"].startswith("c.") and c["id"] not in world_chars:
            report.error(c["id"], "recurring character not in the world pack")
        if c["id"].startswith("cc.") and not c.get("name"):
            report.error(c["id"], "case character needs a name")
    reg["character"] = world_chars | case_chars
    reg["place"] = world_places
    reg["commendation"] = world_comm
    ps_place = {s["id"]: s["place"] for s in case.get("placeStates", [])}

    # ---- gather every condition and effect with its location
    conds, effs = [], []
    def C(where, c):
        if c is not None: conds.append((where, c))
    def E(where, es):
        for e in es or []: effs.append((where, e))
    for ch in case["chapters"]: C(ch["id"], ch["unlock"])
    for b in case["beats"]:
        C(b["id"], b["unlock"]); E(b["id"], b.get("effects"))
        if b["chapter"] not in reg["chapter"]:
            report.error(b["id"], f"unknown chapter {b['chapter']}")
    for p in case.get("proofs", []):
        C(f"proof:{p['statement']}", p["when"])
    for c in case.get("characters", []):
        for k in c.get("knowledge", []):
            C(c["id"], k.get("shares"))
    for ev in case["evidence"]:
        for it in ev.get("interpretations", []):
            C(ev["id"], it.get("when"))
    for ln in case["lines"]: C(ln["id"], ln.get("when"))
    for lt in case.get("letters", []): E(lt["id"], lt.get("effects"))
    for d in case.get("dialogues", []):
        E(d["id"], d["autoResolve"]["effects"])
        for n in d["nodes"]:
            E(f"{d['id']}/{n['id']}", n.get("effects"))
            for ch in n.get("choices", []):
                C(f"{d['id']}/{n['id']}", ch.get("when")); E(f"{d['id']}/{n['id']}", ch.get("effects"))
    for pz in case.get("puzzles", []):
        E(pz["id"], pz["onSolve"]); E(pz["id"], pz["autoResolve"]["effects"])
    for s in case.get("placeStates", []): C(s["id"], s["when"])
    for en in case.get("encounters", []):
        C(en["id"], en["when"]); E(en["id"], en.get("onComplete"))
        for pres in (en["presentation"], en.get("fallback") or {}):
            for h in pres.get("hotspots", []):
                C(en["id"], h.get("when")); E(en["id"], h.get("effects"))
        if en.get("remote"): C(en["id"] + "/remote", en["remote"]["when"])
    for r in case.get("rivals", []):
        for s in r["stages"]: C(s["id"], s["when"])
    con = case["conclusion"]
    C("conclusion", con["available"])
    for q in con["questions"]:
        for a in q["answers"]: C(a["id"], a.get("visibleWhen"))
    for o in con["outcomes"]: E(o["id"], o["effects"])
    for f in case.get("foreshadow", []): C(f["id"], f["hiddenUntil"])
    for w in case.get("exports", {}).get("worldFlags", []): C(w["id"], w["when"])

    # ---- reference integrity
    set_flags = set()
    for where, e in effs:
        refs = []
        effect_refs(e, refs)
        for kind, i in refs:
            if kind == "flag":
                set_flags.add(i)
                continue
            if i not in reg.get(kind, set()):
                report.error(where, f"effect refers to unknown {kind} {i}")
        if "setPlaceState" in e:
            v = e["setPlaceState"]
            if ps_place.get(v["state"]) not in (None, v["place"]):
                report.error(where, f"{v['state']} belongs to a different place")
    used_flags = set()
    for where, c in conds:
        refs = []
        cond_refs(c, refs)
        for kind, i in refs:
            if kind == "flag":
                used_flags.add(i)
            elif kind == "caseCompleted":
                if i == case["id"]:
                    report.error(where, "a case cannot depend on its own completion")
            elif kind == "worldFlag":
                pass
            elif kind == "statement" or kind in ("proven", "claimed"):
                if i not in reg["statement"]:
                    report.error(where, f"condition refers to unknown statement {i}")
            else:
                key = {"evidence": "evidence", "beat": "beat", "chapter": "chapter", "puzzle": "puzzle",
                       "encounter": "encounter", "place": "place", "character": "character"}[kind]
                if i not in reg[key]:
                    report.error(where, f"condition refers to unknown {key} {i}")
    for f in sorted(used_flags - set_flags):
        report.error(f, "flag is tested but never set")
    for f in sorted(set_flags - used_flags):
        report.warn(f, "flag is set but never tested")

    # ---- speakers, dialogue graphs, puzzles, places
    for ln in case["lines"]:
        if ln["speaker"] not in reg["character"]:
            report.error(ln["id"], f"unknown speaker {ln['speaker']}")
    for lt in case.get("letters", []):
        if lt["from"] not in reg["character"]:
            report.error(lt["id"], f"unknown sender {lt['from']}")
    line_refs = set()
    for d in case.get("dialogues", []):
        nodes = {n["id"]: n for n in d["nodes"]}
        if len(nodes) != len(d["nodes"]):
            report.error(d["id"], "duplicate node IDs")
        if d["with"] not in reg["character"]:
            report.error(d["id"], f"unknown character {d['with']}")
        if d["start"] not in nodes:
            report.error(d["id"], "start node missing")
        line_refs.add(d["autoResolve"]["recap"])
        reach, stack = set(), [d["start"]]
        while stack:
            n = stack.pop()
            if n in reach or n not in nodes:
                continue
            reach.add(n)
            node = nodes[n]
            line_refs.add(node["line"])
            if not (node.get("next") or node.get("end") or node.get("choices")):
                report.error(f"{d['id']}/{n}", "node has no next, end or choices")
            for nxt in [node.get("next")] + [c.get("next") for c in node.get("choices", [])]:
                if nxt:
                    if nxt not in nodes:
                        report.error(f"{d['id']}/{n}", f"next node {nxt} missing")
                    stack.append(nxt)
            for c in node.get("choices", []):
                if not (c.get("next") or c.get("end")):
                    report.error(f"{d['id']}/{n}", "a choice has neither next nor end")
        for n in sorted(set(nodes) - reach):
            report.warn(f"{d['id']}/{n}", "node is unreachable")
        if not any(nodes[n].get("end") or any(c.get("end") for c in nodes[n].get("choices", [])) for n in reach):
            report.error(d["id"], "conversation never ends")
    for pz in case.get("puzzles", []):
        line_refs.add(pz["autoResolve"]["recap"])
        opts = pz.get("options", [])
        if pz["type"] in ("choice", "order") and not opts:
            report.error(pz["id"], "choice/order puzzle needs options")
        if pz["type"] == "choice" and not (isinstance(pz["answer"], int) and 0 <= pz["answer"] < len(opts)):
            report.error(pz["id"], "answer must be the index of one option")
        if pz["type"] == "order" and not (isinstance(pz["answer"], list) and sorted(pz["answer"]) == list(range(len(opts)))):
            report.error(pz["id"], "answer must list every option index once")
    used_places = set()
    for s in case.get("placeStates", []):
        used_places.add(s["place"])
        if s["place"] not in world_places:
            report.error(s["id"], f"unknown place {s['place']}")
    for en in case.get("encounters", []):
        used_places.add(en["place"])
        if en["place"] not in world_places:
            report.error(en["id"], f"unknown place {en['place']}")
        pres = en["presentation"]
        for p in (pres, en.get("fallback") or {}):
            if p.get("line"): line_refs.add(p["line"])
            if p.get("letter") and p["letter"] not in reg["letter"]:
                report.error(en["id"], f"unknown letter {p['letter']}")
        if pres["type"] in ("arObject",) and not pres.get("model"):
            report.error(en["id"], "arObject needs a model")
        if pres["type"] in ("preparedScene", "compare") and not pres.get("image"):
            report.error(en["id"], f"{pres['type']} needs an image")
        if pres["type"] == "compare" and not pres.get("imageAfter"):
            report.error(en["id"], "compare needs imageAfter")
        if en.get("essential"):
            if not en.get("fallback"):
                report.error(en["id"], "essential encounter needs a non-AR fallback")
            elif en["fallback"]["type"] in ("arObject", "apparition"):
                report.error(en["id"], "fallback must not need AR")
            if not en.get("remote"):
                report.error(en["id"], "essential encounter needs a remote alternative")
        r = en.get("remote") or {}
        if r.get("line"): line_refs.add(r["line"])
        if r.get("letter") and r["letter"] not in reg["letter"]:
            report.error(en["id"], f"unknown letter {r['letter']}")
    for where, c in conds:
        refs = []
        cond_refs(c, refs)
        used_places |= {i for k, i in refs if k == "place"}
    for where, e in effs:
        refs = []
        effect_refs(e, refs)
        used_places |= {i for k, i in refs if k == "place"}
    declared = set(cover["placesUsed"])
    for p in sorted(used_places - declared):
        report.error("cover.json", f"place {p} is used but not listed in placesUsed")
    for p in sorted(declared - world_places):
        report.error("cover.json", f"placesUsed lists unknown place {p}")
    if cover["placesUsed"] != sorted(cover["placesUsed"]):
        report.error("cover.json", "placesUsed must be alphabetical (order must not hint at the route)")
    if len(case["chapters"]) != cover["chapters"]:
        report.error("cover.json", "chapter count differs from case.json")

    # ---- evidence / rivals / conclusion
    for ev in case["evidence"]:
        for it in ev.get("interpretations", []):
            line_refs.add(it["line"])
            if it["character"] not in reg["character"]:
                report.error(ev["id"], f"unknown character {it['character']}")
    for r in case.get("rivals", []):
        if r["character"] not in reg["character"]:
            report.error("rivals", f"unknown rival {r['character']}")
        for s in r["stages"]:
            for st in s["backs"]:
                if st not in reg["statement"]:
                    report.error(s["id"], f"unknown statement {st}")
            if s.get("line"): line_refs.add(s["line"])
            if s.get("letter") and s["letter"] not in reg["letter"]:
                report.error(s["id"], f"unknown letter {s['letter']}")
    for key in ("intro", "epilogue"):
        if con.get(key): line_refs.add(con[key])
    anomalies = {s["id"] for s in case["statements"] if s.get("anomaly")}
    for st in con.get("lingering", []):
        if st not in anomalies:
            report.error("conclusion", f"lingering {st} is not marked as an anomaly")
    for q in con["questions"]:
        for a in q["answers"]:
            if a.get("statement") and a["statement"] not in reg["statement"]:
                report.error(a["id"], f"unknown statement {a['statement']}")
    q_answers = {q["id"]: {a["id"] for a in q["answers"]} for q in con["questions"]}
    catch_all = False
    for o in con["outcomes"]:
        if not o["match"]:
            catch_all = True
        for qid, ans in o["match"].items():
            if qid not in q_answers:
                report.error(o["id"], f"unknown question {qid}")
                continue
            for a in ans:
                if a not in q_answers[qid]:
                    report.error(o["id"], f"answer {a} does not belong to {qid}")
        for ev in o.get("requireCited", []):
            if ev not in reg["evidence"]:
                report.error(o["id"], f"unknown evidence {ev}")
    if not catch_all:
        report.error("conclusion", "needs a catch-all outcome (match: {}) listed last")
    elif con["outcomes"][-1]["match"]:
        report.error("conclusion", "the catch-all outcome must be listed last")
    for p in case.get("proofs", []):
        st = next((s for s in case["statements"] if s["id"] == p["statement"]), None)
        if st is None:
            report.error("proofs", f"unknown statement {p['statement']}")
        elif st["truth"] == "false":
            report.error(p["statement"], "a proof rule exists for a statement marked false")
    for c in case.get("characters", []):
        for k in c.get("knowledge", []):
            if k["statement"] not in reg["statement"]:
                report.error(c["id"], f"unknown statement {k['statement']}")
    for where, e in effs:
        if "revealAnomaly" in e and e["revealAnomaly"] not in anomalies:
            report.error(where, f"revealAnomaly target {e['revealAnomaly']} is not marked as an anomaly")
    for w in case.get("exports", {}).get("worldFlags", []):
        if not w["id"].startswith("w." + case["id"].split(".", 1)[1] + "."):
            report.error(w["id"], "world flag must be named w.<case slug>.###")

    # ---- line usage
    for where, e in effs:
        if "playLine" in e: line_refs.add(e["playLine"])
    for i in sorted(line_refs - reg["line"]):
        report.error(i, "line referenced but not defined")
    for ln in case["lines"]:
        if ln["id"] not in line_refs and "when" not in ln:
            report.warn(ln["id"], "line is never played (no reference and no 'when')")

    # ---- text checks: placeholders, notifications
    def check_placeholders(where, value):
        def f(s):
            for m in re.findall(r"\{([^{}]*)\}", s):
                if m not in PLACEHOLDERS:
                    report.error(where, f"unknown placeholder {{{m}}}")
        walk_text(value, f)
    for group in ("statements", "evidence", "lines", "letters", "puzzles", "foreshadow"):
        for it in case.get(group, []):
            check_placeholders(it["id"], {k: v for k, v in it.items() if k in ("text", "description", "examine", "body", "prompt", "subject")})
    names = [c["name"].lower() for c in case.get("characters", []) if c.get("name")]
    names += [e["name"].lower() for e in case["evidence"]]
    for group in ("lines", "letters", "encounters"):
        for it in case.get(group, []):
            n = it.get("notification")
            if n and any(nm and nm in n.lower() for nm in names):
                report.error(it["id"], "notification preview contains a case character or evidence name")
    for lt in case.get("letters", []):
        if lt.get("channel") in ("rival",) and lt["from"] not in reg["character"]:
            report.error(lt["id"], "rival letter from unknown character")

    # ---- assets
    refs = set()
    assets_in(case, refs)
    check_assets(src, refs, report, "assets", case_mode=True)
    missing_audio = sum(1 for ln in case["lines"] if not ln.get("audio"))
    if missing_audio:
        report.note("lines", f"{missing_audio} line(s) have no audio yet; the app will use text-to-speech")

    if report.errors:
        return cover, case

    # ---- reachability
    essential = {b["id"] for b in case["beats"] if b.get("essential")}
    for label, mode, visit in (("expedition, all places visited", "expedition", True),
                               ("expedition, no places visited (remote alternatives)", "expedition", False),
                               ("detective, all places visited", "detective", True)):
        sim = Sim(case, mode, visit).run()
        for b in sorted(essential - sim.beats):
            report.error(b, f"essential beat unreachable in: {label}")
        if not sim.cond(con["available"]):
            report.error("conclusion", f"final theory never becomes available in: {label}")
        if mode == "detective":
            for b in sorted({b["id"] for b in case["beats"]} - sim.beats - essential):
                report.warn(b, "optional beat is unreachable even in the most generous play-through")
            for en in sorted(reg["encounter"] - sim.encounters):
                report.warn(en, "encounter is unreachable even in the most generous play-through")
            for ev in sorted(reg["evidence"] - sim.evidence):
                report.warn(ev, "evidence can never be obtained")
    return cover, case


# ---------------------------------------------------------------- packing

def write_zip(path, files, compress=True):
    mode = zipfile.ZIP_DEFLATED if compress else zipfile.ZIP_STORED
    with zipfile.ZipFile(path, "w", mode) as z:
        for name in sorted(files):
            info = zipfile.ZipInfo(name, date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = mode
            z.writestr(info, files[name])


def seal(case_dir, out, world, schema):
    report = Report()
    validate_case(case_dir, world, report, schema)
    ok = report.print("validate before sealing")
    if not ok:
        raise SystemExit("Not sealed: fix the errors above first.")
    src = Source.open(case_dir)
    inner = io.BytesIO()
    write_zip(inner, {k: v for k, v in src.files.items() if k != "cover.json"})
    files = {"cover.json": src.files["cover.json"], "sealed.bin": SEAL_MAGIC + keystream_xor(inner.getvalue())}
    write_zip(out, files)
    digest = hashlib.sha256(Path(out).read_bytes()).hexdigest()[:16]
    print(f"Sealed -> {out}  ({Path(out).stat().st_size // 1000} KB, sha256 {digest})")


def pack_world(world_dir, out, schema):
    report = Report()
    validate_world(world_dir, report, schema)
    if not report.print("validate world"):
        raise SystemExit("Not packed: fix the errors above first.")
    write_zip(out, Source.open(world_dir).files)
    print(f"Packed -> {out}")


def unseal(path, out_dir, force):
    src = Source.open(path)
    cover = json.loads(src.files["cover.json"])
    if not cover.get("testCase") and not force:
        raise SystemExit("Refusing: this is a real case. Unsealing it would show you its contents.")
    for name, data in src.files.items():
        target = Path(out_dir) / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
    print(f"Unsealed test case -> {out_dir}")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    a = sub.add_parser("validate-world"); a.add_argument("world")
    a = sub.add_parser("validate"); a.add_argument("case"); a.add_argument("--world", required=True)
    a = sub.add_parser("seal"); a.add_argument("case_dir"); a.add_argument("out"); a.add_argument("--world", required=True)
    a = sub.add_parser("pack-world"); a.add_argument("world_dir"); a.add_argument("out")
    a = sub.add_parser("unseal"); a.add_argument("case"); a.add_argument("out_dir"); a.add_argument("--i-accept-spoilers", action="store_true")
    args = ap.parse_args()
    schema = load_schema()
    if args.cmd == "validate-world":
        r = Report(); validate_world(args.world, r, schema); sys.exit(0 if r.print("world") else 1)
    if args.cmd == "validate":
        r = Report(); validate_case(args.case, args.world, r, schema); sys.exit(0 if r.print("case") else 1)
    if args.cmd == "seal":
        seal(args.case_dir, args.out, args.world, schema)
    if args.cmd == "pack-world":
        pack_world(args.world_dir, args.out, schema)
    if args.cmd == "unseal":
        unseal(args.case, args.out_dir, args.i_accept_spoilers)


if __name__ == "__main__":
    main()
