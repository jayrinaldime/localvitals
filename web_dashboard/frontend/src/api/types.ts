export type Polarity = "positive" | "negative" | "neutral";
export type TrendDirection = "improving" | "stable" | "declining" | "insufficient_data";
export type TimeframePreset = "1d" | "7d" | "30d" | "90d" | "1y";
export type RangePreset = "7d" | "30d" | "90d" | "1y";
export type TrendRangePreset = "7d" | "30d" | "90d" | "1y";
export type MergeStrategy = "max" | "priority" | "average";
export type UnitSystem = "metric" | "imperial";
export type WeightUnit = "kg" | "lb";
export type HeightUnit = "cm" | "ft_in";
export type TapeUnit = "cm" | "in";
export type OmronRating = "low" | "normal" | "high" | "very_high";

export interface UserProfileSummary {
  user_id: number;
  slug: string;
  display_name: string;
  timezone: string;
  unit_system: UnitSystem;
  weight_unit?: WeightUnit;
  height_unit?: HeightUnit;
  tape_unit?: TapeUnit;
  merge_strategy: MergeStrategy;
  birth_year: number | null;
  birth_date?: string | null;
  sex: string | null;
  height_cm: number | null;
  avatar_url: string | null;
  avatar_updated_utc: number | null;
  is_default: boolean;
  device_count: number;
  created_utc: number;
  updated_utc: number;
}

export interface UserCreateRequest {
  display_name: string;
  slug?: string | null;
  timezone?: string;
  unit_system?: UnitSystem;
  weight_unit?: WeightUnit | null;
  height_unit?: HeightUnit | null;
  tape_unit?: TapeUnit | null;
  merge_strategy?: MergeStrategy;
  birth_year?: number | null;
  birth_date?: string | null;
  sex?: "male" | "female" | "other" | null;
  height_cm?: number | null;
  is_default?: boolean;
}

export interface UserUpdateRequest {
  display_name?: string;
  slug?: string;
  timezone?: string;
  unit_system?: UnitSystem;
  weight_unit?: WeightUnit | null;
  height_unit?: HeightUnit | null;
  tape_unit?: TapeUnit | null;
  merge_strategy?: MergeStrategy;
  birth_year?: number | null;
  birth_date?: string | null;
  sex?: "male" | "female" | "other" | null;
  height_cm?: number | null;
  is_default?: boolean;
}

export interface UserDeleteResponse {
  user_id: number;
  deleted: boolean;
  next_default_user_id: number | null;
}

export interface ConfigSchemaField {
  key: string;
  label: string;
  type: "bool" | "enum" | "int";
  options?: Array<number | string>;
  option_labels?: Record<string, string>;
  unit?: string;
  field_id?: number;
  ftype?: number;
}

export interface DeviceConfigSchema {
  driver_id?: string;
  category?: number;
  version?: number;
  fields: ConfigSchemaField[];
}

export interface DynamicConfigFieldEntry {
  config_key: string;
  status: ConfigSyncState;
  desired: boolean | number | string | null;
  actual: boolean | number | string | null;
  desired_updated_utc: number | null;
  actual_updated_utc: number | null;
  applied_utc: number | null;
}

export interface DeviceAlarmItem {
  device_mac: string;
  alarm_slot: number;
  hour: number;
  minute: number;
  repeat_mask: number;
  enabled: boolean;
  snooze: boolean;
  title: string;
  status: ConfigSyncState;
  applied_utc: number | null;
  updated_utc: number;
}

export interface DeviceAlarmUpsertRequest {
  alarm_slot?: number | null;
  hour: number;
  minute: number;
  repeat_mask: number;
  enabled: boolean;
  snooze: boolean;
  title: string;
}

export interface AssignedDeviceSummary {
  assignment_id: number;
  device_mac: string;
  user_id: number;
  name: string | null;
  label: string | null;
  driver_id?: string | null;
  sync_interval_minutes?: number | null;
  config_schema?: DeviceConfigSchema | null;
  supports_alarms?: boolean;
  has_auth_key?: boolean;
  priority: number;
  preferred_roles: string[];
  is_active: boolean;
  assigned_at_utc: number;
  firmware_rev: string | null;
  hardware_rev: string | null;
  last_seen_utc: number | null;
  latest_battery: BatterySnapshot | null;
  last_sync_utc: number | null;
  last_sync_status: string | null;
}

export interface BleScanDevice {
  device_mac: string;
  os_address: string | null;
  name: string | null;
  rssi: number | null;
  is_likely_watch: boolean;
  driver_id?: string;
  assigned_to_user_id: number | null;
  assigned_to_display_name: string | null;
}

export interface BleScanResponse {
  devices: BleScanDevice[];
}

export interface BleProbeResponse {
  device_mac: string;
  reachable: boolean;
  has_prior_data: boolean;
  days_detected: number;
  earliest_date: string | null;
  error: string | null;
}

export interface AssignDeviceRequest {
  device_mac: string;
  device_name?: string | null;
  os_address?: string | null;
  label?: string | null;
  driver_id?: string | null;
  sync_interval_minutes?: number | null;
  auth_key?: string | null;
  verify_ble?: boolean;
  priority?: number;
  preferred_roles?: string[];
  reset_before_assign?: boolean;
}

export interface DeviceAuthKeyUpdateResponse {
  device_mac: string;
  has_auth_key: boolean;
  verified: boolean;
}

export interface UpdateAssignmentRequest {
  label?: string | null;
  priority?: number;
  preferred_roles?: string[];
}

export interface UnassignDeviceResponse {
  device_mac: string;
  unassigned: boolean;
  ble_reset_attempted: boolean;
  ble_reset_succeeded: boolean;
  requires_force_confirm: boolean;
  message: string;
}

export interface DeviceSummary {
  device_mac: string;
  name: string | null;
  driver_id?: string | null;
  sync_interval_minutes?: number | null;
  firmware_rev: string | null;
  hardware_rev: string | null;
  last_seen_utc: number | null;
}

