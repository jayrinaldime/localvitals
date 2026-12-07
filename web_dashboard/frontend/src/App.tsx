import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, Route, Routes } from "react-router-dom";
import { AppShell } from "./components/layout/AppShell";
import { OnboardingWizard } from "./components/profile/OnboardingWizard";
import { BodyPage } from "./pages/BodyPage";
import { DevicePage } from "./pages/DevicePage";
import { DietPage } from "./pages/DietPage";
import { NotesPage } from "./pages/NotesPage";
import { OverviewPage } from "./pages/OverviewPage";
import { TrendsPage } from "./pages/TrendsPage";
import { WorkoutsPage } from "./pages/WorkoutsPage";
import { PreferencesContext, usePreferencesProvider } from "./state/preferences";
import { ProfileProvider, useProfile } from "./state/profile";

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      // Active-tab & focus catch-up freshness is managed by useAutoRefresh (/api/v1/version)
      refetchOnWindowFocus: false,
      retry: 1,
    },
  },
});

function AppContent() {
  const { users, isLoadingUsers } = useProfile();

  if (!isLoadingUsers && users.length === 0) {
    return <OnboardingWizard />;
  }

  return (
    <AppShell>
      <Routes>
        <Route path="/" element={<OverviewPage />} />
        <Route path="/trends" element={<TrendsPage />} />
        <Route path="/diet" element={<DietPage />} />
        <Route path="/workouts" element={<WorkoutsPage />} />
        <Route path="/body" element={<BodyPage />} />
        <Route path="/notes" element={<NotesPage />} />
        <Route path="/device" element={<DevicePage />} />
      </Routes>
    </AppShell>
  );
}

export function App() {
  const prefsValue = usePreferencesProvider();

  return (
    <QueryClientProvider client={queryClient}>
      <PreferencesContext.Provider value={prefsValue}>
        <ProfileProvider>
          <BrowserRouter>
            <AppContent />
          </BrowserRouter>
        </ProfileProvider>
      </PreferencesContext.Provider>
    </QueryClientProvider>
  );
}
