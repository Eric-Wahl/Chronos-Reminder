import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { toast } from "sonner";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import {
  routinesService,
  type ExceptionQuota,
  type RoutineOccurrence,
} from "@/services/routines";
import { errorMessage, formatRoutineDay } from "@/lib/routines";

interface ExceptionDialogProps {
  open: boolean;
  day: string;
  today: string;
  occurrences: RoutineOccurrence[];
  quota: ExceptionQuota;
  onClose: () => void;
  onSaved: () => Promise<void>;
}

const MIN_REASON = 3;
const MAX_REASON = 200;

/**
 * "Exceptional skip". Deliberately a separate step with nothing preselected
 * and a mandatory reason, so it never becomes a one-click shortcut.
 */
export function ExceptionDialog({
  open,
  day,
  today,
  occurrences,
  quota,
  onClose,
  onSaved,
}: ExceptionDialogProps) {
  const { t, i18n } = useTranslation();
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [reason, setReason] = useState("");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (open) {
      setSelected(new Set());
      setReason("");
    }
  }, [open]);

  const eligible = occurrences.filter(
    (o) => o.status !== "done" && o.status !== "excused"
  );
  // The quota shown is today's; for a past day the server has the last word
  const quotaExhausted =
    day === today && quota.remaining === 0 && !quota.today_excused;

  const toggle = (slotId: string) => {
    setSelected((previous) => {
      const next = new Set(previous);
      if (!next.delete(slotId)) next.add(slotId);
      return next;
    });
  };

  const handleSave = async () => {
    setSaving(true);
    try {
      await routinesService.excuse(day, [...selected], reason.trim());
      await onSaved();
      onClose();
    } catch (error) {
      toast.error(errorMessage(error, t("routines.actionFailed")));
    } finally {
      setSaving(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={(next) => !next && onClose()}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>{t("routines.exception.title")}</DialogTitle>
          <DialogDescription>
            {t("routines.exception.description")}
          </DialogDescription>
        </DialogHeader>

        <div className="rounded-md border border-border bg-muted/30 px-3 py-2 text-sm text-foreground">
          {t("routines.exception.quota", {
            remaining: quota.remaining,
            limit: quota.limit,
            window: quota.window_days,
          })}
          {quota.today_excused && day === today && (
            <p className="text-muted-foreground">
              {t("routines.exception.todayAlreadyUsed")}
            </p>
          )}
        </div>

        <div className="space-y-2">
          <p className="text-sm font-medium text-foreground">
            {formatRoutineDay(day, i18n.language)}
          </p>
          <div className="max-h-48 overflow-y-auto space-y-1">
            {eligible.map((o) => (
              <label
                key={o.slot_id}
                className="flex items-center gap-2 rounded-md px-2 py-1.5 hover:bg-muted/40 cursor-pointer text-sm text-foreground"
              >
                <input
                  type="checkbox"
                  className="w-4 h-4 accent-accent"
                  checked={selected.has(o.slot_id)}
                  onChange={() => toggle(o.slot_id)}
                />
                <span>
                  {o.icon} {o.name}
                </span>
                <span className="text-xs text-muted-foreground">
                  {t(`routines.moments.${o.moment}`)}
                </span>
              </label>
            ))}
          </div>
        </div>

        <div className="space-y-1">
          <Label htmlFor="routine-exception-reason">
            {t("routines.exception.reason")}
          </Label>
          <textarea
            id="routine-exception-reason"
            value={reason}
            maxLength={MAX_REASON}
            rows={2}
            onChange={(e) => setReason(e.target.value)}
            placeholder={t("routines.exception.reasonPlaceholder")}
            className="w-full rounded-md border border-border bg-background px-3 py-2 text-sm text-foreground focus:outline-none focus:border-accent/50"
          />
        </div>

        {quotaExhausted && (
          <p className="text-sm text-yellow-600 dark:text-yellow-400">
            {t("routines.exception.exhausted")}
          </p>
        )}

        <DialogFooter className="gap-2">
          <Button variant="outline" onClick={onClose} disabled={saving}>
            {t("routines.cancel")}
          </Button>
          <Button
            onClick={handleSave}
            disabled={
              saving ||
              quotaExhausted ||
              selected.size === 0 ||
              reason.trim().length < MIN_REASON
            }
          >
            {t("routines.exception.confirm")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
