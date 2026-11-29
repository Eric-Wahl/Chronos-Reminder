import type { RoutineSlotInput, RoutineMoment } from "@/services/routines";
import { getLocalDateKey, parseDateStrLocal } from "@/lib/timezone";

export const MAX_ROUTINES = 50;
export const MAX_SLOTS_PER_ROUTINE = 10;
export const ISO_WEEKDAYS = [1, 2, 3, 4, 5, 6, 7];
export const MOMENTS: RoutineMoment[] = ["morning", "noon", "evening"];

export const DEFAULT_MOMENT_TIMES: Record<RoutineMoment, string> = {
  morning: "08:00",
  noon: "12:30",
  evening: "21:00",
};

/** Shifts a YYYY-MM-DD routine day by a number of calendar days */
export function addDays(day: string, amount: number): string {
  const date = parseDateStrLocal(day);
  date.setDate(date.getDate() + amount);
  return getLocalDateKey(date);
}

export function formatRoutineDay(day: string, locale: string): string {
  return parseDateStrLocal(day).toLocaleDateString(locale, {
    weekday: "long",
    day: "numeric",
    month: "long",
  });
}

/** Localized short name of an ISO weekday (2026-06-01 is a Monday) */
export function weekdayName(isoDay: number, locale: string): string {
  return new Date(2026, 5, isoDay).toLocaleDateString(locale, {
    weekday: "short",
  });
}

type Translate = (key: string, options?: Record<string, unknown>) => string;

/** "Mon, Thu · Evening · 20:00" */
export function describeSlot(
  slot: RoutineSlotInput,
  t: Translate,
  locale: string
): string {
  let schedule: string;
  if (slot.frequency === "daily") {
    schedule = t("routines.everyDay");
  } else if (slot.frequency === "weekly") {
    schedule = slot.weekdays.map((d) => weekdayName(d, locale)).join(", ");
  } else {
    schedule = t("routines.monthlyOn", { day: slot.month_day });
  }
  return [schedule, t(`routines.moments.${slot.moment}`), slot.time]
    .filter(Boolean)
    .join(" · ");
}

export function errorMessage(error: unknown, fallback: string): string {
  return error instanceof Error && error.message ? error.message : fallback;
}
