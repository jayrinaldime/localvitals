import type { UserProfileSummary } from "../../api/types";

const PALETTE = [
  "bg-sky-500/25 text-sky-300 border-sky-500/40",
  "bg-emerald-500/25 text-emerald-300 border-emerald-500/40",
  "bg-violet-500/25 text-violet-300 border-violet-500/40",
  "bg-amber-500/25 text-amber-300 border-amber-500/40",
  "bg-rose-500/25 text-rose-300 border-rose-500/40",
  "bg-cyan-500/25 text-cyan-300 border-cyan-500/40",
];

function getInitials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  const first = parts[0];
  if (!first) return "?";
  if (parts.length === 1) return first.slice(0, 2).toUpperCase();
  const last = parts[parts.length - 1] ?? "";
  return `${first[0] ?? ""}${last[0] ?? ""}`.toUpperCase();
}

export function AvatarBadge({
  user,
  size = "sm",
  previewUrl,
}: {
  user: Pick<UserProfileSummary, "user_id" | "display_name" | "avatar_url">;
  size?: "xs" | "sm" | "md" | "lg";
  previewUrl?: string | null;
}) {
  const sizeClass =
    size === "xs"
      ? "w-5 h-5 text-[10px]"
      : size === "sm"
        ? "w-6 h-6 text-[11px]"
        : size === "md"
          ? "w-9 h-9 text-xs"
          : "w-16 h-16 text-lg";

  const src = previewUrl !== undefined ? previewUrl : user.avatar_url;
  const colorClass = PALETTE[Math.abs(user.user_id) % PALETTE.length];

  if (src) {
    return (
      <img
        src={src}
        alt={user.display_name}
        className={`${sizeClass} rounded-full object-cover border border-white/15 shrink-0`}
      />
    );
  }

  return (
    <span
      className={`${sizeClass} ${colorClass} rounded-full border inline-flex items-center justify-center font-semibold shrink-0 select-none`}
    >
      {getInitials(user.display_name)}
    </span>
  );
}