export interface BatterySnapshot {
  level_pct: number;
  is_charging: boolean;
  recorded_ts_utc: number;
  source: string;
}

export interface MetaResponse {
  users_count: number;
  active_user: UserProfileSummary | null;
  device: DeviceSummary | null;
  devices: AssignedDeviceSummary[];
  earliest_date: string | null;
  latest_date: string | null;
  total_days: number;
  complete_days: number;
  sync_version: string;
  last_sync_utc: number | null;
  last_sync_status: string | null;
  latest_battery: BatterySnapshot | null;
}

export interface VersionResponse {
  sync_version: string;
  server_utc: number;
}

export interface BaselineBand {
  mean: number;
  std: number;
  low: number;
  high: number;
  sample_days: number;
}

export interface KpiDelta {
  delta_abs: number | null;
  delta_pct: number | null;
  polarity: Polarity;
  label: string;
}

export interface KpiCardData {
  key: string;
  title: string;
  value: number | null;
  formatted_value: string;
  unit: string;
  subtitle: string;
  delta: KpiDelta | null;
  status_badge: string | null;
  sparkline: Array<number | null>;
}

export interface HrPoint {
  slot_index: number;
  time_label: string;
  ts_utc: number;
  bpm: number;
}

export interface EnergyPoint {
  slot_index: number;
  time_label: string;
  score: number;
  delta: number;
  driver: string;
}

export interface ActivityPoint {
  slot_index: number;
  time_label: string;
  ts_utc: number;
  steps: number;
  calories: number;
  distance_m: number;
}

export interface StressPoint {
  slot_index: number;
  time_label: string;
  ts_utc: number;
  stress_value: number;
  zone: string;
}

export interface HrvPoint {
  slot_index: number;
  time_label: string;
  ts_utc: number;
  hrv_ms: number;
}

export interface SpO2Point {
  hour_index: number;
  time_label: string;
  ts_utc: number;
  min_spo2: number;
  max_spo2: number;
}

export interface SleepSegmentData {
  seq_index: number;
  stage: string;
  start_ts_utc: number;
  duration_min: number;
}

export interface SleepSessionData {
  session_id: number;
  local_date: string;
  is_nap: boolean;
  start_ts_utc: number;
  end_ts_utc: number;
  tz_offset_min: number;
  total_min: number;
  deep_min: number;
  light_min: number;
  rem_min: number;
  awake_min: number;
  efficiency_pct: number | null;
  segments: SleepSegmentData[];
}

export interface PointMeasurementData {
  metric_type: string;
  measured_ts_utc: number;
  tz_offset_min: number;
  value: number;
  source: string;
}

export interface AlertData {
  alert_type: string;
  triggered_ts_utc: number;
  value: number | null;
  message: string;
}

export interface HrZoneBreakdown {
  rest_pct: number;
  light_pct: number;
  moderate_pct: number;
  vigorous_pct: number;
  peak_pct: number;
}

export interface StressZoneBreakdown {
  relaxed_pct: number;
  normal_pct: number;
  medium_pct: number;
  high_pct: number;
}

export interface WorkoutOverlayHrSample {
  ts_utc: number;
  bpm: number;
  hr_zone: number | null;
}

export interface WorkoutOverlaySession {
  session_id: number;
  title: string;
  workout_type: string;
  workout_subtype: string;
  start_ts_utc: number;
  end_ts_utc: number | null;
  tz_offset_min: number;
  active_duration_sec: number;
  calories_burned: number | null;
  calories_source: string;
  avg_hr_bpm: number | null;
  max_hr_bpm: number | null;
  hr_samples: WorkoutOverlayHrSample[];
}

export interface Hr1mPoint {
  minute_index: number;
  time_label: string;
  ts_utc: number;
  avg_bpm: number;
  min_bpm: number;
  max_bpm: number;
  sample_count: number;
}

export interface SkinTempPoint {
  minute_index: number;
  time_label: string;
  ts_utc: number;
  temp_c: number;
  flags: number;
}

export interface RespiratoryRatePoint {
  measured_ts_utc: number;
  time_label: string;
  breaths_per_min: number;
  is_event: boolean;
  snr: number | null;
}

export interface DailyReadinessDto {
  resting_hr_bpm: number | null;
  max_exercise_hr_bpm: number | null;
  pai_score: number | null;
  biocharge_score: number | null;
  overnight_hrv_rmssd: number | null;
  overnight_hrv_sdnn: number | null;
  osa_odi: number | null;
  osa_score: number | null;
  afib_event_count: number;
  avg_skin_temp_c: number | null;
  skin_temp_delta_c: number | null;
}

export interface TodayDashboardResponse {
  date: string;
  user_id: number | null;
  device_mac: string | null;
  wear_coverage_pct: number;
  hr_slots_count: number;
  expected_hr_slots: number;
  is_complete: boolean;
  resting_hr_bpm: number | null;
  overnight_hrv_ms: number | null;
  hr_resolution?: "1m" | "5m";
  stress_resolution?: "1m" | "30m";
  activity_resolution?: "1m" | "15m";
  spo2_resolution?: "5m" | "hourly";
  kpis: KpiCardData[];
  heart_rate: HrPoint[];
  heart_rate_1m?: Hr1mPoint[];
  energy: EnergyPoint[];
  activity: ActivityPoint[];
  stress: StressPoint[];
  hrv: HrvPoint[];
  spo2: SpO2Point[];
  skin_temperature?: SkinTempPoint[];
  respiratory_rate?: RespiratoryRatePoint[];
  daily_readiness?: DailyReadinessDto | null;
  sleep_sessions: SleepSessionData[];
  point_measurements: PointMeasurementData[];
  alerts: AlertData[];
  hr_zones: HrZoneBreakdown;
  stress_zones: StressZoneBreakdown;
  workouts?: WorkoutOverlaySession[];
}

