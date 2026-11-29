import { useTranslation } from "react-i18next";
import type { CompletionSummary } from "@/lib/routineCalendar";
import { percent } from "@/lib/routineCalendar";

/** The overview of a week or a month. Says what was validated, never what was missed */
export function CompletionLine({ summary }: { summary: CompletionSummary }) {
  const { t } = useTranslation();

  return (
    <div className="rounded-lg border border-border bg-card/60 px-4 py-3 space-y-2">
      <p className="text-sm text-foreground">
        {summary.total === 0
          ? t("routines.calendar.nothingToCount")
          : t("routines.calendar.summary", {
              validated: summary.validated,
              total: summary.total,
              percent: percent(summary),
            })}
        {summary.excused > 0 && (
          <span className="text-muted-foreground">
            {" · "}
            {t("routines.calendar.excused", { number: summary.excused })}
          </span>
        )}
      </p>
      {summary.total > 0 && (
        <div
          className="h-1.5 rounded-full bg-muted overflow-hidden"
          role="progressbar"
          aria-valuemin={0}
          aria-valuemax={100}
          aria-valuenow={percent(summary)}
        >
          <div
            className="h-full bg-accent transition-all"
            style={{ width: `${percent(summary)}%` }}
          />
        </div>
      )}
    </div>
  );
}
