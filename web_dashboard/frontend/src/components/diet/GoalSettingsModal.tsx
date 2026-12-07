import { Target, X } from "lucide-react";
import { useState } from "react";
import { useUpsertDietGoals } from "../../api/client";
import type { GoalType, NutritionGoalDto } from "../../api/types";
import { GOAL_TYPE_LABELS } from "../../utils/dietCharts";

const DEFAULT_RATES: Record<GoalType, string> = {
  fat_loss: "-0.5",
  lean_bulk: "0.25",
  recomp: "0",
  maintenance: "0",
  performance: "0.15",
};

interface GoalSettingsModalProps {
  goal: NutritionGoalDto;
  onClose: () => void;
}

export function GoalSettingsModal({ goal, onClose }: GoalSettingsModalProps) {
  const upsertGoals = useUpsertDietGoals();

  const [goalType, setGoalType] = useState<GoalType>(goal.goal_type);
  const [rateKg, setRateKg] = useState<string>(String(goal.target_rate_kg_per_week));
  const [targetBf, setTargetBf] = useState<string>(
    goal.target_body_fat_pct !== null ? String(goal.target_body_fat_pct) : "",
  );
  const [targetKcal, setTargetKcal] = useState<string>(String(Math.round(goal.target_kcal)));
  const [targetProtein, setTargetProtein] = useState<string>(
    String(Math.round(goal.target_protein_g)),
  );
  const [targetCarbs, setTargetCarbs] = useState<string>(
    goal.target_carbs_g !== null ? String(Math.round(goal.target_carbs_g)) : "",
  );
  const [targetFat, setTargetFat] = useState<string>(
    goal.target_fat_g !== null ? String(Math.round(goal.target_fat_g)) : "",
  );
  const [eatbackPct, setEatbackPct] = useState<number>(goal.workout_eatback_pct === 50 ? 50 : 0);
  const [waterGoalMl, setWaterGoalMl] = useState<string>(String(goal.water_goal_ml));
  const [error, setError] = useState<string | null>(null);

  const handleGoalTypeChange = (next: GoalType) => {
    setGoalType(next);
    setRateKg(DEFAULT_RATES[next]);
  };

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    const kcal = Number(targetKcal);
    const protein = Number(targetProtein);
    const water = Number(waterGoalMl);
    if (!Number.isFinite(kcal) || kcal <= 0) {
      setError("Daily calorie target must be greater than 0.");
      return;
    }
    if (!Number.isFinite(protein) || protein < 0) {
      setError("Protein target must be 0 or greater.");
      return;
    }
    const parsedRate = rateKg.trim() === "" ? null : Number(rateKg);
    const parsedBf = targetBf.trim() === "" ? null : Number(targetBf);
    const parsedCarbs = targetCarbs.trim() === "" ? null : Number(targetCarbs);
    const parsedFat = targetFat.trim() === "" ? null : Number(targetFat);

    upsertGoals.mutate(
      {
        goal_type: goalType,
        target_rate_kg_per_week:
          parsedRate !== null && Number.isFinite(parsedRate) ? parsedRate : null,
        target_body_fat_pct: parsedBf !== null && Number.isFinite(parsedBf) ? parsedBf : null,
        target_kcal: kcal,
        target_protein_g: protein,
        target_carbs_g: parsedCarbs !== null && Number.isFinite(parsedCarbs) ? parsedCarbs : null,
        target_fat_g: parsedFat !== null && Number.isFinite(parsedFat) ? parsedFat : null,
        workout_eatback_pct: eatbackPct,
        water_goal_ml: Number.isFinite(water) && water > 0 ? Math.round(water) : 2000,
      },
      {
        onSuccess: () => onClose(),
        onError: (err) => setError(err instanceof Error ? err.message : "Failed to save goals"),
      },
    );
  };

  return (
    <dialog
      open
      aria-label="Nutrition Goal Settings"
      className="fixed inset-0 z-50 m-0 h-full w-full max-w-none max-h-none flex items-center justify-center p-4 bg-black/60 backdrop-blur-sm border-0"
    >
      <div className="viz-card w-full max-w-lg p-5 space-y-4 border border-white/10 shadow-2xl">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Target className="w-4 h-4 text-sky-400" />
            <h2 className="text-sm font-semibold">Nutrition Goal Settings</h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close goal settings"
            className="p-1.5 rounded-lg text-slate-400 hover:text-slate-200 hover:bg-white/5 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <form onSubmit={handleSave} className="space-y-4 text-xs">
          <div>
            <div className="text-[11px] font-medium text-slate-400 mb-1.5">Goal Mode</div>
            <div className="grid grid-cols-3 sm:grid-cols-5 gap-1.5">
              {(Object.keys(GOAL_TYPE_LABELS) as GoalType[]).map((gt) => (
                <button
                  key={gt}
                  type="button"
                  onClick={() => handleGoalTypeChange(gt)}
                  className={`px-2 py-1.5 rounded-lg font-medium border text-center cursor-pointer transition-colors ${
                    goalType === gt
                      ? "bg-sky-500/20 text-sky-300 border-sky-500/40"
                      : "bg-white/5 text-slate-400 border-white/10 hover:text-slate-200"
                  }`}
                >
                  {GOAL_TYPE_LABELS[gt]}
                </button>
              ))}
            </div>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <label className="space-y-1">
              <span className="text-[11px] text-slate-400">Daily Calorie Target (kcal)</span>
              <input
                type="number"
                step="10"
                min="500"
                max="10000"
                value={targetKcal}
                onChange={(e) => setTargetKcal(e.target.value)}
                className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/70 border border-white/10 text-slate-100 tabular-nums"
                required
              />
            </label>
            <label className="space-y-1">
              <span className="text-[11px] text-slate-400">Protein Target (g)</span>
              <input
                type="number"
                step="1"
                min="0"
                max="500"
                value={targetProtein}
                onChange={(e) => setTargetProtein(e.target.value)}
                className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/70 border border-white/10 text-slate-100 tabular-nums"
                required
              />
            </label>
            <label className="space-y-1">
              <span className="text-[11px] text-slate-400">Carbs Target (g, optional)</span>
              <input
                type="number"
                step="1"
                min="0"
                max="1000"
                value={targetCarbs}
                onChange={(e) => setTargetCarbs(e.target.value)}
                placeholder="Auto"
                className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/70 border border-white/10 text-slate-100 tabular-nums"
              />
            </label>
            <label className="space-y-1">
              <span className="text-[11px] text-slate-400">Fat Target (g, optional)</span>
              <input
                type="number"
                step="1"
                min="0"
                max="400"
                value={targetFat}
                onChange={(e) => setTargetFat(e.target.value)}
                placeholder="Auto"
                className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/70 border border-white/10 text-slate-100 tabular-nums"
              />
            </label>
            <label className="space-y-1">
              <span className="text-[11px] text-slate-400">Target Rate (kg/week)</span>
              <input
                type="number"
                step="0.05"
                min="-2"
                max="2"
                value={rateKg}
                onChange={(e) => setRateKg(e.target.value)}
                className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/70 border border-white/10 text-slate-100 tabular-nums"
              />
            </label>
            <label className="space-y-1">
              <span className="text-[11px] text-slate-400">Target Body Fat % (optional)</span>
              <input
                type="number"
                step="0.1"
                min="3"
                max="60"
                value={targetBf}
                onChange={(e) => setTargetBf(e.target.value)}
                placeholder="e.g. 14.0"
                className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/70 border border-white/10 text-slate-100 tabular-nums"
              />
            </label>
            <label className="space-y-1">
              <span className="text-[11px] text-slate-400">Hydration Goal (ml)</span>
              <input
                type="number"
                step="100"
                min="500"
                max="10000"
                value={waterGoalMl}
                onChange={(e) => setWaterGoalMl(e.target.value)}
                className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/70 border border-white/10 text-slate-100 tabular-nums"
              />
            </label>
            <div className="space-y-1">
              <span className="text-[11px] text-slate-400 block">Workout Eat-Back</span>
              <div className="flex gap-1.5 pt-0.5">
                {[0, 50].map((pct) => (
                  <button
                    key={pct}
                    type="button"
                    onClick={() => setEatbackPct(pct)}
                    className={`flex-1 py-1.5 rounded-lg font-medium border cursor-pointer ${
                      eatbackPct === pct
                        ? "bg-sky-500/20 text-sky-300 border-sky-500/40"
                        : "bg-white/5 text-slate-400 border-white/10"
                    }`}
                  >
                    {pct === 0 ? "Fixed (0%)" : "+50% Burn"}
                  </button>
                ))}
              </div>
            </div>
          </div>

          {error && (
            <div className="text-rose-400 bg-rose-500/10 border border-rose-500/25 rounded-lg px-3 py-2">
              {error}
            </div>
          )}

          <div className="flex items-center justify-end gap-2 pt-2 border-t border-white/5">
            <button
              type="button"
              onClick={onClose}
              className="px-3 py-1.5 rounded-lg text-slate-400 hover:text-slate-200 hover:bg-white/5 cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={upsertGoals.isPending}
              className="px-4 py-1.5 rounded-lg font-semibold bg-sky-500 text-slate-950 hover:bg-sky-400 disabled:opacity-50 cursor-pointer"
            >
              {upsertGoals.isPending ? "Saving…" : "Save Goals"}
            </button>
          </div>
        </form>
      </div>
    </dialog>
  );
}
