import AutoAwesomeIcon from '@mui/icons-material/AutoAwesome'
import ExpandLessIcon from '@mui/icons-material/ExpandLess'
import ExpandMoreIcon from '@mui/icons-material/ExpandMore'
import StarIcon from '@mui/icons-material/Star'
import { Alert, Box, Button, ButtonBase, Chip, CircularProgress, Collapse, IconButton, Paper, Stack, Tooltip, Typography } from '@mui/material'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { api, send, type DayView, type DeliveryRef, type Me, type Ranking, type SlotView } from './api'
import DishCard, { type SwapPreview } from './DishCard'

const today = () => new Date().toLocaleDateString('sv-SE')
const dayLabel = (iso: string) =>
  new Date(`${iso}T12:00:00`).toLocaleDateString('ru-RU', { weekday: 'short', day: '2-digit', month: '2-digit' })

export default function MenuPage({ me }: { me: Me }) {
  const deliveries = useQuery({ queryKey: ['deliveries'], queryFn: () => api<DeliveryRef[]>('/deliveries') })
  const [selected, setSelected] = useState<string | null>(null)
  const strip = useRef<HTMLDivElement>(null)
  // on a phone the day strip scrolls sideways: bring the open day to its middle (the strip only, not the page)
  useEffect(() => {
    const box = strip.current
    const chip = box?.querySelector<HTMLElement>('[data-current]')
    if (box && chip) box.scrollLeft = chip.offsetLeft - box.offsetLeft - (box.clientWidth - chip.offsetWidth) / 2
  }, [selected, deliveries.data])

  if (deliveries.isLoading) return <CircularProgress />
  if (deliveries.error) return <Alert severity="error">{deliveries.error.message}</Alert>
  const list = deliveries.data!
  const weekAgo = new Date(Date.now() - 7 * 86400_000).toLocaleDateString('sv-SE')
  const visible = list.filter((d) => d.date >= weekAgo)
  const current = selected ?? visible.find((d) => d.date > today())?.deliveryId ?? visible[0]?.deliveryId

  return (
    <Stack spacing={2}>
      <Box ref={strip} sx={{ display: 'flex', gap: 1, overflowX: 'auto', pb: 1 }}>
        {visible.map((d) => (
          <Chip key={d.deliveryId} label={dayLabel(d.date)} clickable
            data-current={d.deliveryId === current || undefined}
            color={d.deliveryId === current ? 'primary' : 'default'}
            variant={d.date < today() ? 'outlined' : 'filled'}
            onClick={() => setSelected(d.deliveryId)} />
        ))}
      </Box>
      {current ? <DayPanel key={current} deliveryId={current} me={me} /> : <Typography>Нет доставок</Typography>}
    </Stack>
  )
}

