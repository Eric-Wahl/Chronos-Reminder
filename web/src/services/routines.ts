import { httpClient } from "./http";

export type RoutineFrequency = "daily" | "weekly" | "monthly";
export type RoutineMoment = "morning" | "noon" | "evening";
export type RoutineStatus =
  | "pending"
  | "done"
  | "skipped"
  | "snoozed"
  | "excused";

export interface RoutineSlotInput {
  id?: string;
  frequency: RoutineFrequency;
  /** ISO weekdays, 1 = Monday ... 7 = Sunday */
  weekdays: number[];
  month_day: number;
  moment: RoutineMoment;
  /** "HH:MM" in the account timezone, only when notifying */
  time: string | null;
  notify: boolean;
}

export interface RoutineSlot extends RoutineSlotInput {
  id: string;
}

export interface Routine {
  id: string;
  name: string;
  icon: string;
  paused: boolean;
  archived_at?: string;
  slots: RoutineSlot[];
}

export interface RoutineInput {
  name: string;
  icon: string;
  slots: RoutineSlotInput[];
}

export interface RoutineOccurrence {
  routine_id: string;
  slot_id: string;
  /** YYYY-MM-DD routine day, which ends at 4 AM */
  day: string;
  name: string;
  icon: string;
  frequency: RoutineFrequency;
  moment: RoutineMoment;
  time: string | null;
  notify: boolean;
  status: RoutineStatus;
  snoozed_until?: string;
  editable: boolean;
  catch_up: boolean;
  catch_up_until: string;
  /** Doesn't count while unanswered (routine added after its time) */
  optional: boolean;
  reason?: string;
}

export type SnoozeOption = "15m" | "3h" | "tonight";

export interface GlobalPause {
  paused: boolean;
  since: string | null;
  resume_day: string | null;
}

export interface ExceptionQuota {
  limit: number;
  window_days: number;
  used: number;
  remaining: number;
  today_excused: boolean;
}

export interface RoutineDayData {
  today: string;
  occurrences: RoutineOccurrence[];
  catch_ups: RoutineOccurrence[];
  snooze_choices: { option: SnoozeOption; until: string }[];
  exceptions: ExceptionQuota;
  global_pause: GlobalPause;
  /** Whether at least one phone can currently show routine notifications */
  push_ready: boolean;
}

export interface RoutineSettings {
  summary_enabled: boolean;
  /** "HH:MM" in the account timezone */
  summary_time: string;
  /** Send the recap even when everything is already validated */
  summary_when_complete: boolean;
  gamification_enabled: boolean;
}

export interface RoutineCount {
  total: number;
  validated: number;
}

export interface RoutineProgress {
  enabled: true;
  today: RoutineCount;
  week: RoutineCount & { needed: number; secured: boolean };
  streak: { current: number; best: number };
  badges: { weeks: number; state: "locked" | "active" | "greyed" }[];
  better_than_last_week: boolean;
}

export type RoutineStateAction = "pause" | "resume" | "archive" | "unarchive";

/** Routines (web/mobile only). Every method throws on failure. */
class RoutinesService {
  async list(archived = false): Promise<Routine[]> {
    const response = await httpClient.get<{ routines: Routine[] }>(
      `/api/routines${archived ? "?archived=true" : ""}`
    );
    return response.routines || [];
  }

  async create(input: RoutineInput): Promise<Routine> {
    return httpClient.post<Routine>("/api/routines", { ...input });
  }

  async update(id: string, input: RoutineInput): Promise<Routine> {
    return httpClient.put<Routine>(`/api/routines/${id}`, { ...input });
  }

  async setState(id: string, action: RoutineStateAction): Promise<Routine> {
    return httpClient.post<Routine>(`/api/routines/${id}/${action}`);
  }

  async remove(id: string): Promise<void> {
    await httpClient.delete(`/api/routines/${id}`);
  }

  /** Occurrences of one day, plus catch-ups, quota and pause state */
  async getDay(day?: string): Promise<RoutineDayData> {
    return httpClient.get<RoutineDayData>(
      `/api/routines/occurrences${day ? `?from=${day}` : ""}`
    );
  }

  /** Occurrences between two days (inclusive, 62 days at most) */
  async getRange(from: string, to: string): Promise<RoutineDayData> {
    return httpClient.get<RoutineDayData>(
      `/api/routines/occurrences?from=${from}&to=${to}`
    );
  }

  /** null when gamification is turned off */
  async getProgress(): Promise<RoutineProgress | null> {
    const response = await httpClient.get<
      RoutineProgress | { enabled: false }
    >("/api/routines/progress");
    return response.enabled ? response : null;
  }

  async getSettings(): Promise<RoutineSettings> {
    return httpClient.get<RoutineSettings>("/api/routines/settings");
  }

  async saveSettings(settings: RoutineSettings): Promise<RoutineSettings> {
    return httpClient.put<RoutineSettings>("/api/routines/settings", {
      ...settings,
    });
  }

  /** "pending" undoes a previous answer */
  async answer(
    slotId: string,
    day: string,
    status: "done" | "skipped" | "pending"
  ): Promise<void> {
    await httpClient.put("/api/routines/occurrences", {
      slot_id: slotId,
      day,
      status,
    });
  }

  async snooze(
    slotId: string,
    day: string,
    option: SnoozeOption
  ): Promise<void> {
    await httpClient.post("/api/routines/occurrences/snooze", {
      slot_id: slotId,
      day,
      option,
    });
  }

  async excuse(day: string, slotIds: string[], reason: string): Promise<void> {
    await httpClient.post("/api/routines/occurrences/exception", {
      day,
      slot_ids: slotIds,
      reason,
    });
  }

  /** Pauses everything, or changes the resume date while paused */
  async setGlobalPause(resumeDay: string | null): Promise<GlobalPause> {
    return httpClient.put<GlobalPause>("/api/routines/pause", {
      resume_day: resumeDay,
    });
  }

  async resumeGlobalPause(): Promise<GlobalPause> {
    return httpClient.delete<GlobalPause>("/api/routines/pause");
  }
}

export const routinesService = new RoutinesService();
