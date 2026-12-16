import { describe, expect, it } from "vitest";
import { sha256Hex } from "../src/engine/sha256";
import { distanceEntitlement, MM_PER_MILE } from "../src/engine/units";
import { localDate, weekKey } from "../src/engine/time";
import { canonicalJson } from "../src/engine/canonical";

describe("deterministic building blocks", () => {
  it("sha256 matches the standard test vectors", () => {
    expect(sha256Hex("abc")).toBe("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    expect(sha256Hex("")).toBe("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    expect(sha256Hex("a".repeat(1000))).toBe("41edece42d63e8d9bf515a9ba6932e1c20cbc9f5a5d134645adb5db1b9737ea3");
  });

  it("one mile is exactly 1,609,344 mm and awards round down on the aggregate", () => {
    expect(MM_PER_MILE).toBe(1_609_344);
    expect(distanceEntitlement(1_609_344)).toBe(100);
    expect(distanceEntitlement(3_218_688)).toBe(200);
    expect(distanceEntitlement(300_000)).toBe(18);
    expect(distanceEntitlement(16_093)).toBe(0);
    expect(distanceEntitlement(16_094)).toBe(1);
  });

  it("calendar dates follow the profile zone, including DST", () => {
    expect(localDate("2026-12-15T07:59:59Z", "America/Los_Angeles")).toBe("2026-12-14");
    expect(localDate("2026-12-15T08:00:00Z", "America/Los_Angeles")).toBe("2026-12-15");
    expect(weekKey("2026-12-16")).toBe("2026-12-14");
    expect(weekKey("2026-12-20")).toBe("2026-12-14");
    expect(weekKey("2026-12-21")).toBe("2026-12-21");
    expect(localDate("2026-03-08T10:30:00Z", "America/Los_Angeles")).toBe("2026-03-08");
  });

  it("canonical JSON sorts keys and is stable", () => {
    expect(canonicalJson({ b: 1, a: [2, { d: 3, c: 4 }] })).toBe('{"a":[2,{"c":4,"d":3}],"b":1}');
  });
});
