import AutoAwesomeIcon from '@mui/icons-material/AutoAwesome'
import ExpandLessIcon from '@mui/icons-material/ExpandLess'
import ExpandMoreIcon from '@mui/icons-material/ExpandMore'
import FormatListBulletedIcon from '@mui/icons-material/FormatListBulleted'
import ThumbDownIcon from '@mui/icons-material/ThumbDown'
import ThumbUpIcon from '@mui/icons-material/ThumbUp'
import {
  Box, Button, Card, CardActions, CardContent, Chip, CircularProgress, ClickAwayListener, Collapse, IconButton, Stack, Tooltip, Typography,
} from '@mui/material'
import { Fragment, useState } from 'react'
import { API_BASE, type DishScore, type DishView, type ScorePart } from './api'
import { FAVORITE_BORDER, FavoriteButton, FavoriteChip, times } from './favorites'

const scoreColor = (s: number) => (s >= 70 ? 'success' : s >= 45 ? 'warning' : 'error')
const LIKED = '#0f6b14'
const DISLIKED = '#c62828'
/** Shares of the dish's energy (protein and carbs: 4 kcal/g) that colour the macro line. */
const CARBS_HIGH = 0.55
const PROTEIN_GOOD = 0.2

/** What swapping the current dish for this one does: the change and the day's new totals, ready to show. */
export interface SwapPreview { current: string; diff: string; day: string }

