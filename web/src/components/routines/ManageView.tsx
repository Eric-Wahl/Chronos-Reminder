import { useState } from "react";
import { useTranslation } from "react-i18next";
import {
  Archive,
  ArchiveRestore,
  Bell,
  Pause,
  Pencil,
  Play,
  Trash2,
} from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { DeleteConfirmModal } from "@/components/DeleteConfirmModal";
import {
  routinesService,
  type Routine,
  type RoutineStateAction,
} from "@/services/routines";
import { describeSlot, errorMessage, MAX_ROUTINES } from "@/lib/routines";

interface ManageViewProps {
  routines: Routine[];
  archived: Routine[];
  onEdit: (routine: Routine) => void;
  onChanged: () => Promise<void>;
}

export function ManageView({
  routines,
  archived,
  onEdit,
  onChanged,
}: ManageViewProps) {
  const { t, i18n } = useTranslation();
  const [showArchived, setShowArchived] = useState(false);
  const [toDelete, setToDelete] = useState<Routine | null>(null);
  const [busy, setBusy] = useState(false);

  const run = async (action: () => Promise<unknown>) => {
    setBusy(true);
    try {
      await action();
    } catch (error) {
      toast.error(errorMessage(error, t("routines.actionFailed")));
    } finally {
      await onChanged();
      setBusy(false);
    }
  };

  const setState = (routine: Routine, action: RoutineStateAction) =>
    run(() => routinesService.setState(routine.id, action));

  const iconButton = (
    label: string,
    icon: React.ReactNode,
    onClick: () => void
  ) => (
    <Button
      variant="ghost"
      size="sm"
      disabled={busy}
      onClick={onClick}
      title={label}
      aria-label={label}
    >
      {icon}
    </Button>
  );

  const renderRoutine = (routine: Routine, isArchived: boolean) => (
    <Card key={routine.id} className="border-border bg-card/95 backdrop-blur">
      <CardContent className="py-4 flex flex-col sm:flex-row sm:items-center gap-3">
        <div className="flex-1 min-w-0">
          <p className="font-semibold text-foreground break-words">
            {routine.icon} {routine.name}
            {!isArchived && routine.paused && (
              <span className="ml-2 inline-flex px-2 py-0.5 rounded-full text-xs font-medium bg-yellow-500/20 text-yellow-600 dark:text-yellow-400">
                {t("routines.manage.paused")}
              </span>
            )}
          </p>
          <ul className="mt-1 space-y-0.5">
            {routine.slots.map((slot) => (
              <li
                key={slot.id}
                className="flex items-center gap-1.5 text-xs text-muted-foreground"
              >
                {describeSlot(slot, t, i18n.language)}
                {slot.notify && (
                  <Bell
                    className="w-3 h-3 text-accent"
                    aria-label={t("routines.form.notify")}
                  />
                )}
              </li>
            ))}
          </ul>
        </div>
        <div className="flex gap-1 justify-end">
          {isArchived ? (
            iconButton(
              t("routines.manage.unarchive"),
              <ArchiveRestore className="w-4 h-4" />,
              () => setState(routine, "unarchive")
            )
          ) : (
            <>
              {iconButton(
                t("routines.manage.edit"),
                <Pencil className="w-4 h-4" />,
                () => onEdit(routine)
              )}
              {routine.paused
                ? iconButton(
                    t("routines.manage.resume"),
                    <Play className="w-4 h-4" />,
                    () => setState(routine, "resume")
                  )
                : iconButton(
                    t("routines.manage.pause"),
                    <Pause className="w-4 h-4" />,
                    () => setState(routine, "pause")
                  )}
              {iconButton(
                t("routines.manage.archive"),
                <Archive className="w-4 h-4" />,
                () => setState(routine, "archive")
              )}
            </>
          )}
          {iconButton(
            t("routines.manage.delete"),
            <Trash2 className="w-4 h-4 text-red-500" />,
            () => setToDelete(routine)
          )}
        </div>
      </CardContent>
    </Card>
  );

  return (
    <div className="space-y-3">
      <p className="text-xs text-muted-foreground">
        {t("routines.manage.count", {
          count: routines.length,
          max: MAX_ROUTINES,
        })}
      </p>

      {routines.length === 0 ? (
        <Card className="border-border bg-card/95 backdrop-blur">
          <CardContent className="pt-6 text-center text-muted-foreground">
            {t("routines.manage.empty")}
          </CardContent>
        </Card>
      ) : (
        routines.map((r) => renderRoutine(r, false))
      )}

      {archived.length > 0 && (
        <div className="pt-4 space-y-3">
          <Button
            variant="ghost"
            size="sm"
            onClick={() => setShowArchived((v) => !v)}
            aria-expanded={showArchived}
            className="text-muted-foreground"
          >
            {t("routines.manage.archived", { count: archived.length })}
          </Button>
          {showArchived && archived.map((r) => renderRoutine(r, true))}
        </div>
      )}

      <DeleteConfirmModal
        isOpen={toDelete !== null}
        title={t("routines.manage.deleteTitle")}
        description={t("routines.manage.deleteDescription", {
          name: toDelete?.name,
        })}
        onCancel={() => setToDelete(null)}
        onConfirm={async () => {
          if (!toDelete) return;
          await run(() => routinesService.remove(toDelete.id));
          setToDelete(null);
        }}
        isLoading={busy}
      />
    </div>
  );
}