export interface DailyMetricRow {
  date: string;
  wear_coverage_pct: number;
  is_complete: boolean;
  steps: number | null;
  running_steps: number | null;
  calories: number | null;
  distance_m: number | null;
  active_seconds: number | null;
  hr_min: number | null;
  hr_avg: number | null;
  hr_max: number | null;
  resting_hr: number | null;
  hrv_avg: number | null;
  overnight_hrv: number | null;
  stress_avg: number | null;
  stress_relaxed_pct: number;
  stress_normal_pct: number;
  stress_medium_pct: number;
  stress_high_pct: number;
  spo2_min: number | null;
  spo2_max: number | null;
  sleep_total_min: number | null;
  sleep_deep_min: number | null;
  sleep_light_min: number | null;
  sleep_rem_min: number | null;
  sleep_awake_min: number | null;
  sleep_efficiency_pct: number | null;
  sleep_source: "watch" | "note" | null;
  watch_sleep_total_min: number | null;
  bedtime_hour: number | null;
  waketime_hour: number | null;
  energy_peak: number | null;
  energy_min: number | null;
  energy_end: number | null;
}

export interface PeriodRollupRow {
  period_key: string;
  label: string;
  start_date: string;
  end_date: string;
  wear_days: number;
  steps_avg: number | null;
  steps_min: number | null;
  steps_max: number | null;
  sleep_avg_min: number | null;
  resting_hr_avg: number | null;
  resting_hr_min: number | null;
  resting_hr_max: number | null;
  overnight_hrv_avg: number | null;
  overnight_hrv_min: number | null;
  overnight_hrv_max: number | null;
  stress_avg: number | null;
  spo2_min: number | null;
  energy_peak_avg: number | null;
}

export interface TimeOfDayCell {
  weekday: number;
  hour: number;
  stress_avg: number | null;
  hr_avg: number | null;
  steps_avg: number | null;
}

export interface RangeDashboardResponse {
  range: RangePreset;
  anchor_date: string;
  start_date: string;
  end_date: string;
  include_incomplete: boolean;
  complete_days: number;
  total_days_with_data: number;
  kpis: KpiCardData[];
  daily: DailyMetricRow[];
  sma7: Record<string, Array<number | null>>;
  baselines: Record<string, BaselineBand | null>;
  weekly_rollups: PeriodRollupRow[];
  monthly_rollups: PeriodRollupRow[];
  time_of_day_heatmap: TimeOfDayCell[];
}

export interface TrendScorecardItem {
  metric: string;
  title: string;
  unit: string;
  current_avg: number | null;
  previous_avg: number | null;
  delta_abs: number | null;
  delta_pct: number | null;
  polarity: Polarity;
  direction: TrendDirection;
  slope_per_week: number | null;
  sample_days: number;
}

export interface AnomalyItem {
  date: string;
  category: string;
  severity: "info" | "warning" | "high";
  title: string;
  detail: string;
  z_score: number | null;
}

export interface WeekdayWeekendRow {
  metric: string;
  label: string;
  unit: string;
  weekday_avg: number | null;
  weekend_avg: number | null;
  delta_abs: number | null;
  weekday_days: number;
  weekend_days: number;
}

export interface TrendsResponse {
  range: TrendRangePreset;
  anchor_date: string;
  start_date: string;
  end_date: string;
  include_incomplete: boolean;
  complete_days: number;
  scorecards: TrendScorecardItem[];
  anomalies: AnomalyItem[];
  weekday_vs_weekend: WeekdayWeekendRow[];
}

export interface CorrelationPoint {
  date: string;
  x: number;
  y: number;
}

export interface CorrelationResponse {
  range: "30d" | "90d" | "1y";
  x_metric: string;
  y_metric: string;
  lag: number;
  sample_size: number;
  pearson_r: number | null;
  spearman_rho: number | null;
  strength: string;
  slope: number | null;
  intercept: number | null;
  points: CorrelationPoint[];
}

export interface DeviceConfigItem {
  config_key: string;
  config_json: string;
  updated_utc: number;
}

export interface SyncDomainLogItem {
  domain: string;
  fetched_raw: number;
  valid_records: number;
  skipped_invalid: number;
  inserted: number;
  updated: number;
  unchanged: number;
  status: string;
  error_message: string | null;
}

export interface SyncRunItem {
  run_id: number;
  started_utc: number;
  finished_utc: number | null;
  status: string;
  lookback_days: number;
  error_message: string | null;
  domains: SyncDomainLogItem[];
}

export interface DeviceStatusResponse {
  device: DeviceSummary | null;
  configs: DeviceConfigItem[];
  battery_history: BatterySnapshot[];
  sync_runs: SyncRunItem[];
  alerts: AlertData[];
}

export interface SyncJobStatus {
  job_id: number;
  state: "idle" | "running" | "succeeded" | "failed";
  already_running: boolean;
  started_utc: number | null;
  finished_utc: number | null;
  exit_code: number | null;
  output_lines: string[];
  error: string | null;
}

export interface NapWindow {
  start: string;
  end: string;
  note?: string | null;
}

export interface DailyNoteUpsertRequest {
  actual_sleep_start: string | null;
  actual_sleep_end: string | null;
  actual_sleep_quality: number | null;
  nap_windows: NapWindow[];
  tags: string[];
  notes: string;
}

export interface DailyNoteResponse {
  local_date: string;
  exists: boolean;
  actual_sleep_start: string | null;
  actual_sleep_end: string | null;
  actual_sleep_duration_min: number | null;
  actual_sleep_quality: number | null;
  nap_windows: NapWindow[];
  tags: string[];
  notes: string;
  watch_sleep_total_min: number | null;
  watch_sleep_start: string | null;
  watch_sleep_end: string | null;
  created_utc: number | null;
  updated_utc: number | null;
}

export interface DailyNoteListResponse {
  items: DailyNoteResponse[];
  total: number;
}

