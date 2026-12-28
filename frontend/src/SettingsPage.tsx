import { Alert, Box, Button, Checkbox, FormControlLabel, MenuItem, Paper, Slider, Stack, TextField, Typography } from '@mui/material'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api, send, type Me, type ModelChoice, type ModelsView, type OrderSummary, type Preferences, type ScoreWeights } from './api'

/** Also the first-run wizard: caterer account → orders → taste preferences. */
export default function SettingsPage({ me, wizard = false }: { me: Me; wizard?: boolean }) {
  const queryClient = useQueryClient()
  const refreshMe = (fresh: Me) => queryClient.setQueryData(['me'], fresh)

  return (
    <Stack spacing={3} sx={{ maxWidth: 720 }}>
      {wizard && (
        <Alert severity="info">Привет! Пара шагов: подключи аккаунт кейтеринга, выбери свои заказы и расскажи, что любишь.</Alert>
      )}
      <ProviderSection me={me} />
      {me.hasProviderAccount && <OrdersSection me={me} onSaved={refreshMe} />}
      {me.hasProviderAccount && me.orderIds.length > 0 && (
        <PreferencesSection me={me} wizard={wizard} onSaved={refreshMe} />
      )}
      {!wizard && <ScoreWeightsSection hasTargets={!!me.prefs.targetKcal || !!me.prefs.targetProtein} />}
      {!wizard && <ModelsSection />}
    </Stack>
  )
}

function ProviderSection({ me }: { me: Me }) {
  const queryClient = useQueryClient()
  const [login, setLogin] = useState(me.providerLogin ?? '')
  const [password, setPassword] = useState('')
  const [remember, setRemember] = useState(me.providerPasswordSaved)
  const save = useMutation({
    mutationFn: () => send<OrderSummary[]>('/me/provider', 'PUT', { login, password, remember }),
    onSuccess: async () => {
      setPassword('')
      await queryClient.invalidateQueries({ queryKey: ['me'] })
      await queryClient.invalidateQueries({ queryKey: ['orders'] })
    },
  })
  if (me.owner) return null
  return (
    <Paper sx={{ p: 3 }}>
      <Typography variant="h6" gutterBottom>1. Аккаунт Kuchnia Vikinga</Typography>
      <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
        Логин и пароль от panel.kuchniavikinga.pl — нужны, чтобы читать и менять меню. Без галочки пароль не сохраняется: используется только для входа, и когда сессия Viking истечёт, его придётся ввести снова.
      </Typography>
      <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
        <TextField label="Email" value={login} onChange={(e) => setLogin(e.target.value)} fullWidth />
        <TextField label="Пароль" type="password" value={password} onChange={(e) => setPassword(e.target.value)} fullWidth />
        <Button variant="contained" disabled={!login || !password || save.isPending} onClick={() => save.mutate()}>
          {me.hasProviderAccount ? 'Обновить' : 'Подключить'}
        </Button>
      </Stack>
      <FormControlLabel
        control={<Checkbox checked={remember} onChange={(e) => setRemember(e.target.checked)} />}
        label="Запомнить пароль (хранится зашифрованным)"
      />
      {save.error && <Alert severity="error" sx={{ mt: 2 }}>{save.error.message}</Alert>}
      {me.hasProviderAccount && !save.error && (
        <Alert severity="success" sx={{ mt: 2 }}>
          {me.providerPasswordSaved ? 'Аккаунт подключён, пароль сохранён' : 'Аккаунт подключён, пароль не сохранён'}
        </Alert>
      )}
    </Paper>
  )
}

function OrdersSection({ me, onSaved }: { me: Me; onSaved: (m: Me) => void }) {
  const orders = useQuery({ queryKey: ['orders'], queryFn: () => api<OrderSummary[]>('/orders') })
  const [selected, setSelected] = useState<string[]>(me.orderIds)
  const save = useMutation({
    mutationFn: () => send<Me>('/me/orders', 'PUT', { orderIds: selected }),
    onSuccess: onSaved,
  })
  const toggle = (id: string) => setSelected((s) => (s.includes(id) ? s.filter((x) => x !== id) : [...s, id]))
  return (
    <Paper sx={{ p: 3 }}>
      <Typography variant="h6" gutterBottom>{me.owner ? '1' : '2'}. Мои заказы</Typography>
      <Typography variant="body2" color="text.secondary">Отметь заказы, которые ешь именно ты (не заказы семьи).</Typography>
      {orders.isLoading && <Typography sx={{ mt: 1 }}>Загружаю…</Typography>}
      {orders.error && <Alert severity="error">{orders.error.message}</Alert>}
      <Box sx={{ my: 1 }}>
        {orders.data?.map((o) => (
          <FormControlLabel
            key={o.id}
            sx={{ display: 'flex' }}
            control={<Checkbox checked={selected.includes(o.id)} onChange={() => toggle(o.id)} />}
            label={`#${o.id} · ${o.title} · ${o.dateFrom} — ${o.dateTo}`}
          />
        ))}
      </Box>
      <Button variant="contained" disabled={!selected.length || save.isPending} onClick={() => save.mutate()}>
        Сохранить
      </Button>
    </Paper>
  )
}

