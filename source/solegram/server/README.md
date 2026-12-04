# Solegram server

Cloudflare Worker + D1 (free plan). Stores what Solegram users share with each other (profile look, badges list)
instead of invisible marks in bios / the official channel's description. Code: `src/index.js`, database: `schema.sql`,
local test: `node test/run.mjs` → `SERVER_TESTS_OK`.

Identity: Telegram Login. The bot (@Solegram_bot) has this server's domain set with BotFather `/setdomain`; the app
calls `messages.requestUrlAuth` / `messages.acceptUrlAuth` for `https://<server>/login`, Telegram returns the login
fields signed with the bot token, the app posts that query string to `/v1/auth` and gets a token.

Secrets live only in Cloudflare: `BOT_TOKEN` (Secret). `ADMIN_IDS` (plain text) = Telegram user ids that may change
the badges list.

## Deploy by hand (dashboard)
1. Workers & Pages → Create → Worker → name `solegram-api` → Deploy; then Edit code → replace everything with
   `src/index.js` → Deploy.
2. Storage & Databases → D1 → Create → name `solegram`; open it → Console → paste `schema.sql` → Execute.
3. Worker `solegram-api` → Settings → Bindings → Add → D1 database: variable `DB`, database `solegram`.
4. Settings → Variables and Secrets → Add: `ADMIN_IDS` (Text, the owner's Telegram id); `BOT_TOKEN` (Secret, the bot's token).
5. @BotFather → `/setdomain` → the bot → `solegram-api.<subdomain>.workers.dev`.

## Deploy with wrangler (a session with a Cloudflare API token in Network secrets for api.cloudflare.com)
```
npx wrangler@4 d1 create solegram          # put the database_id into wrangler.toml
npx wrangler@4 d1 execute solegram --remote --file schema.sql
npx wrangler@4 deploy
```
(`CLOUDFLARE_API_TOKEN` can be a dummy value: the proxy adds the real one.) BOT_TOKEN is set by the owner in the dashboard.

## Live (since 2026-12-04)
- URL: `https://solegram-api.sblauncherrblx.workers.dev` (workers.dev subdomain `sblauncherrblx`), D1 `solegram`
  (id in wrangler.toml), `ADMIN_IDS` = 1305828253 (the owner, the developer in the old channel list), `BOT_TOKEN` set as
  a secret. Deployed through the REST API (no wrangler: the disk was full): PUT /accounts/{acc}/workers/scripts/solegram-api
  (multipart metadata main_module/bindings + index.js), POST …/subdomain {enabled:true}, PUT …/secrets; schema via
  POST /accounts/{acc}/d1/database/{id}/query. Badges were seeded from the channel mark (973597831 tester,
  1305828253 developer, 5976755482 tester).
- Telegram side: @Solegram_bot needs `/setdomain` = `solegram-api.sblauncherrblx.workers.dev` (owner, in BotFather).
