// Location Creator export: private places stay out unless asked; IDs and conditions map to the kit.
import { describe, expect, it } from "vitest";
import { buildPackage, type LcLocation } from "../src/ui/creator";
import { unzip, zip } from "../src/ui/zip";

const loc = (over: Partial<LcLocation>): LcLocation => ({
  id: "a", name: "Bench", lat: 38.4, lon: -122.8, private: false, notes: "", narration: "Odd.", transition: "creep", puzzles: ["pz.001"],
  hotspots: [{ x: 0.5, y: 0.5, w: 0.1, h: 0.1, animation: "pulse", when: "lens:cipher", effect: "giveEvidence", target: "ev.001" }],
  creatures: [{ puppet: "gargoyle", x: 0.3, y: 0.5, h: 0.4, character: "cc.001", dialogue: "dl.001" }], imageKey: "img", updated: "", ...over,
});
const blobs = async (k: string) => (k === "img" ? new Blob([new Uint8Array([1, 2, 3])], { type: "image/jpeg" }) : undefined);

describe("Location Creator package", () => {
  it("leaves private places out by default and maps hotspots to kit conditions", async () => {
    const { files, skipped } = await buildPackage([loc({}), loc({ id: "home", name: "Home", private: true })], false, blobs);
    expect(skipped).toBe(1);
    const man = JSON.parse(new TextDecoder().decode(files[0].data));
    expect(man.places).toHaveLength(1);
    expect(JSON.stringify(man)).not.toContain("Home");
    const en = man.encounters[0];
    expect(en.presentation.hotspots[0]).toMatchObject({ when: { lens: "cipher" }, effects: [{ giveEvidence: "ev.001" }] });
    expect(en.onComplete).toEqual([{ offerPuzzle: "pz.001" }, { startDialogue: "dl.001" }]);
    expect(en.presentation.image).toBe("assets/img/0001.jpg");
  });

  it("a private place included on purpose keeps its coordinates", async () => {
    const { files } = await buildPackage([loc({ private: true })], true, blobs);
    const man = JSON.parse(new TextDecoder().decode(files[0].data));
    expect(man.places[0]).toMatchObject({ private: true, lat: 38.4 });
  });

  it("zip round-trips", async () => {
    const files = [{ name: "a.txt", data: new TextEncoder().encode("hello") }, { name: "b/c.bin", data: new Uint8Array([0, 255, 7]) }];
    const back = unzip(await zip(files).arrayBuffer());
    expect(back.map((f) => f.name)).toEqual(["a.txt", "b/c.bin"]);
    expect(new TextDecoder().decode(back[0].data)).toBe("hello");
    expect([...back[1].data]).toEqual([0, 255, 7]);
  });
});
