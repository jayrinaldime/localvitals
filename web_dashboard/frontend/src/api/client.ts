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
  BodyRangePreset,
  BodyWeightCreateRequest,
  BodyWeightLogEntry,
  BodyWeightUpdateRequest,
  CorrelationResponse,
  DailyNoteDeleteResponse,
  DailyNoteListResponse,
  DailyNoteResponse,
  DailyNoteUpsertRequest,
  DeviceAlarmItem,
  DeviceAlarmUpsertRequest,
  DeviceAuthKeyUpdateResponse,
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
  ScaleDeviceItem,
  ScaleScanItem,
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

export async function fetchJson<T>(url: string, init?: RequestInit): Promise<T> {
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

export function appendUserParam(params: URLSearchParams, userId: number | null) {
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
      driver_id?: string | null;
    }) =>
      fetchJson<BleProbeResponse>("/api/v1/ble/probe", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      }),
  });
}

export function useUpdateDeviceAuthKey() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({
      deviceMac,
      authKey,
      verifyBle = false,
    }: {
      deviceMac: string;
      authKey: string;
      verifyBle?: boolean;
    }) =>
      fetchJson<DeviceAuthKeyUpdateResponse>(
        `/api/v1/devices/${encodeURIComponent(deviceMac)}/auth-key`,
        {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            auth_key: authKey,
            verify_ble: verifyBle,
          }),
        },
      ),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["user-devices"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
      void qc.invalidateQueries({ queryKey: ["device-status"] });
    },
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

export function useBodySummary(
  fromDate?: string,
  toDate?: string,
  limit = 500,
  range: BodyRangePreset = "all",
) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["body-summary", activeUserId, range, fromDate ?? "", toDate ?? "", limit],
    queryFn: () => {
      const params = new URLSearchParams({ limit: String(limit), range });
      if (fromDate) params.set("from", fromDate);
      if (toDate) params.set("to", toDate);
      appendUserParam(params, activeUserId);
      return fetchJson<BodyMetricsSummaryResponse>(`/api/v1/body/summary?${params.toString()}`);
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useBodyMeasurementsSummary(
  range: BodyRangePreset = "30d",
  fromDate?: string,
  toDate?: string,
  limit = 500,
) {
  const { activeUserId } = useProfile();
  return useQuery({
    queryKey: ["body-tape-summary", activeUserId, range, fromDate ?? "", toDate ?? "", limit],
    queryFn: () => {
      const params = new URLSearchParams({ limit: String(limit), range });
      if (fromDate) params.set("from", fromDate);
      if (toDate) params.set("to", toDate);
      appendUserParam(params, activeUserId);
      return fetchJson<import("./types").BodyMeasurementsSummaryResponse>(
        `/api/v1/body/measurements/summary?${params.toString()}`,
      );
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
}

export function useCreateTapeSession() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (payload: import("./types").BodyMeasurementSessionCreateRequest) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<import("./types").BodyMeasurementSessionEntry>(
        `/api/v1/body/measurements${qs ? `?${qs}` : ""}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(payload),
        },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-tape-summary"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpdateTapeSession() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({
      sessionId,
      payload,
    }: {
      sessionId: number;
      payload: import("./types").BodyMeasurementSessionUpdateRequest;
    }) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<import("./types").BodyMeasurementSessionEntry>(
        `/api/v1/body/measurements/${sessionId}${qs ? `?${qs}` : ""}`,
        {
          method: "PATCH",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(payload),
        },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-tape-summary"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useDeleteTapeSession() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (sessionId: number) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<{ session_id: number; deleted: boolean }>(
        `/api/v1/body/measurements/${sessionId}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-tape-summary"] });
      void qc.invalidateQueries({ queryKey: ["meta"] });
    },
  });
}

export function useUpsertTapeCustomPart() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: ({ slotKey, label }: { slotKey: string; label: string }) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<import("./types").TapeCustomPartEntry>(
        `/api/v1/body/measurements/custom-parts/${slotKey}${qs ? `?${qs}` : ""}`,
        {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ label }),
        },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-tape-summary"] });
    },
  });
}

