import { createContext, useContext, useEffect, useState } from "react";

export type AutoRefreshInterval = 0 | 15 | 20 | 30;

const VALID_AUTO_REFRESH: ReadonlySet<number> = new Set([0, 15, 20, 30]);

export interface UserPreferences {
  stepGoal: number;
  sleepTargetMin: number;
  units: "metric" | "imperial";
  theme: "dark" | "light";
  includeIncomplete: boolean;
  autoRefreshMin: AutoRefreshInterval;
  showMealMarkers: boolean;
}

const STORAGE_KEY = "watch-viz-preferences-v1";

const DEFAULT_PREFS: UserPreferences = {
  stepGoal: 8000,
  sleepTargetMin: 450,
  units: "metric",
  theme: "dark",
  includeIncomplete: false,
  autoRefreshMin: 20,
  showMealMarkers: true,
};

function loadPreferences(): UserPreferences {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return DEFAULT_PREFS;
    const parsed = JSON.parse(raw) as Partial<UserPreferences>;
    const merged = { ...DEFAULT_PREFS, ...parsed };
    if (!VALID_AUTO_REFRESH.has(merged.autoRefreshMin)) {
      merged.autoRefreshMin = DEFAULT_PREFS.autoRefreshMin;
    }
    return merged;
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
