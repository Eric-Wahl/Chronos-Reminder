import { useTranslation } from "react-i18next";
import { Check, Clock, ShieldCheck, SkipForward } from "lucide-react";
import { weekRows } from "@/lib/routineCalendar";
import { formatRoutineDay, weekdayName } from "@/lib/routines";
import { parseDateStrLocal } from "@/lib/timezone";
import { cn } from "@/lib/utils";
import type { RoutineOccurrence } from "@/services/routines";

interface WeekGridProps {
  days: string[];
  today: string;
  occurrences: RoutineOccurrence[];
  onOpenDay: (day: string) => void;
}

export function OccurrenceMark({
  occurrence,
  today,
}: {
  occurrence: RoutineOccurrence;
  today: string;
}) {
  const base = "flex h-5 w-5 items-center justify-center rounded-full";
  switch (occurrence.status) {
    case "done":
      return (
        <span className={cn(base, "bg-accent text-accent-foreground")}>
          <Check className="w-3 h-3" />
        </span>
      );
    case "excused":
      return (
        <span className={cn(base, "bg-accent/25 text-foreground")}>
          <ShieldCheck className="w-3 h-3" />
        </span>
      );
    case "skipped":
      return (
        <span className={cn(base, "text-muted-foreground")}>
          <SkipForward className="w-3 h-3" />
        </span>
      );
    case "snoozed":
      return (
        <span className={cn(base, "text-muted-foreground")}>
          <Clock className="w-3.5 h-3.5" />
        </span>
      );
    default:
      return (
        <span
          className={cn(
            base,
            "border-2 border-muted-foreground/40",
            occurrence.day > today && "border-dashed",
            occurrence.optional && "opacity-40"
          )}
        />
      );
  }
}

/** Routines as rows, the week's days as columns. Any day opens the day view */
export function WeekGrid({ days, today, occurrences, onOpenDay }: WeekGridProps) {
  const { t, i18n } = useTranslation();
  const rows = weekRows(occurrences);

  const statusLabel = (o: RoutineOccurrence) =>
    t(`routines.calendar.status.${o.status}`);

  return (
    <div className="overflow-x-auto rounded-lg border border-border bg-card/60">
      <table className="w-full min-w-[32rem] border-collapse">
        <thead>
          <tr>
            <th className="w-2/5" />
            {days.map((day, index) => (
              <th key={day} className="p-1 font-normal">
                <button
                  type="button"
                  onClick={() => onOpenDay(day)}
                  aria-label={formatRoutineDay(day, i18n.language)}
                  className={cn(
                    "w-full rounded-md py-1 text-xs hover:bg-accent/10",
                    day === today
                      ? "text-accent font-semibold"
                      : "text-muted-foreground"
                  )}
                >
                  <span className="block">
                    {weekdayName(index + 1, i18n.language)}
                  </span>
                  <span className="block text-sm">
                    {parseDateStrLocal(day).getDate()}
                  </span>
                </button>
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.routineId} className="border-t border-border">
              <th
                scope="row"
                className="px-3 py-2 text-left text-sm font-medium text-foreground break-words"
              >
                {row.icon} {row.name}
              </th>
              {days.map((day) => (
                <td
                  key={day}
                  className={cn("p-1", day === today && "bg-accent/5")}
                >
                  <button
                    type="button"
                    tabIndex={row.byDay.has(day) ? 0 : -1}
                    onClick={() => onOpenDay(day)}
                    className="flex w-full min-h-8 flex-col items-center justify-center gap-1 rounded-md hover:bg-accent/10"
                    aria-label={
                      row.byDay.has(day)
                        ? `${row.name}, ${formatRoutineDay(day, i18n.language)}: ${row.byDay
                            .get(day)!
                            .map(statusLabel)
                            .join(", ")}`
                        : undefined
                    }
                  >
                    {row.byDay.get(day)?.map((o) => (
                      <OccurrenceMark
                        key={o.slot_id}
                        occurrence={o}
                        today={today}
                      />
                    ))}
                  </button>
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
      {rows.length === 0 && (
        <p className="p-6 text-center text-sm text-muted-foreground">
          {t("routines.calendar.emptyWeek")}
        </p>
      )}
    </div>
  );
}
