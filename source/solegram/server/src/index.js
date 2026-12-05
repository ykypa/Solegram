/*
 * Solegram server (Cloudflare Worker + D1).
 *
 * Holds what Solegram users share with each other — the profile look (card, name emoji / effect, colours) and the
 * badges list — instead of invisible marks in bios and the official channel's description.
 *
 * Who is who: Telegram itself signs the user's id with our bot's token (Telegram Login, the bot's domain is this
 * server). The app asks Telegram for that signed login (messages.requestUrlAuth / acceptUrlAuth on LOGIN_PATH) and
 * trades it here for a token. Only the token's owner can change their own profile; only ADMIN_IDS can change badges.
 *
 * Endpoints (JSON):
 *   POST /v1/auth            {query: "<the signed query string Telegram returned>"} -> {token, user_id}
 *   GET  /v1/profiles?ids=1,2 (<= 100 ids)                                         -> {profiles: {id: {...fields, u}}}
 *   PUT  /v1/profile         (Bearer token) {fields}                              -> {ok, u}
 *   DELETE /v1/profile       (Bearer token)                                        -> {ok}
 *   GET  /v1/badges                                                                -> {v, list: [[id, role], ...]}
 *   PUT  /v1/badges          (Bearer token of an admin) {list: [[id, role], ...]}  -> {ok, v}
 *   DELETE /v1/session       (Bearer token)                                        -> {ok}  (logs out every session)
 *   GET  /login              the bot's login page (Telegram appends the signed fields; the app reads them itself)
 *   POST /v1/auth/start | /v1/auth/claim, POST /tg/webhook: login through the bot (see below)
 */

const LOGIN_PATH = "/login";
/** Profile fields the app may store; each is a string the app's own parsers read (same format as the old marks). */
const FIELDS = ["card", "look", "name", "style"];
const FIELD_MAX = 4096;
const BODY_MAX = 16384;
const IDS_MAX = 100;
const AUTH_MAX_AGE = 24 * 3600;          // a signed login older than a day is refused
const TOKEN_DAYS = 365;
const WRITE_GAP_MS = 2000;               // one profile write per user every 2 s
const BADGE_ROLES = new Set([1, 2, 3, 4]);
const BADGES_MAX = 2000;
const ID_RE = /^-?\d{1,20}$/;
const SESSIONS_MAX = 5;                  // per user (each phone keeps one)

export default {
  async fetch(request, env) {
    try {
      return await route(request, env);
    } catch (e) {
      return json({error: "internal"}, 500);
    }
  },
};

async function route(request, env) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = request.method;

  if (path === LOGIN_PATH && method === "GET") {
    return new Response("Solegram", {headers: {"content-type": "text/plain; charset=utf-8", "cache-control": "no-store"}});
  }
  if (path === "/v1/auth" && method === "POST") {
    return auth(request, env);
  }
  if (path === "/v1/auth/start" && method === "POST") {
    return authStart(env);
  }
  if (path === "/v1/auth/claim" && method === "POST") {
    return authClaim(request, env);
  }
  if (path === "/tg/webhook" && method === "POST") {
    return webhook(request, env);
  }
  if (path === "/v1/profiles" && method === "GET") {
    return getProfiles(url, env);
  }
  if (path === "/v1/profile" && (method === "PUT" || method === "POST")) {
    return putProfile(request, env);
  }
  if (path === "/v1/profile" && method === "DELETE") {
    return deleteProfile(request, env);
  }
  if (path === "/v1/session" && method === "DELETE") {
    return deleteSessions(request, env);
  }
  if (path === "/v1/badges" && method === "GET") {
    return getBadges(env);
  }
  if (path === "/v1/badges" && method === "PUT") {
    return putBadges(request, env);
  }
  return json({error: "not_found"}, 404);
}

// region auth

