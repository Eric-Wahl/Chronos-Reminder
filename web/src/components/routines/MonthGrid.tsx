import { useTranslation } from "react-i18next";
import { groupByDay, intensity, summarize } from "@/lib/routineCalendar";
import { formatRoutineDay, ISO_WEEKDAYS, weekdayName } from "@/lib/routines";
import { parseDateStrLocal } from "@/lib/timezone";
import { cn } from "@/lib/utils";
import type { RoutineOccurrence } from "@/services/routines";

interface MonthGridProps {
  /** Whole weeks, including the surrounding days of other months */
  days: string[];
  /** Any day of the shown month */
  month: string;
  today: string;
  occurrences: RoutineOccurrence[];
  onOpenDay: (day: string) => void;
}

// Only the accent colour gets stronger: there is no "bad" colour
const LEVELS = ["bg-muted/40", "bg-accent/20", "bg-accent/45", "bg-accent/80"];

export function MonthGrid({
  days,
  month,
  today,
  occurrences,
  onOpenDay,
}: MonthGridProps) {
  const { t, i18n } = useTranslation();
  const byDay = groupByDay(occurrences);

  return (
    <div className="rounded-lg border border-border bg-card/60 p-2 sm:p-3 space-y-2">
      <div className="grid grid-cols-7 gap-1">
        {ISO_WEEKDAYS.map((d) => (
          <span
            key={d}
            className="text-center text-xs text-muted-foreground py-1"
          >
            {weekdayName(d, i18n.language)}
          </span>
        ))}
        {days.map((day) => {
          if (day.slice(0, 7) !== month.slice(0, 7)) {
            return <span key={day} aria-hidden />;
          }
          const summary = summarize(byDay.get(day) ?? [], today);
          const level = intensity(summary);
          let detail = "";
          if (summary.total > 0) {
            detail = `${summary.validated}/${summary.total}`;
          } else if (summary.planned > 0) {
            detail = String(summary.planned);
          }
          const description =
            summary.planned > 0
              ? t("routines.calendar.plannedDay", { number: summary.planned })
              : summary.total > 0
                ? t("routines.calendar.summaryDay", {
                    validated: summary.validated,
                    total: summary.total,
                  })
                : t("routines.emptyDay");

          return (
            <button
              key={day}
              type="button"
              onClick={() => onOpenDay(day)}
              aria-label={`${formatRoutineDay(day, i18n.language)}: ${description}`}
              title={description}
              className={cn(
                "aspect-square rounded-md border flex flex-col items-center justify-center transition-colors hover:border-accent",
                day === today ? "border-accent" : "border-transparent",
                summary.total > 0 && LEVELS[level],
                summary.planned > 0 && "border-dashed border-border"
              )}
            >
              <span className="text-sm text-foreground">
                {parseDateStrLocal(day).getDate()}
              </span>
              <span className="text-[10px] leading-tight text-foreground/70">
                {detail}
              </span>
            </button>
          );
        })}
      </div>

      <div className="flex items-center justify-end gap-1.5 text-xs text-muted-foreground">
        <span>{t("routines.calendar.less")}</span>
        {LEVELS.map((level) => (
          <span key={level} className={cn("h-3 w-3 rounded-sm", level)} />
        ))}
        <span>{t("routines.calendar.more")}</span>
      </div>
    </div>
  );
}
