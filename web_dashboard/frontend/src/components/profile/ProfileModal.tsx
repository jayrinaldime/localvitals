import { AlertTriangle, Camera, Trash2, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  useBodyMeasurementsSummary,
  useCreateUser,
  useDeleteAvatar,
  useDeleteTapeCustomPart,
  useDeleteUser,
  useUpdateUser,
  useUploadAvatar,
  useUpsertTapeCustomPart,
} from "../../api/client";
import type {
  HeightUnit,
  MergeStrategy,
  TapeUnit,
  UnitSystem,
  UserProfileSummary,
  WeightUnit,
} from "../../api/types";
import { useProfile } from "../../state/profile";
import { AvatarBadge } from "./AvatarBadge";

function slugify(input: string): string {
  return (
    input
      .trim()
      .toLowerCase()
      .replace(/[^a-z0-9_-]+/g, "-")
      .replace(/^[-_]+|[-_]+$/g, "")
      .slice(0, 64) || ""
  );
}

const DEFAULT_TZ =
  typeof Intl !== "undefined" ? Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC" : "UTC";

export function ProfileModal({
  mode,
  user,
  onClose,
}: {
  mode: "create" | "edit";
  user?: UserProfileSummary | null;
  onClose: () => void;
}) {
  const { setActiveUserId } = useProfile();
  const createUser = useCreateUser();
  const updateUser = useUpdateUser();
  const deleteUser = useDeleteUser();
  const uploadAvatar = useUploadAvatar();
  const deleteAvatar = useDeleteAvatar();
  const { data: tapeSummary } = useBodyMeasurementsSummary("30d");
  const upsertCustomPart = useUpsertTapeCustomPart();
  const deleteCustomPart = useDeleteTapeCustomPart();
  const [customSlotLabels, setCustomSlotLabels] = useState<Record<string, string>>({});

  useEffect(() => {
    if (mode !== "edit" || !tapeSummary?.custom_parts) return;
    const mapped: Record<string, string> = {};
    for (const cp of tapeSummary.custom_parts) {
      mapped[cp.slot_key] = cp.label;
    }
    setCustomSlotLabels(mapped);
  }, [mode, tapeSummary?.custom_parts]);

  const [displayName, setDisplayName] = useState(user?.display_name ?? "");
  const [slug, setSlug] = useState(user?.slug ?? "");
  const [slugTouched, setSlugTouched] = useState(mode === "edit");
  const [timezone, setTimezone] = useState(user?.timezone ?? DEFAULT_TZ);
  const defaultImperial = user?.unit_system === "imperial";
  const [weightUnit, setWeightUnit] = useState<WeightUnit>(
    user?.weight_unit ?? (defaultImperial ? "lb" : "kg"),
  );
  const [heightUnit, setHeightUnit] = useState<HeightUnit>(
    user?.height_unit ?? (defaultImperial ? "ft_in" : "cm"),
  );
  const [tapeUnit, setTapeUnit] = useState<TapeUnit>(
    user?.tape_unit ?? (defaultImperial ? "in" : "cm"),
  );
  const derivedUnitSystem: UnitSystem =
    weightUnit === "lb" && heightUnit === "ft_in" ? "imperial" : "metric";
  const [mergeStrategy, setMergeStrategy] = useState<MergeStrategy>(user?.merge_strategy ?? "max");
  const [birthDate, setBirthDate] = useState(user?.birth_date ?? "");
  const [sex, setSex] = useState<"" | "male" | "female" | "other">(
    user?.sex === "male" || user?.sex === "female" || user?.sex === "other" ? user.sex : "",
  );
  const [isDefault, setIsDefault] = useState(user?.is_default ?? false);
  const [pendingFile, setPendingFile] = useState<File | null>(null);
  const [previewUrl, setPreviewUrl] = useState<string | null | undefined>(user?.avatar_url);
  const [removeExistingAvatar, setRemoveExistingAvatar] = useState(false);
  const [confirmDeleteOpen, setConfirmDeleteOpen] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    if (!pendingFile) return;
    const objUrl = URL.createObjectURL(pendingFile);
    setPreviewUrl(objUrl);
    return () => URL.revokeObjectURL(objUrl);
  }, [pendingFile]);

  const isSaving =
    createUser.isPending ||
    updateUser.isPending ||
    uploadAvatar.isPending ||
    deleteAvatar.isPending;

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setErrorMsg(null);
    const trimmedName = displayName.trim();
    if (!trimmedName) {
      setErrorMsg("Display name is required.");
      return;
    }

    const trimmedBirthDate = birthDate.trim() || null;
    const derivedBirthYear = trimmedBirthDate
      ? Number.parseInt(trimmedBirthDate.slice(0, 4), 10)
      : mode === "edit" && !user?.birth_date
        ? (user?.birth_year ?? null)
        : null;
    if (
      derivedBirthYear !== null &&
      (!Number.isFinite(derivedBirthYear) || derivedBirthYear < 1900 || derivedBirthYear > 2100)
    ) {
      setErrorMsg("Date of birth year must be between 1900 and 2100.");
      return;
    }

    try {
      if (mode === "create") {
        const created = await createUser.mutateAsync({
          display_name: trimmedName,
          slug: slug.trim() || undefined,
          timezone: timezone.trim() || DEFAULT_TZ,
          unit_system: derivedUnitSystem,
          weight_unit: weightUnit,
          height_unit: heightUnit,
          tape_unit: tapeUnit,
          merge_strategy: mergeStrategy,
          birth_year: derivedBirthYear,
          birth_date: trimmedBirthDate,
          sex: sex || null,
          is_default: isDefault,
        });
        if (pendingFile) {
          await uploadAvatar.mutateAsync({ userId: created.user_id, file: pendingFile });
        }
        setActiveUserId(created.user_id);
        onClose();
      } else if (user) {
        await updateUser.mutateAsync({
          userId: user.user_id,
          body: {
            display_name: trimmedName,
            slug: slug.trim() || user.slug,
            timezone: timezone.trim() || DEFAULT_TZ,
            unit_system: derivedUnitSystem,
            weight_unit: weightUnit,
            height_unit: heightUnit,
            tape_unit: tapeUnit,
            merge_strategy: mergeStrategy,
            birth_year: derivedBirthYear,
            birth_date: trimmedBirthDate,
            sex: sex || null,
            is_default: isDefault,
          },
        });
        if (pendingFile) {
          await uploadAvatar.mutateAsync({ userId: user.user_id, file: pendingFile });
        } else if (removeExistingAvatar && user.avatar_url) {
          await deleteAvatar.mutateAsync(user.user_id);
        }
        const existingMap = new Map(
          (tapeSummary?.custom_parts ?? []).map((cp) => [cp.slot_key, cp.label]),
        );
        for (let i = 1; i <= 6; i++) {
          const slotKey = `custom_${i}`;
          const nextLabel = (customSlotLabels[slotKey] ?? "").trim();
          const prevLabel = existingMap.get(slotKey as never) ?? "";
          if (nextLabel && nextLabel !== prevLabel) {
            await upsertCustomPart.mutateAsync({ slotKey, label: nextLabel });
          } else if (!nextLabel && prevLabel) {
            await deleteCustomPart.mutateAsync(slotKey);
          }
        }
        onClose();
      }
    } catch (err) {
      setErrorMsg((err as Error).message);
    }
  };

  const handleDeleteForever = async () => {
    if (!user) return;
    setErrorMsg(null);
    try {
      const res = await deleteUser.mutateAsync(user.user_id);
      setActiveUserId(res.next_default_user_id);
      onClose();
    } catch (err) {
      setErrorMsg((err as Error).message);
    }
  };

  return createPortal(
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="viz-card w-full max-w-md p-5 shadow-2xl space-y-4 max-h-[90vh] overflow-y-auto">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-semibold">
            {mode === "create" ? "Add New Profile" : "Edit Profile & Photo"}
          </h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close profile dialog"
            className="text-slate-400 hover:text-slate-100 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {confirmDeleteOpen && user ? (
          <div className="space-y-4">
            <div className="rounded-xl p-4 bg-rose-500/10 border border-rose-500/30 space-y-2">
              <div className="flex items-center gap-2 text-rose-300 font-semibold text-sm">
                <AlertTriangle className="w-4 h-4 shrink-0" />
                Delete {user.display_name} permanently?
              </div>
              <p className="text-xs text-slate-300 leading-relaxed">
                This action is <strong>permanent (forever)</strong>. All health history, sleep logs,
                daily notes, and the profile picture for <strong>{user.display_name}</strong> will
                be permanently erased. Any assigned watches will be unlinked.
              </p>
            </div>
            {errorMsg && <p className="text-xs text-rose-400">{errorMsg}</p>}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirmDeleteOpen(false)}
                className="px-3 py-1.5 rounded-lg text-xs viz-pill text-slate-300 hover:text-white cursor-pointer"
              >
                Cancel
              </button>
              <button
                type="button"
                disabled={deleteUser.isPending}
                onClick={() => void handleDeleteForever()}
                className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-rose-500/25 text-rose-200 hover:bg-rose-500/35 border border-rose-500/40 cursor-pointer disabled:opacity-50"
              >
                {deleteUser.isPending ? "Deleting…" : "Delete Forever"}
              </button>
            </div>
          </div>
        ) : (
          <form onSubmit={(e) => void handleSubmit(e)} className="space-y-4">
            {/* Avatar Picker */}
            <div className="flex items-center gap-4">
              <AvatarBadge
                user={{
                  user_id: user?.user_id ?? 1,
                  display_name: displayName || "New",
                  avatar_url: user?.avatar_url ?? null,
                }}
                previewUrl={removeExistingAvatar ? null : previewUrl}
                size="lg"
              />
              <div className="space-y-1.5">
                <input
                  ref={fileInputRef}
                  type="file"
                  accept="image/*"
                  className="hidden"
                  onChange={(e) => {
                    const f = e.target.files?.[0];
                    if (f) {
                      setPendingFile(f);
                      setRemoveExistingAvatar(false);
                    }
                  }}
                />
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => fileInputRef.current?.click()}
                    className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg text-xs font-medium viz-pill text-slate-200 hover:border-sky-500/40 cursor-pointer"
                  >
                    <Camera className="w-3.5 h-3.5 text-sky-400" />
                    {previewUrl ? "Change Photo" : "Upload Photo"}
                  </button>
                  {(previewUrl || pendingFile) && (
                    <button
                      type="button"
                      onClick={() => {
                        setPendingFile(null);
                        setPreviewUrl(null);
                        setRemoveExistingAvatar(true);
                      }}
                      className="px-2 py-1.5 rounded-lg text-xs text-slate-400 hover:text-rose-300 cursor-pointer"
                    >
                      Remove
                    </button>
                  )}
                </div>
                <p className="text-[11px] text-slate-400">
                  Cropped to 256×256 WebP locally · EXIF/GPS stripped
                </p>
              </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <label className="block text-xs">
                <span className="text-slate-400">Display Name *</span>
                <input
                  type="text"
                  required
                  maxLength={128}
                  value={displayName}
                  onChange={(e) => {
                    const v = e.target.value;
                    setDisplayName(v);
                    if (!slugTouched) setSlug(slugify(v));
                  }}
                  placeholder="Alex"
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>

              <label className="block text-xs">
                <span className="text-slate-400">Profile Slug</span>
                <input
                  type="text"
                  maxLength={64}
                  value={slug}
                  onChange={(e) => {
                    setSlugTouched(true);
                    setSlug(slugify(e.target.value));
                  }}
                  placeholder="alex"
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill font-mono"
                />
              </label>
            </div>

            <div className="grid grid-cols-1 gap-3">
              <label className="block text-xs">
                <span className="text-[var(--text-secondary)]">Timezone</span>
                <input
                  type="text"
                  value={timezone}
                  onChange={(e) => setTimezone(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>

              <div className="grid grid-cols-3 gap-2">
                <label className="block text-xs">
                  <span className="text-[var(--text-secondary)]">Weight Unit</span>
                  <select
                    value={weightUnit}
                    onChange={(e) => setWeightUnit(e.target.value as WeightUnit)}
                    className="mt-1 w-full rounded-lg px-2 py-1.5 text-xs viz-pill"
                  >
                    <option value="kg">kg</option>
                    <option value="lb">lb</option>
                  </select>
                </label>
                <label className="block text-xs">
                  <span className="text-[var(--text-secondary)]">Height Unit</span>
                  <select
                    value={heightUnit}
                    onChange={(e) => setHeightUnit(e.target.value as HeightUnit)}
                    className="mt-1 w-full rounded-lg px-2 py-1.5 text-xs viz-pill"
                  >
                    <option value="cm">cm</option>
                    <option value="ft_in">ft / in</option>
                  </select>
                </label>
                <label className="block text-xs">
                  <span className="text-[var(--text-secondary)]">Body Tape</span>
                  <select
                    value={tapeUnit}
                    onChange={(e) => setTapeUnit(e.target.value as TapeUnit)}
                    className="mt-1 w-full rounded-lg px-2 py-1.5 text-xs viz-pill"
                  >
                    <option value="cm">cm</option>
                    <option value="in">in</option>
                  </select>
                </label>
              </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <label className="block text-xs">
                <span className="text-slate-400">
                  Date of Birth
                  {(() => {
                    const yr = birthDate.trim()
                      ? Number.parseInt(birthDate.trim().slice(0, 4), 10)
                      : !user?.birth_date
                        ? (user?.birth_year ?? null)
                        : null;
                    if (yr !== null && yr >= 1900 && yr <= new Date().getFullYear()) {
                      return ` (Age ~${new Date().getFullYear() - yr})`;
                    }
                    return " (Optional)";
                  })()}
                </span>
                <input
                  type="date"
                  value={birthDate}
                  onChange={(e) => setBirthDate(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>

              <label className="block text-xs">
                <span className="text-slate-400">Sex (Optional)</span>
                <select
                  value={sex}
                  onChange={(e) => setSex(e.target.value as "" | "male" | "female" | "other")}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                >
                  <option value="">Not specified</option>
                  <option value="male">Male</option>
                  <option value="female">Female</option>
                  <option value="other">Other</option>
                </select>
              </label>
            </div>

            <label className="block text-xs">
              <span className="text-slate-400">Multi-Watch Merge Rule</span>
              <select
                value={mergeStrategy}
                onChange={(e) => setMergeStrategy(e.target.value as MergeStrategy)}
                className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
              >
                <option value="max">Highest Value (Max) — Recommended</option>
                <option value="priority">Watch Priority Order</option>
                <option value="average">Average Across Worn Watches</option>
              </select>
            </label>

            <label className="flex items-center justify-between text-xs pt-1 cursor-pointer">
              <span className="text-slate-300">Default Profile (for CLI &amp; AI skill)</span>
              <input
                type="checkbox"
                checked={isDefault}
                onChange={(e) => setIsDefault(e.target.checked)}
                className="accent-sky-400"
              />
            </label>

            {mode === "edit" && (
              <div className="space-y-2 border-t border-white/10 pt-3">
                <div className="text-xs font-medium text-[var(--text-secondary)]">
                  Custom Tape Parts (
                  {Object.values(customSlotLabels).filter((v) => v.trim()).length}/6)
                </div>
                <div className="grid grid-cols-2 gap-2">
                  {[1, 2, 3, 4, 5, 6].map((idx) => {
                    const slotKey = `custom_${idx}`;
                    return (
                      <input
                        key={slotKey}
                        type="text"
                        maxLength={40}
                        value={customSlotLabels[slotKey] ?? ""}
                        onChange={(e) =>
                          setCustomSlotLabels((prev) => ({ ...prev, [slotKey]: e.target.value }))
                        }
                        placeholder={`Custom ${idx} (e.g. Forearm)`}
                        className="w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                      />
                    );
                  })}
                </div>
              </div>
            )}

            {errorMsg && (
              <div className="rounded-lg p-2.5 text-xs bg-rose-500/10 border border-rose-500/25 text-rose-300">
                {errorMsg}
              </div>
            )}

            <div className="flex items-center justify-between pt-2 border-t border-white/10">
              {mode === "edit" && user ? (
                <button
                  type="button"
                  onClick={() => setConfirmDeleteOpen(true)}
                  className="flex items-center gap-1 text-xs text-rose-400 hover:text-rose-300 cursor-pointer"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  Delete Profile
                </button>
              ) : (
                <span />
              )}
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={onClose}
                  className="px-3 py-1.5 rounded-lg text-xs viz-pill text-slate-300 hover:text-white cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={isSaving}
                  className="px-3.5 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/35 cursor-pointer disabled:opacity-50"
                >
                  {isSaving ? "Saving…" : mode === "create" ? "Create Profile" : "Save Changes"}
                </button>
              </div>
            </div>
          </form>
        )}
      </div>
    </div>,
    document.body,
  );
}
