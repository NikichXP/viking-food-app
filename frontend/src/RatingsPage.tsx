import ThumbDownIcon from '@mui/icons-material/ThumbDown'
import ThumbUpIcon from '@mui/icons-material/ThumbUp'
import { Alert, Box, Button, Card, CardContent, CircularProgress, Stack, Typography } from '@mui/material'
import { useMutation, useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { API_BASE, api, send, type UnratedMeal } from './api'

const POINTS_PER_RATING = 10
const POINTS_PER_ZLOTY = 100

/** Delivered meals not rated at the caterer; a rated card stays until the next visit, so a misclick can be corrected. */
export default function RatingsPage() {
  const query = useQuery({ queryKey: ['unrated'], queryFn: () => api<UnratedMeal[]>('/unrated'), gcTime: 0 })
  const [rated, setRated] = useState<Record<number, number>>({})

  if (query.isLoading) return <Stack direction="row" spacing={2} sx={{ alignItems: 'center' }}><CircularProgress size={24} /><Typography>Ищу блюда без оценки…</Typography></Stack>
  if (!query.data) return <Alert severity="error">{query.error?.message}</Alert>
  const left = query.data.filter((m) => !(m.mealId in rated)).length
  const points = left * POINTS_PER_RATING

  return (
    <Stack spacing={3}>
      <Box>
        <Typography variant="h5" component="h1">Оценки</Typography>
        <Typography variant="body2" color="text.secondary" role="status">
          {left
            ? `Без оценки: ${left}. За них можно получить ${points} баллов (${(points / POINTS_PER_ZLOTY).toLocaleString('ru-RU', { minimumFractionDigits: 2 })} zł).`
            : 'Всё оценено. Новые блюда появятся после следующей доставки.'}
        </Typography>
      </Box>
      <Box sx={{ display: 'grid', gap: 2, gridTemplateColumns: { xs: 'repeat(2, minmax(0, 1fr))', sm: 'repeat(auto-fill, minmax(220px, 1fr))' } }}>
        {query.data.map((m) => (
          <UnratedCard key={m.mealId} meal={m} value={rated[m.mealId]} onRated={(value) => setRated((r) => ({ ...r, [m.mealId]: value }))} />
        ))}
      </Box>
    </Stack>
  )
}

function UnratedCard({ meal, value, onRated }: { meal: UnratedMeal; value?: number; onRated: (value: number) => void }) {
  const [imageFailed, setImageFailed] = useState(false)
  const rate = useMutation({
    mutationFn: (v: number) => send('/ratings', 'PUT', { dishName: meal.name, value: v, date: meal.date, mealId: meal.mealId }),
    onSuccess: (_, v) => onRated(v),
  })
  const thumb = (v: 1 | -1) => (
    <Button fullWidth color={v > 0 ? 'success' : 'error'} variant={value === v ? 'contained' : 'outlined'} disabled={rate.isPending}
      aria-label={`${v > 0 ? 'Нравится' : 'Не нравится'}: ${meal.name}`} aria-pressed={value === v} onClick={() => value !== v && rate.mutate(v)}>
      {v > 0 ? <ThumbUpIcon /> : <ThumbDownIcon />}
    </Button>
  )
  return (
    <Card variant="outlined" sx={{ display: 'flex', flexDirection: 'column' }}>
      <Box sx={{ position: 'relative', aspectRatio: '1 / 1', bgcolor: 'grey.100', opacity: value ? 0.5 : 1 }}>
        {imageFailed ? (
          <Box sx={{ height: '100%', display: 'grid', placeItems: 'center', fontSize: 48 }}>🍽️</Box>
        ) : (
          <Box component="img" src={meal.imageUrl ?? `${API_BASE}/api/images/${meal.imageKey}`} loading="lazy" alt="" onError={() => setImageFailed(true)}
            sx={{ position: 'absolute', inset: 0, width: '100%', height: '100%', objectFit: 'cover' }} />
        )}
      </Box>
      <CardContent sx={{ display: 'flex', flexDirection: 'column', flexGrow: 1, gap: 0.5, p: 1.5, '&:last-child': { pb: 1.5 } }}>
        <Typography variant="subtitle2" component="h2" sx={{ lineHeight: 1.3, overflowWrap: 'anywhere' }}>{meal.name}</Typography>
        <Typography variant="caption" color="text.secondary">
          {meal.slotName} · {new Date(`${meal.date}T12:00:00`).toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit' })}
        </Typography>
        {rate.error && <Typography variant="caption" color="error" role="alert">{rate.error.message}</Typography>}
        <Stack direction="row" spacing={1} sx={{ mt: 'auto', pt: 1 }}>{thumb(1)}{thumb(-1)}</Stack>
      </CardContent>
    </Card>
  )
}