export function useDeleteTapeCustomPart() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (slotKey: string) => {
      const params = new URLSearchParams();
      appendUserParam(params, activeUserId);
      const qs = params.toString();
      return fetchJson<{ slot_key: string; deleted: boolean }>(
        `/api/v1/body/measurements/custom-parts/${slotKey}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["body-tape-summary"] });
    },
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

export function mealPhotoImageUrl(clientUuid: string, activeUserId: number | null): string {
  const params = new URLSearchParams();
  appendDietUserId(params, activeUserId);
  const qs = params.toString();
  return `/api/v1/diet/pending-photos/${encodeURIComponent(clientUuid)}/image${qs ? `?${qs}` : ""}`;
}

export function useDeleteMealPhoto() {
  const qc = useQueryClient();
  const { activeUserId } = useProfile();
  return useMutation({
    mutationFn: (clientUuid: string) => {
      const params = new URLSearchParams();
      appendDietUserId(params, activeUserId);
      const qs = params.toString();
      return fetchJson<DietDeleteResponse>(
        `/api/v1/diet/pending-photos/${encodeURIComponent(clientUuid)}${qs ? `?${qs}` : ""}`,
        { method: "DELETE" },
      );
    },
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["diet-day"] });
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
// BLE Smart Scales
// ------------------------------------------------------------------

export function useScales() {
  return useQuery({
    queryKey: ["scales"],
    queryFn: () => fetchJson<{ scales: ScaleDeviceItem[] }>("/api/v1/scales"),
    staleTime: 30_000,
  });
}

export function useScanScales() {
  return useMutation({
    mutationFn: (timeoutSec?: number) =>
      fetchJson<{ items: ScaleScanItem[] }>("/api/v1/scales/scan", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ timeout_sec: timeoutSec ?? 10 }),
      }),
  });
}

export function usePairScale() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (payload: { mac: string; name?: string | null; driver_id?: string }) =>
      fetchJson<ScaleDeviceItem>("/api/v1/scales/pair", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["scales"] });
    },
  });
}

export function useUpdateScaleSettings() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (args: {
      mac: string;
      sync_interval_minutes?: number;
      post_data_cooldown_minutes?: number;
      max_daily_attempts?: number;
    }) =>
      fetchJson<ScaleDeviceItem>(`/api/v1/scales/${encodeURIComponent(args.mac)}/settings`, {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          sync_interval_minutes: args.sync_interval_minutes,
          post_data_cooldown_minutes: args.post_data_cooldown_minutes,
          max_daily_attempts: args.max_daily_attempts,
        }),
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["scales"] });
    },
  });
}

export function useUpdateScaleSlots() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (args: {
      mac: string;
      slots: Array<{
        slot_index: number;
        user_id: number | null;
        ignore_before_date?: string | null;
      }>;
    }) =>
      fetchJson<ScaleDeviceItem>(`/api/v1/scales/${encodeURIComponent(args.mac)}/slots`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ slots: args.slots }),
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["scales"] });
    },
  });
}

export function useSyncScaleNow() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (mac: string) =>
      fetchJson<{ device_mac: string; battery_pct: number | null; stats: Record<string, number> }>(
        `/api/v1/scales/${encodeURIComponent(mac)}/sync`,
        { method: "POST" },
      ),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["scales"] });
      void qc.invalidateQueries({ queryKey: ["body-summary"] });
    },
  });
}

export function useUpdateSyncInterval() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (args: { deviceMac: string; syncIntervalMinutes: number | null }) =>
      fetchJson<{ device_mac: string; sync_interval_minutes: number | null }>(
        `/api/v1/devices/${encodeURIComponent(args.deviceMac)}/sync-interval`,
        {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ sync_interval_minutes: args.syncIntervalMinutes }),
        },
      ),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["user-devices"] });
      void qc.invalidateQueries({ queryKey: ["watch-config"] });
      void qc.invalidateQueries({ queryKey: ["device-status"] });
    },
  });
}

export function useDeviceAlarms(deviceMac?: string | null, enabled = true) {
  return useQuery({
    queryKey: ["device-alarms", deviceMac ?? ""],
    enabled: Boolean(deviceMac) && enabled,
    queryFn: () =>
      fetchJson<DeviceAlarmItem[]>(`/api/v1/devices/${encodeURIComponent(deviceMac ?? "")}/alarms`),
    staleTime: 15_000,
  });
}

export function useUpsertDeviceAlarm(deviceMac?: string | null) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (payload: DeviceAlarmUpsertRequest) =>
      fetchJson<DeviceAlarmItem[]>(
        `/api/v1/devices/${encodeURIComponent(deviceMac ?? "")}/alarms`,
        {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(payload),
        },
      ),
    onSuccess: (items) => {
      qc.setQueryData(["device-alarms", deviceMac ?? ""], items);
    },
  });
}

export function useDeleteDeviceAlarm(deviceMac?: string | null) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (alarmSlot: number) =>
      fetchJson<{ device_mac: string; alarm_slot: number; deleted: boolean }>(
        `/api/v1/devices/${encodeURIComponent(deviceMac ?? "")}/alarms/${alarmSlot}`,
        { method: "DELETE" },
      ),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["device-alarms", deviceMac ?? ""] });
    },
  });
}
