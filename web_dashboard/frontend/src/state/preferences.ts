import { createContext, useContext, useEffect, useState } from "react";

export interface UserPreferences {
  stepGoal: number;
  sleepTargetMin: number;
  units: "metric" | "imperial";
  theme: "dark" | "light";
  includeIncomplete: boolean;
}

const STORAGE_KEY = "watch-viz-preferences-v1";

const DEFAULT_PREFS: UserPreferences = {
  stepGoal: 8000,
  sleepTargetMin: 450,
  units: "metric",
  theme: "dark",
  includeIncomplete: false,
};

function loadPreferences(): UserPreferences {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return DEFAULT_PREFS;
    const parsed = JSON.parse(raw) as Partial<UserPreferences>;
    return { ...DEFAULT_PREFS, ...parsed };
  } catch {
    return DEFAULT_PREFS;
  }
}

interface PreferencesContextValue {
  prefs: UserPreferences;
  updatePrefs: (patch: Partial<UserPreferences>) => void;
}

export const PreferencesContext = createContext<PreferencesContextValue>({
  prefs: DEFAULT_PREFS,
  updatePrefs: () => {},
});

export function usePreferencesProvider(): PreferencesContextValue {
  const [prefs, setPrefs] = useState<UserPreferences>(loadPreferences);

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(prefs));
    } catch {
      // Ignore storage quota errors
    }
    const root = document.documentElement;
    if (prefs.theme === "light") {
      root.classList.add("light");
      root.classList.remove("dark");
    } else {
      root.classList.add("dark");
      root.classList.remove("light");
    }
  }, [prefs]);

  const updatePrefs = (patch: Partial<UserPreferences>) => {
    setPrefs((prev) => ({ ...prev, ...patch }));
  };

  return { prefs, updatePrefs };
}

export function usePreferences(): PreferencesContextValue {
  return useContext(PreferencesContext);
}
