import {
  Check,
  Layers,
  Pencil,
  Plus,
  Search,
  Star,
  Trash2,
  UtensilsCrossed,
  X,
} from "lucide-react";
import { useMemo, useState } from "react";
import {
  useCreateFoodItem,
  useCreateMealCombo,
  useCreateMealEntry,
  useDeleteFoodItem,
  useDeleteMealCombo,
  useDietCombos,
  useDietFoods,
  useUpdateFoodItem,
  useUpdateMealCombo,
} from "../../api/client";
import type {
  FoodItemDto,
  FoodSource,
  MealComboDto,
  MealComboItemInput,
  MealType,
} from "../../api/types";
import { FOOD_SOURCE_LABELS, MEAL_TYPE_LABELS } from "../../utils/dietCharts";

type SourceFilter = "all" | "favorites" | FoodSource;

const SOURCE_FILTERS: Array<{ id: SourceFilter; label: string }> = [
  { id: "all", label: "All" },
  { id: "favorites", label: "★ Favorites" },
  { id: "open_food_facts", label: "Barcode" },
  { id: "ocr", label: "Label OCR" },
  { id: "vision_ai", label: "Vision AI" },
  { id: "manual", label: "Manual" },
];

interface FoodLibrarySectionProps {
  activeDate: string;
}

