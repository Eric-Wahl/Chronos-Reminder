import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { Button } from "@/components/ui/button";
import { CompletionLine } from "./CompletionLine";
import { WeekGrid } from "./WeekGrid";
import { MonthGrid } from "./MonthGrid";
import {
  routinesService,
  type RoutineOccurrence,
} from "@/services/routines";
import {
  addMonths,
  monthGridDays,
  summarize,
  weekDays,
} from "@/lib/routineCalendar";
import { addDays, errorMessage } from "@/lib/routines";
import { parseDateStrLocal } from "@/lib/timezone";

interface RangeViewProps {
  view: "week" | "month";
  /** A day inside the shown period */
  day: string;
  today: string;
  /** Changes whenever routines or answers may have changed */
  refreshToken: unknown;
  onDayChange: (day: string) => void;
  onOpenDay: (day: string) => void;
}

export function RangeView({
  view,
  day,
  today,
  refreshToken,
  onDayChange,
  onOpenDay,
}: RangeViewProps) {
  const { t, i18n } = useTranslation();
  const days = view === "week" ? weekDays(day) : monthGridDays(day);
  const from = days[0];
  const to = days[days.length - 1];
  const [range, setRange] = useState<{
    key: string;
    occurrences: RoutineOccurrence[];
  } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const key = `${from}:${to}`;

  useEffect(() => {
    let cancelled = false;
    setError(null);
    routinesService
      .getRange(from, to)
      .then((data) => {
        if (!cancelled) {
          setRange({ key: `${from}:${to}`, occurrences: data.occurrences });
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(errorMessage(err, t("routines.loadFailed")));
        }
      });
    return () => {
      cancelled = true;
    };
  }, [from, to, refreshToken, t]);

  const isMonth = view === "month";
  // The month's total leaves out the neighbouring days shown by the grid
  const counted = (range?.occurrences ?? []).filter(
    (o) => !isMonth || o.day.slice(0, 7) === day.slice(0, 7)
  );

  const formatShort = (d: string) =>
    parseDateStrLocal(d).toLocaleDateString(i18n.language, {
      day: "numeric",
      month: "short",
    });
  const title = isMonth
    ? parseDateStrLocal(day).toLocaleDateString(i18n.language, {
        month: "long",
        year: "numeric",
      })
    : `${formatShort(from)} – ${formatShort(to)}`;

  const move = (direction: 1 | -1) =>
    onDayChange(
      isMonth ? addMonths(day, direction) : addDays(day, 7 * direction)
    );
  const containsToday = isMonth
    ? day.slice(0, 7) === today.slice(0, 7)
    : today >= from && today <= to;

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between gap-2">
        <Button
          variant="ghost"
          size="sm"
          onClick={() => move(-1)}
          aria-label={t("routines.calendar.previous")}
        >
          <ChevronLeft className="w-5 h-5" />
        </Button>
        <div className="text-center">
          <h3 className="text-lg font-semibold text-foreground first-letter:uppercase">
            {title}
          </h3>
          {!containsToday && (
            <button
              type="button"
              onClick={() => onDayChange(today)}
              className="text-xs text-accent hover:underline"
            >
              {t("routines.calendar.backToToday")}
            </button>
          )}
        </div>
        <Button
          variant="ghost"
          size="sm"
          onClick={() => move(1)}
          aria-label={t("routines.calendar.next")}
        >
          <ChevronRight className="w-5 h-5" />
        </Button>
      </div>

      {error ? (
        <p className="text-center text-sm text-red-600 dark:text-red-400">
          {error}
        </p>
      ) : range?.key !== key ? (
        <p className="text-center text-sm text-muted-foreground py-8">
          {t("routines.loading")}
        </p>
      ) : (
        <>
          <CompletionLine summary={summarize(counted, today)} />
          {isMonth ? (
            <MonthGrid
              days={days}
              month={day}
              today={today}
              occurrences={range.occurrences}
              onOpenDay={onOpenDay}
            />
          ) : (
            <WeekGrid
              days={days}
              today={today}
              occurrences={range.occurrences}
              onOpenDay={onOpenDay}
            />
          )}
        </>
      )}
    </div>
  );
}
