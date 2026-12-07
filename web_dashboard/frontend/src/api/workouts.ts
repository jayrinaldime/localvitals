import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useProfile } from "../state/profile";
import { appendUserParam, fetchJson } from "./client";
import type {
  ExerciseHistoryDto,
  WeeklyVolumeDto,
  WorkoutExerciseDto,
  WorkoutExerciseUpsertRequest,
  WorkoutPlanDto,
  WorkoutPlanUpsertRequest,
  WorkoutScheduleDto,
  WorkoutScheduleEntryRequest,
  WorkoutSessionDetailDto,
  WorkoutSessionSummaryDto,
} from "./types";

export function useWorkoutExercises(includeArchived = false) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["workout-exercises", activeUserId, includeArchived],
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      if (includeArchived) params.set("include_archived", "true");
      const qs = params.toString();
      return fetchJson<WorkoutExerciseDto[]>(`/api/v1/workouts/exercises${qs ? `?${qs}` : ""}`);
    },
    staleTime: 60_000,
  });
}

export function useSeedStarterExercises() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WorkoutExerciseDto[]>(
        `/api/v1/workouts/exercises/seed-starter${qs ? `?${qs}` : ""}`,
        { method: "POST" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["workout-exercises"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateWorkoutExercise() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: WorkoutExerciseUpsertRequest) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WorkoutExerciseDto>(`/api/v1/workouts/exercises${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["workout-exercises"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateWorkoutExercise() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({
      exerciseId,
      payload,
    }: {
      exerciseId: number;
      payload: WorkoutExerciseUpsertRequest;
    }) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WorkoutExerciseDto>(
        `/api/v1/workouts/exercises/${exerciseId}${qs ? `?${qs}` : ""}`,
        {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(payload),
        },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["workout-exercises"] });
      void qc.invalidateQueries({ queryKey: ["exercise-history"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteWorkoutExercise() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (exerciseId: number) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<{ deleted: boolean }>(
        `/api/v1/workouts/exercises/${exerciseId}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["workout-exercises"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useExerciseHistory(exerciseId: number | null, limit = 50) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["exercise-history", activeUserId, exerciseId, limit],
    enabled: exerciseId !== null && exerciseId > 0,
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      params.set("limit", String(limit));
      return fetchJson<ExerciseHistoryDto>(
        `/api/v1/workouts/exercises/${exerciseId}/history?${params.toString()}`,
      );
    },
    staleTime: 30_000,
  });
}

export function useWeeklyWorkoutVolume(weeks = 8) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["workout-weekly-volume", activeUserId, weeks],
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      params.set("weeks", String(weeks));
      return fetchJson<WeeklyVolumeDto>(`/api/v1/workouts/volume/weekly?${params.toString()}`);
    },
    staleTime: 30_000,
  });
}

export function useWorkoutPlans() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["workout-plans", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WorkoutPlanDto[]>(`/api/v1/workouts/plans${qs ? `?${qs}` : ""}`);
    },
    staleTime: 60_000,
  });
}

export function useCreateWorkoutPlan() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: WorkoutPlanUpsertRequest) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WorkoutPlanDto>(`/api/v1/workouts/plans${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["workout-plans"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateWorkoutPlan() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ planId, payload }: { planId: number; payload: WorkoutPlanUpsertRequest }) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WorkoutPlanDto>(`/api/v1/workouts/plans/${planId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["workout-plans"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteWorkoutPlan() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (planId: number) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<{ deleted: boolean }>(
        `/api/v1/workouts/plans/${planId}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["workout-plans"] });
      void qc.invalidateQueries({ queryKey: ["workout-schedule"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useWorkoutSchedule() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["workout-schedule", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WorkoutScheduleDto[]>(`/api/v1/workouts/schedule${qs ? `?${qs}` : ""}`);
    },
    staleTime: 60_000,
  });
}

export function useUpdateWorkoutSchedule() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (entries: WorkoutScheduleEntryRequest[]) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WorkoutScheduleDto[]>(`/api/v1/workouts/schedule${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(entries),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["workout-schedule"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useWorkoutSessions(start?: string, end?: string, limit = 100) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["workout-sessions", activeUserId, start, end, limit],
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      if (start) params.set("start", start);
      if (end) params.set("end", end);
      params.set("limit", String(limit));
      return fetchJson<WorkoutSessionSummaryDto[]>(
        `/api/v1/workouts/sessions?${params.toString()}`,
      );
    },
    staleTime: 30_000,
  });
}

export function useWorkoutSessionDetail(sessionId: number | null) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["workout-session-detail", activeUserId, sessionId],
    enabled: sessionId !== null && sessionId > 0,
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WorkoutSessionDetailDto>(
        `/api/v1/workouts/sessions/${sessionId}${qs ? `?${qs}` : ""}`,
      );
    },
    staleTime: 30_000,
  });
}

export function useDeleteWorkoutSession() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (sessionId: number) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<{ deleted: boolean }>(
        `/api/v1/workouts/sessions/${sessionId}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["workout-sessions"] });
      void qc.invalidateQueries({ queryKey: ["workout-weekly-volume"] });
      void qc.invalidateQueries({ queryKey: ["exercise-history"] });
      void qc.invalidateQueries({ queryKey: ["today"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}
