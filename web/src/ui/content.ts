// The sandbox bundle: test-only world, chart, exploration pack and sandbox config.
// Everything shipped to the public build comes from contract/fixtures/sandbox/ (allowlisted).

import world from "../../../contract/fixtures/sandbox/world.json";
import sim from "../../../contract/fixtures/sandbox/sim.json";
import sandbox from "../../../contract/fixtures/sandbox/sandbox.json";
import exploreCover from "../../../contract/fixtures/sandbox/explore-pack/cover.json";
import exploreCase from "../../../contract/fixtures/sandbox/explore-pack/case.json";
import { loadBundle, type Bundle } from "../engine";

const images = import.meta.glob("../../../contract/fixtures/sandbox/explore-pack/assets/img/*.{webp,png}", { eager: true, query: "?url", import: "default" }) as Record<string, string>;

const videos = import.meta.glob("../../../contract/fixtures/sandbox/explore-pack/assets/video/*.{mp4,webm}", { eager: true, query: "?url", import: "default" }) as Record<string, string>;

export function loadSandbox(): Bundle {
  return loadBundle({ world, sim, sandbox, cases: [{ cover: exploreCover, case: exploreCase }] }, { publicFixtureOnly: true });
}

/** Resolves a package-relative asset path ("assets/img/0001.webp") to a served URL, or null. */
export function assetUrl(path: unknown): string | null {
  if (typeof path !== "string" || path.includes("..")) return null;
  const all = { ...images, ...videos };
  const key = Object.keys(all).find((k) => k.endsWith("/explore-pack/" + path));
  return key ? all[key] : null;
}

export const BUILD = (import.meta.env.VITE_BUILD as string | undefined) ?? "dev";
