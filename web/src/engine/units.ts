/** One statute mile in millimetres, exactly (1,609.344 m). */
export const MM_PER_MILE = 1_609_344;
/** Fictional sovereigns earned per qualified mile (spec Q7). */
export const SOVEREIGNS_PER_MILE = 100;

/** Total distance award ever owed for a lifetime credited distance. Exact integer maths. */
export function distanceEntitlement(lifetimeMm: number): number {
  return Number((BigInt(lifetimeMm) * BigInt(SOVEREIGNS_PER_MILE)) / BigInt(MM_PER_MILE));
}

export function metresToMm(m: number): number {
  return Math.round(m * 1000);
}

/** Kit conditions are written in metres; compare in millimetres so 1 mile can be exact. */
export function kitMetresToMm(m: number): number {
  return Math.round(m * 1000);
}
