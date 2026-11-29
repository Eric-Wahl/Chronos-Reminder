import { useState } from "react";
import { useTranslation } from "react-i18next";
import {
  ChevronLeft,
  ChevronRight,
  ShieldCheck,
  Sun,
  Moon,
  Utensils,
} from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { OccurrenceRow } from "./OccurrenceRow";
import { ExceptionDialog } from "./ExceptionDialog";
import { useDisplayTimezone } from "@/hooks/useDisplayTimezone";
import {
  routinesService,
  type RoutineDayData,
  type RoutineMoment,
  type RoutineOccurrence,
} from "@/services/routines";
import {
  addDays,
  errorMessage,
  formatRoutineDay,
  MOMENTS,
} from "@/lib/routines";

const MOMENT_ICONS: Record<RoutineMoment, React.ReactNode> = {
  morning: <Sun className="w-4 h-4 text-amber-500" />,
  noon: <Utensils className="w-4 h-4 text-orange-400" />,
  evening: <Moon className="w-4 h-4 text-indigo-400" />,
};

interface DayViewProps {
  data: RoutineDayData;
  day: string;
  onDayChange: (day: string) => void;
  onChanged: () => Promise<void>;
}

export function DayView({ data, day, onDayChange, onChanged }: DayViewProps) {
  const { t, i18n } = useTranslation();
  const { useDevice, accountTimezone } = useDisplayTimezone();
  const [busyKey, setBusyKey] = useState<string | null>(null);
  const [showException, setShowException] = useState(false);
  const { today, occurrences, global_pause: pause } = data;
  const isToday = day === today;

  const run = async (key: string, action: () => Promise<void>) => {
    setBusyKey(key);
    try {
      await action();
    } catch (error) {
      toast.error(errorMessage(error, t("routines.actionFailed")));
    } finally {
      // Reload even after a failure: the server may know better than the page
      await onChanged();
      setBusyKey(null);
    }
  };

  const renderRow = (occurrence: RoutineOccurrence, showDay = false) => {
    const key = `${occurrence.slot_id}:${occurrence.day}`;
    return (
      <OccurrenceRow
        key={key}
        occurrence={occurrence}
        today={today}
        snoozeChoices={data.snooze_choices}
        busy={busyKey !== null}
        showDay={showDay}
        onAnswer={(status) =>
          run(key, () =>
            routinesService.answer(occurrence.slot_id, occurrence.day, status)
          )
        }
        onSnooze={(option) =>
          run(key, () =>
            routinesService.snooze(occurrence.slot_id, occurrence.day, option)
          )
        }
      />
    );
  };

  let dayLabel = formatRoutineDay(day, i18n.language);
  if (isToday) dayLabel = `${t("routines.today")} · ${dayLabel}`;
  else if (day === addDays(today, -1)) {
    dayLabel = `${t("routines.yesterday")} · ${dayLabel}`;
  }

  const canExcuse = occurrences.some(
    (o) => o.editable && o.status !== "done" && o.status !== "excused"
  );

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between gap-2">
        <Button
          variant="ghost"
          size="sm"
          onClick={() => onDayChange(addDays(day, -1))}
          aria-label={t("routines.previousDay")}
        >
          <ChevronLeft className="w-5 h-5" />
        </Button>
        <div className="text-center">
          <h3 className="text-lg font-semibold text-foreground first-letter:uppercase">
            {dayLabel}
          </h3>
          {!isToday && (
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
          onClick={() => onDayChange(addDays(day, 1))}
          aria-label={t("routines.nextDay")}
        >
          <ChevronRight className="w-5 h-5" />
        </Button>
      </div>

      {!isToday && occurrences.length > 0 && !occurrences[0].editable && (
        <p className="text-xs text-muted-foreground text-center">
          {t(
            day > today
              ? "routines.calendar.upcoming"
              : "routines.calendar.readOnly"
          )}
        </p>
      )}

      {useDevice && (
        <p className="text-xs text-muted-foreground text-center">
          {t("routines.accountTimes", { timezone: accountTimezone })}
        </p>
      )}

      {isToday && data.catch_ups.length > 0 && (
        <section className="space-y-2">
          <h4 className="text-sm font-semibold text-muted-foreground">
            {t("routines.catchUp")}
          </h4>
          {data.catch_ups.map((o) => renderRow(o, true))}
        </section>
      )}

      {occurrences.length === 0 ? (
        <Card className="border-border bg-card/95 backdrop-blur">
          <CardContent className="pt-6 text-center text-muted-foreground">
            {pause.paused && isToday
              ? t("routines.pausedEmpty")
              : t("routines.emptyDay")}
          </CardContent>
        </Card>
      ) : (
        MOMENTS.map((moment) => {
          const items = occurrences.filter((o) => o.moment === moment);
          if (items.length === 0) return null;
          return (
            <section key={moment} className="space-y-2">
              <h4 className="flex items-center gap-2 text-sm font-semibold text-muted-foreground">
                {MOMENT_ICONS[moment]}
                {t(`routines.moments.${moment}`)}
              </h4>
              {items.map((o) => renderRow(o))}
            </section>
          );
        })
      )}

      {canExcuse && (
        <div className="flex justify-center pt-2">
          <Button
            variant="ghost"
            size="sm"
            onClick={() => setShowException(true)}
            className="text-muted-foreground gap-2"
          >
            <ShieldCheck className="w-4 h-4" />
            {t("routines.exception.open")}
          </Button>
        </div>
      )}

      <ExceptionDialog
        open={showException}
        day={day}
        today={today}
        occurrences={occurrences.filter((o) => o.editable)}
        quota={data.exceptions}
        onClose={() => setShowException(false)}
        onSaved={onChanged}
      />
    </div>
  );
}
