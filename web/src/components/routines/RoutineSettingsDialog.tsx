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
import { Input } from "@/components/ui/input";
import { routinesService, type RoutineSettings } from "@/services/routines";
import { errorMessage } from "@/lib/routines";

interface RoutineSettingsDialogProps {
  open: boolean;
  onClose: () => void;
  onSaved: () => Promise<void>;
}

export function RoutineSettingsDialog({
  open,
  onClose,
  onSaved,
}: RoutineSettingsDialogProps) {
  const { t } = useTranslation();
  const [settings, setSettings] = useState<RoutineSettings | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!open) return;
    let cancelled = false;
    setSettings(null);
    routinesService
      .getSettings()
      .then((loaded) => {
        if (!cancelled) setSettings(loaded);
      })
      .catch((error) => {
        if (cancelled) return;
        toast.error(errorMessage(error, t("routines.loadFailed")));
        onClose();
      });
    return () => {
      cancelled = true;
    };
    // Only reload when the dialog opens: a new onClose must not wipe edits
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open]);

  const patch = (change: Partial<RoutineSettings>) =>
    setSettings((previous) => previous && { ...previous, ...change });

  const handleSave = async () => {
    if (!settings) return;
    setSaving(true);
    try {
      await routinesService.saveSettings(settings);
      await onSaved();
      onClose();
    } catch (error) {
      toast.error(errorMessage(error, t("routines.actionFailed")));
    } finally {
      setSaving(false);
    }
  };

  const toggle = (
    label: string,
    hint: string,
    checked: boolean,
    onChange: (value: boolean) => void
  ) => (
    <label className="flex items-start gap-3 cursor-pointer">
      <input
        type="checkbox"
        className="mt-1 w-4 h-4 accent-accent"
        checked={checked}
        onChange={(e) => onChange(e.target.checked)}
      />
      <span>
        <span className="block text-sm font-medium text-foreground">
          {label}
        </span>
        <span className="block text-xs text-muted-foreground">{hint}</span>
      </span>
    </label>
  );

  return (
    <Dialog open={open} onOpenChange={(next) => !next && onClose()}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>{t("routines.settings.title")}</DialogTitle>
          <DialogDescription>
            {t("routines.settings.subtitle")}
          </DialogDescription>
        </DialogHeader>

        {!settings ? (
          <p className="text-sm text-muted-foreground">
            {t("routines.loading")}
          </p>
        ) : (
          <div className="space-y-4">
            {toggle(
              t("routines.settings.summary"),
              t("routines.settings.summaryHint"),
              settings.summary_enabled,
              (summary_enabled) => patch({ summary_enabled })
            )}
            {settings.summary_enabled && (
              <div className="pl-7 space-y-3">
                <label className="flex items-center gap-3 text-sm text-foreground">
                  {t("routines.settings.summaryTime")}
                  <Input
                    type="time"
                    className="w-32"
                    value={settings.summary_time}
                    onChange={(e) => patch({ summary_time: e.target.value })}
                  />
                </label>
                {toggle(
                  t("routines.settings.whenComplete"),
                  t("routines.settings.whenCompleteHint"),
                  settings.summary_when_complete,
                  (summary_when_complete) => patch({ summary_when_complete })
                )}
              </div>
            )}
            <div className="border-t border-border pt-4">
              {toggle(
                t("routines.settings.gamification"),
                t("routines.settings.gamificationHint"),
                settings.gamification_enabled,
                (gamification_enabled) => patch({ gamification_enabled })
              )}
            </div>
          </div>
        )}

        <DialogFooter className="gap-2">
          <Button variant="outline" onClick={onClose} disabled={saving}>
            {t("routines.cancel")}
          </Button>
          <Button
            onClick={handleSave}
            disabled={!settings || !settings.summary_time || saving}
            className="bg-accent hover:bg-accent/90 text-accent-foreground font-semibold"
          >
            {t("routines.form.save")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
