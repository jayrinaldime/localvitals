import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useCallback, useEffect, useRef } from "react";
import { useProfile } from "../state/profile";
import type {
  AssignDeviceRequest,
  AssignedDeviceSummary,
  BleProbeResponse,
  BleScanResponse,
  BodyHeightCreateRequest,
  BodyHeightLogEntry,
  BodyHeightUpdateRequest,
  BodyMetricDeleteResponse,
  BodyMetricsSummaryResponse,
  BodyWeightCreateRequest,
  BodyWeightLogEntry,
  BodyWeightUpdateRequest,
  CorrelationResponse,
  DailyNoteDeleteResponse,
  DailyNoteListResponse,
  DailyNoteResponse,
  DailyNoteUpsertRequest,
  DeviceStatusResponse,
  DietDayResponse,
  DietDeleteResponse,
  DietRangeResponse,
  FoodItemCreateRequest,
  FoodItemDto,
  FoodItemUpdateRequest,
  MealComboCreateRequest,
  MealComboDto,
  MealComboUpdateRequest,
  MealEntryCreateRequest,
  MealEntryDto,
  MealEntryUpdateRequest,
  MealType,
  MetaResponse,
  NutritionGoalDto,
  NutritionGoalUpsertRequest,
  RangeDashboardResponse,
  RangePreset,
  SyncJobStatus,
  TodayDashboardResponse,
  TrendRangePreset,
  TrendsResponse,
  UnassignDeviceResponse,
  UpdateAssignmentRequest,
  UserCreateRequest,
  UserDeleteResponse,
  UserProfileSummary,
  UserUpdateRequest,
  WatchConfigDeleteResponse,
  WatchConfigResponse,
  WatchConfigUpdateRequest,
  WaterLogDto,
} from "./types";

async function fetchJson<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, init);
  if (!res.ok) {
    let detail = await res.text();
    try {
      const parsed = JSON.parse(detail) as { detail?: string };
      if (parsed.detail) detail = parsed.detail;
    } catch {
      // keep raw text
    }
    throw new Error(detail || `API ${res.status}`);
  }
  return (await res.json()) as T;
}

function appendUserParam(params: URLSearchParams, userId: number | null) {
  if (userId !== null) {
    params.set("user", String(userId));
  }
}

export function useMeta() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["meta", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MetaResponse>(`/api/v1/meta${qs ? `?${qs}` : ""}`);
    },
    staleTime: 30_000,
  });
}

export function useTodayDashboard(date: string | undefined, stepGoal: number) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["today", activeUserId, date ?? "latest", stepGoal],
    queryFn: () => {
      const params = new URLSearchParams({ step_goal: String(stepGoal) });
      if (date) params.set("date", date);
      appendUserParam(params, activeUserId);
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
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["range", activeUserId, range, anchor ?? "latest", includeIncomplete, stepGoal],
    queryFn: () => {
      const params = new URLSearchParams({
        range,
        include_incomplete: String(includeIncomplete),
        step_goal: String(stepGoal),
      });
      if (anchor) params.set("anchor", anchor);
      appendUserParam(params, activeUserId);
      return fetchJson<RangeDashboardResponse>(`/api/v1/dashboard/range?${params.toString()}`);
    },
    enabled,
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });
}

export function usePrefetchRange() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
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
      appendUserParam(params, activeUserId);
      void qc.prefetchQuery({
        queryKey: ["range", activeUserId, range, anchor ?? "latest", includeIncomplete, stepGoal],
        queryFn: () =>
          fetchJson<RangeDashboardResponse>(`/api/v1/dashboard/range?${params.toString()}`),
        staleTime: 60_000,
      });
    },
    [activeUserId, qc],
  );
}

