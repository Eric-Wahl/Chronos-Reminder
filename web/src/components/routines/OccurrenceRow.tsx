import { useTranslation } from "react-i18next";
import { Check, Clock, SkipForward, Undo2, ShieldCheck } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useDisplayTimezone } from "@/hooks/useDisplayTimezone";
import { formatTimeInTimezone } from "@/lib/timezone";
import { formatRoutineDay } from "@/lib/routines";
import { cn } from "@/lib/utils";
import type {
  RoutineDayData,
  RoutineOccurrence,
  SnoozeOption,
} from "@/services/routines";

interface OccurrenceRowProps {
  occurrence: RoutineOccurrence;
  today: string;
  snoozeChoices: RoutineDayData["snooze_choices"];
  busy: boolean;
  /** Shows which day it comes from, in the catch-up list */
  showDay?: boolean;
  onAnswer: (status: "done" | "skipped" | "pending") => void;
  onSnooze: (option: SnoozeOption) => void;
}

export function OccurrenceRow({
  occurrence,
  today,
  snoozeChoices,
  busy,
  showDay,
  onAnswer,
  onSnooze,
}: OccurrenceRowProps) {
  const { t, i18n } = useTranslation();
  const { displayTimezone } = useDisplayTimezone();
  const { status } = occurrence;
  const isOpen = status === "pending" || status === "snoozed";
  const canSnooze =
    isOpen &&
    snoozeChoices.length > 0 &&
    (occurrence.day === today || occurrence.catch_up);
  const isValidated = status === "done" || status === "excused";

  return (
    <div
      className={cn(
        "flex flex-col sm:flex-row sm:items-center gap-2 sm:gap-3 rounded-lg border border-border bg-card/60 px-3 py-2.5",
        isValidated && "opacity-75"
      )}
    >
      <div className="flex items-center gap-3 flex-1 min-w-0">
        <button
          type="button"
          disabled={busy || !occurrence.editable}
          onClick={() => onAnswer(isOpen ? "done" : "pending")}
          aria-label={isOpen ? t("routines.done") : t("routines.undo")}
          title={isOpen ? t("routines.done") : t("routines.undo")}
          className={cn(
            "flex h-7 w-7 shrink-0 items-center justify-center rounded-full border-2 transition-colors disabled:opacity-50",
            status === "done"
              ? "border-accent bg-accent text-accent-foreground"
              : "border-muted-foreground/40 hover:border-accent"
          )}
        >
          {status === "done" && <Check className="w-4 h-4" />}
          {status === "excused" && <ShieldCheck className="w-4 h-4" />}
          {status === "skipped" && (
            <SkipForward className="w-3.5 h-3.5 text-muted-foreground" />
          )}
        </button>
        <div className="min-w-0">
          <p
            className={cn(
              "text-sm font-medium text-foreground break-words",
              status === "done" && "line-through text-muted-foreground"
            )}
          >
            {occurrence.icon} {occurrence.name}
          </p>
          <p className="text-xs text-muted-foreground">
            {[
              showDay && formatRoutineDay(occurrence.day, i18n.language),
              occurrence.time,
              status === "skipped" && t("routines.statusSkipped"),
              status === "excused" &&
                t("routines.statusExcused", { reason: occurrence.reason }),
              status === "snoozed" &&
                occurrence.snoozed_until &&
                t("routines.statusSnoozed", {
                  time: formatTimeInTimezone(
                    new Date(occurrence.snoozed_until),
                    displayTimezone
                  ),
                }),
              occurrence.optional && t("routines.optional"),
            ]
              .filter(Boolean)
              .join(" · ")}
          </p>
        </div>
      </div>

      {occurrence.editable && (
        <div className="flex gap-1 shrink-0 justify-end">
          {isOpen ? (
            <>
              <Button
                size="sm"
                disabled={busy}
                onClick={() => onAnswer("done")}
                className="bg-accent hover:bg-accent/90 text-accent-foreground gap-1"
              >
                <Check className="w-3.5 h-3.5" />
                {t("routines.done")}
              </Button>
              <Button
                size="sm"
                variant="outline"
                disabled={busy}
                onClick={() => onAnswer("skipped")}
              >
                {t("routines.skip")}
              </Button>
              {canSnooze && (
                <DropdownMenu>
                  <DropdownMenuTrigger asChild>
                    <Button
                      size="sm"
                      variant="outline"
                      disabled={busy}
                      className="gap-1"
                    >
                      <Clock className="w-3.5 h-3.5" />
                      {t("routines.later")}
                    </Button>
                  </DropdownMenuTrigger>
                  <DropdownMenuContent align="end">
                    {snoozeChoices.map((choice) => (
                      <DropdownMenuItem
                        key={choice.option}
                        onClick={() => onSnooze(choice.option)}
                      >
                        {t(`routines.snooze.${choice.option}`)}
                      </DropdownMenuItem>
                    ))}
                  </DropdownMenuContent>
                </DropdownMenu>
              )}
            </>
          ) : (
            <Button
              size="sm"
              variant="ghost"
              disabled={busy}
              onClick={() => onAnswer("pending")}
              className="gap-1 text-muted-foreground"
            >
              <Undo2 className="w-3.5 h-3.5" />
              {t("routines.undo")}
            </Button>
          )}
        </div>
      )}
    </div>
  );
}
