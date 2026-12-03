import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, Route, Routes } from "react-router-dom";
import { AppShell } from "./components/layout/AppShell";
import { DevicePage } from "./pages/DevicePage";
import { NotesPage } from "./pages/NotesPage";
import { OverviewPage } from "./pages/OverviewPage";
import { TrendsPage } from "./pages/TrendsPage";
import { PreferencesContext, usePreferencesProvider } from "./state/preferences";

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      // Active-tab & focus catch-up freshness is managed by useAutoRefresh (/api/v1/version)
      refetchOnWindowFocus: false,
      retry: 1,
    },
  },
});

export function App() {
  const prefsValue = usePreferencesProvider();

  return (
    <QueryClientProvider client={queryClient}>
      <PreferencesContext.Provider value={prefsValue}>
        <BrowserRouter>
          <AppShell>
            <Routes>
              <Route path="/" element={<OverviewPage />} />
              <Route path="/trends" element={<TrendsPage />} />
              <Route path="/notes" element={<NotesPage />} />
              <Route path="/device" element={<DevicePage />} />
            </Routes>
          </AppShell>
        </BrowserRouter>
      </PreferencesContext.Provider>
    </QueryClientProvider>
  );
}
