import type { RoutineOccurrence } from "@/services/routines";
import { addDays } from "@/lib/routines";
import { getLocalDateKey, parseDateStrLocal } from "@/lib/timezone";

// All days are YYYY-MM-DD routine days. Weeks start on Monday.

export function startOfWeek(day: string): string {
  return addDays(day, -((parseDateStrLocal(day).getDay() + 6) % 7));
}

export function weekDays(day: string): string[] {
  const monday = startOfWeek(day);
  return Array.from({ length: 7 }, (_, i) => addDays(monday, i));
}

/** Whole weeks covering the month of the day, so 28, 35 or 42 days */
export function monthGridDays(day: string): string[] {
  const date = parseDateStrLocal(day);
  const first = getLocalDateKey(
    new Date(date.getFullYear(), date.getMonth(), 1)
  );
  const last = getLocalDateKey(
    new Date(date.getFullYear(), date.getMonth() + 1, 0)
  );
  const end = addDays(startOfWeek(last), 6);
  const days: string[] = [];
  for (let d = startOfWeek(first); d <= end; d = addDays(d, 1)) {
    days.push(d);
  }
  return days;
}

/** Same day number in another month, clamped to that month's length */
export function addMonths(day: string, amount: number): string {
  const date = parseDateStrLocal(day);
  const target = new Date(date.getFullYear(), date.getMonth() + amount, 1);
  const length = new Date(
    target.getFullYear(),
    target.getMonth() + 1,
    0
  ).getDate();
  target.setDate(Math.min(date.getDate(), length));
  return getLocalDateKey(target);
}

export interface CompletionSummary {
  /** Occurrences up to today that count */
  total: number;
  /** Done or excused */
  validated: number;
  excused: number;
  /** Occurrences after today */
  planned: number;
}

export const isValidated = (o: RoutineOccurrence) =>
  o.status === "done" || o.status === "excused";

export function summarize(
  occurrences: RoutineOccurrence[],
  today: string
): CompletionSummary {
  const summary = { total: 0, validated: 0, excused: 0, planned: 0 };
  for (const o of occurrences) {
    if (o.day > today) {
      summary.planned++;
    } else if (!o.optional) {
      // An optional occurrence stops being optional once answered
      summary.total++;
      if (isValidated(o)) summary.validated++;
      if (o.status === "excused") summary.excused++;
    }
  }
  return summary;
}

/** Rounded down: 100% only when everything is validated */
export function percent({ total, validated }: CompletionSummary): number {
  return total === 0 ? 0 : Math.floor((validated * 100) / total);
}

/** 0: nothing validated, 1: under half, 2: half or more, 3: everything */
export function intensity(summary: CompletionSummary): 0 | 1 | 2 | 3 {
  const { total, validated } = summary;
  if (total === 0 || validated === 0) return 0;
  if (validated === total) return 3;
  return validated * 2 < total ? 1 : 2;
}

export function groupByDay(
  occurrences: RoutineOccurrence[]
): Map<string, RoutineOccurrence[]> {
  const map = new Map<string, RoutineOccurrence[]>();
  for (const o of occurrences) {
    const list = map.get(o.day);
    if (list) list.push(o);
    else map.set(o.day, [o]);
  }
  return map;
}

export interface WeekRow {
  routineId: string;
  name: string;
  icon: string;
  byDay: Map<string, RoutineOccurrence[]>;
}

/** One row per routine, sorted by name; a cell may hold several slots */
export function weekRows(occurrences: RoutineOccurrence[]): WeekRow[] {
  const rows = new Map<string, WeekRow>();
  for (const o of occurrences) {
    let row = rows.get(o.routine_id);
    if (!row) {
      row = {
        routineId: o.routine_id,
        name: o.name,
        icon: o.icon,
        byDay: new Map(),
      };
      rows.set(o.routine_id, row);
    }
    const cell = row.byDay.get(o.day);
    if (cell) cell.push(o);
    else row.byDay.set(o.day, [o]);
  }
  return [...rows.values()].sort((a, b) => a.name.localeCompare(b.name));
}