async function auth(request, env) {
  if (!env.BOT_TOKEN) {
    return json({error: "not_configured"}, 503);
  }
  const body = await readJson(request);
  if (!body || typeof body.query !== "string" || body.query.length > 2048) {
    return json({error: "bad_request"}, 400);
  }
  const params = new URLSearchParams(body.query.startsWith("?") ? body.query.slice(1) : body.query);
  const hash = params.get("hash");
  const id = params.get("id");
  const authDate = parseInt(params.get("auth_date") || "0", 10);
  if (!hash || !/^[0-9a-f]{64}$/.test(hash) || !id || !ID_RE.test(id) || !authDate) {
    return json({error: "bad_login"}, 400);
  }
  const now = Math.floor(Date.now() / 1000);
  if (authDate > now + 300 || now - authDate > AUTH_MAX_AGE) {
    return json({error: "login_expired"}, 401);
  }
  // Telegram Login check: data-check-string = sorted "key=value" lines without hash; key = SHA-256(bot token)
  const lines = [];
  for (const [k, v] of params) {
    if (k !== "hash") {
      lines.push(k + "=" + v);
    }
  }
  lines.sort();
  const secret = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(env.BOT_TOKEN));
  const key = await crypto.subtle.importKey("raw", secret, {name: "HMAC", hash: "SHA-256"}, false, ["sign"]);
  const sig = hex(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(lines.join("\n"))));
  if (!sameString(sig, hash)) {
    return json({error: "bad_signature"}, 401);
  }
  const token = hex(crypto.getRandomValues(new Uint8Array(32)));
  const tokenHash = hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token)));
  await newSession(env, tokenHash, id, now);
  return json({token, user_id: id});
}

/** A new session; old and surplus ones of that user go (a replayed login can't pile up rows). */
async function newSession(env, tokenHash, userId, now) {
  await env.DB.batch([
    env.DB.prepare("DELETE FROM sessions WHERE user_id = ? AND created < ?").bind(userId, now - TOKEN_DAYS * 86400),
    env.DB.prepare("INSERT INTO sessions (token_hash, user_id, created) VALUES (?, ?, ?)").bind(tokenHash, userId, now),
    env.DB.prepare("DELETE FROM sessions WHERE user_id = ? AND token_hash NOT IN (SELECT token_hash FROM sessions WHERE user_id = ? ORDER BY created DESC, rowid DESC LIMIT ?)")
      .bind(userId, userId, SESSIONS_MAX),
  ]);
}

// Login through the bot (when Telegram refuses the site login for an account):
//   1. the app: POST /v1/auth/start -> nonce; it starts @Solegram_bot with it (messages.startBot, "/start <nonce>");
//   2. Telegram -> webhook: the nonce is bound to the SENDER, and the bot answers the sender, in their own private chat,
//      with a one-time code (only that account's app can read it);
//   3. the app reads the code in the bot's chat and claims {nonce, code} -> token.
// Holding a nonce is not enough: someone who makes another person tap t.me/<bot>?start=<their nonce> never sees the
// code (it goes to that person's chat), so they can't claim the token.

const NONCE_RE = /^[0-9a-f]{32}$/;
const CODE_RE = /^[A-Z2-9]{10}$/;
const NONCE_TTL = 10 * 60;
const CLAIM_TRIES = 5;
const STARTS_PER_MINUTE = 60;      // all users together: plenty for a fallback, bounds the writes an attacker can cause

async function authStart(env) {
  const now = Math.floor(Date.now() / 1000);
  const recent = await env.DB.prepare("SELECT COUNT(*) AS n FROM bot_logins WHERE created >= ?").bind(now - 60).first();
  if (recent && recent.n >= STARTS_PER_MINUTE) {
    return json({error: "too_often"}, 429);
  }
  const nonce = hex(crypto.getRandomValues(new Uint8Array(16)));
  await env.DB.batch([
    env.DB.prepare("DELETE FROM bot_logins WHERE created < ?").bind(now - NONCE_TTL),
    env.DB.prepare("INSERT INTO bot_logins (nonce, user_id, code_hash, tries, created) VALUES (?, NULL, NULL, 0, ?)").bind(nonce, now),
  ]);
  return json({nonce, bot: env.BOT_USERNAME || "Solegram_bot", code: true});
}

