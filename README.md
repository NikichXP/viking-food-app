# viking-food-app

Pick catering meals day by day with AI help: AI-generated dish photos, a hybrid ranking, one-click "take the recommendations".
A dish score = taste by a reasoning model (one parallel request per meal) + own 👍/👎, past picks and customer rating + fit to the
kcal/protein targets; only the first part is AI and stored, the rest and the day's picks are computed on every view (`HybridRanking`).
Each user sets how much the three parts count (`/api/me/score-weights`, percentages adding up to 100, 60/30/10 by default).
"Любимые" lists every dish ever delivered (selected orders only) with counts per meal; a starred dish is recommended
whenever it is on the menu, for any meal, and the AI is not asked about that meal.
"Оценки" lists every delivered meal not rated at the caterer yet; a 👍/👎 there goes to the caterer (+10 loyalty points,
100 points = 1 zł) and into the taste history. Thumbs in the menu are only stored locally.

Stack: Kotlin + Spring Boot 3.5 (WebFlux, coroutines, reactive MongoDB), React + MUI (`frontend/`).

## Run locally

```bash
sh gradlew bootRun                     # :8090, reads .env
npm --prefix frontend install && npm --prefix frontend run dev   # :5173, proxies /api
```

## Run in containers

```bash
podman compose up -d --build           # or: docker compose up -d --build
```

`compose.yaml` starts the backend (http://localhost:8090) and nginx with the built frontend (http://localhost:8080).
Secrets come from `.env` via `env_file`, nothing is baked into the images. `podman compose` needs a compose provider:
`brew install podman-compose` or `pipx install podman-compose`. For Telegram login register
`http://localhost:8080/auth/telegram` as a redirect URI too.

## Production

https://viking.nikichxp.xyz (frontend) and https://api.viking.nikichxp.xyz (backend). A push to `main` builds both
images, pushes them to `kraken.nikichxp.xyz` and restarts the deployments (`.github/workflows/build-deploy.yml`).
Manifests and sealed secrets live in `infra-scripts/manifests/viking/`; after changing a secret in `.env`, re-seal it there.

`.env` keys: `MONGO_URL_FULL` (MongoDB Atlas, database `viking-food`; **local runs use the production data**),
`VIKING_USERNAME`/`VIKING_PASSWORD` + `VIKING_ORDER_IDS` (owner's caterer account and own orders),
`APP_OWNER_TELEGRAM_ID`, `APP_SECRET_KEY` (base64 32 bytes, encrypts friends' caterer passwords),
`OPENROUTER_API_KEY` (+ optional `OPENROUTER_REASONING_EFFORT`; models live in the `ai_models` Mongo collection, seeded on first start),
`S3_ENDPOINT`, `S3_REGION`, `S3_BUCKET`, `S3_ACCESS_KEY`, `S3_SECRET_KEY` (generated dish images, Backblaze B2; shared across environments),
`TGBOT_OAUTH_CLIENT_ID`/`TGBOT_OAUTH_CLIENT_SECRET`, `APP_DEV_LOGIN=true` for the local "Dev login" button.

## Login and friends

Login goes through tg-bot's OAuth (`tg-bot/docs/oauth-integration.md`): register a client in the tg-bot dashboard
with redirect URIs `https://viking.nikichxp.xyz/auth/telegram` and `http://localhost:5173/auth/telegram`. Anyone can sign in; a friend waits until
`db.users.updateOne({_id: <telegram id>}, {$set: {approved: true}})`, then goes through the wizard (own caterer
account, own orders, tastes). The owner (`APP_OWNER_TELEGRAM_ID`) is approved automatically and uses the `.env` account.

## Caterers

`provider/CateringProvider` is the abstraction; `VikingProvider` implements it for panel.kuchniavikinga.pl (Dietly
platform: cookie session + Spring CSRF `XSRF-TOKEN` → `X-XSRF-TOKEN`). A new caterer is another bean with its own `id`.
