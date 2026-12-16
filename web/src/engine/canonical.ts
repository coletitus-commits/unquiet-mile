import { sha256Hex } from "./sha256";

/** JSON with object keys sorted, so equal states always serialise identically. */
export function canonicalJson(value: unknown): string {
  if (value === null || typeof value !== "object") {
    if (typeof value === "number" && !Number.isFinite(value)) throw new Error("non-finite number in canonical state");
    return JSON.stringify(value ?? null);
  }
  if (Array.isArray(value)) return "[" + value.map(canonicalJson).join(",") + "]";
  const obj = value as Record<string, unknown>;
  const keys = Object.keys(obj).filter((k) => obj[k] !== undefined).sort();
  return "{" + keys.map((k) => JSON.stringify(k) + ":" + canonicalJson(obj[k])).join(",") + "}";
}

export function digest(value: unknown): string {
  return sha256Hex(canonicalJson(value)).slice(0, 16);
}
