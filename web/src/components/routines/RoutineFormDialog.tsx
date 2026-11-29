import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { Plus, Trash2 } from "lucide-react";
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
import { Label } from "@/components/ui/label";
import {
  routinesService,
  type Routine,
  type RoutineFrequency,
  type RoutineMoment,
  type RoutineSlotInput,
} from "@/services/routines";
import {
  DEFAULT_MOMENT_TIMES,
  errorMessage,
  ISO_WEEKDAYS,
  MAX_SLOTS_PER_ROUTINE,
  MOMENTS,
  weekdayName,
} from "@/lib/routines";
import { cn } from "@/lib/utils";

interface RoutineFormDialogProps {
  open: boolean;
  /** null creates a new routine */
  routine: Routine | null;
  onClose: () => void;
  onSaved: () => Promise<void>;
}

type DraftSlot = RoutineSlotInput & { key: string };

const FREQUENCIES: RoutineFrequency[] = ["daily", "weekly", "monthly"];

let draftSlotCount = 0;

const newSlot = (): DraftSlot => ({
  key: `new-${++draftSlotCount}`,
  frequency: "daily",
  weekdays: [],
  month_day: 1,
  moment: "evening",
  time: null,
  notify: false,
});

const isSlotValid = (slot: DraftSlot) =>
  (slot.frequency !== "weekly" || slot.weekdays.length > 0) &&
  (slot.frequency !== "monthly" ||
    (slot.month_day >= 1 && slot.month_day <= 31)) &&
  (!slot.notify || !!slot.time);

const selectClass =
  "w-full px-3 py-2 bg-background border border-border rounded-md text-foreground text-sm focus:outline-none focus:border-accent/50";

const chipClass = (active: boolean) =>
  cn(
    "px-2.5 py-1.5 rounded-md border text-xs font-medium transition-colors",
    active
      ? "border-accent bg-accent text-accent-foreground"
      : "border-border text-muted-foreground hover:border-accent/50"
  );

