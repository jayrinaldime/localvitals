import { Bluetooth, Camera, CheckCircle2, UserPlus } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useCreateUser, useTriggerSync, useUploadAvatar } from "../../api/client";
import type { UnitSystem, UserProfileSummary } from "../../api/types";
import { useProfile } from "../../state/profile";
import { AddWatchModal } from "../device/AddWatchModal";
import { AvatarBadge } from "./AvatarBadge";

const DEFAULT_TZ =
  typeof Intl !== "undefined" ? Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC" : "UTC";

export function OnboardingWizard() {
  const { setActiveUserId } = useProfile();
  const createUser = useCreateUser();
  const uploadAvatar = useUploadAvatar();
  const triggerSync = useTriggerSync();

  const [step, setStep] = useState<1 | 2>(1);
  const [createdUser, setCreatedUser] = useState<UserProfileSummary | null>(null);
  const [displayName, setDisplayName] = useState("");
  const [timezone, setTimezone] = useState(DEFAULT_TZ);
  const [unitSystem, setUnitSystem] = useState<UnitSystem>("metric");
  const [pendingFile, setPendingFile] = useState<File | null>(null);
  const [previewUrl, setPreviewUrl] = useState<string | null>(null);
  const [showAddWatch, setShowAddWatch] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    if (!pendingFile) return;
    const objUrl = URL.createObjectURL(pendingFile);
    setPreviewUrl(objUrl);
    return () => URL.revokeObjectURL(objUrl);
  }, [pendingFile]);

  const handleCreateProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    setErrorMsg(null);
    if (!displayName.trim()) {
      setErrorMsg("Please enter your name.");
      return;
    }
    try {
      const user = await createUser.mutateAsync({
        display_name: displayName.trim(),
        timezone: timezone.trim() || DEFAULT_TZ,
        unit_system: unitSystem,
        merge_strategy: "max",
        is_default: true,
      });
      if (pendingFile) {
        await uploadAvatar.mutateAsync({ userId: user.user_id, file: pendingFile });
      }
      setCreatedUser(user);
      setStep(2);
    } catch (err) {
      setErrorMsg((err as Error).message);
    }
  };

  const finishOnboarding = (startSync = false) => {
    if (createdUser) {
      setActiveUserId(createdUser.user_id);
      if (startSync) {
        triggerSync.mutate(undefined);
      }
    }
  };

  return (
    <div className="min-h-screen flex items-center justify-center p-4">
      <div className="viz-card w-full max-w-lg p-6 shadow-2xl space-y-5">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2 font-semibold text-sm">
            <span className="w-2.5 h-2.5 rounded-full bg-sky-400 shadow-[0_0_8px_#38bdf8]" />
            <span>Welcome to watch-viz</span>
          </div>
          <span className="text-[11px] font-medium text-slate-400">Step {step} of 2</span>
        </div>

        {step === 1 ? (
          <form onSubmit={(e) => void handleCreateProfile(e)} className="space-y-4">
            <div className="space-y-1">
              <h1 className="text-lg font-semibold flex items-center gap-2">
                <UserPlus className="w-5 h-5 text-sky-400" />
                Create Your Profile
              </h1>
              <p className="text-xs text-slate-400">
                All health history, sleep logs, and daily notes belong to your profile — so you can
                upgrade or swap watches anytime without losing data.
              </p>
            </div>

            <div className="flex items-center gap-4">
              <AvatarBadge
                user={{
                  user_id: 1,
                  display_name: displayName || "You",
                  avatar_url: null,
                }}
                previewUrl={previewUrl}
                size="lg"
              />
              <div className="space-y-1">
                <input
                  ref={fileInputRef}
                  type="file"
                  accept="image/*"
                  className="hidden"
                  onChange={(e) => setPendingFile(e.target.files?.[0] ?? null)}
                />
                <button
                  type="button"
                  onClick={() => fileInputRef.current?.click()}
                  className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs viz-pill text-slate-200 hover:border-sky-500/40 cursor-pointer"
                >
                  <Camera className="w-3.5 h-3.5 text-sky-400" />
                  {previewUrl ? "Change Photo" : "Add Profile Photo (Optional)"}
                </button>
                <p className="text-[11px] text-slate-400">
                  Stored locally · EXIF metadata stripped
                </p>
              </div>
            </div>

            <label className="block text-xs">
              <span className="text-slate-400">Display Name *</span>
              <input
                type="text"
                required
                value={displayName}
                onChange={(e) => setDisplayName(e.target.value)}
                placeholder="Alex"
                className="mt-1 w-full rounded-lg px-3 py-2 text-sm viz-pill"
              />
            </label>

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

            {errorMsg && <p className="text-xs text-rose-400">{errorMsg}</p>}

            <div className="flex justify-end pt-2">
              <button
                type="submit"
                disabled={createUser.isPending || uploadAvatar.isPending}
                className="px-4 py-2 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/35 cursor-pointer disabled:opacity-50"
              >
                {createUser.isPending ? "Creating…" : "Continue →"}
              </button>
            </div>
          </form>
        ) : (
          <div className="space-y-4">
            <div className="space-y-1">
              <h1 className="text-lg font-semibold flex items-center gap-2">
                <CheckCircle2 className="w-5 h-5 text-emerald-400" />
                Profile Ready — Pair Your First Watch
              </h1>
              <p className="text-xs text-slate-400">
                Scan nearby Bluetooth watches to assign your device, or skip for now and pair it
                later from the Devices page.
              </p>
            </div>

            <div className="flex flex-col sm:flex-row gap-2.5 pt-2">
              <button
                type="button"
                onClick={() => setShowAddWatch(true)}
                className="flex-1 flex items-center justify-center gap-2 px-4 py-2.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/35 cursor-pointer"
              >
                <Bluetooth className="w-4 h-4" />
                Scan &amp; Pair Watch
              </button>
              <button
                type="button"
                onClick={() => finishOnboarding(false)}
                className="px-4 py-2.5 rounded-lg text-xs font-medium viz-pill text-slate-300 hover:text-white cursor-pointer"
              >
                Skip for now
              </button>
            </div>
          </div>
        )}
      </div>

      {showAddWatch && createdUser && (
        <AddWatchModal
          userId={createdUser.user_id}
          onClose={() => setShowAddWatch(false)}
          onAssigned={() => {
            setShowAddWatch(false);
            finishOnboarding(true);
          }}
        />
      )}
    </div>
  );
}