export function useTrends(
  range: TrendRangePreset,
  anchor: string | undefined,
  includeIncomplete: boolean,
) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["trends", activeUserId, range, anchor ?? "latest", includeIncomplete],
    queryFn: () => {
      const params = new URLSearchParams({
        range,
        include_incomplete: String(includeIncomplete),
      });
      if (anchor) params.set("anchor", anchor);
      appendUserParam(params, activeUserId);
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
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: [
      "correlations",
      activeUserId,
      range,
      anchor ?? "latest",
      xMetric,
      yMetric,
      lag,
      includeIncomplete,
    ],
    queryFn: () => {
      const params = new URLSearchParams({
        range,
        x: xMetric,
        y: yMetric,
        lag: String(lag),
        include_incomplete: String(includeIncomplete),
      });
      if (anchor) params.set("anchor", anchor);
      appendUserParam(params, activeUserId);
      return fetchJson<CorrelationResponse>(`/api/v1/correlations?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });
}

export function useDeviceStatus(days = 30, deviceMac?: string | null) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["device-status", activeUserId, deviceMac ?? "primary", days],
    queryFn: () => {
      const params = new URLSearchParams({ days: String(days) });
      appendUserParam(params, activeUserId);
      if (deviceMac) params.set("device_mac", deviceMac);
      return fetchJson<DeviceStatusResponse>(`/api/v1/device/status?${params.toString()}`);
    },
    staleTime: 30_000,
  });
}

export function useWatchConfig(deviceMac?: string | null) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["watch-config", activeUserId, deviceMac ?? "primary"],
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      if (deviceMac) params.set("device_mac", deviceMac);
      const qs = params.toString();
      return fetchJson<WatchConfigResponse>(`/api/v1/device/config${qs ? `?${qs}` : ""}`);
    },
    staleTime: 15_000,
  });
}

export function useUpdateWatchConfig(deviceMac?: string | null) {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: async (payload: WatchConfigUpdateRequest) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      if (deviceMac) params.set("device_mac", deviceMac);
      const qs = params.toString();
      return fetchJson<WatchConfigResponse>(`/api/v1/device/config${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: (saved) => {
      qc.setQueryData(["watch-config", activeUserId, deviceMac ?? "primary"], saved);
      void qc.invalidateQueries({ queryKey: ["device-status"] });
    },
  });
}

export function useClearWatchConfig(deviceMac?: string | null) {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: async () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      if (deviceMac) params.set("device_mac", deviceMac);
      const qs = params.toString();
      return fetchJson<WatchConfigDeleteResponse>(`/api/v1/device/config${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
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
      void qc.invalidateQueries({ queryKey: ["user-devices"] });
    }
    if (curr) prevStateRef.current = curr;
  }, [qc, query.data?.state]);

  return query;
}

export function useTriggerSync() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: async (opts?: number | { days?: number; deviceMac?: string }) => {
      const body: Record<string, unknown> = {};
      if (typeof opts === "number") {
        body.days = opts;
      } else if (opts) {
        if (opts.days !== undefined) body.days = opts.days;
        if (opts.deviceMac) body.device_mac = opts.deviceMac;
      }
      if (activeUserId !== null) body.user = String(activeUserId);
      return fetchJson<SyncJobStatus>("/api/v1/sync/trigger", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      });
    },
    onSuccess: (data) => {
      qc.setQueryData(["sync-status"], data);
    },
  });
}

export function useDailyNote(localDate: string | undefined) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["daily-note", activeUserId, localDate],
    queryFn: () => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DailyNoteResponse>(`/api/v1/notes/${localDate}${qs ? `?${qs}` : ""}`);
    },
    enabled: Boolean(localDate),
    staleTime: 30_000,
  });
}

export function useNotesList(q?: string, limit = 120) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["notes-list", activeUserId, q ?? "", limit],
    queryFn: () => {
      const params = new URLSearchParams({ limit: String(limit) });
      if (q?.trim()) params.set("q", q.trim());
      appendUserParam(params, activeUserId);
      return fetchJson<DailyNoteListResponse>(`/api/v1/notes?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useSaveDailyNote() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: async ({
      localDate,
      payload,
    }: {
      localDate: string;
      payload: DailyNoteUpsertRequest;
    }) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DailyNoteResponse>(`/api/v1/notes/${localDate}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: (saved) => {
      qc.setQueryData(["daily-note", activeUserId, saved.local_date], saved);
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
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: async (localDate: string) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DailyNoteDeleteResponse>(`/api/v1/notes/${localDate}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: (_res, localDate) => {
      void qc.invalidateQueries({ queryKey: ["daily-note", activeUserId, localDate] });
      void qc.invalidateQueries({ queryKey: ["notes-list"] });
      void qc.invalidateQueries({ queryKey: ["today"] });
      void qc.invalidateQueries({ queryKey: ["range"] });
      void qc.invalidateQueries({ queryKey: ["trends"] });
      void qc.invalidateQueries({ queryKey: ["correlations"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

// ------------------------------------------------------------------
// User Profiles, Avatars, Multi-Watch Assignments & BLE Ops
// ------------------------------------------------------------------

export function useCreateUser() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (body: UserCreateRequest) =>
      fetchJson<UserProfileSummary>("/api/v1/users", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["users"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateUser() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ userId, body }: { userId: number; body: UserUpdateRequest }) =>
      fetchJson<UserProfileSummary>(`/api/v1/users/${userId}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["users"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
      void qc.invalidateQueries({ queryKey: ["today"] });
      void qc.invalidateQueries({ queryKey: ["range"] });
    },
  });
}

export function useDeleteUser() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (userId: number) =>
      fetchJson<UserDeleteResponse>(`/api/v1/users/${userId}`, { method: "DELETE" }),
    onSuccess: () => {
      void qc.invalidateQueries();
    },
  });
}

export function useUploadAvatar() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({ userId, file }: { userId: number; file: File }) => {
      const form = new FormData();
      form.append("file", file);
      return fetchJson<UserProfileSummary>(`/api/v1/users/${userId}/avatar`, {
        method: "PUT",
        body: form,
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["users"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteAvatar() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (userId: number) =>
      fetchJson<UserProfileSummary>(`/api/v1/users/${userId}/avatar`, { method: "DELETE" }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["users"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUserDevices(userId?: number | null) {
  const { activeUserId } = useProfile();
  const uid = userId ?? activeUserId;
  return useQuery({
    queryKey: ["user-devices", uid],
    queryFn: () => fetchJson<AssignedDeviceSummary[]>(`/api/v1/users/${uid}/devices`),
    enabled: uid !== null,
    staleTime: 15_000,
  });
}

export function useBleScan() {
  return useMutation({
    mutationFn: () => fetchJson<BleScanResponse>("/api/v1/ble/scan", { method: "POST" }),
  });
}

export function useBleProbe() {
  return useMutation({
    mutationFn: (body: {
      device_mac: string;
      device_name?: string | null;
      os_address?: string | null;
    }) =>
      fetchJson<BleProbeResponse>("/api/v1/ble/probe", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      }),
  });
}

export function useAssignDevice() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ userId, body }: { userId: number; body: AssignDeviceRequest }) =>
      fetchJson<AssignedDeviceSummary>(`/api/v1/users/${userId}/devices`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["user-devices"] });
      void qc.invalidateQueries({ queryKey: ["users"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
      void qc.invalidateQueries({ queryKey: ["device-status"] });
      void qc.invalidateQueries({ queryKey: ["watch-config"] });
    },
  });
}

export function useUpdateAssignment() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({
      userId,
      deviceMac,
      body,
    }: {
      userId: number;
      deviceMac: string;
      body: UpdateAssignmentRequest;
    }) =>
      fetchJson<AssignedDeviceSummary>(
        `/api/v1/users/${userId}/devices/${encodeURIComponent(deviceMac)}`,
        {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
        },
      ),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["user-devices"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUnassignDevice() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({
      userId,
      deviceMac,
      forceWithoutReset = false,
      archiveDevice = false,
    }: {
      userId: number;
      deviceMac: string;
      forceWithoutReset?: boolean;
      archiveDevice?: boolean;
    }) =>
      fetchJson<UnassignDeviceResponse>(
        `/api/v1/users/${userId}/devices/${encodeURIComponent(deviceMac)}`,
        {
          method: "DELETE",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            force_without_reset: forceWithoutReset,
            archive_device: archiveDevice,
          }),
        },
      ),
    onSuccess: (res) => {
      if (res.unassigned) {
        void qc.invalidateQueries({ queryKey: ["user-devices"] });
        void qc.invalidateQueries({ queryKey: ["users"] });
        void qc.invalidateQueries({ queryKey: ["meta"] });
        void qc.invalidateQueries({ queryKey: ["device-status"] });
        void qc.invalidateQueries({ queryKey: ["watch-config"] });
      }
    },
  });
}

// ------------------------------------------------------------------
// Body Weight & Height Logs
// ------------------------------------------------------------------

export function useBodySummary(fromDate?: string, toDate?: string, limit = 500) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["body-summary", activeUserId, fromDate ?? "", toDate ?? "", limit],
    queryFn: () => {
      const params = new URLSearchParams({ limit: String(limit) });
      if (fromDate) params.set("from", fromDate);
      if (toDate) params.set("to", toDate);
      appendUserParam(params, activeUserId);
      return fetchJson<BodyMetricsSummaryResponse>(`/api/v1/body/summary?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useCreateWeightLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: BodyWeightCreateRequest) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<BodyWeightLogEntry>(`/api/v1/body/weight${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-summary"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateWeightLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ logId, payload }: { logId: number; payload: BodyWeightUpdateRequest }) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<BodyWeightLogEntry>(`/api/v1/body/weight/${logId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-summary"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteWeightLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (logId: number) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<BodyMetricDeleteResponse>(
        `/api/v1/body/weight/${logId}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-summary"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateHeightLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: BodyHeightCreateRequest) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<BodyHeightLogEntry>(`/api/v1/body/height${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-summary"] });
      void qc.invalidateQueries({ queryKey: ["users"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}
// ------------------------------------------------------------------
// Diet & Nutrition
// ------------------------------------------------------------------

function appendDietUserId(params: URLSearchParams, userId: number | null) {
  if (userId !== null) {
    params.set("user_id", String(userId));
  }
}

export function useDietDay(date: string | undefined, enabled = true) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-day", activeUserId, date ?? "latest"],
    queryFn: () => {
      const params = new URLSearchParams();
      if (date) params.set("date", date);
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDayResponse>(`/api/v1/diet/day${qs ? `?${qs}` : ""}`);
    },
    enabled,
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useDietRange(fromDate: string, toDate: string, enabled = true) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-range", activeUserId, fromDate, toDate],
    queryFn: () => {
      const params = new URLSearchParams({ from: fromDate, to: toDate });
      appendDietUserId(params, activeUserId);
      return fetchJson<DietRangeResponse>(`/api/v1/diet/range?${params.toString()}`);
    },
    enabled: enabled && Boolean(fromDate) && Boolean(toDate),
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useDietGoals() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-goals", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<NutritionGoalDto>(`/api/v1/diet/goals${qs ? `?${qs}` : ""}`);
    },
    staleTime: 60_000,
  });
}

export function useUpsertDietGoals() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: NutritionGoalUpsertRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<NutritionGoalDto>(`/api/v1/diet/goals${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-goals"] });
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: MealEntryCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto>(`/api/v1/diet/entries${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ entryId, payload }: { entryId: number; payload: MealEntryUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto>(`/api/v1/diet/entries/${entryId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (entryId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(
        `/api/v1/diet/entries/${entryId}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCopyYesterdayMeals() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({
      targetDate,
      mealType,
    }: {
      targetDate: string;
      mealType?: MealType | null;
    }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto[]>(
        `/api/v1/diet/entries/copy-yesterday${qs ? `?${qs}` : ""}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ target_date: targetDate, meal_type: mealType ?? null }),
        },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateWaterLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ localDate, amountMl }: { localDate: string; amountMl: number }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WaterLogDto>(`/api/v1/diet/water${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ local_date: localDate, amount_ml: amountMl }),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteWaterLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (waterId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/water/${waterId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDietFoods(query?: string, favoritesOnly = false, limit = 200) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-foods", activeUserId, query ?? "", favoritesOnly, limit],
    queryFn: () => {
      const params = new URLSearchParams({ limit: String(limit) });
      if (query && query.trim()) params.set("q", query.trim());
      if (favoritesOnly) params.set("favorites_only", "true");
      appendDietUserId(params, activeUserId);
      return fetchJson<FoodItemDto[]>(`/api/v1/diet/foods?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useCreateFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: FoodItemCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<FoodItemDto>(`/api/v1/diet/foods${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ foodId, payload }: { foodId: number; payload: FoodItemUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<FoodItemDto>(`/api/v1/diet/foods/${foodId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (foodId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/foods/${foodId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDietCombos() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-combos", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto[]>(`/api/v1/diet/combos${qs ? `?${qs}` : ""}`);
    },
    staleTime: 30_000,
  });
}

export function useCreateMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: MealComboCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto>(`/api/v1/diet/combos${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ comboId, payload }: { comboId: number; payload: MealComboUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto>(`/api/v1/diet/combos/${comboId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (comboId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/combos/${comboId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateHeightLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ logId, payload }: { logId: number; payload: BodyHeightUpdateRequest }) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<BodyHeightLogEntry>(`/api/v1/body/height/${logId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-summary"] });
      void qc.invalidateQueries({ queryKey: ["users"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

// ------------------------------------------------------------------
// Diet & Nutrition
// ------------------------------------------------------------------

function appendDietUserId(params: URLSearchParams, userId: number | null) {
  if (userId !== null) {
    params.set("user_id", String(userId));
  }
}

export function useDietDay(date: string | undefined, enabled = true) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-day", activeUserId, date ?? "latest"],
    queryFn: () => {
      const params = new URLSearchParams();
      if (date) params.set("date", date);
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDayResponse>(`/api/v1/diet/day${qs ? `?${qs}` : ""}`);
    },
    enabled,
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useDietRange(fromDate: string, toDate: string, enabled = true) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-range", activeUserId, fromDate, toDate],
    queryFn: () => {
      const params = new URLSearchParams({ from: fromDate, to: toDate });
      appendDietUserId(params, activeUserId);
      return fetchJson<DietRangeResponse>(`/api/v1/diet/range?${params.toString()}`);
    },
    enabled: enabled && Boolean(fromDate) && Boolean(toDate),
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useDietGoals() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-goals", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<NutritionGoalDto>(`/api/v1/diet/goals${qs ? `?${qs}` : ""}`);
    },
    staleTime: 60_000,
  });
}

export function useUpsertDietGoals() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: NutritionGoalUpsertRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<NutritionGoalDto>(`/api/v1/diet/goals${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-goals"] });
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: MealEntryCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto>(`/api/v1/diet/entries${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ entryId, payload }: { entryId: number; payload: MealEntryUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto>(`/api/v1/diet/entries/${entryId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (entryId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(
        `/api/v1/diet/entries/${entryId}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCopyYesterdayMeals() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({
      targetDate,
      mealType,
    }: {
      targetDate: string;
      mealType?: MealType | null;
    }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto[]>(
        `/api/v1/diet/entries/copy-yesterday${qs ? `?${qs}` : ""}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ target_date: targetDate, meal_type: mealType ?? null }),
        },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateWaterLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ localDate, amountMl }: { localDate: string; amountMl: number }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WaterLogDto>(`/api/v1/diet/water${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ local_date: localDate, amount_ml: amountMl }),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteWaterLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (waterId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/water/${waterId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDietFoods(query?: string, favoritesOnly = false, limit = 200) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-foods", activeUserId, query ?? "", favoritesOnly, limit],
    queryFn: () => {
      const params = new URLSearchParams({ limit: String(limit) });
      if (query && query.trim()) params.set("q", query.trim());
      if (favoritesOnly) params.set("favorites_only", "true");
      appendDietUserId(params, activeUserId);
      return fetchJson<FoodItemDto[]>(`/api/v1/diet/foods?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useCreateFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: FoodItemCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<FoodItemDto>(`/api/v1/diet/foods${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ foodId, payload }: { foodId: number; payload: FoodItemUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<FoodItemDto>(`/api/v1/diet/foods/${foodId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (foodId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/foods/${foodId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDietCombos() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-combos", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto[]>(`/api/v1/diet/combos${qs ? `?${qs}` : ""}`);
    },
    staleTime: 30_000,
  });
}

export function useCreateMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: MealComboCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto>(`/api/v1/diet/combos${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ comboId, payload }: { comboId: number; payload: MealComboUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto>(`/api/v1/diet/combos/${comboId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (comboId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/combos/${comboId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteHeightLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (logId: number) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<BodyMetricDeleteResponse>(
        `/api/v1/body/height/${logId}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-summary"] });
      void qc.invalidateQueries({ queryKey: ["users"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

// ------------------------------------------------------------------
// Diet & Nutrition
// ------------------------------------------------------------------

function appendDietUserId(params: URLSearchParams, userId: number | null) {
  if (userId !== null) {
    params.set("user_id", String(userId));
  }
}

export function useDietDay(date: string | undefined, enabled = true) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-day", activeUserId, date ?? "latest"],
    queryFn: () => {
      const params = new URLSearchParams();
      if (date) params.set("date", date);
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDayResponse>(`/api/v1/diet/day${qs ? `?${qs}` : ""}`);
    },
    enabled,
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useDietRange(fromDate: string, toDate: string, enabled = true) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-range", activeUserId, fromDate, toDate],
    queryFn: () => {
      const params = new URLSearchParams({ from: fromDate, to: toDate });
      appendDietUserId(params, activeUserId);
      return fetchJson<DietRangeResponse>(`/api/v1/diet/range?${params.toString()}`);
    },
    enabled: enabled && Boolean(fromDate) && Boolean(toDate),
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useDietGoals() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-goals", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<NutritionGoalDto>(`/api/v1/diet/goals${qs ? `?${qs}` : ""}`);
    },
    staleTime: 60_000,
  });
}

export function useUpsertDietGoals() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: NutritionGoalUpsertRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<NutritionGoalDto>(`/api/v1/diet/goals${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-goals"] });
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: MealEntryCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto>(`/api/v1/diet/entries${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ entryId, payload }: { entryId: number; payload: MealEntryUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto>(`/api/v1/diet/entries/${entryId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (entryId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/entries/${entryId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCopyYesterdayMeals() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({
      targetDate,
      mealType,
    }: {
      targetDate: string;
      mealType?: MealType | null;
    }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto[]>(`/api/v1/diet/entries/copy-yesterday${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ target_date: targetDate, meal_type: mealType ?? null }),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateWaterLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ localDate, amountMl }: { localDate: string; amountMl: number }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WaterLogDto>(`/api/v1/diet/water${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ local_date: localDate, amount_ml: amountMl }),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteWaterLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (waterId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/water/${waterId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDietFoods(query?: string, favoritesOnly = false, limit = 200) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-foods", activeUserId, query ?? "", favoritesOnly, limit],
    queryFn: () => {
      const params = new URLSearchParams({ limit: String(limit) });
      if (query?.trim()) params.set("q", query.trim());
      if (favoritesOnly) params.set("favorites_only", "true");
      appendDietUserId(params, activeUserId);
      return fetchJson<FoodItemDto[]>(`/api/v1/diet/foods?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useCreateFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: FoodItemCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<FoodItemDto>(`/api/v1/diet/foods${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ foodId, payload }: { foodId: number; payload: FoodItemUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<FoodItemDto>(`/api/v1/diet/foods/${foodId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (foodId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/foods/${foodId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDietCombos() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-combos", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto[]>(`/api/v1/diet/combos${qs ? `?${qs}` : ""}`);
    },
    staleTime: 30_000,
  });
}

export function useCreateMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: MealComboCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto>(`/api/v1/diet/combos${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ comboId, payload }: { comboId: number; payload: MealComboUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto>(`/api/v1/diet/combos/${comboId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (comboId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/combos/${comboId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

// ------------------------------------------------------------------
// Diet & Nutrition
// ------------------------------------------------------------------

function appendDietUserId(params: URLSearchParams, userId: number | null) {
  if (userId !== null) {
    params.set("user_id", String(userId));
  }
}

export function useDietDay(date: string | undefined, enabled = true) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-day", activeUserId, date ?? "latest"],
    queryFn: () => {
      const params = new URLSearchParams();
      if (date) params.set("date", date);
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDayResponse>(`/api/v1/diet/day${qs ? `?${qs}` : ""}`);
    },
    enabled,
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useDietRange(fromDate: string, toDate: string, enabled = true) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-range", activeUserId, fromDate, toDate],
    queryFn: () => {
      const params = new URLSearchParams({ from: fromDate, to: toDate });
      appendDietUserId(params, activeUserId);
      return fetchJson<DietRangeResponse>(`/api/v1/diet/range?${params.toString()}`);
    },
    enabled: enabled && Boolean(fromDate) && Boolean(toDate),
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useDietGoals() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-goals", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<NutritionGoalDto>(`/api/v1/diet/goals${qs ? `?${qs}` : ""}`);
    },
    staleTime: 60_000,
  });
}

export function useUpsertDietGoals() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: NutritionGoalUpsertRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<NutritionGoalDto>(`/api/v1/diet/goals${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-goals"] });
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: MealEntryCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto>(`/api/v1/diet/entries${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ entryId, payload }: { entryId: number; payload: MealEntryUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto>(`/api/v1/diet/entries/${entryId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteMealEntry() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (entryId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(
        `/api/v1/diet/entries/${entryId}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCopyYesterdayMeals() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({
      targetDate,
      mealType,
    }: {
      targetDate: string;
      mealType?: MealType | null;
    }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealEntryDto[]>(
        `/api/v1/diet/entries/copy-yesterday${qs ? `?${qs}` : ""}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ target_date: targetDate, meal_type: mealType ?? null }),
        },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["daily-note"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useCreateWaterLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ localDate, amountMl }: { localDate: string; amountMl: number }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<WaterLogDto>(`/api/v1/diet/water${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ local_date: localDate, amount_ml: amountMl }),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteWaterLog() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (waterId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/water/${waterId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
      void qc.invalidateQueries({ queryKey: ["diet-range"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDietFoods(query?: string, favoritesOnly = false, limit = 200) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-foods", activeUserId, query ?? "", favoritesOnly, limit],
    queryFn: () => {
      const params = new URLSearchParams({ limit: String(limit) });
      if (query && query.trim()) params.set("q", query.trim());
      if (favoritesOnly) params.set("favorites_only", "true");
      appendDietUserId(params, activeUserId);
      return fetchJson<FoodItemDto[]>(`/api/v1/diet/foods?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useCreateFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: FoodItemCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<FoodItemDto>(`/api/v1/diet/foods${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ foodId, payload }: { foodId: number; payload: FoodItemUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<FoodItemDto>(`/api/v1/diet/foods/${foodId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteFoodItem() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (foodId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/foods/${foodId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-foods"] });
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDietCombos() {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["diet-combos", activeUserId],
    queryFn: () => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto[]>(`/api/v1/diet/combos${qs ? `?${qs}` : ""}`);
    },
    staleTime: 30_000,
  });
}

export function useCreateMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: MealComboCreateRequest) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto>(`/api/v1/diet/combos${qs ? `?${qs}` : ""}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ comboId, payload }: { comboId: number; payload: MealComboUpdateRequest }) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<MealComboDto>(`/api/v1/diet/combos/${comboId}${qs ? `?${qs}` : ""}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteMealCombo() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (comboId: number) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(`/api/v1/diet/combos/${comboId}${qs ? `?${qs}` : ""}`, {
        method: "DELETE",
      });
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-combos"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}
