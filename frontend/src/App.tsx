import LogoutIcon from '@mui/icons-material/Logout'
import { AppBar, Avatar, Box, Button, CircularProgress, Container, IconButton, Tab, Tabs, Toolbar, Typography } from '@mui/material'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { ApiError, api, send, type Me } from './api'
import FavoritesPage from './FavoritesPage'
import LoginPage from './LoginPage'
import MenuPage from './MenuPage'
import RatingsPage from './RatingsPage'
import SettingsPage from './SettingsPage'

export default function App() {
  const queryClient = useQueryClient()
  const me = useQuery({ queryKey: ['me'], queryFn: () => api<Me>('/me') })
  const [tab, setTab] = useState<'menu' | 'favorites' | 'ratings' | 'settings'>('menu')

  if (me.isLoading) return <Box sx={{ display: 'grid', placeItems: 'center', height: '100vh' }}><CircularProgress /></Box>
  if (me.error instanceof ApiError && me.error.status === 401) return <LoginPage />
  if (me.error) return <Container sx={{ mt: 4 }}><Typography color="error">{me.error.message}</Typography></Container>
  const user = me.data!

  const logout = async () => {
    await send('/auth/logout', 'POST')
    queryClient.clear()
    await queryClient.invalidateQueries()
  }

  return (
    <>
      <AppBar position="sticky" color="default" elevation={1}>
        <Toolbar sx={{ gap: { xs: 1, sm: 2 } }}>
          <Typography variant="h6" noWrap sx={{ flexGrow: 1 }}>
            🍱<Box component="span" sx={{ display: { xs: 'none', sm: 'inline' } }}> Viking Food</Box>
          </Typography>
          {user.approved && user.prefs.wizardDone && (
            <Tabs value={tab} onChange={(_, v) => setTab(v)} sx={{ '& .MuiTab-root': { minWidth: { xs: 0, sm: 90 }, px: { xs: 1, sm: 2 }, fontSize: { xs: 13, sm: 14 } } }}>
              <Tab value="menu" label="Меню" />
              <Tab value="favorites" label="Любимые" />
              <Tab value="ratings" label="Оценки" />
              <Tab value="settings" label="Настройки" />
            </Tabs>
          )}
          <Avatar src={user.photoUrl ?? undefined} sx={{ width: 32, height: 32, display: { xs: 'none', sm: 'flex' } }}>{user.name?.[0]}</Avatar>
          <Button size="small" onClick={logout} sx={{ display: { xs: 'none', sm: 'inline-flex' } }}>Выйти</Button>
          <IconButton aria-label="Выйти" onClick={logout} sx={{ display: { xs: 'inline-flex', sm: 'none' } }}><LogoutIcon /></IconButton>
        </Toolbar>
      </AppBar>
      <Container maxWidth="xl" sx={{ py: { xs: 2, sm: 3 } }}>
        {!user.approved ? (
          <Typography>Заявка отправлена. Как только владелец одобрит доступ — обнови страницу.</Typography>
        ) : !user.prefs.wizardDone ? (
          <SettingsPage me={user} wizard />
        ) : tab === 'settings' ? (
          <SettingsPage me={user} />
        ) : tab === 'favorites' ? (
          <FavoritesPage />
        ) : tab === 'ratings' ? (
          <RatingsPage />
        ) : (
          <MenuPage me={user} />
        )}
      </Container>
    </>
  )
}