export default function DishCard(props: {
  view: DishView
  score?: DishScore
  /** Caterer ingredient -> Russian, from the day's ranking. */
  ingredientsRu?: Record<string, string>
  current: boolean
  aiPick: boolean
  /** Full-width row: the picture on the left at 1.5× a grid column (a quarter of the row), details on the right. */
  wide?: boolean
  canChoose: boolean
  /** Thumbs work only once the dish has been delivered. */
  canRate: boolean
  choosing: boolean
  swap?: SwapPreview
  /** Of several favorites in a meal, not the recommended one. */
  secondary?: boolean
  onChoose: () => void
  onRate: (value: number) => void
}) {
  const { view, score, ingredientsRu = {}, current, aiPick, wide = false, canChoose, canRate, choosing, swap, secondary = false, onChoose, onRate } = props
  const { dish, favorite } = view
  const nameRu = score?.nameRu ?? view.nameRu
  const eaten = Object.entries(view.eaten)
  const [imageFailed, setImageFailed] = useState(false)
  const [imageLoaded, setImageLoaded] = useState(false)
  const image = dish.imageUrl ?? `${API_BASE}/api/images/${view.imageKey}`

  const p = Math.round(dish.protein), f = Math.round(dish.fat), c = Math.round(dish.carbs)
  const top = Math.max(p, f, c)
  const macro = (grams: number, color?: string) => ({ fontWeight: grams === top ? 700 : undefined, color })
  const energy = (grams: number) => (dish.kcal ? (grams * 4) / dish.kcal : 0)

  const liked = new Set(score?.liked ?? [])
  const disliked = new Set(score?.disliked ?? [])
  const ingredients: Ingredient[] = dish.ingredients.map((pl) => ({
    pl, ru: ingredientsRu[pl], mark: disliked.has(pl) ? 'dislike' : liked.has(pl) ? 'like' : undefined,
  }))
  const dislikedCount = ingredients.filter((i) => i.mark === 'dislike').length

  return (
    <Card variant="outlined" sx={{ display: 'flex', flexDirection: wide ? { xs: 'column', sm: 'row' } : 'column', borderWidth: current || (favorite && !secondary) ? 2 : 1, borderColor: current ? 'primary.main' : favorite && !secondary ? FAVORITE_BORDER : undefined, opacity: score && score.score < 35 && !current && !favorite ? 0.75 : 1 }}>
      <Box sx={{ position: 'relative', aspectRatio: '1 / 1', bgcolor: 'grey.100', flexShrink: 0, width: wide ? { xs: '100%', sm: '37.5%' } : undefined, maxWidth: wide && favorite ? { sm: 340 } : undefined }}>
        {imageFailed ? (
          <Box sx={{ height: '100%', display: 'grid', placeItems: 'center', fontSize: 48 }}>🍽️</Box>
        ) : (
          <>
            {!imageLoaded && (
              <Box sx={{ position: 'absolute', inset: 0, display: 'grid', placeItems: 'center' }}>
                <CircularProgress size={32} aria-label="Картинка загружается" />
              </Box>
            )}
            {/* absolute: a portrait picture (drinks) must not stretch the square box past 1:1 */}
            <Box component="img" src={image} loading="lazy" alt={dish.name}
              onLoad={() => setImageLoaded(true)} onError={() => setImageFailed(true)}
              sx={{ position: 'absolute', inset: 0, width: '100%', height: '100%', objectFit: 'cover', display: 'block', opacity: imageLoaded ? 1 : 0, transition: 'opacity .3s' }} />
          </>
        )}
        <Stack direction="row" spacing={0.5} sx={{ position: 'absolute', top: 8, left: 8 }}>
          {favorite && <FavoriteChip label={secondary ? 'Тоже любимое' : undefined} />}
          {current && <Chip size="small" color="primary" label="Сейчас" />}
          {aiPick && !favorite && <Chip size="small" color="secondary" icon={<AutoAwesomeIcon />} label="Рекомендуем" />}
        </Stack>
        {score && (
          <Tooltip title={<ScoreBreakdown score={score} />} arrow>
            <Chip size="small" tabIndex={0} color={scoreColor(score.score)} label={score.score} sx={{ position: 'absolute', top: 8, right: 8, fontWeight: 700 }} />
          </Tooltip>
        )}
      </Box>
      <Box sx={{ display: 'flex', flexDirection: 'column', flexGrow: 1, minWidth: 0 }}>
        <CardContent sx={{ flexGrow: 1, pb: 1, ...(wide && { p: { sm: 3 } }) }}>
          <Typography variant={wide ? 'h6' : 'subtitle2'} sx={{ lineHeight: 1.3 }}>{dish.name}</Typography>
          {nameRu && <Typography variant={wide ? 'body2' : 'caption'} color="text.secondary" component="div">{nameRu}</Typography>}
          <Typography variant={wide ? 'body1' : 'body2'} sx={{ mt: 1 }}>
            <b>{dish.kcal}</b> ккал · <Box component="span" sx={macro(p, energy(p) >= PROTEIN_GOOD ? LIKED : undefined)}>Б {p}</Box>
            {' · '}<Box component="span" sx={macro(f)}>Ж {f}</Box>
            {' · '}<Box component="span" sx={macro(c, energy(c) >= CARBS_HIGH ? DISLIKED : undefined)}>У {c}</Box>
          </Typography>
          <Typography variant="caption" color="text.secondary" component="div">
            {[dish.variant, dish.weightG && `${dish.weightG} г`].filter(Boolean).join(' · ')}
          </Typography>
          {score?.reason && <Typography variant={wide ? 'body1' : 'body2'} sx={{ mt: 1, fontStyle: 'italic' }}>{score.reason}</Typography>}
          {favorite && eaten.length > 0 && (
            <Typography variant="body2" sx={{ mt: 1 }}>
              Заказывал {times(eaten.reduce((sum, [, n]) => sum + n, 0))}: {eaten.map(([meal, n]) => `${n} на ${meal}`).join(', ')}
            </Typography>
          )}
          {favorite && wide && canChoose && !current && swap && (
            <Typography variant="body2" sx={{ mt: 1 }}>
              <Box component="span" sx={{ color: 'text.secondary' }}>Сейчас в заказе:</Box> {swap.current}<br />
              <Box component="span" sx={{ color: 'text.secondary' }}>После замены:</Box> {swap.diff}
            </Typography>
          )}
          {view.history.length > 0 && (
            <Typography variant="body2" sx={{ mt: 1 }}>
              Раньше:{' '}
              {view.history.map((h, i) => (
                <Typography key={h.date} component="span" variant="body2" color={h.value > 0 ? 'success.main' : 'error.main'}>
                  {i > 0 && ' · '}{h.value > 0 ? '👍' : '👎'} {new Date(`${h.date}T12:00:00`).toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit' })}
                </Typography>
              ))}
            </Typography>
          )}
          {ingredients.length > 0 && (wide
            ? <IngredientsInline ingredients={ingredients} dislikedCount={dislikedCount} />
            : <IngredientsPopover ingredients={ingredients} dislikedCount={dislikedCount} />)}
        </CardContent>
        <CardActions sx={{ justifyContent: 'space-between', pt: 0 }}>
          <Stack direction="row" sx={{ alignItems: 'center' }}>
            <Thumb value={1} view={view} canRate={canRate} onRate={onRate} />
            {dish.communityScore != null && (
              <Tooltip title="Глобальный рейтинг пользователей кейтеринга" arrow>
                <Typography tabIndex={0} variant="body2" color="text.secondary" sx={{ mx: 0.5, fontWeight: 500 }}>
                  {Math.round(dish.communityScore)}%
                </Typography>
              </Tooltip>
            )}
            <Thumb value={-1} view={view} canRate={canRate} onRate={onRate} />
            <FavoriteButton dishName={dish.name} favorite={favorite} />
          </Stack>
          {canChoose && !current && (
            <Tooltip arrow title={swap ? <><b>Вместо текущего: {swap.diff}</b><br />День станет: {swap.day}</> : ''}>
              <span>
                <Button size={favorite ? 'medium' : 'small'} variant={favorite && !secondary ? 'contained' : 'outlined'} disabled={choosing} onClick={onChoose}>
                  {favorite && !secondary ? 'Взять любимое' : 'Выбрать'}
                </Button>
              </span>
            </Tooltip>
          )}
        </CardActions>
      </Box>
    </Card>
  )
}

/** What each part of the score is and how many points it brings to the total. */
function ScoreBreakdown({ score: { score, parts } }: { score: DishScore }) {
  if (!parts) return 'Рейтинг на основе ваших предпочтений'
  const rows: [string, ScorePart | null][] = [['Вкус (ИИ)', parts.ai], ['Оценки и история', parts.history], ['КБЖУ', parts.nutrition]]
  return (
    <Box sx={{ display: 'grid', gridTemplateColumns: 'auto auto auto', columnGap: 1.5, fontSize: 13, lineHeight: 1.6, whiteSpace: 'nowrap' }}>
      {rows.map(([name, part]) => (
        <Fragment key={name}>
          <span>{name}</span>
          {part ? (
            <>
              <Box component="span" sx={{ textAlign: 'right' }}>{part.score} × {part.weightPercent}%</Box>
              <Box component="span" sx={{ textAlign: 'right' }}>+{(part.score * part.weightPercent / 100).toLocaleString('ru-RU', { maximumFractionDigits: 1 })}</Box>
            </>
          ) : <Box component="span" sx={{ gridColumn: 'span 2', textAlign: 'right' }}>цель не задана</Box>}
        </Fragment>
      ))}
      <Box component="b" sx={{ gridColumn: 'span 2' }}>Итог</Box>
      <Box component="b" sx={{ textAlign: 'right' }}>{score}</Box>
    </Box>
  )
}

/** Coloured once the dish can be rated (delivered), grey and inactive before; the chosen one gets a tinted circle. */
function Thumb({ value, view, canRate, onRate }: { value: 1 | -1; view: DishView; canRate: boolean; onRate: (v: number) => void }) {
  const active = view.myRating === value
  const color = value > 0 ? LIKED : DISLIKED
  const Icon = value > 0 ? ThumbUpIcon : ThumbDownIcon
  return (
    <Tooltip title={canRate ? (value > 0 ? 'Нравится' : 'Не нравится') : 'Оценить можно после доставки'}>
      <span>
        <IconButton size="small" disabled={!canRate} aria-label={value > 0 ? 'Нравится' : 'Не нравится'} aria-pressed={active}
          onClick={() => onRate(active ? 0 : value)}
          sx={{ color, bgcolor: active ? `${color}22` : undefined, '&:hover': { bgcolor: `${color}14` } }}>
          <Icon fontSize="small" />
        </IconButton>
      </span>
    </Tooltip>
  )
}

interface Ingredient { pl: string; ru?: string; mark?: 'like' | 'dislike' }

function IngredientList({ ingredients }: { ingredients: Ingredient[] }) {
  return (
    <Box component="ul" sx={{ m: 0, p: 0, listStyle: 'none', fontSize: 13, lineHeight: 1.55 }}>
      {ingredients.map((i) => (
        <Box component="li" key={i.pl}
          sx={i.mark === 'like' ? { color: LIKED, fontWeight: 500 } : i.mark === 'dislike' ? { color: DISLIKED, fontWeight: 700 } : undefined}>
          {i.ru ?? i.pl}
          {i.ru && <Box component="span" sx={{ color: 'text.disabled', fontWeight: 400 }}> {i.pl}</Box>}
        </Box>
      ))}
    </Box>
  )
}

function IngredientsLabel({ count, dislikedCount }: { count: number; dislikedCount: number }) {
  return (
    <>
      Состав · {count}
      {dislikedCount > 0 && <Box component="span" sx={{ color: DISLIKED, fontWeight: 700, ml: 0.5 }}>· {dislikedCount} не любишь</Box>}
    </>
  )
}

/** Grid card: the list pops up over the card on hover/focus, or stays open after a click until clicking elsewhere. */
function IngredientsPopover({ ingredients, dislikedCount }: { ingredients: Ingredient[]; dislikedCount: number }) {
  const [hover, setHover] = useState(false)
  const [pinned, setPinned] = useState(false)
  return (
    <ClickAwayListener onClickAway={() => setPinned(false)}>
      <span>
        <Tooltip open={hover || pinned} onOpen={() => setHover(true)} onClose={() => setHover(false)} placement="top-start"
          title={<><Typography variant="caption" color="text.secondary" component="div" sx={{ mb: 0.5 }}>Состав</Typography><IngredientList ingredients={ingredients} /></>}
          slotProps={{ tooltip: { sx: { bgcolor: 'background.paper', color: 'text.primary', boxShadow: 8, p: 1.5, maxWidth: 320 } } }}>
          <Button size="small" startIcon={<FormatListBulletedIcon />} onClick={() => setPinned((v) => !v)} aria-expanded={hover || pinned}
            sx={{ mt: 1, ml: -0.5, textTransform: 'none' }}>
            <IngredientsLabel count={ingredients.length} dislikedCount={dislikedCount} />
          </Button>
        </Tooltip>
      </span>
    </ClickAwayListener>
  )
}

/** Wide card: the list unfolds inside the card. */
function IngredientsInline({ ingredients, dislikedCount }: { ingredients: Ingredient[]; dislikedCount: number }) {
  const [open, setOpen] = useState(false)
  return (
    <Box sx={{ mt: 1 }}>
      <Button size="small" onClick={() => setOpen((v) => !v)} aria-expanded={open} endIcon={open ? <ExpandLessIcon /> : <ExpandMoreIcon />}
        sx={{ ml: -0.5, textTransform: 'none' }}>
        <IngredientsLabel count={ingredients.length} dislikedCount={dislikedCount} />
      </Button>
      <Collapse in={open}>
        <Box sx={{ mt: 0.5, px: 1.5, py: 1.25, borderRadius: 2, bgcolor: '#f6f7f6' }}>
          <IngredientList ingredients={ingredients} />
        </Box>
      </Collapse>
    </Box>
  )
}