export function RoutineFormDialog({
  open,
  routine,
  onClose,
  onSaved,
}: RoutineFormDialogProps) {
  const { t, i18n } = useTranslation();
  const [name, setName] = useState("");
  const [icon, setIcon] = useState("");
  const [slots, setSlots] = useState<DraftSlot[]>([]);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!open) return;
    setName(routine?.name ?? "");
    setIcon(routine?.icon ?? "");
    setSlots(
      routine
        ? routine.slots.map((s) => ({
            ...s,
            month_day: s.month_day || 1,
            key: s.id,
          }))
        : [newSlot()]
    );
  }, [open, routine]);

  const patchSlot = (key: string, patch: Partial<DraftSlot>) => {
    setSlots((previous) =>
      previous.map((s) => (s.key === key ? { ...s, ...patch } : s))
    );
  };

  const toggleWeekday = (slot: DraftSlot, day: number) => {
    const weekdays = slot.weekdays.includes(day)
      ? slot.weekdays.filter((d) => d !== day)
      : [...slot.weekdays, day].sort((a, b) => a - b);
    patchSlot(slot.key, { weekdays });
  };

  const setMoment = (slot: DraftSlot, moment: RoutineMoment) => {
    // Follow the moment as long as the time is still a suggested one
    const isSuggested =
      slot.time !== null && slot.time === DEFAULT_MOMENT_TIMES[slot.moment];
    patchSlot(slot.key, {
      moment,
      time: isSuggested ? DEFAULT_MOMENT_TIMES[moment] : slot.time,
    });
  };

  const canSave =
    name.trim() !== "" && slots.length > 0 && slots.every(isSlotValid);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!canSave) return;
    setSaving(true);
    try {
      const input = {
        name: name.trim(),
        icon: icon.trim(),
        slots: slots.map((s) => ({
          id: s.id,
          frequency: s.frequency,
          weekdays: s.frequency === "weekly" ? s.weekdays : [],
          month_day: s.frequency === "monthly" ? s.month_day : 0,
          moment: s.moment,
          time: s.notify ? s.time : null,
          notify: s.notify,
        })),
      };
      if (routine) await routinesService.update(routine.id, input);
      else await routinesService.create(input);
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
      <DialogContent className="sm:max-w-lg max-h-[90vh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle>
            {routine ? t("routines.form.editTitle") : t("routines.form.title")}
          </DialogTitle>
          <DialogDescription>{t("routines.form.subtitle")}</DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="flex gap-3">
            <div className="w-20 space-y-1">
              <Label htmlFor="routine-icon">{t("routines.form.icon")}</Label>
              <Input
                id="routine-icon"
                value={icon}
                maxLength={8}
                placeholder="⌚"
                onChange={(e) => setIcon(e.target.value)}
                className="text-center"
              />
            </div>
            <div className="flex-1 space-y-1">
              <Label htmlFor="routine-name">{t("routines.form.name")}</Label>
              <Input
                id="routine-name"
                value={name}
                maxLength={100}
                placeholder={t("routines.form.namePlaceholder")}
                onChange={(e) => setName(e.target.value)}
              />
            </div>
          </div>

          {slots.map((slot, index) => (
            <div
              key={slot.key}
              className="rounded-lg border border-border p-3 space-y-3"
            >
              <div className="flex items-center justify-between">
                <p className="text-sm font-semibold text-foreground">
                  {t("routines.form.slot", { number: index + 1 })}
                </p>
                {slots.length > 1 && (
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    aria-label={t("routines.form.removeSlot")}
                    onClick={() =>
                      setSlots((p) => p.filter((s) => s.key !== slot.key))
                    }
                  >
                    <Trash2 className="w-4 h-4 text-muted-foreground" />
                  </Button>
                )}
              </div>

              <select
                aria-label={t("routines.form.frequency")}
                value={slot.frequency}
                onChange={(e) =>
                  patchSlot(slot.key, {
                    frequency: e.target.value as RoutineFrequency,
                  })
                }
                className={selectClass}
              >
                {FREQUENCIES.map((f) => (
                  <option key={f} value={f}>
                    {t(`routines.frequencies.${f}`)}
                  </option>
                ))}
              </select>

              {slot.frequency === "weekly" && (
                <div className="flex flex-wrap gap-1.5">
                  {ISO_WEEKDAYS.map((day) => (
                    <button
                      key={day}
                      type="button"
                      aria-pressed={slot.weekdays.includes(day)}
                      onClick={() => toggleWeekday(slot, day)}
                      className={chipClass(slot.weekdays.includes(day))}
                    >
                      {weekdayName(day, i18n.language)}
                    </button>
                  ))}
                </div>
              )}

              {slot.frequency === "monthly" && (
                <div className="space-y-1">
                  <Label htmlFor={`day-${slot.key}`}>
                    {t("routines.form.monthDay")}
                  </Label>
                  <Input
                    id={`day-${slot.key}`}
                    type="number"
                    min={1}
                    max={31}
                    value={slot.month_day || ""}
                    onChange={(e) =>
                      patchSlot(slot.key, {
                        month_day: Number(e.target.value),
                      })
                    }
                    className="w-24"
                  />
                  {slot.month_day > 28 && (
                    <p className="text-xs text-muted-foreground">
                      {t("routines.form.shortMonths")}
                    </p>
                  )}
                </div>
              )}

              <div className="flex gap-1.5">
                {MOMENTS.map((moment) => (
                  <button
                    key={moment}
                    type="button"
                    aria-pressed={slot.moment === moment}
                    onClick={() => setMoment(slot, moment)}
                    className={cn(chipClass(slot.moment === moment), "flex-1")}
                  >
                    {t(`routines.moments.${moment}`)}
                  </button>
                ))}
              </div>

              <div className="flex items-center justify-between gap-3">
                <label className="flex items-center gap-2 text-sm text-foreground cursor-pointer">
                  <input
                    type="checkbox"
                    className="w-4 h-4 accent-accent"
                    checked={slot.notify}
                    onChange={(e) =>
                      patchSlot(slot.key, {
                        notify: e.target.checked,
                        time: e.target.checked
                          ? (slot.time ?? DEFAULT_MOMENT_TIMES[slot.moment])
                          : slot.time,
                      })
                    }
                  />
                  {t("routines.form.notify")}
                </label>
                {slot.notify && (
                  <Input
                    type="time"
                    aria-label={t("routines.form.time")}
                    value={slot.time ?? ""}
                    onChange={(e) =>
                      patchSlot(slot.key, { time: e.target.value || null })
                    }
                    className="w-32"
                  />
                )}
              </div>
            </div>
          ))}

          {slots.some((s) => s.notify) && (
            <p className="text-xs text-muted-foreground">
              {t("routines.form.notifyHint")}
            </p>
          )}

          {slots.length < MAX_SLOTS_PER_ROUTINE && (
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => setSlots((p) => [...p, newSlot()])}
              className="gap-2"
            >
              <Plus className="w-4 h-4" />
              {t("routines.form.addSlot")}
            </Button>
          )}

          {routine && (
            <p className="text-xs text-muted-foreground">
              {t("routines.form.historyHint")}
            </p>
          )}

          <DialogFooter className="gap-2">
            <Button
              type="button"
              variant="outline"
              onClick={onClose}
              disabled={saving}
            >
              {t("routines.cancel")}
            </Button>
            <Button
              type="submit"
              disabled={saving || !canSave}
              className="bg-accent hover:bg-accent/90 text-accent-foreground font-semibold"
            >
              {t("routines.form.save")}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
