import { Check, ChevronDown, Pencil, Plus } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useProfile } from "../../state/profile";
import { AvatarBadge } from "./AvatarBadge";
import { ProfileModal } from "./ProfileModal";

export function ProfileSwitcher() {
  const { users, activeUser, setActiveUserId } = useProfile();
  const [open, setOpen] = useState(false);
  const [modalMode, setModalMode] = useState<"create" | "edit" | null>(null);
  const menuRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!open) return;
    const onDocClick = (e: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", onDocClick);
    return () => document.removeEventListener("mousedown", onDocClick);
  }, [open]);

  if (!activeUser) return null;

  return (
    <div ref={menuRef} className="relative">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-haspopup="menu"
        aria-expanded={open}
        className="flex items-center gap-2 pl-1.5 pr-2.5 py-1 rounded-full viz-pill text-xs font-medium text-slate-200 hover:border-sky-500/40 transition-colors cursor-pointer"
      >
        <AvatarBadge user={activeUser} size="xs" />
        <span className="max-w-[96px] truncate hidden sm:inline">{activeUser.display_name}</span>
        <ChevronDown className="w-3.5 h-3.5 text-slate-400" />
      </button>

      {open && (
        <div
          role="menu"
          className="absolute right-0 top-11 w-64 viz-card p-2 shadow-2xl z-50 space-y-1"
        >
          <div className="px-2.5 py-1 text-[10px] font-semibold uppercase tracking-wider text-slate-400">
            Switch Profile
          </div>
          {users.map((u) => {
            const isSelected = u.user_id === activeUser.user_id;
            return (
              <button
                key={u.user_id}
                type="button"
                role="menuitem"
                onClick={() => {
                  setActiveUserId(u.user_id);
                  setOpen(false);
                }}
                className={`w-full flex items-center justify-between gap-2 px-2.5 py-2 rounded-lg text-xs transition-colors cursor-pointer ${
                  isSelected
                    ? "bg-sky-500/15 text-sky-300"
                    : "text-slate-300 hover:bg-white/5 hover:text-white"
                }`}
              >
                <span className="flex items-center gap-2 min-w-0">
                  <AvatarBadge user={u} size="xs" />
                  <span className="truncate font-medium">{u.display_name}</span>
                </span>
                <span className="flex items-center gap-1.5 text-[11px] text-slate-400 shrink-0">
                  <span>
                    {u.device_count} {u.device_count === 1 ? "watch" : "watches"}
                  </span>
                  {isSelected && <Check className="w-3.5 h-3.5 text-sky-400" />}
                </span>
              </button>
            );
          })}

          <div className="border-t border-white/10 my-1 pt-1 space-y-0.5">
            <button
              type="button"
              role="menuitem"
              onClick={() => {
                setOpen(false);
                setModalMode("edit");
              }}
              className="w-full flex items-center gap-2 px-2.5 py-2 rounded-lg text-xs text-slate-300 hover:bg-white/5 hover:text-white cursor-pointer"
            >
              <Pencil className="w-3.5 h-3.5 text-slate-400" />
              Edit Profile &amp; Photo
            </button>
            <button
              type="button"
              role="menuitem"
              onClick={() => {
                setOpen(false);
                setModalMode("create");
              }}
              className="w-full flex items-center gap-2 px-2.5 py-2 rounded-lg text-xs text-sky-300 hover:bg-sky-500/10 cursor-pointer"
            >
              <Plus className="w-3.5 h-3.5" />
              Add New Profile
            </button>
          </div>
        </div>
      )}

      {modalMode && (
        <ProfileModal
          mode={modalMode}
          user={modalMode === "edit" ? activeUser : null}
          onClose={() => setModalMode(null)}
        />
      )}
    </div>
  );
}