export interface DailyNoteDeleteResponse {
  local_date: string;
  deleted: boolean;
}

export type ConfigSyncState = "synced" | "pending" | "drift" | "unconfigured";

export type HrIntervalOption = 5 | 10 | 15 | 20 | 30 | 60;

export interface HRConfigValues {
  enabled: boolean;
  interval_min: HrIntervalOption;
  low_hr_threshold: number;
  high_hr_threshold: number;
  warning_switch: number;
}

export interface SimpleSensorConfigValues {
  enabled: boolean;
  interval_min?: number | null;
}

export interface HRConfigEntry {
  config_key: "hr_continuous";
  status: ConfigSyncState;
  desired: HRConfigValues | null;
  actual: HRConfigValues | null;
  desired_updated_utc: number | null;
  actual_updated_utc: number | null;
  applied_utc: number | null;
}

export interface SimpleSensorConfigEntry {
  config_key: "spo2_timed" | "stress_continuous" | "hrv_continuous";
  status: ConfigSyncState;
  desired: SimpleSensorConfigValues | null;
  actual: SimpleSensorConfigValues | null;
  desired_updated_utc: number | null;
  actual_updated_utc: number | null;
  applied_utc: number | null;
}

export interface WatchConfigUpdateRequest {
  hr_continuous?: HRConfigValues;
  spo2_timed?: SimpleSensorConfigValues;
  stress_continuous?: SimpleSensorConfigValues;
  hrv_continuous?: SimpleSensorConfigValues;
  fields?: Record<string, boolean | number | string>;
}

export interface WatchConfigResponse {
  device_mac: string | null;
  device_name: string | null;
  driver_id?: string | null;
  sync_interval_minutes?: number | null;
  config_schema?: DeviceConfigSchema | null;
  supports_alarms?: boolean;
  overall_status: ConfigSyncState;
  pending_count: number;
  drift_count: number;
  hr_continuous: HRConfigEntry;
  spo2_timed: SimpleSensorConfigEntry;
  stress_continuous: SimpleSensorConfigEntry;
  hrv_continuous: SimpleSensorConfigEntry;
  fields?: Record<string, DynamicConfigFieldEntry>;
}

export interface WatchConfigDeleteResponse {
  device_mac: string | null;
  cleared_count: number;
}

export type BodyWeightSource = "manual" | "ble_scale" | "import";
export type BodyHeightSource = "manual" | "import";
export type BmiCategory = "underweight" | "normal" | "overweight" | "obese";
export type BodyRangePreset = "1d" | "30d" | "90d" | "1y" | "all";

export interface BodyCompositionDetailsDto {
  skeletal_muscle_pct: number | null;
  visceral_fat_level: number | null;
  bmr_kcal: number | null;
  body_age_years: number | null;
  subcutaneous_fat_pct: number | null;
  skeletal_muscle_arms_pct: number | null;
  skeletal_muscle_trunk_pct: number | null;
  skeletal_muscle_legs_pct: number | null;
  subcutaneous_fat_arms_pct: number | null;
  subcutaneous_fat_trunk_pct: number | null;
  subcutaneous_fat_legs_pct: number | null;
  bmi_rating?: OmronRating | null;
  body_fat_rating?: OmronRating | null;
  visceral_fat_rating?: OmronRating | null;
  skeletal_muscle_rating?: OmronRating | null;
  skeletal_muscle_arms_rating?: OmronRating | null;
  skeletal_muscle_trunk_rating?: OmronRating | null;
  skeletal_muscle_legs_rating?: OmronRating | null;
  subcutaneous_fat_rating?: OmronRating | null;
  subcutaneous_fat_arms_rating?: OmronRating | null;
  subcutaneous_fat_trunk_rating?: OmronRating | null;
  subcutaneous_fat_legs_rating?: OmronRating | null;
}

export interface DerivedBodyMetricsDto {
  fat_mass_kg: number | null;
  lean_mass_kg: number | null;
  skeletal_muscle_mass_kg: number | null;
  subcutaneous_fat_mass_kg: number | null;
  internal_fat_mass_kg: number | null;
  internal_fat_pct: number | null;
  ffmi: number | null;
  fmi: number | null;
  muscle_to_fat_ratio: number | null;
}

export interface BodyWeightStatsDto {
  min_kg: number | null;
  max_kg: number | null;
  mean_kg: number | null;
  median_kg: number | null;
  count: number;
}

export interface BodyPeriodDeltasDto {
  start_date: string | null;
  end_date: string | null;
  weight_delta_kg: number | null;
  bmi_delta: number | null;
  body_fat_pct_delta: number | null;
  skeletal_muscle_pct_delta: number | null;
  visceral_fat_delta: number | null;
  bmr_kcal_delta: number | null;
  fat_mass_kg_delta: number | null;
  lean_mass_kg_delta: number | null;
  skeletal_muscle_arms_pct_delta?: number | null;
  skeletal_muscle_trunk_pct_delta?: number | null;
  skeletal_muscle_legs_pct_delta?: number | null;
  subcutaneous_fat_arms_pct_delta?: number | null;
  subcutaneous_fat_trunk_pct_delta?: number | null;
  subcutaneous_fat_legs_pct_delta?: number | null;
}

export interface BodyWeightLogEntry {
  log_id: number;
  user_id: number;
  local_date: string;
  measured_ts_utc: number;
  weight_kg: number;
  bmi?: number | null;
  body_fat_pct: number | null;
  source: BodyWeightSource;
  source_device_mac?: string | null;
  scale_slot_index?: number | null;
  composition?: BodyCompositionDetailsDto | null;
  derived?: DerivedBodyMetricsDto | null;
  notes: string;
  created_utc: number;
  updated_utc: number;
}

export interface BodyWeightCreateRequest {
  local_date: string;
  weight_kg: number;
  measured_ts_utc?: number | null;
  bmi?: number | null;
  body_fat_pct?: number | null;
  source?: BodyWeightSource;
  notes?: string;
}

