import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { Pause, Play, X } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { routinesService, type GlobalPause } from "@/services/routines";
import { addDays, errorMessage, formatRoutineDay } from "@/lib/routines";

interface GlobalPauseCardProps {
  pause: GlobalPause;
  today: string;
  onChanged: () => Promise<void>;
}

/** Banner shown while all routines are on hold, with its optional resume date */
export function GlobalPauseCard({
  pause,
  today,
  onChanged,
}: GlobalPauseCardProps) {
  const { t, i18n } = useTranslation();
  const [resumeDay, setResumeDay] = useState(pause.resume_day ?? "");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    setResumeDay(pause.resume_day ?? "");
  }, [pause.resume_day]);

  const run = async (action: () => Promise<unknown>) => {
    setBusy(true);
    try {
      await action();
      await onChanged();
    } catch (error) {
      toast.error(errorMessage(error, t("routines.actionFailed")));
    } finally {
      setBusy(false);
    }
  };

  const tomorrow = addDays(today, 1);
  const isDirty = resumeDay !== (pause.resume_day ?? "");

  return (
    <Card className="border-yellow-500/40 bg-yellow-500/10 backdrop-blur mb-6">
      <CardContent className="pt-6 space-y-4">
        <div className="flex items-start gap-3">
          <Pause className="w-5 h-5 mt-0.5 shrink-0 text-yellow-600 dark:text-yellow-400" />
          <div>
            <p className="font-semibold text-foreground">
              {t("routines.pause.activeTitle")}
            </p>
            <p className="text-sm text-muted-foreground">
              {pause.resume_day
                ? t("routines.pause.resumesOn", {
                    date: formatRoutineDay(pause.resume_day, i18n.language),
                  })
                : t("routines.pause.noResumeDate")}
            </p>
          </div>
        </div>

        <div className="flex flex-col sm:flex-row sm:items-end gap-3">
          <div className="space-y-1">
            <Label htmlFor="routine-resume-day">
              {t("routines.pause.resumeDate")}
            </Label>
            <div className="flex items-center gap-2">
              <Input
                id="routine-resume-day"
                type="date"
                min={tomorrow}
                value={resumeDay}
                onChange={(e) => setResumeDay(e.target.value)}
                className="w-44"
              />
              {pause.resume_day && (
                <Button
                  variant="ghost"
                  size="sm"
                  disabled={busy}
                  title={t("routines.pause.removeDate")}
                  aria-label={t("routines.pause.removeDate")}
                  onClick={() => run(() => routinesService.setGlobalPause(null))}
                >
                  <X className="w-4 h-4" />
                </Button>
              )}
            </div>
          </div>
          {isDirty && (
            <Button
              variant="outline"
              disabled={busy || (resumeDay !== "" && resumeDay < tomorrow)}
              onClick={() =>
                run(() => routinesService.setGlobalPause(resumeDay || null))
              }
            >
              {t("routines.pause.saveDate")}
            </Button>
          )}
          <Button
            disabled={busy}
            onClick={() => run(() => routinesService.resumeGlobalPause())}
            className="bg-accent hover:bg-accent/90 text-accent-foreground font-semibold gap-2 sm:ml-auto"
          >
            <Play className="w-4 h-4" />
            {t("routines.pause.resumeNow")}
          </Button>
        </div>
      </CardContent>
    </Card>
  );
}
