import StarIcon from '@mui/icons-material/Star'
import StarBorderIcon from '@mui/icons-material/StarBorder'
import { Chip, IconButton, Tooltip, type SxProps } from '@mui/material'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { send, type DayView, type OrderedDishes } from './api'

export const FAVORITE_BORDER = '#e0a100'

export const times = (n: number) => `${n} раз${n % 10 >= 2 && n % 10 <= 4 && !(n % 100 >= 12 && n % 100 <= 14) ? 'а' : ''}`

export function useToggleFavorite() {
  const queryClient = useQueryClient()
  return useMutation({
    // one after another, so quick clicks on one star can't be saved out of order
    scope: { id: 'favorites' },
    mutationFn: (v: { dishName: string; favorite: boolean }) => send('/favorites', 'PUT', v),
    onMutate: ({ dishName, favorite }) => {
      queryClient.setQueryData<OrderedDishes>(['dishes'], (d) => d && {
        ...d, dishes: d.dishes.map((x) => (x.name === dishName ? { ...x, favorite } : x)),
      })
      queryClient.setQueriesData<DayView>({ queryKey: ['day'] }, (d) => d && {
        ...d, slots: d.slots.map((s) => ({ ...s, options: s.options.map((o) => (o.dish.name === dishName ? { ...o, favorite } : o)) })),
      })
    },
    // the server decides which meals are covered by favorites; a ranking may now miss a meal that lost its favorite
    onSettled: async () => {
      await Promise.all([queryClient.invalidateQueries({ queryKey: ['day'] }), queryClient.invalidateQueries({ queryKey: ['dishes'] })])
      await queryClient.resetQueries({ queryKey: ['ranking'] })
    },
  })
}

export function FavoriteButton({ dishName, favorite, sx }: { dishName: string; favorite: boolean; sx?: SxProps }) {
  const toggle = useToggleFavorite()
  const label = favorite ? 'Убрать из любимых' : 'В любимые'
  return (
    <Tooltip title={toggle.error ? `Не сохранилось: ${toggle.error.message}` : label}>
      <IconButton size="small" aria-label={`${label}: ${dishName}`} aria-pressed={favorite}
        onClick={() => toggle.mutate({ dishName, favorite: !favorite })} sx={{ color: favorite ? '#f2a900' : 'action.active', ...sx } as SxProps}>
        {favorite ? <StarIcon /> : <StarBorderIcon />}
      </IconButton>
    </Tooltip>
  )
}

export const FavoriteChip = ({ label = 'Любимое' }: { label?: string }) => (
  <Chip size="small" icon={<StarIcon />} label={label} sx={{ bgcolor: '#ffc93c', color: '#3d2b00', '& .MuiChip-icon': { color: 'inherit' } }} />
)
