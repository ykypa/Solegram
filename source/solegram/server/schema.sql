-- Solegram server database (Cloudflare D1 / SQLite). Ids are kept as TEXT: Telegram ids and custom emoji document
-- ids do not fit a JavaScript number.
CREATE TABLE IF NOT EXISTS sessions (
  token_hash TEXT PRIMARY KEY,      -- SHA-256 of the token the app holds
  user_id TEXT NOT NULL,
  created INTEGER NOT NULL          -- unix seconds
);
CREATE INDEX IF NOT EXISTS sessions_user ON sessions(user_id);

CREATE TABLE IF NOT EXISTS profiles (
  user_id TEXT PRIMARY KEY,
  data TEXT NOT NULL,               -- JSON object of strings (see FIELDS in src/index.js)
  updated INTEGER NOT NULL          -- unix milliseconds
);

CREATE TABLE IF NOT EXISTS badges (
  id TEXT PRIMARY KEY,              -- user id, or a custom emoji set / document id for the block roles
  role INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS meta (
  key TEXT PRIMARY KEY,
  value TEXT NOT NULL
);

-- Login through the bot: the app gets a nonce, starts @Solegram_bot with it (/start <nonce>), Telegram tells the server
-- (webhook) who sent it, the app claims a token for the nonce.
CREATE TABLE IF NOT EXISTS nonces (
  nonce TEXT PRIMARY KEY,
  user_id TEXT,                     -- set by the bot's webhook
  created INTEGER NOT NULL          -- unix seconds
);
