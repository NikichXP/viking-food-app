import SearchIcon from '@mui/icons-material/Search'
import {
  Alert, Box, Card, CardContent, Chip, CircularProgress, InputAdornment, LinearProgress, Paper, Stack, TextField, ToggleButton, ToggleButtonGroup, Typography,
} from '@mui/material'
import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { API_BASE, api, type OrderedDish, type OrderedDishes } from './api'
import { FavoriteButton, times } from './favorites'

/** Every dish ever delivered with how many times; starred ones are offered in the menu without the AI. */
export default function FavoritesPage() {
  const query = useQuery({
    queryKey: ['dishes'],
    queryFn: () => api<OrderedDishes>('/dishes'),
    // the first visit reads the whole history in batches, one request after another
    refetchInterval: (q) => (q.state.data?.more && !q.state.error ? 100 : false),
  })
  const [only, setOnly] = useState(false)
  const [search, setSearch] = useState('')

  if (query.isLoading) return <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}><CircularProgress size={24} /><Typography>Собираю историю заказов…</Typography></Stack>
  if (!query.data) return <Alert severity="error">{query.error?.message}</Alert>
  const { dishes, daysLoaded, daysTotal, more } = query.data
  const favorites = dishes.filter((d) => d.favorite).length
  const needle = search.trim().toLowerCase()
  const visible = dishes.filter((d) => (!only || d.favorite) && (!needle || `${d.name} ${d.nameRu ?? ''}`.toLowerCase().includes(needle)))

  return (
    <Stack spacing={3}>
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'flex-end', justifyContent: 'space-between' }}>
        <Box sx={{ flex: '1 1 420px', minWidth: 0 }}>
          <Typography variant="h5" component="h1">Что ты заказывал</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ maxWidth: 620 }}>
            Отметь блюдо звездой. Когда оно появится в меню на будущий день, приложение предложит его само, а ИИ этот приём пищи пропустит.
          </Typography>
        </Box>
        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
          <ToggleButtonGroup exclusive size="small" color="primary" value={only} onChange={(_, v: boolean | null) => v !== null && setOnly(v)}>
            <ToggleButton value={false} sx={{ px: 2, textTransform: 'none' }}>Все · {dishes.length}</ToggleButton>
            <ToggleButton value={true} sx={{ px: 2, textTransform: 'none' }}>Любимые · {favorites}</ToggleButton>
          </ToggleButtonGroup>
          <TextField size="small" type="search" placeholder="Найти блюдо" value={search} onChange={(e) => setSearch(e.target.value)}
            slotProps={{ htmlInput: { 'aria-label': 'Найти блюдо' }, input: { startAdornment: <InputAdornment position="start"><SearchIcon /></InputAdornment> } }} />
        </Box>
      </Box>
      {query.error && <Alert severity="warning">{query.error.message}</Alert>}
      {more ? (
        <Paper variant="outlined" sx={{ p: 2 }}>
          <Typography gutterBottom>Собираю историю: {daysLoaded} из {daysTotal} дней</Typography>
          <LinearProgress variant="determinate" value={(daysLoaded / daysTotal) * 100} aria-label="Сбор истории" />
        </Paper>
      ) : daysLoaded < daysTotal && (
        <Alert severity="warning">Не удалось прочитать дней: {daysTotal - daysLoaded}. Попробую ещё раз при следующем открытии.</Alert>
      )}
      {visible.length ? (
        <Box sx={{ display: 'grid', gap: 2, gridTemplateColumns: { xs: 'repeat(2, minmax(0, 1fr))', sm: 'repeat(auto-fill, minmax(220px, 1fr))' } }}>
          {visible.map((d) => <OrderedDishCard key={d.name} dish={d} />)}
        </Box>
      ) : (
        <Typography color="text.secondary" sx={{ py: 6, textAlign: 'center' }}>
          {needle ? 'Ничего не нашлось' : only ? 'Пока нет любимых. Отметь звездой блюда, которые готов брать каждый раз.' : 'Доставок ещё не было'}
        </Typography>
      )}
    </Stack>
  )
}

function OrderedDishCard({ dish }: { dish: OrderedDish }) {
  const [imageFailed, setImageFailed] = useState(false)
  return (
    <Card variant="outlined" sx={{ display: 'flex', flexDirection: 'column' }}>
      <Box sx={{ position: 'relative', aspectRatio: '1 / 1', bgcolor: 'grey.100' }}>
        {imageFailed ? (
          <Box sx={{ height: '100%', display: 'grid', placeItems: 'center', fontSize: 48 }}>🍽️</Box>
        ) : (
          <Box component="img" src={dish.imageUrl ?? `${API_BASE}/api/images/${dish.imageKey}`} loading="lazy" alt="" onError={() => setImageFailed(true)}
            sx={{ position: 'absolute', inset: 0, width: '100%', height: '100%', objectFit: 'cover' }} />
        )}
        <FavoriteButton dishName={dish.name} favorite={dish.favorite}
          sx={{ position: 'absolute', top: 8, right: 8, width: 44, height: 44, bgcolor: 'background.paper', boxShadow: 2, '&:hover': { bgcolor: 'grey.100' } }} />
        {dish.total > 0 && <Chip label={times(dish.total)} sx={{ position: 'absolute', left: 8, bottom: 8, height: 28, bgcolor: '#1f211f', color: '#fff', fontWeight: 500 }} />}
      </Box>
      <CardContent sx={{ display: 'flex', flexDirection: 'column', flexGrow: 1, gap: 0.5, p: 1.5, '&:last-child': { pb: 1.5 } }}>
        <Typography variant="subtitle2" component="h2" sx={{ lineHeight: 1.3, overflowWrap: 'anywhere' }}>{dish.name}</Typography>
        {dish.nameRu && <Typography variant="caption" color="text.secondary">{dish.nameRu}</Typography>}
        <Typography variant="body2" sx={{ mt: 'auto', pt: 0.5 }}>
          {dish.total ? Object.entries(dish.meals).map(([meal, n]) => `${meal} ${n}`).join(' · ') : 'ещё не заказывал'}
        </Typography>
        {dish.lastDate && (
          <Typography variant="caption" color="text.secondary">
            последний раз {new Date(`${dish.lastDate}T12:00:00`).toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit' })}
          </Typography>
        )}
      </CardContent>
    </Card>
  )
}