function newCode() {
  const abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // 32 letters, no 0/O/1/I
  const b = crypto.getRandomValues(new Uint8Array(10));
  let s = "";
  for (const x of b) {
    s += abc[x & 31];
  }
  return s;
}

async function webhook(request, env) {
  // only Telegram knows this secret (setWebhook secret_token)
  if (!env.WEBHOOK_SECRET || !sameString(request.headers.get("x-telegram-bot-api-secret-token") || "", env.WEBHOOK_SECRET)) {
    return new Response("forbidden", {status: 403});
  }
  const update = await readJson(request);
  const msg = update && update.message;
  const text = msg && typeof msg.text === "string" ? msg.text.trim() : "";
  const from = msg && msg.from;
  const m = /^\/start(?:@\w+)?\s+([0-9a-f]{32})$/.exec(text);
  if (m && from && !from.is_bot && Number.isSafeInteger(from.id) && msg.chat && msg.chat.type === "private" && msg.chat.id === from.id) {
    const now = Math.floor(Date.now() / 1000);
    const code = newCode();
    const codeHash = await sha256(code);
    const res = await env.DB.prepare("UPDATE bot_logins SET user_id = ?, code_hash = ? WHERE nonce = ? AND user_id IS NULL AND created >= ?")
      .bind(String(from.id), codeHash, m[1], now - NONCE_TTL).run();
    if (res && res.meta && res.meta.changes > 0) {
      // the answer goes back in the webhook's response (no outgoing call): to the sender's own chat, silently
      return new Response(JSON.stringify({
        method: "sendMessage",
        chat_id: from.id,
        text: "Solegram code: " + code + "\n\nКод входа в облако Solegram. Приложение прочитает его само — никому его не пересылайте.",
        disable_notification: true,
      }), {headers: {"content-type": "application/json"}});
    }
  }
  return new Response("ok");
}

async function authClaim(request, env) {
  const body = await readJson(request);
  if (!body || typeof body.nonce !== "string" || !NONCE_RE.test(body.nonce)) {
    return json({error: "bad_request"}, 400);
  }
  const now = Math.floor(Date.now() / 1000);
  const row = await env.DB.prepare("SELECT user_id, code_hash, tries, created FROM bot_logins WHERE nonce = ?").bind(body.nonce).first();
  if (!row || now - row.created > NONCE_TTL) {
    return json({error: "unknown_nonce"}, 404);
  }
  if (!row.user_id) {
    return json({pending: true}, 202);
  }
  if (typeof body.code !== "string") {
    return json({code_needed: true}, 202); // bound: the app reads the code in the bot's chat and claims again
  }
  const code = body.code.trim().toUpperCase();
  if (!CODE_RE.test(code) || !sameString(await sha256(code), row.code_hash || "")) {
    // a few tries per nonce, then it is gone
    if (row.tries + 1 >= CLAIM_TRIES) {
      await env.DB.prepare("DELETE FROM bot_logins WHERE nonce = ?").bind(body.nonce).run();
    } else {
      await env.DB.prepare("UPDATE bot_logins SET tries = tries + 1 WHERE nonce = ?").bind(body.nonce).run();
    }
    return json({error: "bad_code"}, 403);
  }
  // used once: only the request that deletes the row gets the token (two parallel claims can't both win)
  const taken = await env.DB.prepare("DELETE FROM bot_logins WHERE nonce = ? AND code_hash = ? RETURNING user_id")
    .bind(body.nonce, row.code_hash).first();
  if (!taken || !taken.user_id) {
    return json({error: "unknown_nonce"}, 404);
  }
  const token = hex(crypto.getRandomValues(new Uint8Array(32)));
  await newSession(env, await sha256(token), taken.user_id, now);
  return json({token, user_id: taken.user_id});
}

