import { useQuery } from "@tanstack/react-query";
import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";
import type { UserProfileSummary } from "../api/types";

const STORAGE_KEY = "watch_viz_active_user_id";

interface ProfileContextValue {
  users: UserProfileSummary[];
  activeUserId: number | null;
  activeUser: UserProfileSummary | null;
  isLoadingUsers: boolean;
  setActiveUserId: (id: number | null) => void;
}

const ProfileContext = createContext<ProfileContextValue>({
  users: [],
  activeUserId: null,
  activeUser: null,
  isLoadingUsers: true,
  setActiveUserId: () => {},
});

function readStoredUserId(): number | null {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = Number(raw);
    return Number.isInteger(parsed) && parsed > 0 ? parsed : null;
  } catch {
    return null;
  }
}

export function ProfileProvider({ children }: { children: React.ReactNode }) {
  const [storedId, setStoredId] = useState<number | null>(readStoredUserId);

  const usersQuery = useQuery({
    queryKey: ["users"],
    queryFn: async () => {
      const res = await fetch("/api/v1/users");
      if (!res.ok) throw new Error(`Failed to load users (${res.status})`);
      return (await res.json()) as UserProfileSummary[];
    },
    staleTime: 30_000,
  });

  const users = usersQuery.data ?? [];

  const setActiveUserId = useCallback((id: number | null) => {
    setStoredId(id);
    try {
      if (id === null) {
        window.localStorage.removeItem(STORAGE_KEY);
      } else {
        window.localStorage.setItem(STORAGE_KEY, String(id));
      }
    } catch {
      // Ignore storage quota / privacy mode errors
    }
  }, []);

  const activeUser = useMemo<UserProfileSummary | null>(() => {
    if (users.length === 0) return null;
    if (storedId !== null) {
      const match = users.find((u) => u.user_id === storedId);
      if (match) return match;
    }
    return users.find((u) => u.is_default) ?? users[0] ?? null;
  }, [storedId, users]);

  const activeUserId = activeUser?.user_id ?? null;

  useEffect(() => {
    if (!usersQuery.isLoading && activeUserId !== storedId) {
      setActiveUserId(activeUserId);
    }
  }, [activeUserId, setActiveUserId, storedId, usersQuery.isLoading]);

  const value = useMemo<ProfileContextValue>(
    () => ({
      users,
      activeUserId,
      activeUser,
      isLoadingUsers: usersQuery.isLoading,
      setActiveUserId,
    }),
    [activeUser, activeUserId, setActiveUserId, users, usersQuery.isLoading],
  );

  return <ProfileContext.Provider value={value}>{children}</ProfileContext.Provider>;
}

export function useProfile(): ProfileContextValue {
  return useContext(ProfileContext);
}
