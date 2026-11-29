import { useCallback, useEffect, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { BellOff, Pause, Plus, Repeat, Settings } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Header } from "@/components/common/header";
import { Footer } from "@/components/common/footer";
import { DisplayTimezoneNotice } from "@/components/DisplayTimezoneNotice";
import { DayView } from "@/components/routines/DayView";
import { ProgressPanel } from "@/components/routines/ProgressPanel";
import { RoutineSettingsDialog } from "@/components/routines/RoutineSettingsDialog";
import { RangeView } from "@/components/routines/RangeView";
import { ManageView } from "@/components/routines/ManageView";
import { GlobalPauseCard } from "@/components/routines/GlobalPauseCard";
import { RoutineFormDialog } from "@/components/routines/RoutineFormDialog";
import {
  routinesService,
  type Routine,
  type RoutineDayData,
  type RoutineProgress,
} from "@/services/routines";
import { errorMessage, MAX_ROUTINES } from "@/lib/routines";
import { cn } from "@/lib/utils";

type Tab = "calendar" | "manage";
type CalendarMode = "day" | "week" | "month";

interface PageData {
  /** The selection this data answers */
  requestedDay: string | null;
  dayData: RoutineDayData;
  routines: Routine[];
  archived: Routine[];
  progress: RoutineProgress | null;
}