export interface BodyWeightUpdateRequest {
  local_date?: string;
  weight_kg?: number;
  measured_ts_utc?: number | null;
  bmi?: number | null;
  body_fat_pct?: number | null;
  notes?: string;
}

export interface BodyHeightLogEntry {
  log_id: number;
  user_id: number;
  local_date: string;
  measured_ts_utc: number;
  height_cm: number;
  source: BodyHeightSource;
  notes: string;
  created_utc: number;
  updated_utc: number;
}

export interface BodyHeightCreateRequest {
  local_date: string;
  height_cm: number;
  measured_ts_utc?: number | null;
  source?: BodyHeightSource;
  notes?: string;
}

export interface BodyHeightUpdateRequest {
  local_date?: string;
  height_cm?: number;
  measured_ts_utc?: number | null;
  notes?: string;
}

export interface BodyMetricDeleteResponse {
  log_id: number;
  deleted: boolean;
}

export interface WeightTrendPoint {
  local_date: string;
  weight_kg: number;
  rolling_7d_avg_kg: number | null;
  body_fat_pct: number | null;
}

export interface HeightTrendPoint {
  local_date: string;
  height_cm: number;
}

export interface CompositionTrendPoint {
  local_date: string;
  body_fat_pct: number | null;
  skeletal_muscle_pct: number | null;
  visceral_fat_level: number | null;
  bmr_kcal: number | null;
  lean_mass_kg: number | null;
  fat_mass_kg: number | null;
  skeletal_muscle_arms_pct: number | null;
  skeletal_muscle_trunk_pct: number | null;
  skeletal_muscle_legs_pct: number | null;
  subcutaneous_fat_pct: number | null;
  subcutaneous_fat_arms_pct: number | null;
  subcutaneous_fat_trunk_pct: number | null;
  subcutaneous_fat_legs_pct: number | null;
}

export interface BodyMetricsSummaryResponse {
  user_id: number;
  unit_system: UnitSystem;
  weight_unit?: WeightUnit;
  height_unit?: HeightUnit;
  tape_unit?: TapeUnit;
  range_key?: string;
  latest_weight: BodyWeightLogEntry | null;
  latest_scale_entry?: BodyWeightLogEntry | null;
  latest_height: BodyHeightLogEntry | null;
  profile_height_cm: number | null;
  bmi: number | null;
  bmi_category: BmiCategory | null;
  composition?: BodyCompositionDetailsDto | null;
  derived?: DerivedBodyMetricsDto | null;
  weight_stats?: BodyWeightStatsDto | null;
  period_deltas?: BodyPeriodDeltasDto | null;
  weight_delta_30d_kg: number | null;
  height_delta_total_cm: number | null;
  weight_count: number;
  height_count: number;
  weight_trend: WeightTrendPoint[];
  height_trend: HeightTrendPoint[];
  composition_trend?: CompositionTrendPoint[];
  weight_logs: BodyWeightLogEntry[];
  height_logs: BodyHeightLogEntry[];
}

export interface ScaleSlotInfo {
  slot_index: number;
  user_id: number | null;
  user_slug: string | null;
  user_display_name: string | null;
  ignore_before_utc: number | null;
  profile_sync_status: string;
  profile_synced_utc: number | null;
}

export interface ScaleSyncSettingsInfo {
  sync_interval_minutes: number;
  post_data_cooldown_minutes: number;
  max_daily_attempts: number;
  attempts_today_count: number;
  last_attempt_utc: number | null;
  last_new_data_utc: number | null;
  cooldown_until_utc: number | null;
}

export interface ScaleDeviceItem {
  device_mac: string;
  name: string;
  driver_id: string;
  firmware_rev: string | null;
  hardware_rev: string | null;
  last_seen_utc: number | null;
  last_sync_utc?: number | null;
  attempts_today?: number;
  cooldown_until_utc?: number | null;
  battery_pct: number | null;
  battery_ts_utc: number | null;
  settings: ScaleSyncSettingsInfo;
  slots: ScaleSlotInfo[];
}

export interface ScaleScanItem {
  mac: string;
  name: string;
  rssi: number;
  driver_id: string;
  display_name: string;
}

// ------------------------------------------------------------------
// Diet & Nutrition
// ------------------------------------------------------------------

export type GoalType = "fat_loss" | "lean_bulk" | "recomp" | "maintenance" | "performance";
export type MealType = "breakfast" | "lunch" | "dinner" | "snack" | "pre_workout" | "post_workout";
export type FoodSource = "manual" | "open_food_facts" | "ocr" | "vision_ai";
export type AlertPolarity =
  | "on_track"
  | "over_cut"
  | "under_cut"
  | "under_bulk"
  | "over_bulk"
  | "above_band"
  | "below_band"
  | "no_goal";

export interface FoodItemDto {
  food_id: number;
  user_id: number;
  client_uuid: string | null;
  name: string;
  brand: string;
  barcode: string | null;
  serving_size_label: string;
  serving_grams: number | null;
  kcal: number;
  protein_g: number | null;
  carbs_g: number | null;
  fat_g: number | null;
  fiber_g: number | null;
  sugar_g: number | null;
  sodium_mg: number | null;
  alcohol_kcal: number | null;
  is_favorite: boolean;
  source: FoodSource;
  smart_score: number;
  times_logged: number;
  last_logged_utc: number | null;
  created_utc: number;
  updated_utc: number;
}

export interface FoodItemCreateRequest {
  name: string;
  brand?: string;
  barcode?: string | null;
  serving_size_label?: string;
  serving_grams?: number | null;
  kcal: number;
  protein_g?: number | null;
  carbs_g?: number | null;
  fat_g?: number | null;
  fiber_g?: number | null;
  sugar_g?: number | null;
  sodium_mg?: number | null;
  alcohol_kcal?: number | null;
  is_favorite?: boolean;
  source?: FoodSource;
}