async function sha256(text) {
  return hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));
}

async function deleteSessions(request, env) {
  const user = await userOf(request, env);
  if (!user) {
    return json({error: "unauthorized"}, 401);
  }
  await env.DB.prepare("DELETE FROM sessions WHERE user_id = ?").bind(user).run();
  return json({ok: true});
}

/** The user id behind the request's Bearer token, or null. */
async function userOf(request, env) {
  const h = request.headers.get("authorization") || "";
  const m = /^Bearer ([0-9a-f]{64})$/.exec(h);
  if (!m) {
    return null;
  }
  const tokenHash = hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(m[1])));
  const row = await env.DB.prepare("SELECT user_id, created FROM sessions WHERE token_hash = ?").bind(tokenHash).first();
  if (!row || Math.floor(Date.now() / 1000) - row.created > TOKEN_DAYS * 86400) {
    return null;
  }
  return row.user_id;
}

function isAdmin(env, userId) {
  return (env.ADMIN_IDS || "").split(",").map(s => s.trim()).filter(Boolean).includes(userId);
}

// endregion

// region profiles

async function getProfiles(url, env) {
  const ids = (url.searchParams.get("ids") || "").split(",").map(s => s.trim()).filter(Boolean);
  if (ids.length === 0 || ids.length > IDS_MAX || !ids.every(id => ID_RE.test(id))) {
    return json({error: "bad_ids"}, 400);
  }
  const unique = [...new Set(ids)];
  const marks = unique.map(() => "?").join(",");
  const rows = await env.DB.prepare(`SELECT user_id, data, updated FROM profiles WHERE user_id IN (${marks})`).bind(...unique).all();
  const profiles = {};
  for (const row of rows.results || []) {
    try {
      const data = JSON.parse(row.data);
      data.u = Math.floor(row.updated / 3600000) * 3600000; // to the hour: not a "last active" clock
      profiles[row.user_id] = data;
    } catch (e) {
      // a broken row is skipped
    }
  }
  return json({profiles}, 200, {"cache-control": "public, max-age=60"});
}

async function putProfile(request, env) {
  const user = await userOf(request, env);
  if (!user) {
    return json({error: "unauthorized"}, 401);
  }
  const body = await readJson(request);
  if (!body || typeof body !== "object" || Array.isArray(body)) {
    return json({error: "bad_request"}, 400);
  }
  // a MERGE: fields left out keep their value, "" (or null) removes one — so one device or one change never wipes the
  // fields it does not know about (e.g. a second phone without the banner card)
  const changes = {};
  for (const f of FIELDS) {
    if (!(f in body)) {
      continue;
    }
    const v = body[f];
    if (v === null || v === "") {
      changes[f] = null;
      continue;
    }
    if (typeof v !== "string" || v.length > FIELD_MAX) {
      return json({error: "bad_field", field: f}, 400);
    }
    changes[f] = v;
  }
  const now = Date.now();
  // one write per user every WRITE_GAP_MS, kept apart from the profile row (deleting the profile doesn't reset it)
  // and taken in one statement (parallel requests can't both pass)
  const gap = await env.DB.prepare("INSERT INTO writes (user_id, at) VALUES (?, ?) ON CONFLICT(user_id) DO UPDATE SET at = excluded.at WHERE writes.at <= ?")
    .bind(user, now, now - WRITE_GAP_MS).run();
  if (!gap || !gap.meta || gap.meta.changes === 0) {
    return json({error: "too_often"}, 429);
  }
  const last = await env.DB.prepare("SELECT data, updated FROM profiles WHERE user_id = ?").bind(user).first();
  let data = {};
  if (last) {
    try {
      data = JSON.parse(last.data) || {};
    } catch (e) {
      data = {};
    }
  }
  for (const f of Object.keys(changes)) {
    if (changes[f] === null) {
      delete data[f];
    } else {
      data[f] = changes[f];
    }
  }
  for (const k of Object.keys(data)) {
    if (!FIELDS.includes(k)) {
      delete data[k];
    }
  }
  if (Object.keys(data).length === 0) {
    await env.DB.prepare("DELETE FROM profiles WHERE user_id = ?").bind(user).run();
    return json({ok: true, u: now});
  }
  await env.DB.prepare("INSERT INTO profiles (user_id, data, updated) VALUES (?, ?, ?) ON CONFLICT(user_id) DO UPDATE SET data = excluded.data, updated = excluded.updated")
    .bind(user, JSON.stringify(data), now).run();
  return json({ok: true, u: now});
}

