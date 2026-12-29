# AGENTS.md — viking-food-app

What the app does, how to run it, `.env` keys, login and deployment: see `README.md`. Ideas and known gaps: `TODO.md`, `BACKLOG.md`.
This file has only what an agent can't guess from the code.

## Checks before you finish

```bash
sh gradlew build                  # backend: compile + tests
npm --prefix frontend run build   # frontend: type check + bundle, there are no frontend tests
```

## Careful: local runs touch production

- `.env` points to the **production** MongoDB and the owner's real caterer account. There is no test environment. Always keep it outside of git.
- `POST /api/auth/dev` ("Dev login") overwrites the owner's name and photo in the production database.
- `choose` changes a real food order; `rate` changes real loyalty points. Call them only when the user asked for it.
- Generated images and rankings cost money (OpenRouter). Opening a page with dishes that have no picture yet generates them.
- A push to `main` deploys to production. Never commit or print `.env` values.

## Layout

- `src/main/kotlin/com/nikichxp/food/`: `provider/` (caterer API), `ai/` and `ai/ranking/` (images, dish scores), `favorites/` (delivery history),
  `user/` (Mongo documents and repositories), `menu/MenuController` (nearly all of the API), `auth/`, `config/`.
- `frontend/src/`: one file per tab (`MenuPage`, `FavoritesPage`, `RatingsPage`, `SettingsPage`), tabs are switched in `App.tsx`, API types are in `api.ts`.
- `MenuController` view classes and `api.ts` types are kept in step by hand.

## Conventions

- Kotlin: coroutines only, never block. Names and tests instead of comments; a comment is for a `TODO` or a quirk forced by an external service.
- UI texts and error messages shown to the user are in Russian; code, tests and docs are in English.
- Tests are named by behaviour in backticks and use Mockito, `Proxy` or a local `HttpServer`; no Spring context, no real services.
- Caterer specifics stay behind `CateringProvider`. Wrap `ProviderException` into a 502 in the controller; `ProviderSessionExpired` is already handled there.
- `git commit` or `git push` is prohibited - only user can run those operations. When asked to do so, don't mention claude co-authoring.

## Caterer API (Dietly platform, undocumented)

Found by reading the JS bundle of panel.kuchniavikinga.pl and checked on a real account.

- Cloudflare rejects some HTTP clients (Python urllib gets error 1010). Probe through the app's `WebClient`, for example from a temporary test.
- Dish ids: `deliveryMealId` = the slot in an order, `dietCaloriesMealId` = the dish to switch to, `menuMealId` = what gets rated.
  They change between menus, so the app matches dishes by `normalizeDishName`.
- Rating: `POST company/customer/review` with `{"reviewId":{"menuMealId":N},"score":1|0,"text":""}` gives +10 points (100 points = 1 zł).
  Changing the score keeps the points, `DELETE company/customer/review/{menuMealId}` takes them back.
- A deleted rating stays in the menu as `review.deleted = true`; treat it as not rated.
- Points balance: `GET company/customer/loyalty-program/points/sum`.

## Deployment

Manifests are in the separate repository `infra-scripts` (`manifests/viking/`). A new environment variable or port must be added there too.
