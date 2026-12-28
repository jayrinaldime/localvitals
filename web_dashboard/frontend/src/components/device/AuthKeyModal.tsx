import { Eye, EyeOff, KeyRound, Loader2, X } from "lucide-react";
import { useState } from "react";
import { useUpdateDeviceAuthKey } from "../../api/client";
import type { AssignedDeviceSummary } from "../../api/types";
import { validateAuthKeyHex } from "../../utils/helioAuthKey";

export function AuthKeyModal({
  device,
  onClose,
}: {
  device: AssignedDeviceSummary;
  onClose: () => void;
}) {
  const updateKey = useUpdateDeviceAuthKey();
  const [authKeyInput, setAuthKeyInput] = useState("");
  const [showKey, setShowKey] = useState(false);
  const [verifyBle, setVerifyBle] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const validation = validateAuthKeyHex(authKeyInput);
  const isUpdating = Boolean(device.has_auth_key);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!validation.valid) return;
    setErrorMsg(null);
    try {
      await updateKey.mutateAsync({
        deviceMac: device.device_mac,
        authKey: validation.normalized,
        verifyBle,
      });
      onClose();
    } catch (err) {
      setErrorMsg((err as Error).message);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="viz-card w-full max-w-md p-5 shadow-2xl space-y-4">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-semibold flex items-center gap-2">
            <KeyRound className="w-4 h-4 text-violet-400" />
            {isUpdating ? "Update Helio Strap Auth Key" : "Set Helio Strap Auth Key"}
          </h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close auth key dialog"
            className="text-slate-400 hover:text-slate-100 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <p className="text-xs text-slate-400 leading-relaxed">
          Enter the 16-byte (32 hex character) authKey for{" "}
          <strong className="text-slate-200">
            {device.label || device.name || device.device_mac}
          </strong>
          . The key is written directly to the server&apos;s{" "}
          <code className="font-mono">chmod 600</code> secret store and is never stored in SQLite,
          browser storage, or API responses.
        </p>

        <form onSubmit={(e) => void handleSubmit(e)} className="space-y-3">
          <label className="block text-xs space-y-1">
            <span className="text-slate-400">16-byte Auth Key (Hex)</span>
            <div className="relative">
              <input
                type={showKey ? "text" : "password"}
                autoComplete="off"
                spellCheck={false}
                value={authKeyInput}
                onChange={(e) => {
                  setAuthKeyInput(e.target.value);
                  setErrorMsg(null);
                }}
                placeholder="0123456789abcdef0123456789abcdef"
                className="w-full rounded-lg pl-2.5 pr-9 py-2 text-xs viz-pill font-mono"
              />
              <button
                type="button"
                onClick={() => setShowKey((v) => !v)}
                aria-label={showKey ? "Hide auth key" : "Show auth key"}
                className="absolute right-2 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-200 cursor-pointer"
              >
                {showKey ? <EyeOff className="w-3.5 h-3.5" /> : <Eye className="w-3.5 h-3.5" />}
              </button>
            </div>
            {authKeyInput.length > 0 && !validation.valid && (
              <p className="text-[11px] text-amber-300">{validation.error}</p>
            )}
          </label>

          <label className="flex items-center gap-2 text-xs text-slate-300 cursor-pointer">
            <input
              type="checkbox"
              checked={verifyBle}
              onChange={(e) => setVerifyBle(e.target.checked)}
              className="rounded border-white/20 bg-transparent accent-sky-500"
            />
            Verify key over BLE now
          </label>

          {errorMsg && (
            <div className="rounded-lg p-2.5 text-xs bg-rose-500/10 border border-rose-500/25 text-rose-300">
              {errorMsg}
            </div>
          )}

          <div className="flex justify-end gap-2 pt-1">
            <button
              type="button"
              onClick={onClose}
              className="px-3 py-1.5 rounded-lg text-xs viz-pill text-slate-300 hover:text-white cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={!validation.valid || updateKey.isPending}
              className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-lg text-xs font-semibold bg-sky-500/20 text-sky-300 hover:bg-sky-500/30 border border-sky-500/30 cursor-pointer disabled:opacity-50"
            >
              {updateKey.isPending && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
              {verifyBle ? "Verify & Save Key" : "Save Auth Key"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
