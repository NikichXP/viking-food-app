/** Empty = same origin (dev server proxies /api). */
export const API_BASE = import.meta.env.VITE_API_BASE_URL ?? ''

export class ApiError extends Error {
  readonly status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(`${API_BASE}/api${path}`, {
    ...init,
    credentials: 'include',
    headers: init.body ? { 'Content-Type': 'application/json', ...init.headers } : init.headers,
  })
  if (!response.ok) {
    const body = await response.json().catch(() => null)
    throw new ApiError(response.status, body?.message || body?.error || response.statusText)
  }
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

export const send = <T>(path: string, method: string, body?: unknown) =>
  api<T>(path, { method, body: body === undefined ? undefined : JSON.stringify(body) })

export interface Preferences {
  likes: string
  dislikes: string
  notes: string
  targetKcal: number | null
  targetProtein: number | null
  wizardDone: boolean
}

export interface Me {
  id: number
  name: string | null
  username: string | null
  photoUrl: string | null
  approved: boolean
  owner: boolean
  prefs: Preferences
  hasProviderAccount: boolean
  providerLogin: string | null
  orderIds: string[]
  providerPasswordSaved: boolean
}

export interface AuthConfig {
  tgbotUrl: string
  clientId: string
  devLogin: boolean
}

export interface OrderSummary {
  id: string
  title: string
  dateFrom: string
  dateTo: string
}

export interface DeliveryRef {
  orderId: string
  deliveryId: string
  date: string
}

export interface Dish {
  id: string
  name: string
  kcal: number
  protein: number
  fat: number
  carbs: number
  weightG: number | null
  ingredients: string[]
  allergens: string[]
  variant: string | null
  communityScore: number | null
  imageUrl: string | null
}

export interface DishView {
  dish: Dish
  imageKey: string
  /** Rating for this menu day. */
  myRating: number
  /** Ratings of the same dish on other days, oldest first. */
  history: { value: number; date: string }[]
  favorite: boolean
  nameRu: string | null
  /** Meal name -> how many times the dish was delivered there. */
  eaten: Record<string, number>
}

export interface SlotView {
  slotId: string
  name: string
  changeable: boolean
  currentDishId: string
  options: DishView[]
  /** The favorite to take in this meal; the AI skips such meals. */
  favoriteDishId: string | null
}

export interface OrderedDish {
  name: string
  nameRu: string | null
  imageKey: string
  imageUrl: string | null
  total: number
  meals: Record<string, number>
  lastDate: string | null
  favorite: boolean
}

export interface OrderedDishes {
  dishes: OrderedDish[]
  daysLoaded: number
  daysTotal: number
  /** Some past days are not read yet: ask again. */
  more: boolean
}

/** A delivered meal the caterer has no rating for yet. */
export interface UnratedMeal {
  mealId: number
  date: string
  slotName: string
  name: string
  imageKey: string
  imageUrl: string | null
}

export interface ScorePart {
  score: number
  weightPercent: number
}

/** How much each part counts in the dish score, percent; always adds up to 100. */
export interface ScoreWeights {
  ai: number
  history: number
  nutrition: number
}

export interface DishScore {
  score: number
  reason: string
  nameRu: string | null
  liked?: string[]
  disliked?: string[]
  /** What the score is made of; nutrition is null when no targets are set. */
  parts: { ai: ScorePart; history: ScorePart; nutrition: ScorePart | null } | null
}

export interface Ranking {
  dishes: Record<string, DishScore>
  picks: Record<string, string>
  /** Meals the AI failed to answer about in this request. */
  unranked: string[]
  model: string | null
  at: string | null
}

export interface DayView {
  date: string
  orderId: string
  deliveryId: string
  past: boolean
  slots: SlotView[]
  ranking: Ranking | null
  /** Caterer ingredient name -> Russian. */
  ingredientsRu: Record<string, string>
}

export interface ModelOption {
  id: string
  note: string | null
  isDefault: boolean
}

export interface ModelChoice {
  options: ModelOption[]
  selected: string
}

export interface ModelsView {
  image: ModelChoice
  ranking: ModelChoice
}
