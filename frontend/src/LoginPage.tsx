import { Box, Button, Paper, Typography } from '@mui/material'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { api, send, type AuthConfig } from './api'

declare global {
  interface Window {
    TgBotAuth?: {
      mount: (
        container: HTMLElement,
        options: { clientId: string; redirectUri: string; state: string; onCode: (r: { code: string; state: string }) => void },
      ) => { destroy: () => void }
    }
  }
}

/** "Log in with Telegram" through tg-bot's OAuth widget (tg-bot/docs/oauth-integration.md). */
export default function LoginPage() {
  const queryClient = useQueryClient()
  const config = useQuery({ queryKey: ['auth-config'], queryFn: () => api<AuthConfig>('/auth/config') })
  const container = useRef<HTMLDivElement>(null)
  const [error, setError] = useState<string | null>(null)
  const loggedIn = () => queryClient.invalidateQueries({ queryKey: ['me'] })

  useEffect(() => {
    const cfg = config.data
    if (!cfg?.clientId || !container.current) return
    const redirectUri = `${window.location.origin}/auth/telegram`
    const state = crypto.randomUUID()
    let widget: { destroy: () => void } | undefined
    const script = document.createElement('script')
    script.src = `${cfg.tgbotUrl}/oauth/embed.js`
    script.onload = () => {
      widget = window.TgBotAuth?.mount(container.current!, {
        clientId: cfg.clientId,
        redirectUri,
        state,
        onCode: async ({ code, state: returned }) => {
          if (returned !== state) return setError('Неверный state, попробуй ещё раз')
          try {
            await send('/auth/telegram', 'POST', { code, redirectUri })
            await loggedIn()
          } catch (e) {
            setError((e as Error).message)
          }
        },
      })
    }
    script.onerror = () => setError('Не удалось загрузить виджет входа tg-bot')
    document.head.appendChild(script)
    return () => {
      widget?.destroy()
      script.remove()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [config.data])

  return (
    <Box sx={{ display: 'grid', placeItems: 'center', minHeight: '100vh', p: 2 }}>
      <Paper sx={{ p: 4, width: 380, textAlign: 'center' }}>
        <Typography variant="h5" gutterBottom>🍱 Viking Food</Typography>
        <Typography color="text.secondary" sx={{ mb: 2 }}>Войди через Telegram</Typography>
        <div ref={container} />
        {config.data && !config.data.clientId && (
          <Typography variant="body2" color="text.secondary">TGBOT_OAUTH_CLIENT_ID не настроен</Typography>
        )}
        {config.data?.devLogin && (
          <Button sx={{ mt: 2 }} variant="outlined" onClick={() => send('/auth/dev', 'POST').then(loggedIn)}>
            Dev login (владелец)
          </Button>
        )}
        {error && <Typography color="error" sx={{ mt: 2 }}>{error}</Typography>}
      </Paper>
    </Box>
  )
}