async function deleteProfile(request, env) {
  const user = await userOf(request, env);
  if (!user) {
    return json({error: "unauthorized"}, 401);
  }
  await env.DB.prepare("DELETE FROM profiles WHERE user_id = ?").bind(user).run();
  return json({ok: true});
}

// endregion

// region badges

async function getBadges(env) {
  const rows = await env.DB.prepare("SELECT id, role FROM badges").all();
  const v = await env.DB.prepare("SELECT value FROM meta WHERE key = 'badges_v'").first();
  const list = (rows.results || []).map(r => [r.id, r.role]);
  return json({v: v ? parseInt(v.value, 10) : 0, list}, 200, {"cache-control": "public, max-age=120"});
}

async function putBadges(request, env) {
  const user = await userOf(request, env);
  if (!user) {
    return json({error: "unauthorized"}, 401);
  }
  if (!isAdmin(env, user)) {
    return json({error: "forbidden"}, 403);
  }
  const body = await readJson(request);
  if (!body || !Array.isArray(body.list) || body.list.length > BADGES_MAX) {
    return json({error: "bad_request"}, 400);
  }
  const seen = new Set();
  const statements = [env.DB.prepare("DELETE FROM badges")];
  for (const e of body.list) {
    if (!Array.isArray(e) || e.length !== 2) {
      return json({error: "bad_entry"}, 400);
    }
    const id = String(e[0]);
    const role = e[1];
    if (!ID_RE.test(id) || !BADGE_ROLES.has(role) || seen.has(id)) {
      return json({error: "bad_entry", id}, 400);
    }
    seen.add(id);
    statements.push(env.DB.prepare("INSERT INTO badges (id, role) VALUES (?, ?)").bind(id, role));
  }
  const v = Date.now();
  statements.push(env.DB.prepare("INSERT INTO meta (key, value) VALUES ('badges_v', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value").bind(String(v)));
  await env.DB.batch(statements);
  return json({ok: true, v});
}

// endregion

// region helpers

async function readJson(request) {
  const len = parseInt(request.headers.get("content-length") || "0", 10);
  if (len > BODY_MAX) {
    return null;
  }
  // read with a byte count: a chunked body without content-length is cut off at BODY_MAX, not read whole first
  let text = "";
  if (request.body) {
    const reader = request.body.getReader();
    const chunks = [];
    let size = 0;
    for (;;) {
      const {done, value} = await reader.read();
      if (done) {
        break;
      }
      size += value.byteLength;
      if (size > BODY_MAX) {
        try { await reader.cancel(); } catch (e) { /* gone */ }
        return null;
      }
      chunks.push(value);
    }
    const all = new Uint8Array(size);
    let off = 0;
    for (const c of chunks) {
      all.set(c, off);
      off += c.byteLength;
    }
    text = new TextDecoder().decode(all);
  }
  try {
    return JSON.parse(text);
  } catch (e) {
    return null;
  }
}

function json(obj, status = 200, headers = {}) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: {"content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...headers},
  });
}

function hex(buf) {
  return [...new Uint8Array(buf)].map(b => b.toString(16).padStart(2, "0")).join("");
}

function sameString(a, b) {
  if (a.length !== b.length) {
    return false;
  }
  let d = 0;
  for (let i = 0; i < a.length; i++) {
    d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return d === 0;
}

// endregion