export interface FoodItemUpdateRequest {
  name?: string;
  brand?: string;
  barcode?: string | null;
  serving_size_label?: string;
  serving_grams?: number | null;
  kcal?: number;
  protein_g?: number | null;
  carbs_g?: number | null;
  fat_g?: number | null;
  fiber_g?: number | null;
  sugar_g?: number | null;
  sodium_mg?: number | null;
  alcohol_kcal?: number | null;
  is_favorite?: boolean;
}

export interface MealComboItemDto {
  combo_item_id: number;
  combo_id: number;
  food_item_id: number;
  quantity_mult: number;
  sort_order: number;
  food_name: string;
  food_kcal: number;
  food_protein_g: number | null;
  food_carbs_g: number | null;
  food_fat_g: number | null;
}

export interface MealComboItemInput {
  food_item_id: number;
  quantity_mult: number;
  sort_order: number;
}

export interface MealComboDto {
  combo_id: number;
  user_id: number;
  client_uuid: string | null;
  name: string;
  default_meal_type: MealType | null;
  notes: string;
  items: MealComboItemDto[];
  total_kcal: number;
  total_protein_g: number;
  created_utc: number;
  updated_utc: number;
}

export interface MealComboCreateRequest {
  name: string;
  default_meal_type?: MealType | null;
  notes?: string;
  items: MealComboItemInput[];
}

export interface MealComboUpdateRequest {
  name?: string;
  default_meal_type?: MealType | null;
  notes?: string;
  items?: MealComboItemInput[];
}

export interface NutritionGoalDto {
  goal_id: number | null;
  user_id: number;
  client_uuid: string | null;
  goal_type: GoalType;
  target_rate_kg_per_week: number;
  target_body_fat_pct: number | null;
  target_kcal: number;
  target_protein_g: number;
  target_carbs_g: number | null;
  target_fat_g: number | null;
  workout_eatback_pct: number;
  water_goal_ml: number;
  is_active: boolean;
  is_default_estimate: boolean;
  created_utc: number | null;
  updated_utc: number | null;
}

export interface NutritionGoalUpsertRequest {
  goal_type: GoalType;
  target_rate_kg_per_week?: number | null;
  target_body_fat_pct?: number | null;
  target_kcal?: number | null;
  target_protein_g?: number | null;
  target_carbs_g?: number | null;
  target_fat_g?: number | null;
  workout_eatback_pct?: number;
  water_goal_ml?: number | null;
}

export interface MealEntryDto {
  entry_id: number;
  user_id: number;
  client_uuid: string | null;
  local_date: string;
  logged_ts_utc: number;
  meal_type: MealType;
  food_item_id: number | null;
  name: string;
  quantity_mult: number;
  serving_label: string;
  kcal: number;
  protein_g: number | null;
  carbs_g: number | null;
  fat_g: number | null;
  fiber_g: number | null;
  sugar_g: number | null;
  sodium_mg: number | null;
  alcohol_kcal: number | null;
  source: FoodSource;
  notes: string;
  photo_uuids?: string[];
  latitude?: number | null;
  longitude?: number | null;
  created_utc: number;
  updated_utc: number;
}

export interface MealEntryCreateRequest {
  local_date: string;
  logged_ts_utc?: number | null;
  meal_type: MealType;
  food_item_id?: number | null;
  name: string;
  quantity_mult?: number;
  serving_label?: string;
  kcal: number;
  protein_g?: number | null;
  carbs_g?: number | null;
  fat_g?: number | null;
  fiber_g?: number | null;
  sugar_g?: number | null;
  sodium_mg?: number | null;
  alcohol_kcal?: number | null;
  source?: FoodSource;
  notes?: string;
}

export interface MealEntryUpdateRequest {
  local_date?: string;
  logged_ts_utc?: number | null;
  meal_type?: MealType;
  name?: string;
  quantity_mult?: number;
  serving_label?: string;
  kcal?: number;
  protein_g?: number | null;
  carbs_g?: number | null;
  fat_g?: number | null;
  fiber_g?: number | null;
  sugar_g?: number | null;
  sodium_mg?: number | null;
  alcohol_kcal?: number | null;
  notes?: string;
}

export interface WaterLogDto {
  water_id: number;
  user_id: number;
  client_uuid: string | null;
  local_date: string;
  logged_ts_utc: number;
  amount_ml: number;
  created_utc: number;
  updated_utc: number;
}

export interface MealMarkerDto {
  entry_id: number;
  logged_ts_utc: number;
  meal_type: MealType;
  name: string;
  kcal: number;
  carbs_g: number | null;
  protein_g: number | null;
}

export interface DailyNutritionTotals {
  kcal: number;
  protein_g: number;
  carbs_g: number;
  fat_g: number;
  fiber_g: number;
  sugar_g: number;
  sodium_mg: number;
  alcohol_kcal: number;
  water_ml: number;
  meal_count: number;
}

export interface DailyGoalSummary {
  goal_type: GoalType;
  target_kcal: number;
  effective_target_kcal: number;
  consumed_kcal: number;
  remaining_kcal: number;
  target_protein_g: number;
  consumed_protein_g: number;
  protein_on_track: boolean;
  alert_polarity: AlertPolarity;
  workout_burn_kcal: number;
  steps: number | null;
  weight_7d_avg_kg: number | null;
  weight_7d_delta_kg: number | null;
}

export interface AdaptiveTdeeResult {
  status: "ok" | "insufficient_data";
  window_days: number;
  logged_days: number;
  weigh_in_count: number;
  avg_daily_kcal: number | null;
  weight_change_kg: number | null;
  adaptive_tdee_kcal: number | null;
  recommended_target_kcal: number | null;
  message: string;
}

