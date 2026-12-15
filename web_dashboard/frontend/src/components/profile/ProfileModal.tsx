import { AlertTriangle, Camera, Trash2, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  useCreateUser,
  useDeleteAvatar,
  useDeleteUser,
  useUpdateUser,
  useUploadAvatar,
} from "../../api/client";
import type { MergeStrategy, UnitSystem, UserProfileSummary } from "../../api/types";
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

  const [displayName, setDisplayName] = useState(user?.display_name ?? "");
  const [slug, setSlug] = useState(user?.slug ?? "");
  const [slugTouched, setSlugTouched] = useState(mode === "edit");
  const [timezone, setTimezone] = useState(user?.timezone ?? DEFAULT_TZ);
  const [unitSystem, setUnitSystem] = useState<UnitSystem>(user?.unit_system ?? "metric");
  const [mergeStrategy, setMergeStrategy] = useState<MergeStrategy>(user?.merge_strategy ?? "max");
  const [birthDate, setBirthDate] = useState(user?.birth_date ?? "");
  const [birthYear, setBirthYear] = useState(user?.birth_year ? String(user.birth_year) : "");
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

    const parsedBirthYear = birthYear.trim() ? Number.parseInt(birthYear.trim(), 10) : null;
    if (
      parsedBirthYear !== null &&
      (!Number.isFinite(parsedBirthYear) || parsedBirthYear < 1900 || parsedBirthYear > 2100)
    ) {
      setErrorMsg("Birth year must be between 1900 and 2100.");
      return;
    }

    try {
      if (mode === "create") {
        const created = await createUser.mutateAsync({
          display_name: trimmedName,
          slug: slug.trim() || undefined,
          timezone: timezone.trim() || DEFAULT_TZ,
          unit_system: unitSystem,
          merge_strategy: mergeStrategy,
          birth_year: parsedBirthYear,
          birth_date: birthDate.trim() || null,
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
            unit_system: unitSystem,
            merge_strategy: mergeStrategy,
            birth_year: parsedBirthYear,
            birth_date: birthDate.trim() || null,
            sex: sex || null,
            is_default: isDefault,
          },
        });
        if (pendingFile) {
          await uploadAvatar.mutateAsync({ userId: user.user_id, file: pendingFile });
        } else if (removeExistingAvatar && user.avatar_url) {
          await deleteAvatar.mutateAsync(user.user_id);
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

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <label className="block text-xs">
                <span className="text-slate-400">Timezone</span>
                <input
                  type="text"
                  value={timezone}
                  onChange={(e) => setTimezone(e.target.value)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>

              <label className="block text-xs">
                <span className="text-slate-400">Units</span>
                <select
                  value={unitSystem}
                  onChange={(e) => setUnitSystem(e.target.value as UnitSystem)}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                >
                  <option value="metric">Metric (km, cm)</option>
                  <option value="imperial">Imperial (mi, in)</option>
                </select>
              </label>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
              <label className="block text-xs">
                <span className="text-slate-400">Birthday (for Scale)</span>
                <input
                  type="date"
                  value={birthDate}
                  onChange={(e) => {
                    const val = e.target.value;
                    setBirthDate(val);
                    if (val.length >= 4) {
                      setBirthYear(val.slice(0, 4));
                    }
                  }}
                  className="mt-1 w-full rounded-lg px-2.5 py-1.5 text-xs viz-pill"
                />
              </label>

              <label className="block text-xs">
                <span className="text-slate-400">
                  Birth Year
                  {birthYear.trim() &&
                  Number.parseInt(birthYear.trim(), 10) >= 1900 &&
                  Number.parseInt(birthYear.trim(), 10) <= new Date().getFullYear()
                    ? ` (Age ~${new Date().getFullYear() - Number.parseInt(birthYear.trim(), 10)})`
                    : " (Optional)"}
                </span>
                <input
                  type="number"
                  min={1900}
                  max={2100}
                  placeholder="1995"
                  value={birthYear}
                  onChange={(e) => setBirthYear(e.target.value)}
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