export function FoodLibrarySection({ activeDate }: FoodLibrarySectionProps) {
  const [tab, setTab] = useState<"foods" | "combos">("foods");
  const [search, setSearch] = useState("");
  const [sourceFilter, setSourceFilter] = useState<SourceFilter>("all");
  const [logMealType, setLogMealType] = useState<MealType>("lunch");

  // Food CRUD state
  const [addingFood, setAddingFood] = useState(false);
  const [newName, setNewName] = useState("");
  const [newBrand, setNewBrand] = useState("");
  const [newServing, setNewServing] = useState("1 serving");
  const [newKcal, setNewKcal] = useState("");
  const [newProtein, setNewProtein] = useState("");
  const [newCarbs, setNewCarbs] = useState("");
  const [newFat, setNewFat] = useState("");

  const [editingFoodId, setEditingFoodId] = useState<number | null>(null);
  const [editName, setEditName] = useState("");
  const [editServing, setEditServing] = useState("");
  const [editKcal, setEditKcal] = useState("");
  const [editProtein, setEditProtein] = useState("");
  const [editCarbs, setEditCarbs] = useState("");
  const [editFat, setEditFat] = useState("");

  // Combo CRUD state
  const [comboFormOpen, setComboFormOpen] = useState(false);
  const [editingComboId, setEditingComboId] = useState<number | null>(null);
  const [comboName, setComboName] = useState("");
  const [comboMealType, setComboMealType] = useState<MealType>("breakfast");
  const [comboItems, setComboItems] = useState<MealComboItemInput[]>([]);
  const [comboAddFoodId, setComboAddFoodId] = useState<string>("");

  const foodsQuery = useDietFoods(search, sourceFilter === "favorites");
  const combosQuery = useDietCombos();
  const createFood = useCreateFoodItem();
  const updateFood = useUpdateFoodItem();
  const deleteFood = useDeleteFoodItem();
  const createCombo = useCreateMealCombo();
  const updateCombo = useUpdateMealCombo();
  const deleteCombo = useDeleteMealCombo();
  const createMealEntry = useCreateMealEntry();

  const allFoods = foodsQuery.data ?? [];
  const filteredFoods = useMemo(() => {
    if (sourceFilter === "all" || sourceFilter === "favorites") return allFoods;
    return allFoods.filter((f) => f.source === sourceFilter);
  }, [allFoods, sourceFilter]);

  const foodById = useMemo(() => {
    const map = new Map<number, FoodItemDto>();
    for (const f of allFoods) map.set(f.food_id, f);
    return map;
  }, [allFoods]);

  const handleCreateFood = (e: React.FormEvent) => {
    e.preventDefault();
    const kcal = Number(newKcal);
    if (!newName.trim() || !Number.isFinite(kcal) || kcal < 0) return;
    createFood.mutate(
      {
        name: newName.trim(),
        brand: newBrand.trim(),
        serving_size_label: newServing.trim() || "1 serving",
        kcal,
        protein_g: newProtein.trim() ? Number(newProtein) : null,
        carbs_g: newCarbs.trim() ? Number(newCarbs) : null,
        fat_g: newFat.trim() ? Number(newFat) : null,
        source: "manual",
      },
      {
        onSuccess: () => {
          setAddingFood(false);
          setNewName("");
          setNewBrand("");
          setNewServing("1 serving");
          setNewKcal("");
          setNewProtein("");
          setNewCarbs("");
          setNewFat("");
        },
      },
    );
  };

  const startEditFood = (f: FoodItemDto) => {
    setEditingFoodId(f.food_id);
    setEditName(f.name);
    setEditServing(f.serving_size_label);
    setEditKcal(String(Math.round(f.kcal)));
    setEditProtein(f.protein_g !== null ? String(f.protein_g) : "");
    setEditCarbs(f.carbs_g !== null ? String(f.carbs_g) : "");
    setEditFat(f.fat_g !== null ? String(f.fat_g) : "");
  };

  const saveEditFood = (foodId: number) => {
    const kcal = Number(editKcal);
    if (!editName.trim() || !Number.isFinite(kcal) || kcal < 0) return;
    updateFood.mutate(
      {
        foodId,
        payload: {
          name: editName.trim(),
          serving_size_label: editServing.trim() || "1 serving",
          kcal,
          protein_g: editProtein.trim() ? Number(editProtein) : null,
          carbs_g: editCarbs.trim() ? Number(editCarbs) : null,
          fat_g: editFat.trim() ? Number(editFat) : null,
        },
      },
      { onSuccess: () => setEditingFoodId(null) },
    );
  };

  const logFoodToday = (f: FoodItemDto) => {
    createMealEntry.mutate({
      local_date: activeDate,
      meal_type: logMealType,
      food_item_id: f.food_id,
      name: f.name,
      quantity_mult: 1,
      serving_label: f.serving_size_label,
      kcal: f.kcal,
      protein_g: f.protein_g,
      carbs_g: f.carbs_g,
      fat_g: f.fat_g,
      fiber_g: f.fiber_g,
      sugar_g: f.sugar_g,
      sodium_mg: f.sodium_mg,
      alcohol_kcal: f.alcohol_kcal,
      source: f.source,
    });
  };

  const openNewCombo = () => {
    setEditingComboId(null);
    setComboName("");
    setComboMealType("breakfast");
    setComboItems([]);
    setComboAddFoodId(allFoods[0] ? String(allFoods[0].food_id) : "");
    setComboFormOpen(true);
  };

  const openEditCombo = (c: MealComboDto) => {
    setEditingComboId(c.combo_id);
    setComboName(c.name);
    setComboMealType(c.default_meal_type ?? "breakfast");
    setComboItems(
      c.items.map((it, idx) => ({
        food_item_id: it.food_item_id,
        quantity_mult: it.quantity_mult,
        sort_order: idx,
      })),
    );
    setComboAddFoodId(allFoods[0] ? String(allFoods[0].food_id) : "");
    setComboFormOpen(true);
  };

  const addComboItem = () => {
    const id = Number(comboAddFoodId);
    if (!Number.isFinite(id) || id <= 0) return;
    setComboItems((prev) => [
      ...prev,
      { food_item_id: id, quantity_mult: 1, sort_order: prev.length },
    ]);
  };

  const saveCombo = (e: React.FormEvent) => {
    e.preventDefault();
    if (!comboName.trim() || comboItems.length === 0) return;
    if (editingComboId !== null) {
      updateCombo.mutate(
        {
          comboId: editingComboId,
          payload: {
            name: comboName.trim(),
            default_meal_type: comboMealType,
            items: comboItems.map((it, idx) => ({ ...it, sort_order: idx })),
          },
        },
        { onSuccess: () => setComboFormOpen(false) },
      );
    } else {
      createCombo.mutate(
        {
          name: comboName.trim(),
          default_meal_type: comboMealType,
          items: comboItems.map((it, idx) => ({ ...it, sort_order: idx })),
        },
        { onSuccess: () => setComboFormOpen(false) },
      );
    }
  };

  const logComboToday = (c: MealComboDto) => {
    const slot = c.default_meal_type ?? logMealType;
    for (const item of c.items) {
      const food = foodById.get(item.food_item_id);
      const mult = item.quantity_mult;
      createMealEntry.mutate({
        local_date: activeDate,
        meal_type: slot,
        food_item_id: item.food_item_id,
        name: item.food_name || food?.name || c.name,
        quantity_mult: mult,
        serving_label: food?.serving_size_label ?? "1 serving",
        kcal: (item.food_kcal || food?.kcal || 0) * mult,
        protein_g:
          item.food_protein_g !== null
            ? item.food_protein_g * mult
            : food?.protein_g !== null && food?.protein_g !== undefined
              ? food.protein_g * mult
              : null,
        carbs_g:
          item.food_carbs_g !== null
            ? item.food_carbs_g * mult
            : food?.carbs_g !== null && food?.carbs_g !== undefined
              ? food.carbs_g * mult
              : null,
        fat_g:
          item.food_fat_g !== null
            ? item.food_fat_g * mult
            : food?.fat_g !== null && food?.fat_g !== undefined
              ? food.fat_g * mult
              : null,
        source: food?.source ?? "manual",
      });
    }
  };

  return (
    <section className="viz-card p-5 space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <div className="flex items-center p-0.5 rounded-lg viz-pill">
            <button
              type="button"
              onClick={() => setTab("foods")}
              className={`px-3 py-1 rounded-md text-xs font-semibold flex items-center gap-1.5 cursor-pointer ${
                tab === "foods"
                  ? "bg-sky-500 text-slate-950"
                  : "text-slate-400 hover:text-slate-200"
              }`}
            >
              <UtensilsCrossed className="w-3.5 h-3.5" />
              Food Library ({allFoods.length})
            </button>
            <button
              type="button"
              onClick={() => setTab("combos")}
              className={`px-3 py-1 rounded-md text-xs font-semibold flex items-center gap-1.5 cursor-pointer ${
                tab === "combos"
                  ? "bg-sky-500 text-slate-950"
                  : "text-slate-400 hover:text-slate-200"
              }`}
            >
              <Layers className="w-3.5 h-3.5" />
              Saved Combos ({combosQuery.data?.length ?? 0})
            </button>
          </div>
        </div>

        <div className="flex items-center gap-2 text-xs">
          <label className="flex items-center gap-1.5 text-slate-400">
            <span>Quick-log to:</span>
            <select
              value={logMealType}
              onChange={(e) => setLogMealType(e.target.value as MealType)}
              className="px-2 py-1 rounded-lg bg-slate-900/70 border border-white/10 text-slate-200 text-xs"
            >
              {(Object.keys(MEAL_TYPE_LABELS) as MealType[]).map((mt) => (
                <option key={mt} value={mt}>
                  {MEAL_TYPE_LABELS[mt]}
                </option>
              ))}
            </select>
          </label>
          {tab === "foods" ? (
            <button
              type="button"
              onClick={() => setAddingFood((v) => !v)}
              className="px-2.5 py-1.5 rounded-lg bg-sky-500/20 text-sky-300 border border-sky-500/30 hover:bg-sky-500/30 font-medium flex items-center gap-1 cursor-pointer"
            >
              <Plus className="w-3.5 h-3.5" /> New Food
            </button>
          ) : (
            <button
              type="button"
              onClick={openNewCombo}
              disabled={allFoods.length === 0}
              className="px-2.5 py-1.5 rounded-lg bg-sky-500/20 text-sky-300 border border-sky-500/30 hover:bg-sky-500/30 font-medium flex items-center gap-1 disabled:opacity-40 cursor-pointer"
            >
              <Plus className="w-3.5 h-3.5" /> New Combo
            </button>
          )}
        </div>
      </div>

      {tab === "foods" ? (
        <div className="space-y-3">
          {/* Search + Source Filter Pills */}
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="relative flex-1 min-w-[200px] max-w-xs">
              <Search className="w-3.5 h-3.5 text-slate-400 absolute left-2.5 top-1/2 -translate-y-1/2" />
              <input
                type="search"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                placeholder="Search foods or barcodes…"
                className="w-full pl-8 pr-3 py-1.5 rounded-lg bg-slate-900/70 border border-white/10 text-xs text-slate-100"
              />
            </div>

            <div className="flex flex-wrap items-center gap-1">
              {SOURCE_FILTERS.map((sf) => (
                <button
                  key={sf.id}
                  type="button"
                  onClick={() => setSourceFilter(sf.id)}
                  className={`px-2.5 py-1 rounded-lg text-[11px] font-medium border cursor-pointer ${
                    sourceFilter === sf.id
                      ? "bg-sky-500/20 text-sky-300 border-sky-500/30"
                      : "bg-white/5 text-slate-400 border-white/10 hover:text-slate-200"
                  }`}
                >
                  {sf.label}
                </button>
              ))}
            </div>
          </div>

          {/* Inline New Food Form */}
          {addingFood && (
            <form
              onSubmit={handleCreateFood}
              className="p-3 rounded-xl bg-white/[0.03] border border-sky-500/25 grid grid-cols-2 sm:grid-cols-7 gap-2 text-xs items-end"
            >
              <label className="col-span-2 sm:col-span-2 space-y-1">
                <span className="text-[11px] text-slate-400">Food Name</span>
                <input
                  type="text"
                  required
                  value={newName}
                  onChange={(e) => setNewName(e.target.value)}
                  placeholder="e.g. Chicken Breast"
                  className="w-full px-2 py-1 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100"
                />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">Serving</span>
                <input
                  type="text"
                  value={newServing}
                  onChange={(e) => setNewServing(e.target.value)}
                  className="w-full px-2 py-1 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100"
                />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">kcal</span>
                <input
                  type="number"
                  required
                  min="0"
                  step="1"
                  value={newKcal}
                  onChange={(e) => setNewKcal(e.target.value)}
                  className="w-full px-2 py-1 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100 tabular-nums"
                />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">P (g)</span>
                <input
                  type="number"
                  min="0"
                  step="0.5"
                  value={newProtein}
                  onChange={(e) => setNewProtein(e.target.value)}
                  className="w-full px-2 py-1 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100 tabular-nums"
                />
              </label>
              <label className="space-y-1">
                <span className="text-[11px] text-slate-400">C / F (g)</span>
                <div className="flex gap-1">
                  <input
                    type="number"
                    min="0"
                    step="0.5"
                    placeholder="C"
                    value={newCarbs}
                    onChange={(e) => setNewCarbs(e.target.value)}
                    className="w-1/2 px-1.5 py-1 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100 tabular-nums"
                  />
                  <input
                    type="number"
                    min="0"
                    step="0.5"
                    placeholder="F"
                    value={newFat}
                    onChange={(e) => setNewFat(e.target.value)}
                    className="w-1/2 px-1.5 py-1 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100 tabular-nums"
                  />
                </div>
              </label>
              <div className="flex gap-1">
                <button
                  type="submit"
                  className="flex-1 py-1.5 rounded-lg bg-sky-500 text-slate-950 font-semibold cursor-pointer"
                >
                  Save
                </button>
                <button
                  type="button"
                  onClick={() => setAddingFood(false)}
                  className="px-2 py-1.5 rounded-lg bg-white/5 text-slate-400 cursor-pointer"
                >
                  <X className="w-3.5 h-3.5" />
                </button>
              </div>
            </form>
          )}

          {/* Foods Table */}
          {filteredFoods.length === 0 ? (
            <div className="text-xs text-slate-400 py-6 text-center">
              No food items match this filter yet.
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-xs">
                <thead>
                  <tr className="text-left text-[11px] text-slate-400 border-b border-white/10">
                    <th className="py-2 pr-2 w-8">★</th>
                    <th className="py-2 pr-3">Item</th>
                    <th className="py-2 pr-3">Source</th>
                    <th className="py-2 pr-3 text-right">Calories</th>
                    <th className="py-2 pr-3 text-right">Protein</th>
                    <th className="py-2 pr-3 text-right">Carbs</th>
                    <th className="py-2 pr-3 text-right">Fat</th>
                    <th className="py-2 text-right">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-white/5 tabular-nums">
                  {filteredFoods.map((f) => {
                    const isEditing = editingFoodId === f.food_id;
                    return (
                      <tr key={f.food_id} className="hover:bg-white/[0.02]">
                        <td className="py-2 pr-2">
                          <button
                            type="button"
                            onClick={() =>
                              updateFood.mutate({
                                foodId: f.food_id,
                                payload: { is_favorite: !f.is_favorite },
                              })
                            }
                            aria-label={`Toggle favorite ${f.name}`}
                            className="p-1 rounded hover:bg-white/5 cursor-pointer"
                          >
                            <Star
                              className={`w-3.5 h-3.5 ${
                                f.is_favorite ? "fill-amber-400 text-amber-400" : "text-slate-500"
                              }`}
                            />
                          </button>
                        </td>
                        <td className="py-2 pr-3">
                          {isEditing ? (
                            <div className="flex gap-1.5">
                              <input
                                type="text"
                                value={editName}
                                onChange={(e) => setEditName(e.target.value)}
                                className="px-2 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-40"
                              />
                              <input
                                type="text"
                                value={editServing}
                                onChange={(e) => setEditServing(e.target.value)}
                                className="px-2 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-24"
                              />
                            </div>
                          ) : (
                            <div>
                              <span className="font-medium text-slate-200">{f.name}</span>
                              <span className="text-slate-400 ml-1.5">
                                ({f.serving_size_label})
                              </span>
                              {f.barcode && (
                                <span className="ml-1.5 text-[10px] text-slate-500 font-mono">
                                  #{f.barcode}
                                </span>
                              )}
                            </div>
                          )}
                        </td>
                        <td className="py-2 pr-3">
                          <span className="px-1.5 py-0.5 rounded bg-white/5 text-[10px] text-slate-300 border border-white/10">
                            {FOOD_SOURCE_LABELS[f.source] ?? f.source}
                          </span>
                        </td>
                        <td className="py-2 pr-3 text-right">
                          {isEditing ? (
                            <input
                              type="number"
                              value={editKcal}
                              onChange={(e) => setEditKcal(e.target.value)}
                              className="px-1.5 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-16 text-right"
                            />
                          ) : (
                            `${Math.round(f.kcal)} kcal`
                          )}
                        </td>
                        <td className="py-2 pr-3 text-right text-emerald-300">
                          {isEditing ? (
                            <input
                              type="number"
                              value={editProtein}
                              onChange={(e) => setEditProtein(e.target.value)}
                              className="px-1.5 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-14 text-right"
                            />
                          ) : f.protein_g !== null ? (
                            `${f.protein_g.toFixed(1)} g`
                          ) : (
                            "—"
                          )}
                        </td>
                        <td className="py-2 pr-3 text-right text-sky-300">
                          {isEditing ? (
                            <input
                              type="number"
                              value={editCarbs}
                              onChange={(e) => setEditCarbs(e.target.value)}
                              className="px-1.5 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-14 text-right"
                            />
                          ) : f.carbs_g !== null ? (
                            `${f.carbs_g.toFixed(1)} g`
                          ) : (
                            "—"
                          )}
                        </td>
                        <td className="py-2 pr-3 text-right text-amber-300">
                          {isEditing ? (
                            <input
                              type="number"
                              value={editFat}
                              onChange={(e) => setEditFat(e.target.value)}
                              className="px-1.5 py-1 rounded bg-slate-900 border border-white/15 text-slate-100 w-14 text-right"
                            />
                          ) : f.fat_g !== null ? (
                            `${f.fat_g.toFixed(1)} g`
                          ) : (
                            "—"
                          )}
                        </td>
                        <td className="py-2 text-right">
                          <div className="inline-flex items-center gap-1">
                            {isEditing ? (
                              <>
                                <button
                                  type="button"
                                  onClick={() => saveEditFood(f.food_id)}
                                  aria-label="Save food edit"
                                  className="p-1 rounded bg-emerald-500/20 text-emerald-300 cursor-pointer"
                                >
                                  <Check className="w-3.5 h-3.5" />
                                </button>
                                <button
                                  type="button"
                                  onClick={() => setEditingFoodId(null)}
                                  aria-label="Cancel food edit"
                                  className="p-1 rounded bg-white/5 text-slate-400 cursor-pointer"
                                >
                                  <X className="w-3.5 h-3.5" />
                                </button>
                              </>
                            ) : (
                              <>
                                <button
                                  type="button"
                                  onClick={() => logFoodToday(f)}
                                  className="px-2 py-0.5 rounded bg-sky-500/15 text-sky-300 hover:bg-sky-500/25 border border-sky-500/25 text-[11px] font-medium cursor-pointer"
                                >
                                  + Log
                                </button>
                                <button
                                  type="button"
                                  onClick={() => startEditFood(f)}
                                  aria-label={`Edit ${f.name}`}
                                  className="p-1 rounded text-slate-400 hover:text-slate-200 hover:bg-white/5 cursor-pointer"
                                >
                                  <Pencil className="w-3.5 h-3.5" />
                                </button>
                                <button
                                  type="button"
                                  onClick={() => deleteFood.mutate(f.food_id)}
                                  aria-label={`Delete ${f.name}`}
                                  className="p-1 rounded text-slate-400 hover:text-rose-400 hover:bg-white/5 cursor-pointer"
                                >
                                  <Trash2 className="w-3.5 h-3.5" />
                                </button>
                              </>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </div>
      ) : (
        <div className="space-y-3">
          {comboFormOpen && (
            <form
              onSubmit={saveCombo}
              className="p-4 rounded-xl bg-white/[0.03] border border-sky-500/25 space-y-3 text-xs"
            >
              <div className="flex flex-wrap gap-3">
                <label className="flex-1 min-w-[200px] space-y-1">
                  <span className="text-[11px] text-slate-400">Combo Name</span>
                  <input
                    type="text"
                    required
                    value={comboName}
                    onChange={(e) => setComboName(e.target.value)}
                    placeholder="e.g. Morning Protein Oatmeal"
                    className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100"
                  />
                </label>
                <label className="w-44 space-y-1">
                  <span className="text-[11px] text-slate-400">Default Meal Slot</span>
                  <select
                    value={comboMealType}
                    onChange={(e) => setComboMealType(e.target.value as MealType)}
                    className="w-full px-2.5 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100"
                  >
                    {(Object.keys(MEAL_TYPE_LABELS) as MealType[]).map((mt) => (
                      <option key={mt} value={mt}>
                        {MEAL_TYPE_LABELS[mt]}
                      </option>
                    ))}
                  </select>
                </label>
              </div>

              <div className="flex items-center gap-2">
                <select
                  value={comboAddFoodId}
                  onChange={(e) => setComboAddFoodId(e.target.value)}
                  className="flex-1 px-2.5 py-1.5 rounded-lg bg-slate-900/80 border border-white/10 text-slate-100"
                >
                  {allFoods.map((f) => (
                    <option key={f.food_id} value={f.food_id}>
                      {f.name} ({Math.round(f.kcal)} kcal)
                    </option>
                  ))}
                </select>
                <button
                  type="button"
                  onClick={addComboItem}
                  className="px-3 py-1.5 rounded-lg bg-white/10 text-slate-200 hover:bg-white/15 cursor-pointer"
                >
                  + Add Item
                </button>
              </div>

              {comboItems.length > 0 && (
                <div className="space-y-1.5">
                  {comboItems.map((it, idx) => {
                    const food = foodById.get(it.food_item_id);
                    return (
                      <div
                        key={`${it.food_item_id}-${idx}`}
                        className="flex items-center justify-between px-2.5 py-1.5 rounded-lg bg-slate-900/50 border border-white/5"
                      >
                        <span className="text-slate-200">
                          {food?.name ?? `Food #${it.food_item_id}`}
                        </span>
                        <div className="flex items-center gap-2">
                          <input
                            type="number"
                            min="0.25"
                            step="0.25"
                            value={it.quantity_mult}
                            onChange={(e) => {
                              const val = Number(e.target.value);
                              if (!Number.isFinite(val) || val <= 0) return;
                              setComboItems((prev) =>
                                prev.map((row, rIdx) =>
                                  rIdx === idx ? { ...row, quantity_mult: val } : row,
                                ),
                              );
                            }}
                            className="w-16 px-1.5 py-0.5 rounded bg-slate-900 border border-white/10 text-right tabular-nums"
                          />
                          <span className="text-slate-400">×</span>
                          <button
                            type="button"
                            onClick={() =>
                              setComboItems((prev) => prev.filter((_, rIdx) => rIdx !== idx))
                            }
                            className="text-slate-400 hover:text-rose-400 cursor-pointer"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}

              <div className="flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setComboFormOpen(false)}
                  className="px-3 py-1.5 rounded-lg text-slate-400 hover:text-slate-200 cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={!comboName.trim() || comboItems.length === 0}
                  className="px-4 py-1.5 rounded-lg bg-sky-500 text-slate-950 font-semibold disabled:opacity-40 cursor-pointer"
                >
                  {editingComboId !== null ? "Update Combo" : "Create Combo"}
                </button>
              </div>
            </form>
          )}

          {(combosQuery.data ?? []).length === 0 ? (
            <div className="text-xs text-slate-400 py-6 text-center">
              No saved combos yet. Combine frequent foods into a 1-tap meal template.
            </div>
          ) : (
            <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
              {(combosQuery.data ?? []).map((c) => (
                <div
                  key={c.combo_id}
                  className="p-3.5 rounded-xl bg-white/[0.03] border border-white/10 flex flex-col justify-between gap-2.5 text-xs"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <div className="font-semibold text-slate-100">{c.name}</div>
                      <div className="text-[11px] text-slate-400 tabular-nums">
                        {Math.round(c.total_kcal)} kcal · P {Math.round(c.total_protein_g)}g
                        {c.default_meal_type ? ` · ${MEAL_TYPE_LABELS[c.default_meal_type]}` : ""}
                      </div>
                    </div>
                    <div className="flex items-center gap-1">
                      <button
                        type="button"
                        onClick={() => logComboToday(c)}
                        className="px-2 py-1 rounded-lg bg-sky-500/20 text-sky-300 border border-sky-500/30 font-medium cursor-pointer"
                      >
                        + Log Combo
                      </button>
                      <button
                        type="button"
                        onClick={() => openEditCombo(c)}
                        aria-label={`Edit combo ${c.name}`}
                        className="p-1 rounded text-slate-400 hover:text-slate-200 cursor-pointer"
                      >
                        <Pencil className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={() => deleteCombo.mutate(c.combo_id)}
                        aria-label={`Delete combo ${c.name}`}
                        className="p-1 rounded text-slate-400 hover:text-rose-400 cursor-pointer"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  </div>

                  <div className="text-[11px] text-slate-400 space-y-0.5">
                    {c.items.map((it) => (
                      <div key={it.combo_item_id} className="flex justify-between tabular-nums">
                        <span>
                          • {it.food_name} ({it.quantity_mult}×)
                        </span>
                        <span>{Math.round(it.food_kcal * it.quantity_mult)} kcal</span>
                      </div>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </section>
  );
}