function DayPanel({ deliveryId, me }: { deliveryId: string; me: Me }) {
  const queryClient = useQueryClient()
  const dayKey = ['day', deliveryId]
  const day = useQuery({ queryKey: dayKey, queryFn: () => api<DayView>(`/deliveries/${deliveryId}`) })
  const ranking = useQuery({
    queryKey: ['ranking', deliveryId],
    queryFn: () => send<Ranking>(`/deliveries/${deliveryId}/ranking`, 'POST'),
    enabled: !!day.data && !day.data.ranking && day.data.slots.some((s) => s.changeable && !s.favoriteDishId),
    staleTime: Infinity,
  })
  const showRanking = (r: Ranking) => {
    queryClient.setQueryData(['ranking', deliveryId], r)
    queryClient.setQueryData<DayView>(dayKey, (d) => d && { ...d, ranking: r })
  }
  const rerank = useMutation({
    mutationFn: (force: boolean) => send<Ranking>(`/deliveries/${deliveryId}/ranking?force=${force}`, 'POST'),
    onSuccess: showRanking,
  })
  /** Meals with a favorite are skipped by the AI; this asks about one of them on demand. */
  const ask = useMutation({
    mutationFn: (slotId: string) => send<Ranking>(`/deliveries/${deliveryId}/ranking?ask=${encodeURIComponent(slotId)}`, 'POST'),
    onSuccess: (r, slotId) => {
      showRanking(r)
      setCollapsed(slotId, false)
    },
  })
  /** Per-slot collapse chosen by the user (a pick collapses, "all options" expands); otherwise a top-3 dish collapses. */
  const [collapsedBy, setCollapsedBy] = useState<Record<string, boolean>>({})
  const setCollapsed = (slotId: string, value: boolean) => setCollapsedBy((c) => ({ ...c, [slotId]: value }))
  const choose = useMutation({
    mutationFn: (v: { slotId: string; dishId: string }) => send<DayView>(`/deliveries/${deliveryId}/choose`, 'POST', v),
    onSuccess: (d, v) => {
      queryClient.setQueryData(dayKey, d)
      setCollapsed(v.slotId, true)
    },
  })
  const applyPicks = useMutation({
    mutationFn: async (picks: { slotId: string; dishId: string }[]) => {
      let last: DayView | undefined
      for (const p of picks) last = await send<DayView>(`/deliveries/${deliveryId}/choose`, 'POST', p)
      return last
    },
    onSuccess: (d) => d && queryClient.setQueryData(dayKey, d),
  })
  const rate = useMutation({
    mutationFn: (v: { dishName: string; value: number }) => send('/ratings', 'PUT', { ...v, date: day.data?.date }),
    onMutate: (v) =>
      queryClient.setQueryData<DayView>(dayKey, (d) => d && {
        ...d,
        slots: d.slots.map((s) => ({ ...s, options: s.options.map((o) => (o.dish.name === v.dishName ? { ...o, myRating: v.value } : o)) })),
      }),
  })

  if (day.isLoading) return <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}><CircularProgress size={24} /><Typography>Тяну меню с сайта кейтеринга…</Typography></Stack>
  if (day.error) return <Alert severity="error">{day.error.message}</Alert>
  const d = day.data!
  // the day carries a ranking rebuilt with the latest ratings, targets and favorites
  const r = d.ranking ?? ranking.data
  const unranked = r?.unranked ?? []
  const dish = (s: SlotView, id: string) => s.options.find((o) => o.dish.id === id)?.dish
  type Macros = { kcal: number; protein: number; fat: number; carbs: number }
  const add = (a: Macros, x?: Macros) => ({ kcal: a.kcal + (x?.kcal ?? 0), protein: a.protein + (x?.protein ?? 0), fat: a.fat + (x?.fat ?? 0), carbs: a.carbs + (x?.carbs ?? 0) })
  const totals = (pick: (s: SlotView) => string | undefined) =>
    d.slots.reduce((acc, s) => add(acc, dish(s, pick(s) ?? s.currentDishId)), { kcal: 0, protein: 0, fat: 0, carbs: 0 })
  const now = totals(() => undefined)
  const recommended = (s: SlotView) => s.favoriteDishId ?? r?.picks[s.slotId]
  const favoriteSlots = d.slots.filter((s) => s.changeable && s.favoriteDishId)
  const aiSlots = d.slots.filter((s) => s.changeable && !s.favoriteDishId)
  const best = r || favoriteSlots.length ? totals(recommended) : null
  const pendingPicks = d.slots.flatMap((s) => {
    const dishId = recommended(s)
    return s.changeable && dishId && dishId !== s.currentDishId && dish(s, dishId) ? [{ slotId: s.slotId, dishId }] : []
  })
  const target = me.prefs
  const fmt = (t: Macros) =>
    `${Math.round(t.kcal)} ккал${target.targetKcal ? ` / ${target.targetKcal}` : ''} · Б ${Math.round(t.protein)}${target.targetProtein ? ` / ${target.targetProtein}` : ''} · Ж ${Math.round(t.fat)} · У ${Math.round(t.carbs)}`
  const sign = (n: number) => (n > 0 ? `+${n}` : n < 0 ? `−${-n}` : '0')
  /** Hover text on «Выбрать»: the change against the slot's current dish and the day after the swap. */
  const swapPreview = (s: SlotView, x: Macros): SwapPreview | undefined => {
    const cur = dish(s, s.currentDishId)
    if (!cur) return undefined
    const dk = Math.round(x.kcal - cur.kcal), dp = Math.round(x.protein - cur.protein), df = Math.round(x.fat - cur.fat), dc = Math.round(x.carbs - cur.carbs)
    return {
      current: cur.name,
      diff: `${sign(dk)} ккал · Б ${sign(dp)} · Ж ${sign(df)} · У ${sign(dc)}`,
      day: `${Math.round(now.kcal) + dk} ккал · Б ${Math.round(now.protein) + dp} · Ж ${Math.round(now.fat) + df} · У ${Math.round(now.carbs) + dc}`,
    }
  }
  const canRate = d.date <= today()
  const busy = choose.isPending || applyPicks.isPending
  const thinking = ranking.isFetching || rerank.isPending || ask.isPending

  return (
    <Stack spacing={3}>
      <Paper sx={{ p: 2 }}>
        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'center', justifyContent: 'space-between' }}>
          <Box sx={{ flex: '999 1 480px', minWidth: 0 }}>
            <Typography variant="h6">{dayLabel(d.date)} {d.past && '· прошедший день, оцени блюда 👍/👎'}</Typography>
            <Typography variant="body2">Сейчас: {fmt(now)}</Typography>
            {best && <Typography variant="body2" sx={{ color: 'primary.dark', fontWeight: 500 }}>С рекомендациями: {fmt(best)}</Typography>}
            {favoriteSlots.length > 0 && (
              <Box sx={{ display: 'flex', flexWrap: 'wrap', columnGap: 2, my: 0.5 }}>
                <Typography variant="body2" sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                  <StarIcon sx={{ fontSize: 18, color: '#f2a900' }} /> Любимое: {favoriteSlots.map((s) => s.name).join(', ')}
                </Typography>
                <Typography variant="body2" sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                  <AutoAwesomeIcon sx={{ fontSize: 18, color: 'secondary.main' }} />
                  {aiSlots.length ? `Подбирает ИИ: ${aiSlots.map((s) => s.name).join(', ')}` : 'ИИ для этого дня не нужен'}
                </Typography>
              </Box>
            )}
          </Box>
          {d.slots.some((s) => s.changeable) && (
            <Stack spacing={1} sx={{ flex: '1 0 270px', maxWidth: { sm: 320 }, alignSelf: 'stretch', justifyContent: 'center', p: 1.5, borderRadius: 2, bgcolor: '#f6f7f6' }}>
              {(aiSlots.length > 0 || thinking) && (
                <Button variant="outlined" disabled={thinking} onClick={() => rerank.mutate(!unranked.length)}
                  startIcon={thinking ? <CircularProgress size={16} /> : undefined}>
                  {thinking ? 'ИИ думает…' : unranked.length ? 'Спросить ещё раз' : 'Пересчитать'}
                </Button>
              )}
              <Button variant="contained" disabled={!pendingPicks.length || busy} onClick={() => applyPicks.mutate(pendingPicks)}>
                Взять рекомендации{pendingPicks.length ? ` (${pendingPicks.length})` : ''}
              </Button>
              {r?.at && (
                <Stack direction="row" spacing={0.5} sx={{ alignItems: 'center', justifyContent: 'center' }}>
                  <Typography variant="caption" color="text.secondary">
                    Рекомендации от {new Date(r.at).toLocaleString('ru-RU', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })}
                  </Typography>
                  {r.model && (
                    <Tooltip title={`Модель: ${r.model}`} arrow>
                      <IconButton size="small" aria-label={`Модель: ${r.model}`} sx={{ p: 0.25 }}>
                        <AutoAwesomeIcon sx={{ fontSize: 16, color: 'secondary.main' }} />
                      </IconButton>
                    </Tooltip>
                  )}
                </Stack>
              )}
            </Stack>
          )}
        </Box>
        {(ranking.error || rerank.error || ask.error) && <Alert severity="warning" sx={{ mt: 1 }}>Ранжирование: {(ranking.error ?? rerank.error ?? ask.error)!.message}</Alert>}
        {unranked.length > 0 && !thinking && <Alert severity="warning" sx={{ mt: 1 }}>ИИ не ответил про: {unranked.join(', ')}</Alert>}
        {(choose.error || applyPicks.error) && <Alert severity="error" sx={{ mt: 1 }}>{(choose.error ?? applyPicks.error)!.message}</Alert>}
      </Paper>

      {d.slots.map((s) => {
        const options = [...s.options].sort((a, b) =>
          r ? (r.dishes[b.dish.id]?.score ?? 0) - (r.dishes[a.dish.id]?.score ?? 0)
            : Number(b.dish.id === s.currentDishId) - Number(a.dish.id === s.currentDishId))
        const chosen = options.find((o) => o.dish.id === s.currentDishId)
        const card = (o: (typeof options)[number], wide = false, secondary = false) => (
          <DishCard key={o.dish.id} view={o} score={r?.dishes[o.dish.id]} ingredientsRu={d.ingredientsRu} wide={wide}
            current={o.dish.id === s.currentDishId} aiPick={r?.picks[s.slotId] === o.dish.id}
            canChoose={s.changeable && !d.past} canRate={canRate} choosing={busy} swap={swapPreview(s, o.dish)} secondary={secondary}
            onChoose={() => choose.mutate({ slotId: s.slotId, dishId: o.dish.id })}
            onRate={(value) => rate.mutate({ dishName: o.dish.name, value })} />
        )
        const grid = (list: typeof options) => (
          <Box sx={{ display: 'grid', gap: 2, gridTemplateColumns: 'repeat(auto-fill, minmax(max(240px, calc((100% - 48px) / 4)), 1fr))' }}>
            {list.map((o) => card(o))}
          </Box>
        )
        if (s.favoriteDishId && s.changeable && !d.past) {
          const isPick = (o: (typeof options)[number]) => o.dish.id === s.favoriteDishId
          const favorites = options.filter((o) => o.favorite || isPick(o)).sort((a, b) => Number(isPick(b)) - Number(isPick(a)))
          const rest = options.filter((o) => !favorites.includes(o))
          const open = collapsedBy[s.slotId] === false
          return (
            <Box key={s.slotId} component="section" sx={{ bgcolor: '#f6f7f6', border: 1, borderColor: 'divider', borderRadius: '16px', px: { xs: 1, sm: 2 }, pb: 1 }}>
              <Box sx={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', minHeight: 56, px: { xs: 1, sm: 0 }, py: 1, columnGap: 1.5 }}>
                <Typography variant="h6" component="h2">{s.name}</Typography>
                <Typography variant="body2" color="text.secondary">
                  {s.favoriteDishId === s.currentDishId ? 'любимое уже в заказе'
                    : favorites.length > 1 ? `любимых в меню: ${favorites.length}, первым то, что заказывал чаще` : 'в меню есть любимое'}
                </Typography>
              </Box>
              <Box sx={{ display: 'grid', gap: 2, gridTemplateColumns: { xs: 'minmax(0, 1fr)', md: `repeat(${Math.min(favorites.length, 2)}, minmax(0, 1fr))` } }}>
                {favorites.map((o) => card(o, true, !isPick(o)))}
              </Box>
              {rest.length > 0 && (
                <>
                  <Box sx={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', columnGap: 2, py: 1 }}>
                    <Button onClick={() => setCollapsed(s.slotId, open)} aria-expanded={open} startIcon={open ? <ExpandLessIcon /> : <ExpandMoreIcon />} sx={{ textTransform: 'none' }}>
                      {open ? 'Скрыть остальные' : `Показать ещё ${rest.length}`}
                    </Button>
                    {!rest.some((o) => r?.dishes[o.dish.id]) && (
                      <Box sx={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', columnGap: 1 }}>
                        <Typography variant="body2" color="text.secondary">ИИ эти варианты не оценивал</Typography>
                        <Button disabled={thinking} onClick={() => ask.mutate(s.slotId)} startIcon={<AutoAwesomeIcon />} sx={{ textTransform: 'none' }}>Спросить ИИ</Button>
                      </Box>
                    )}
                  </Box>
                  <Collapse in={open} timeout={400} mountOnEnter>
                    <Box sx={{ pb: 1 }}>{grid(rest)}</Box>
                  </Collapse>
                </>
              )}
            </Box>
          )
        }
        const collapsible = !!chosen && options.length > 1
        const inTop3 = !!r && options.slice(0, 3).some((o) => o.dish.id === s.currentDishId)
        const collapsed = collapsible && (collapsedBy[s.slotId] ?? inTop3)
        const hint = collapsed
          ? `выбрано: ${r?.dishes[chosen!.dish.id]?.nameRu ?? chosen!.dish.name} · ещё ${options.length - 1}`
          : !s.changeable && !d.past ? 'менять нельзя' : options.length > 1 ? `${options.length} вариантов` : ''
        const header = (
          <>
            <Typography variant="h6" component="span">{s.name}</Typography>
            <Typography variant="body2" color="text.secondary" component="span" noWrap sx={{ flexGrow: 1, minWidth: 0 }}>{hint}</Typography>
            {collapsible && (collapsed ? <ExpandMoreIcon color="action" /> : <ExpandLessIcon color="action" />)}
          </>
        )
        // the whole header row toggles the section; the cards below don't
        return (
          <Box key={s.slotId} component="section" sx={{ bgcolor: '#f6f7f6', border: 1, borderColor: 'divider', borderRadius: '16px', overflow: 'hidden' }}>
            <Typography variant="h6" component="h2" sx={{ m: 0 }}>
              {collapsible ? (
                <ButtonBase onClick={() => setCollapsed(s.slotId, !collapsed)} aria-expanded={!collapsed}
                  sx={{ width: '100%', minHeight: 56, px: 2, py: 1, gap: 1.5, justifyContent: 'flex-start', textAlign: 'left' }}>
                  {header}
                </ButtonBase>
              ) : (
                <Box sx={{ display: 'flex', alignItems: 'center', minHeight: 56, px: 2, py: 1, gap: 1.5 }}>{header}</Box>
              )}
            </Typography>
            <Box sx={{ px: { xs: 1, sm: 2 }, pb: { xs: 1, sm: 2 } }}>
              {/* nothing to choose from (past days, locked slots): the same wide card as a chosen dish */}
              {options.length === 1 ? card(options[0], true) : <>
              <Collapse in={collapsed} timeout={400} unmountOnExit>
                {chosen && card(chosen, true)}
              </Collapse>
              <Collapse in={!collapsed} timeout={400}>
                {grid(options)}
              </Collapse>
              </>}
            </Box>
          </Box>
        )
      })}
    </Stack>
  )
}