function PreferencesSection({ me, wizard, onSaved }: { me: Me; wizard: boolean; onSaved: (m: Me) => void }) {
  const queryClient = useQueryClient()
  const [prefs, setPrefs] = useState<Preferences>(me.prefs)
  const save = useMutation({
    mutationFn: () => send<Me>('/me/preferences', 'PUT', { ...prefs, wizardDone: true }),
    onSuccess: async (fresh) => {
      onSaved(fresh)
      await queryClient.invalidateQueries({ queryKey: ['day'] })
      await queryClient.resetQueries({ queryKey: ['ranking'] })
    },
  })
  const num = (v: string) => (v === '' ? null : Number(v))
  return (
    <Paper sx={{ p: 3 }}>
      <Typography variant="h6" gutterBottom>{me.owner ? '2' : '3'}. Вкусы</Typography>
      <Stack spacing={2}>
        <TextField label="Что любишь" multiline minRows={2} value={prefs.likes}
          placeholder="курица, азиатская кухня, острое, супы-кремы…"
          onChange={(e) => setPrefs({ ...prefs, likes: e.target.value })} />
        <TextField label="Что не любишь" multiline minRows={2} value={prefs.dislikes}
          placeholder="рыба, грибы, творог, сладкие завтраки…"
          onChange={(e) => setPrefs({ ...prefs, dislikes: e.target.value })} />
        <TextField label="Ещё что-то важное" multiline minRows={2} value={prefs.notes}
          placeholder="на ужин лучше что-то лёгкое, тренировки по вт/чт…"
          onChange={(e) => setPrefs({ ...prefs, notes: e.target.value })} />
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
          <TextField label="Цель ккал/день" type="number" value={prefs.targetKcal ?? ''}
            onChange={(e) => setPrefs({ ...prefs, targetKcal: num(e.target.value) })} />
          <TextField label="Цель белка, г/день" type="number" value={prefs.targetProtein ?? ''}
            onChange={(e) => setPrefs({ ...prefs, targetProtein: num(e.target.value) })} />
        </Stack>
        <Box>
          <Button variant="contained" disabled={save.isPending} onClick={() => save.mutate()}>
            {wizard ? 'Готово, к меню' : 'Сохранить'}
          </Button>
          {save.isSuccess && !wizard && <Typography component="span" sx={{ ml: 2 }} color="success.main">Сохранено</Typography>}
        </Box>
      </Stack>
    </Paper>
  )
}

const WEIGHT_PARTS: { key: keyof ScoreWeights; label: string; color: string }[] = [
  { key: 'ai', label: 'Вкус (ИИ)', color: '#2e7d32' },
  { key: 'history', label: 'Оценки и история', color: '#1976d2' },
  { key: 'nutrition', label: 'КБЖУ', color: '#ed6c02' },
]

