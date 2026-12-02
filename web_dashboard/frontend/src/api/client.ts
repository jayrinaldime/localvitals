import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useCallback, useEffect, useRef } from "react";
import type {
  CorrelationResponse,
  DailyNoteDeleteResponse,
  DailyNoteListResponse,
  DailyNoteResponse,
  DailyNoteUpsertRequest,
  DeviceStatusResponse,
  MetaResponse,
  RangeDashboardResponse,
  RangePreset,
  SyncJobStatus,
  TodayDashboardResponse,
  TrendRangePreset,
  TrendsResponse,
  WatchConfigDeleteResponse,
  WatchConfigResponse,
  WatchConfigUpdateRequest,
} from "./types";

async function fetchJson<T>(url: string): Promise<T> {
  const res = await fetch(url);
  if (!res.ok) {
    throw new Error(`API ${res.status}: ${await res.text()}`);
  }
  return (await res.json()) as T;
}

export function useMeta() {
  return useQuery({
    queryKey: ["meta"],
    queryFn: () => fetchJson<MetaResponse>("/api/v1/meta"),
    staleTime: 30_000,
  });
}

export function useTodayDashboard(date: string | undefined, stepGoal: number) {
  return useQuery({
    queryKey: ["today", date ?? "latest", stepGoal],
    queryFn: () => {
      const params = new URLSearchParams({ step_goal: String(stepGoal) });
      if (date) params.set("date", date);
      return fetchJson<TodayDashboardResponse>(`/api/v1/dashboard/today?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });
}

export function useRangeDashboard(
  range: RangePreset,
  anchor: string | undefined,
  includeIncomplete: boolean,
  stepGoal: number,
  enabled = true,
) {
  return useQuery({
    queryKey: ["range", range, anchor ?? "latest", includeIncomplete, stepGoal],
    queryFn: () => {
      const params = new URLSearchParams({
        range,
        include_incomplete: String(includeIncomplete),
        step_goal: String(stepGoal),
      });
      if (anchor) params.set("anchor", anchor);
      return fetchJson<RangeDashboardResponse>(`/api/v1/dashboard/range?${params.toString()}`);
    },
    enabled,
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });
}

export function usePrefetchRange() {
  const qc = useQueryClient();
  return useCallback(
    (
      range: RangePreset,
      anchor: string | undefined,
      includeIncomplete: boolean,
      stepGoal: number,
    ) => {
      const params = new URLSearchParams({
        range,
        include_incomplete: String(includeIncomplete),
        step_goal: String(stepGoal),
      });
      if (anchor) params.set("anchor", anchor);
      void qc.prefetchQuery({
        queryKey: ["range", range, anchor ?? "latest", includeIncomplete, stepGoal],
        queryFn: () =>
          fetchJson<RangeDashboardResponse>(`/api/v1/dashboard/range?${params.toString()}`),
        staleTime: 60_000,
      });
    },
    [qc],
  );
}

export function useTrends(
  range: TrendRangePreset,
  anchor: string | undefined,
  includeIncomplete: boolean,
) {
  return useQuery({
    queryKey: ["trends", range, anchor ?? "latest", includeIncomplete],
    queryFn: () => {
      const params = new URLSearchParams({
        range,
        include_incomplete: String(includeIncomplete),
      });
      if (anchor) params.set("anchor", anchor);
      return fetchJson<TrendsResponse>(`/api/v1/trends?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });
}

export function useCorrelations(
  range: "30d" | "90d" | "1y",
  anchor: string | undefined,
  xMetric: string,
  yMetric: string,
  lag: number,
  includeIncomplete: boolean,
) {
  return useQuery({
    queryKey: ["correlations", range, anchor ?? "latest", xMetric, yMetric, lag, includeIncomplete],
    queryFn: () => {
      const params = new URLSearchParams({
        range,
        x: xMetric,
        y: yMetric,
        lag: String(lag),
        include_incomplete: String(includeIncomplete),
      });
      if (anchor) params.set("anchor", anchor);
      return fetchJson<CorrelationResponse>(`/api/v1/correlations?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });
}

export function useDeviceStatus(days = 30) {
  return useQuery({
    queryKey: ["device-status", days],
    queryFn: () => fetchJson<DeviceStatusResponse>(`/api/v1/device/status?days=${days}`),
    staleTime: 30_000,
  });
}

export function useWatchConfig() {
  return useQuery({
    queryKey: ["watch-config"],
    queryFn: () => fetchJson<WatchConfigResponse>("/api/v1/device/config"),
    staleTime: 15_000,
  });
}

export function useUpdateWatchConfig() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: WatchConfigUpdateRequest) => {
      const res = await fetch("/api/v1/device/config", {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      if (!res.ok) {
        throw new Error(`Failed to save watch config (${res.status}): ${await res.text()}`);
      }
      return (await res.json()) as WatchConfigResponse;
    },
    onSuccess: (saved) => {
      qc.setQueryData(["watch-config"], saved);
      void qc.invalidateQueries({ queryKey: ["device-status"] });
    },
  });
}

export function useClearWatchConfig() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async () => {
      const res = await fetch("/api/v1/device/config", { method: "DELETE" });
      if (!res.ok) {
        throw new Error(`Failed to clear watch config (${res.status}): ${await res.text()}`);
      }
      return (await res.json()) as WatchConfigDeleteResponse;
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["watch-config"] });
    },
  });
}

export function useSyncStatus() {
  const qc = useQueryClient();
  const prevStateRef = useRef<string>("idle");

  const query = useQuery({
    queryKey: ["sync-status"],
    queryFn: () => fetchJson<SyncJobStatus>("/api/v1/sync/status"),
    refetchInterval: (q) => (q.state.data?.state === "running" ? 1000 : false),
    staleTime: 0,
  });

  // When a running sync finishes, immediately refresh all dashboard/meta/device queries
  useEffect(() => {
    const curr = query.data?.state;
    if (prevStateRef.current === "running" && (curr === "succeeded" || curr === "failed")) {
      void qc.invalidateQueries({ queryKey: ["meta"] });
      void qc.invalidateQueries({ queryKey: ["today"] });
      void qc.invalidateQueries({ queryKey: ["range"] });
      void qc.invalidateQueries({ queryKey: ["trends"] });
      void qc.invalidateQueries({ queryKey: ["correlations"] });
      void qc.invalidateQueries({ queryKey: ["device-status"] });
      void qc.invalidateQueries({ queryKey: ["watch-config"] });
    }
    if (curr) prevStateRef.current = curr;
  }, [qc, query.data?.state]);

  return query;
}

export function useTriggerSync() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (days?: number) => {
      const res = await fetch("/api/v1/sync/trigger", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(days ? { days } : {}),
      });
      if (!res.ok) {
        throw new Error(`Sync trigger failed (${res.status}): ${await res.text()}`);
      }
      return (await res.json()) as SyncJobStatus;
    },
    onSuccess: (data) => {
      qc.setQueryData(["sync-status"], data);
    },
  });
}

export function useDailyNote(localDate: string | undefined) {
  return useQuery({
    queryKey: ["daily-note", localDate],
    queryFn: () => fetchJson<DailyNoteResponse>(`/api/v1/notes/${localDate}`),
    enabled: Boolean(localDate),
    staleTime: 30_000,
  });
}

export function useNotesList(q?: string, limit = 120) {
  return useQuery({
    queryKey: ["notes-list", q ?? "", limit],
    queryFn: () => {
      const params = new URLSearchParams({ limit: String(limit) });
      if (q?.trim()) params.set("q", q.trim());
      return fetchJson<DailyNoteListResponse>(`/api/v1/notes?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useSaveDailyNote() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({
      localDate,
      payload,
    }: {
      localDate: string;
      payload: DailyNoteUpsertRequest;
    }) => {
      const res = await fetch(`/api/v1/notes/${localDate}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      if (!res.ok) {
        throw new Error(`Failed to save note (${res.status}): ${await res.text()}`);
      }
      return (await res.json()) as DailyNoteResponse;
    },
    onSuccess: (saved) => {
      qc.setQueryData(["daily-note", saved.local_date], saved);
      void qc.invalidateQueries({ queryKey: ["notes-list"] });
      void qc.invalidateQueries({ queryKey: ["today"] });
      void qc.invalidateQueries({ queryKey: ["range"] });
      void qc.invalidateQueries({ queryKey: ["trends"] });
      void qc.invalidateQueries({ queryKey: ["correlations"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteDailyNote() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (localDate: string) => {
      const res = await fetch(`/api/v1/notes/${localDate}`, { method: "DELETE" });
      if (!res.ok) {
        throw new Error(`Failed to delete note (${res.status}): ${await res.text()}`);
      }
      return (await res.json()) as DailyNoteDeleteResponse;
    },
    onSuccess: (_res, localDate) => {
      void qc.invalidateQueries({ queryKey: ["daily-note", localDate] });
      void qc.invalidateQueries({ queryKey: ["notes-list"] });
      void qc.invalidateQueries({ queryKey: ["today"] });
      void qc.invalidateQueries({ queryKey: ["range"] });
      void qc.invalidateQueries({ queryKey: ["trends"] });
      void qc.invalidateQueries({ queryKey: ["correlations"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}