export function RoutinesPage() {
  const { t } = useTranslation();
  const [tab, setTab] = useState<Tab>("calendar");
  const [mode, setMode] = useState<CalendarMode>("day");
  /** null follows the server's current routine day */
  const [selectedDay, setSelectedDay] = useState<string | null>(null);
  const [data, setData] = useState<PageData | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [form, setForm] = useState<{ routine: Routine | null } | null>(null);
  const [pausing, setPausing] = useState(false);
  const [showSettings, setShowSettings] = useState(false);
  const latestRequest = useRef(0);

  const load = useCallback(async () => {
    const request = ++latestRequest.current;
    try {
      const [dayData, routines, archived, progress] = await Promise.all([
        routinesService.getDay(selectedDay ?? undefined),
        routinesService.list(),
        routinesService.list(true),
        // A bonus: the page must work without it
        routinesService.getProgress().catch(() => null),
      ]);
      // A slower, older answer must not overwrite a newer one
      if (request !== latestRequest.current) return;
      setData({
        requestedDay: selectedDay,
        dayData,
        routines,
        archived,
        progress,
      });
      setError(null);
    } catch (err) {
      if (request !== latestRequest.current) return;
      setError(errorMessage(err, t("routines.loadFailed")));
    }
  }, [selectedDay, t]);

  useEffect(() => {
    load();
  }, [load]);

  // Answers may come from another device, and the day may have rolled over
  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState === "visible") load();
    };
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [load]);

  const handlePauseAll = async () => {
    setPausing(true);
    try {
      await routinesService.setGlobalPause(null);
      await load();
    } catch (err) {
      toast.error(errorMessage(err, t("routines.actionFailed")));
    } finally {
      setPausing(false);
    }
  };

  /** Today is stored as null, so that it follows the server's day */
  const selectDay = (next: string) =>
    setSelectedDay(next === data?.dayData.today ? null : next);

  const wantsNotifications =
    data?.routines.some((r) => r.slots.some((s) => s.notify)) ?? false;

  const limitReached = (data?.routines.length ?? 0) >= MAX_ROUTINES;
  // Until the requested day has arrived, the previous one stays on screen
  const isStale = !!data && data.requestedDay !== selectedDay;

  return (
    <div className="min-h-screen bg-background-main dark:bg-background-main">
      <Header />
      <DisplayTimezoneNotice />

      <main className="max-w-3xl mx-auto px-4 sm:px-6 lg:px-8 py-12 pt-24">
        <div className="mb-8 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
          <div>
            <h2 className="text-3xl sm:text-4xl font-bold text-foreground flex items-center gap-3">
              <Repeat className="w-8 h-8 text-accent" />
              {t("routines.title")}
            </h2>
            <p className="text-muted-foreground text-base mt-2">
              {t("routines.subtitle")}
            </p>
          </div>
          <Button
            onClick={() => setForm({ routine: null })}
            disabled={!data || limitReached}
            title={
              limitReached
                ? t("routines.limitReached", { max: MAX_ROUTINES })
                : undefined
            }
            className="bg-accent hover:bg-accent/90 text-accent-foreground font-semibold gap-2 shrink-0"
          >
            <Plus className="w-4 h-4" />
            {t("routines.new")}
          </Button>
        </div>

        {error && (
          <Card className="border-red-500/50 bg-red-500/10 backdrop-blur mb-6">
            <CardContent className="pt-6 flex flex-wrap items-center justify-between gap-3">
              <p className="text-red-600 dark:text-red-400">{error}</p>
              <Button variant="outline" size="sm" onClick={load}>
                {t("routines.retry")}
              </Button>
            </CardContent>
          </Card>
        )}

        {!data ? (
          !error && (
            <p className="text-center text-muted-foreground py-12">
              {t("routines.loading")}
            </p>
          )
        ) : (
          <>
            {data.dayData.global_pause.paused && (
              <GlobalPauseCard
                pause={data.dayData.global_pause}
                today={data.dayData.today}
                onChanged={load}
              />
            )}

            {wantsNotifications && !data.dayData.push_ready && (
              <div
                role="status"
                className="mb-6 flex items-start gap-3 rounded-lg border border-border bg-muted/30 px-4 py-3 text-sm text-muted-foreground"
              >
                <BellOff className="w-4 h-4 mt-0.5 shrink-0" />
                <p>{t("routines.pushUnavailable")}</p>
              </div>
            )}

            <div className="mb-6 flex items-center justify-between gap-3 border-b border-border">
              <div role="tablist" className="flex">
                {(["calendar", "manage"] as const).map((value) => (
                  <button
                    key={value}
                    role="tab"
                    type="button"
                    aria-selected={tab === value}
                    onClick={() => setTab(value)}
                    className={cn(
                      "px-4 py-2 text-sm font-semibold border-b-2 -mb-px transition-colors",
                      tab === value
                        ? "border-accent text-foreground"
                        : "border-transparent text-muted-foreground hover:text-foreground"
                    )}
                  >
                    {t(`routines.tabs.${value}`)}
                  </button>
                ))}
              </div>
              <Button
                variant="ghost"
                size="sm"
                onClick={() => setShowSettings(true)}
                title={t("routines.settings.title")}
                aria-label={t("routines.settings.title")}
                className="text-muted-foreground ml-auto mb-1"
              >
                <Settings className="w-4 h-4" />
              </Button>
              {!data.dayData.global_pause.paused && (
                <Button
                  variant="ghost"
                  size="sm"
                  disabled={pausing}
                  onClick={handlePauseAll}
                  className="text-muted-foreground gap-2 mb-1"
                >
                  <Pause className="w-4 h-4" />
                  {t("routines.pause.pauseAll")}
                </Button>
              )}
            </div>

            {tab === "calendar" ? (
              <div className="space-y-5">
                <div className="flex justify-center">
                  <div
                    role="group"
                    aria-label={t("routines.tabs.calendar")}
                    className="inline-flex rounded-lg border border-border p-1"
                  >
                    {(["day", "week", "month"] as const).map((value) => (
                      <button
                        key={value}
                        type="button"
                        aria-pressed={mode === value}
                        onClick={() => setMode(value)}
                        className={cn(
                          "px-4 py-1.5 rounded-md text-sm font-medium transition-colors",
                          mode === value
                            ? "bg-accent text-accent-foreground"
                            : "text-muted-foreground hover:text-foreground"
                        )}
                      >
                        {t(`routines.calendar.modes.${value}`)}
                      </button>
                    ))}
                  </div>
                </div>

                {mode === "day" &&
                  selectedDay === null &&
                  data.progress &&
                  data.routines.length > 0 && (
                    <ProgressPanel progress={data.progress} />
                  )}

                {mode === "day" ? (
                  <div
                    className={cn(
                      isStale && "opacity-60 pointer-events-none"
                    )}
                    aria-busy={isStale}
                  >
                    <DayView
                      data={data.dayData}
                      day={data.requestedDay ?? data.dayData.today}
                      onDayChange={selectDay}
                      onChanged={load}
                    />
                  </div>
                ) : (
                  <RangeView
                    view={mode}
                    day={selectedDay ?? data.dayData.today}
                    today={data.dayData.today}
                    refreshToken={data.routines}
                    onDayChange={selectDay}
                    onOpenDay={(next) => {
                      selectDay(next);
                      setMode("day");
                    }}
                  />
                )}
              </div>
            ) : (
              <ManageView
                routines={data.routines}
                archived={data.archived}
                onEdit={(routine) => setForm({ routine })}
                onChanged={load}
              />
            )}
          </>
        )}
      </main>

      <RoutineSettingsDialog
        open={showSettings}
        onClose={() => setShowSettings(false)}
        onSaved={load}
      />

      <RoutineFormDialog
        open={form !== null}
        routine={form?.routine ?? null}
        onClose={() => setForm(null)}
        onSaved={load}
      />

      <Footer />
    </div>
  );
}
