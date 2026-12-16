// All game time is virtual: an ISO UTC instant plus the profile's IANA time zone.

export function addSeconds(iso: string, seconds: number): string {
  return new Date(Date.parse(iso) + seconds * 1000).toISOString();
}

export function secondsBetween(fromIso: string, toIso: string): number {
  return Math.floor((Date.parse(toIso) - Date.parse(fromIso)) / 1000);
}

const fmtCache = new Map<string, Intl.DateTimeFormat>();

/** Calendar date (YYYY-MM-DD) of an instant in a time zone. DST-safe: uses calendar dates, not 24 h blocks. */
export function localDate(iso: string, zone: string): string {
  let f = fmtCache.get(zone);
  if (!f) {
    f = new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" });
    fmtCache.set(zone, f);
  }
  return f.format(new Date(iso));
}

/** Day number of a YYYY-MM-DD date, for calendar arithmetic. */
export function dayNumber(date: string): number {
  const [y, m, d] = date.split("-").map(Number);
  return Math.floor(Date.UTC(y, m - 1, d) / 86_400_000);
}

export function dateFromDayNumber(n: number): string {
  return new Date(n * 86_400_000).toISOString().slice(0, 10);
}

/** The local Monday that starts the week containing this date. */
export function weekKey(date: string): string {
  const n = dayNumber(date);
  const dow = (new Date(n * 86_400_000).getUTCDay() + 6) % 7; // Monday = 0
  return dateFromDayNumber(n - dow);
}

export function isValidZone(zone: string): boolean {
  try {
    new Intl.DateTimeFormat("en-US", { timeZone: zone });
    return true;
  } catch {
    return false;
  }
}