/** Two thumbs cut the 0–100 scale into three parts, so the weights always add up to 100. */
function ScoreWeightsSection({ hasTargets }: { hasTargets: boolean }) {
  const queryClient = useQueryClient()
  const saved = useQuery({ queryKey: ['score-weights'], queryFn: () => api<ScoreWeights>('/me/score-weights') })
  const [draft, setDraft] = useState<ScoreWeights | null>(null)
  const save = useMutation({
    mutationFn: (body: ScoreWeights) => send<ScoreWeights>('/me/score-weights', 'PUT', body),
    onSuccess: async (fresh) => {
      queryClient.setQueryData(['score-weights'], fresh)
      setDraft(null)
      await queryClient.invalidateQueries({ queryKey: ['day'] })
      await queryClient.resetQueries({ queryKey: ['ranking'] })
    },
  })
  const weights = draft ?? saved.data
  if (!weights) return saved.error && <Alert severity="error">{saved.error.message}</Alert>
  const cuts = [weights.ai, weights.ai + weights.history]
  const [ai, history, nutrition] = WEIGHT_PARTS.map((p) => p.color)

  return (
    <Paper sx={{ p: 3 }}>
      <Typography variant="h6" gutterBottom>Что влияет на рейтинг</Typography>
      <Typography variant="body2" color="text.secondary">
        Двигай границы между частями: вместе они всегда дают 100%.
      </Typography>
      <Box sx={{ px: 1.5, pt: 2 }}>
        <Slider value={cuts} step={5} track={false} disabled={save.isPending}
          getAriaLabel={(i) => (i === 0 ? 'Граница между вкусом и историей' : 'Граница между историей и КБЖУ')}
          onChange={(_, value) => {
            const [first, second] = value as number[]
            setDraft({ ai: first, history: second - first, nutrition: 100 - second })
          }}
          sx={{ '& .MuiSlider-thumb': { bgcolor: 'background.paper', border: '2px solid', borderColor: 'text.secondary' },
            '& .MuiSlider-rail': { height: 10, opacity: 1, background: `linear-gradient(to right, ${ai} ${cuts[0]}%, ${history} ${cuts[0]}% ${cuts[1]}%, ${nutrition} ${cuts[1]}%)` } }} />
      </Box>
      <Stack direction="row" sx={{ flexWrap: 'wrap', columnGap: 3, mb: 2 }}>
        {WEIGHT_PARTS.map(({ key, label, color }) => (
          <Typography key={key} variant="body2" sx={{ display: 'flex', alignItems: 'center', gap: 0.75 }}>
            <Box component="span" sx={{ width: 10, height: 10, borderRadius: '50%', bgcolor: color }} />
            {label} <b>{weights[key]}%</b>
          </Typography>
        ))}
      </Stack>
      {!hasTargets && weights.nutrition > 0 && (
        <Alert severity="info" sx={{ mb: 2 }}>Цель по ккал или белку не задана, поэтому доля КБЖУ пока делится между остальными.</Alert>
      )}
      <Button variant="contained" disabled={!draft || save.isPending} onClick={() => save.mutate(weights)}>Сохранить</Button>
      {save.isSuccess && !draft && <Typography component="span" sx={{ ml: 2 }} color="success.main">Сохранено</Typography>}
      {save.error && <Alert severity="error" sx={{ mt: 2 }}>{save.error.message}</Alert>}
    </Paper>
  )
}

function ModelsSection() {
  const queryClient = useQueryClient()
  const models = useQuery({ queryKey: ['models'], queryFn: () => api<ModelsView>('/me/models') })
  const save = useMutation({
    mutationFn: (body: { imageModel: string; rankingModel: string }) => send<ModelsView>('/me/models', 'PUT', body),
    onSuccess: async (fresh) => {
      queryClient.setQueryData(['models'], fresh)
      // image URLs and rankings depend on the chosen models
      await queryClient.invalidateQueries({ queryKey: ['day'] })
      await queryClient.invalidateQueries({ queryKey: ['ranking'] })
    },
  })
  if (!models.data) return null
  const { image, ranking } = models.data
  const pick = (field: 'imageModel' | 'rankingModel', id: string) =>
    save.mutate({ imageModel: image.selected, rankingModel: ranking.selected, [field]: id })

  return (
    <Paper sx={{ p: 3 }}>
      <Typography variant="h6" gutterBottom>Модели ИИ</Typography>
      <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
        Цена и время замерены на одном дне меню. Картинки у каждой модели свои: после смены их нарисуют заново.
      </Typography>
      <Stack spacing={2}>
        <ModelSelect label="Рассуждения: оценка блюд и выбор на день" choice={ranking} disabled={save.isPending}
          onChange={(id) => pick('rankingModel', id)} />
        <ModelSelect label="Картинки блюд" choice={image} disabled={save.isPending}
          onChange={(id) => pick('imageModel', id)} />
      </Stack>
      {save.error && <Alert severity="error" sx={{ mt: 2 }}>{save.error.message}</Alert>}
    </Paper>
  )
}

function ModelSelect({ label, choice, disabled, onChange }: {
  label: string
  choice: ModelChoice
  disabled: boolean
  onChange: (id: string) => void
}) {
  return (
    <TextField select label={label} value={choice.selected} disabled={disabled} onChange={(e) => onChange(e.target.value)} fullWidth
      slotProps={{ select: { renderValue: (v) => String(v) } }}>
      {choice.options.map((o) => (
        <MenuItem key={o.id} value={o.id}>
          <Box sx={{ display: 'flex', flexWrap: 'wrap', width: '100%', columnGap: 2 }}>
            <span>{o.id}{o.isDefault && ' (по умолчанию)'}</span>
            <Typography component="span" variant="body2" color="text.secondary" sx={{ ml: 'auto' }}>{o.note}</Typography>
          </Box>
        </MenuItem>
      ))}
    </TextField>
  )
}