export interface DietDayResponse {
  local_date: string;
  totals: DailyNutritionTotals;
  goal: NutritionGoalDto;
  goal_summary: DailyGoalSummary;
  entries: MealEntryDto[];
  water_logs: WaterLogDto[];
  meal_markers: MealMarkerDto[];
}

export interface DietRangePoint {
  local_date: string;
  kcal: number;
  protein_g: number;
  carbs_g: number;
  fat_g: number;
  alcohol_kcal: number;
  water_ml: number;
  meal_count: number;
  target_kcal: number | null;
}

export interface DietRangeResponse {
  from_date: string;
  to_date: string;
  days: DietRangePoint[];
  avg_kcal: number | null;
  avg_protein_g: number | null;
  avg_water_ml: number | null;
  logged_days: number;
  adaptive_tdee: AdaptiveTdeeResult;
}

export interface DietDeleteResponse {
  id: number;
  deleted: boolean;
}

// =========================================================================
// Workouts & Gym Types (Epic 15)
// =========================================================================

export type WeightBasis = "total" | "per_hand" | "bodyweight";
export type WorkoutType = "cardio" | "strength" | "mixed";
export type WorkoutGoal = "strength" | "hypertrophy" | "fat_loss" | "endurance" | "general_fitness";
export type WorkoutSetType = "warmup" | "working" | "drop" | "failure";
export type CaloriesSource = "watch" | "machine" | "manual" | "estimated";

export interface WorkoutExerciseDto {
  exercise_id: number;
  user_id: number;
  client_uuid: string | null;
  name: string;
  muscle_group: string;
  target_muscle: string | null;
  equipment_type: string;
  weight_basis: WeightBasis | string;
  machine_notes: string;
  form_cues: string;
  demo_video_url: string | null;
  is_archived: boolean;
  created_utc: number;
  updated_utc: number;
}

export interface WorkoutExerciseUpsertRequest {
  client_uuid?: string | null;
  name: string;
  muscle_group: string;
  target_muscle?: string | null;
  equipment_type: string;
  weight_basis: WeightBasis;
  machine_notes?: string;
  form_cues?: string;
  demo_video_url?: string | null;
  is_archived?: boolean;
}

export interface ExercisePrDto {
  max_weight_kg: number;
  max_reps_at_max_weight: number;
  best_epley_1rm_kg: number;
  total_working_sets: number;
  total_volume_kg: number;
}

export interface ExerciseSetHistoryPointDto {
  session_id: number;
  local_date: string;
  set_number: number;
  set_type: string;
  weight_kg: number;
  reps: number | null;
  duration_sec: number | null;
  epley_1rm_kg: number;
  volume_kg: number;
}

export interface ExerciseHistoryDto {
  exercise_id: number;
  name: string;
  weight_basis: string;
  prs: ExercisePrDto;
  ready_to_progress: boolean;
  target_reps_max: number | null;
  recent_sets: ExerciseSetHistoryPointDto[];
}

export interface MuscleVolumeBucketDto {
  muscle_group: string;
  target_muscle: string | null;
  working_sets: number;
  total_volume_kg: number;
}

export interface WeeklyVolumeWeekDto {
  week_start: string;
  week_end: string;
  total_working_sets: number;
  total_volume_kg: number;
  by_muscle_group: MuscleVolumeBucketDto[];
  by_target_muscle: MuscleVolumeBucketDto[];
}

export interface WeeklyVolumeDto {
  start_date: string;
  end_date: string;
  total_working_sets: number;
  total_volume_kg: number;
  by_muscle_group: MuscleVolumeBucketDto[];
  by_target_muscle: MuscleVolumeBucketDto[];
  weeks_breakdown: WeeklyVolumeWeekDto[];
}

export interface WorkoutPlanItemDto {
  plan_item_id: number;
  client_uuid: string | null;
  plan_id: number;
  exercise_id: number;
  exercise_order: number;
  purpose: string;
  target_sets: number | null;
  target_reps_min: number | null;
  target_reps_max: number | null;
  target_weight_kg: number | null;
  rest_sec: number | null;
  target_duration_sec: number | null;
  target_distance_m: number | null;
  target_hr_zone: number | null;
  notes: string;
}

export interface WorkoutPlanItemUpsertRequest {
  client_uuid?: string | null;
  exercise_id: number;
  exercise_order: number;
  purpose?: string;
  target_sets?: number | null;
  target_reps_min?: number | null;
  target_reps_max?: number | null;
  target_weight_kg?: number | null;
  rest_sec?: number | null;
  target_duration_sec?: number | null;
  target_distance_m?: number | null;
  target_hr_zone?: number | null;
  notes?: string;
}

export interface WorkoutPlanDto {
  plan_id: number;
  user_id: number;
  client_uuid: string | null;
  name: string;
  workout_type: WorkoutType | string;
  goal: WorkoutGoal | string;
  goal_description: string;
  source: "manual" | "ai_generated" | string;
  is_active: boolean;
  notes: string;
  created_utc: number;
  updated_utc: number;
  items: WorkoutPlanItemDto[];
}

export interface WorkoutPlanUpsertRequest {
  client_uuid?: string | null;
  name: string;
  workout_type: WorkoutType;
  goal: WorkoutGoal;
  goal_description?: string;
  source?: "manual" | "ai_generated";
  is_active?: boolean;
  notes?: string;
  items: WorkoutPlanItemUpsertRequest[];
}

export interface WorkoutScheduleDto {
  schedule_id: number;
  user_id: number;
  client_uuid: string | null;
  schedule_type: "weekly" | "date_override" | string;
  day_of_week: number | null;
  local_date: string | null;
  plan_id: number | null;
  slot_order: number;
  is_active: boolean;
  notes: string;
  updated_utc: number;
}

export interface WorkoutScheduleEntryRequest {
  client_uuid?: string | null;
  schedule_type: "weekly" | "date_override";
  day_of_week?: number | null;
  local_date?: string | null;
  plan_id: number | null;
  slot_order?: number;
  is_active?: boolean;
  notes?: string;
}

