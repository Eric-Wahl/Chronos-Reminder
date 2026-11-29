import { useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { Check, Flame, Lock, Medal, TrendingUp } from "lucide-react";
import { Card, CardContent } from "@/components/ui/card";
import { cn } from "@/lib/utils";
import type { RoutineProgress } from "@/services/routines";

interface RingProps {
  validated: number;
  total: number;
  label: string;
  complete: boolean;
}

const RADIUS = 34;
const CIRCUMFERENCE = 2 * Math.PI * RADIUS;

function Ring({ validated, total, label, complete }: RingProps) {
  const ratio = total === 0 ? 0 : Math.min(validated / total, 1);

  return (
    <div className="flex flex-col items-center gap-1">
      <div
        className="relative h-20 w-20"
        role="img"
        aria-label={`${label}: ${validated}/${total}`}
      >
        <svg viewBox="0 0 80 80" className="h-full w-full -rotate-90">
          <circle
            cx="40"
            cy="40"
            r={RADIUS}
            fill="none"
            strokeWidth="8"
            className="stroke-muted"
          />
          <circle
            cx="40"
            cy="40"
            r={RADIUS}
            fill="none"
            strokeWidth="8"
            strokeLinecap="round"
            className="stroke-accent transition-[stroke-dashoffset] duration-700 ease-out"
            strokeDasharray={CIRCUMFERENCE}
            strokeDashoffset={CIRCUMFERENCE * (1 - ratio)}
            // A round cap would still draw a dot at zero
            opacity={ratio === 0 ? 0 : 1}
          />
        </svg>
        <span className="absolute inset-0 flex items-center justify-center text-sm font-semibold text-foreground">
          {complete ? (
            <Check className="w-6 h-6 text-accent" />
          ) : (
            `${validated}/${total}`
          )}
        </span>
      </div>
      <span className="text-xs text-muted-foreground">{label}</span>
    </div>
  );
}

/** Encouragement only: nothing here ever says something was missed */
export function ProgressPanel({ progress }: { progress: RoutineProgress }) {
  const { t } = useTranslation();
  const { today, week, streak, badges } = progress;
  const dayComplete = today.total > 0 && today.validated === today.total;

  // Celebrate the moment the day gets completed, not every later visit
  const wasComplete = useRef(dayComplete);
  const [celebrating, setCelebrating] = useState(false);
  useEffect(() => {
    const justCompleted = dayComplete && !wasComplete.current;
    wasComplete.current = dayComplete;
    if (!justCompleted) return;
    setCelebrating(true);
    const timer = setTimeout(() => setCelebrating(false), 1500);
    return () => clearTimeout(timer);
  }, [dayComplete]);

  return (
    <Card
      className={cn(
        "border-border bg-card/95 backdrop-blur transition-all duration-500",
        celebrating && "border-accent shadow-lg shadow-accent/30 scale-[1.02]"
      )}
    >
      <CardContent className="pt-6 space-y-4">
        <div className="flex flex-wrap items-center justify-center gap-x-8 gap-y-4">
          {today.total > 0 && (
            <Ring
              validated={today.validated}
              total={today.total}
              label={t("routines.progress.today")}
              complete={dayComplete}
            />
          )}
          {week.total > 0 && (
            <Ring
              validated={week.validated}
              total={week.total}
              label={t("routines.progress.week")}
              complete={week.validated === week.total}
            />
          )}
          <div className="text-center sm:text-left space-y-1">
            <p className="flex items-center justify-center sm:justify-start gap-2 text-lg font-semibold text-foreground">
              <Flame
                className={cn(
                  "w-5 h-5",
                  streak.current > 0 ? "text-accent" : "text-muted-foreground"
                )}
              />
              {t("routines.progress.streak", { number: streak.current })}
            </p>
            {streak.best > streak.current && (
              <p className="text-xs text-muted-foreground">
                {t("routines.progress.best", { number: streak.best })}
              </p>
            )}
            {streak.current > 1 && streak.current === streak.best && (
              <p className="text-xs text-accent">
                {t("routines.progress.record")}
              </p>
            )}
          </div>
        </div>

        <div className="text-center space-y-1" aria-live="polite">
          {dayComplete && (
            <p className="text-sm font-semibold text-accent">
              {t("routines.progress.dayComplete")}
            </p>
          )}
          {week.secured ? (
            <p className="text-sm text-foreground">
              {t("routines.progress.weekSecured")}
            </p>
          ) : (
            week.needed > 0 && (
              <p className="text-sm text-muted-foreground">
                {t("routines.progress.needed", { number: week.needed })}
              </p>
            )
          )}
          {progress.better_than_last_week && (
            <p className="flex items-center justify-center gap-1.5 text-sm text-foreground">
              <TrendingUp className="w-4 h-4 text-accent" />
              {t("routines.progress.better")}
            </p>
          )}
        </div>

        <ul className="flex flex-wrap justify-center gap-3">
          {badges.map((badge) => {
            const description = `${t("routines.progress.badge", {
              number: badge.weeks,
            })} · ${t(`routines.progress.badgeState.${badge.state}`)}`;
            return (
              <li
                key={badge.weeks}
                title={description}
                aria-label={description}
                className="flex flex-col items-center gap-1"
              >
                <span
                  className={cn(
                    "flex h-11 w-11 items-center justify-center rounded-full border-2",
                    badge.state === "active" &&
                      "border-accent bg-accent text-accent-foreground",
                    badge.state === "greyed" &&
                      "border-muted-foreground/60 bg-muted text-muted-foreground grayscale",
                    badge.state === "locked" &&
                      "border-dashed border-border text-muted-foreground/50"
                  )}
                >
                  {badge.state === "locked" ? (
                    <Lock className="w-4 h-4" />
                  ) : (
                    <Medal className="w-5 h-5" />
                  )}
                </span>
                <span
                  aria-hidden
                  className={cn(
                    "text-xs",
                    badge.state === "active"
                      ? "text-foreground font-semibold"
                      : "text-muted-foreground"
                  )}
                >
                  {badge.weeks}
                </span>
              </li>
            );
          })}
        </ul>
        <p className="text-center text-[11px] text-muted-foreground">
          {t("routines.progress.rule")}
        </p>
      </CardContent>
    </Card>
  );
}