export interface WorkoutSessionSummaryDto {
  session_id: number;
  user_id: number;
  client_uuid: string | null;
  plan_id: number | null;
  source_device_mac: string | null;
  local_date: string;
  tz_offset_min: number;
  workout_type: WorkoutType | string;
  workout_subtype: string;
  title: string;
  start_ts_utc: number;
  end_ts_utc: number | null;
  active_duration_sec: number;
  calories_burned: number | null;
  calories_source: CaloriesSource | string;
  distance_m: number | null;
  avg_speed_kmh: number | null;
  avg_incline_pct: number | null;
  avg_hr_bpm: number | null;
  max_hr_bpm: number | null;
  min_hr_bpm: number | null;
  notes: string;
  item_count: number;
  completed_item_count: number;
  created_utc: number;
  updated_utc: number;
}

export interface WorkoutSetDto {
  set_id: number;
  client_uuid: string | null;
  exercise_id: number;
  set_number: number;
  set_type: WorkoutSetType | string;
  weight_kg: number;
  reps: number | null;
  duration_sec: number | null;
  rpe: number | null;
  rest_sec: number | null;
  completed_ts_utc: number | null;
  notes: string;
}

export interface WorkoutSessionItemDto {
  session_item_id: number;
  client_uuid: string | null;
  exercise_id: number;
  plan_item_id: number | null;
  item_type: string;
  status: string;
  planned_order: number;
  execution_order: number | null;
  started_ts_utc: number | null;
  completed_ts_utc: number | null;
  duration_sec: number | null;
  distance_m: number | null;
  calories_burned: number | null;
  avg_speed_kmh: number | null;
  avg_incline_pct: number | null;
  avg_hr_bpm: number | null;
  max_hr_bpm: number | null;
  notes: string;
  sets: WorkoutSetDto[];
}

export interface WorkoutSessionDetailDto extends WorkoutSessionSummaryDto {
  items: WorkoutSessionItemDto[];
  hr_samples: Array<{ measured_ts_utc: number; bpm: number; hr_zone: number | null }>;
}

// ---------------------------------------------------------------------------
// Body Tape Measurements (Renpho R-Y002 / Manual)
// ---------------------------------------------------------------------------

export type TapePartKey =
  | "neck"
  | "shoulder"
  | "right_arm"
  | "left_arm"
  | "chest"
  | "waist"
  | "abdomen"
  | "hip"
  | "right_thigh"
  | "left_thigh"
  | "right_calf"
  | "left_calf"
  | "custom_1"
  | "custom_2"
  | "custom_3"
  | "custom_4"
  | "custom_5"
  | "custom_6";

export type TapeCustomSlotKey =
  | "custom_1"
  | "custom_2"
  | "custom_3"
  | "custom_4"
  | "custom_5"
  | "custom_6";

export interface BodyMeasurementPartDto {
  measurement_id: number;
  client_uuid: string;
  part_key: string;
  value_cm: number;
  source: "ble_tape_measure" | "manual";
  updated_utc: number;
}

export interface BodyMeasurementSessionEntry {
  session_id: number;
  client_uuid: string;
  user_id: number;
  local_date: string;
  measured_ts_utc: number;
  source: "ble_tape_measure" | "manual";
  source_device_mac: string | null;
  notes: string;
  parts: Record<string, number>;
  items: BodyMeasurementPartDto[];
  created_utc: number;
  updated_utc: number;
}

export interface BodyMeasurementSessionCreateRequest {
  local_date: string;
  measured_ts_utc?: number | null;
  source?: "ble_tape_measure" | "manual";
  notes?: string;
  parts: Record<string, number>;
}

export interface BodyMeasurementSessionUpdateRequest {
  local_date?: string;
  measured_ts_utc?: number;
  notes?: string;
  parts?: Record<string, number | null>;
}

export interface TapeCustomPartEntry {
  custom_part_id: number;
  client_uuid: string;
  slot_key: TapeCustomSlotKey;
  label: string;
  updated_utc: number;
}

export interface TapePresetEntry {
  preset_id: number;
  client_uuid: string;
  name: string;
  part_keys: string[];
  sort_order: number;
  updated_utc: number;
}

export interface TapePartLatestDto {
  part_key: string;
  label: string;
  latest_cm: number;
  latest_date: string;
  previous_cm: number | null;
  delta_cm: number | null;
  delta_pct: number | null;
  min_cm: number | null;
  max_cm: number | null;
  start_cm: number | null;
}

export interface TapeLimbSymmetryDto {
  limb: string;
  label: string;
  left_part_key: string;
  right_part_key: string;
  left_cm: number | null;
  right_cm: number | null;
  diff_cm: number | null;
  abs_diff_cm: number | null;
  pct_diff: number | null;
}

export interface TapeRatiosDto {
  whtr: number | null;
  whtr_status: string | null;
  whr: number | null;
  chest_to_waist: number | null;
  shoulder_to_waist: number | null;
  navy_body_fat_pct: number | null;
}

export interface TapeBiggestImpactItem {
  part_key: string;
  label: string;
  start_cm: number;
  latest_cm: number;
  delta_cm: number;
  delta_pct: number;
}

export interface TapeTrendPoint {
  local_date: string;
  parts: Record<string, number>;
}

export interface BodyMeasurementsSummaryResponse {
  user_id: number;
  tape_unit: TapeUnit;
  range_key: string;
  session_count: number;
  latest_session: BodyMeasurementSessionEntry | null;
  latest_parts: Record<string, TapePartLatestDto>;
  ratios: TapeRatiosDto;
  limb_symmetry: TapeLimbSymmetryDto[];
  biggest_impact: TapeBiggestImpactItem[];
  trend: TapeTrendPoint[];
  sessions: BodyMeasurementSessionEntry[];
  custom_parts: TapeCustomPartEntry[];
  presets: TapePresetEntry[];
}
