// Local test of the Solegram server: an in-memory SQLite stands in for D1. Run: node test/run.mjs (prints SERVER_TESTS_OK)
import {DatabaseSync} from "node:sqlite";
import {readFileSync} from "node:fs";
import crypto from "node:crypto";
import worker from "../src/index.js";

const db = new DatabaseSync(":memory:");
db.exec(readFileSync(new URL("../schema.sql", import.meta.url), "utf8"));
const D1 = {
  prepare(sql) {
    const st = {
      args: [],
      bind(...a) { st.args = a; return st; },
      async first() { return db.prepare(sql).get(...st.args) ?? null; },
      async all() { return {results: db.prepare(sql).all(...st.args)}; },
      async run() { const r = db.prepare(sql).run(...st.args); return {meta: {changes: Number(r.changes)}}; },
    };
    return st;
  },
  async batch(list) { for (const s of list) { await s.run(); } return []; },
};
const BOT = "123456:TEST_TOKEN_not_real";
const env = {DB: D1, BOT_TOKEN: BOT, ADMIN_IDS: "111", WEBHOOK_SECRET: "whsecret"};

function signed(fields) {
  const lines = Object.entries(fields).map(([k, v]) => k + "=" + v).sort();
  const key = crypto.createHash("sha256").update(BOT).digest();
  const hash = crypto.createHmac("sha256", key).update(lines.join("\n")).digest("hex");
  return new URLSearchParams({...fields, hash}).toString();
}
async function call(method, path, body, token) {
  const headers = {};
  if (token) headers.authorization = "Bearer " + token;
  const init = {method, headers};
  if (body !== undefined) { init.body = JSON.stringify(body); headers["content-type"] = "application/json"; }
  const r = await worker.fetch(new Request("https://x.workers.dev" + path, init), env);
  return {status: r.status, body: await r.json().catch(() => null)};
}
function check(cond, what) { if (!cond) { console.log("FAIL", what); process.exit(1); } }

const now = Math.floor(Date.now() / 1000);
let r = await call("POST", "/v1/auth", {query: signed({id: "111", first_name: "Admin", auth_date: String(now)})});
check(r.status === 200 && r.body.token, "admin login");
const admin = r.body.token;
r = await call("POST", "/v1/auth", {query: signed({id: "222", first_name: "User", auth_date: String(now)})});
check(r.status === 200, "user login");
const user = r.body.token;
r = await call("POST", "/v1/auth", {query: signed({id: "222", auth_date: String(now)}).replace("id=222", "id=333")});
check(r.status === 401, "forged id refused");
r = await call("POST", "/v1/auth", {query: signed({id: "222", auth_date: String(now - 3 * 86400)})});
check(r.status === 401, "old login refused");
r = await call("PUT", "/v1/profile", {card: "c1", look: "l1"}, user);
check(r.status === 200, "profile write");
r = await call("PUT", "/v1/profile", {card: "c2"}, user);
check(r.status === 429, "write gap");
r = await call("PUT", "/v1/profile", {card: "x"}, "0".repeat(64));
check(r.status === 401, "bad token refused");
r = await call("PUT", "/v1/profile", {card: "x".repeat(5000)}, admin);
check(r.status === 400, "big field refused");
r = await call("GET", "/v1/profiles?ids=222,111,999");
check(r.status === 200 && r.body.profiles["222"].card === "c1" && r.body.profiles["222"].look === "l1" && !r.body.profiles["111"], "profiles read");
r = await call("GET", "/v1/profiles?ids=1;DROP");
check(r.status === 400, "bad ids refused");
r = await call("PUT", "/v1/badges", {list: [["222", 2]]}, user);
check(r.status === 403, "badges need admin");
r = await call("PUT", "/v1/badges", {list: [["111", 1], ["222", 2], ["5123456789012345678", 4]]}, admin);
check(r.status === 200, "badges write");
r = await call("GET", "/v1/badges");
check(r.body.list.length === 3 && r.body.list.some(e => e[0] === "5123456789012345678" && e[1] === 4) && r.body.v > 0, "badges read (big ids kept)");
r = await call("PUT", "/v1/badges", {list: [["111", 9]]}, admin);
check(r.status === 400, "bad role refused");
r = await call("DELETE", "/v1/profile", undefined, user);
r = await call("GET", "/v1/profiles?ids=222");
check(!r.body.profiles["222"], "profile deleted");
// login through the bot: nonce -> /start -> the bot sends the SENDER a code -> claim with nonce + code
async function hook(update, secret) {
  const r = await worker.fetch(new Request("https://x.workers.dev/tg/webhook", {method: "POST", headers: {"content-type": "application/json", "x-telegram-bot-api-secret-token": secret}, body: JSON.stringify(update)}), env);
  let body = null;
  try { body = await r.json(); } catch (e) { /* "ok" */ }
  return {status: r.status, body};
}
r = await call("POST", "/v1/auth/start", {});
check(r.status === 200 && /^[0-9a-f]{32}$/.test(r.body.nonce) && r.body.code === true, "nonce");
const nonce = r.body.nonce;
r = await call("POST", "/v1/auth/claim", {nonce});
check(r.status === 202 && r.body.pending, "pending before the bot");
let h = await hook({message: {text: "/start " + nonce, from: {id: 444, is_bot: false}, chat: {type: "private", id: 444}}}, "wrong");
check(h.status === 403, "webhook secret");
r = await call("POST", "/v1/auth/claim", {nonce});
check(r.status === 202 && r.body.pending, "forged webhook ignored");
h = await hook({message: {text: "/start " + nonce, from: {id: 444, is_bot: false}, chat: {type: "private", id: 444}}}, "whsecret");
check(h.status === 200 && h.body && h.body.method === "sendMessage" && h.body.chat_id === 444 && h.body.disable_notification, "webhook answers the sender with a code");
const code = /Solegram code: ([A-Z2-9]{10})/.exec(h.body.text)[1];
h = await hook({message: {text: "/start " + nonce, from: {id: 555, is_bot: false}, chat: {type: "private", id: 555}}}, "whsecret");
check(!h.body, "a second sender gets nothing");
// the attack: whoever made the nonce (and made someone else tap Start) has no code
r = await call("POST", "/v1/auth/claim", {nonce});
check(r.status === 202 && r.body.code_needed, "no token without the code");
r = await call("POST", "/v1/auth/claim", {nonce, code: "AAAAAAAAAA"});
check(r.status === 403, "wrong code refused");
r = await call("POST", "/v1/auth/claim", {nonce, code});
check(r.status === 200 && r.body.user_id === "444" && r.body.token, "claimed with the code");
const botTok = r.body.token;
r = await call("POST", "/v1/auth/claim", {nonce, code});
check(r.status === 404, "nonce used once");
// guessing: a nonce dies after a few wrong codes
r = await call("POST", "/v1/auth/start", {});
const n2 = r.body.nonce;
await hook({message: {text: "/start " + n2, from: {id: 666, is_bot: false}, chat: {type: "private", id: 666}}}, "whsecret");
for (let i = 0; i < 5; i++) { await call("POST", "/v1/auth/claim", {nonce: n2, code: "BBBBBBBBBB"}); }
r = await call("POST", "/v1/auth/claim", {nonce: n2, code: "CCCCCCCCCC"});
check(r.status === 404, "nonce gone after wrong codes");
// a group chat or someone else's chat id does not bind
r = await call("POST", "/v1/auth/start", {});
h = await hook({message: {text: "/start " + r.body.nonce, from: {id: 777, is_bot: false}, chat: {type: "private", id: 778}}}, "whsecret");
check(!h.body, "mismatched chat ignored");
r = await call("PUT", "/v1/profile", {look: "x"}, botTok);
check(r.status === 200, "write with bot token");
// merge: a later write without "card" keeps it; "" removes one field
await new Promise(r => setTimeout(r, 2100));
r = await call("PUT", "/v1/profile", {look: "L", card: "5;v1|o=a", style: "v1|nc=3"}, botTok);
check(r.status === 200, "merge write 1");
await new Promise(r => setTimeout(r, 2100));
r = await call("PUT", "/v1/profile", {name: "N"}, botTok);
r = await call("GET", "/v1/profiles?ids=444");
check(r.body.profiles["444"].card === "5;v1|o=a" && r.body.profiles["444"].name === "N" && r.body.profiles["444"].style === "v1|nc=3", "merge keeps card/style");
await new Promise(r => setTimeout(r, 2100));
r = await call("PUT", "/v1/profile", {card: ""}, botTok);
r = await call("GET", "/v1/profiles?ids=444");
check(!r.body.profiles["444"].card && r.body.profiles["444"].look === "L", "empty removes only that field");
r = await call("GET", "/v1/profiles?ids=444");
check(r.body.profiles["444"].u % 3600000 === 0, "update time only to the hour");
// the write gap can't be skipped by deleting the profile in between
await new Promise(r => setTimeout(r, 2100));
r = await call("PUT", "/v1/profile", {look: "", name: "", style: ""}, botTok);
check(r.status === 200, "emptying write");
r = await call("PUT", "/v1/profile", {look: "again"}, botTok);
check(r.status === 429, "gap kept after the profile row is gone");
// sessions: at most 5 per user, and DELETE /v1/session logs every one out
const toks = [];
for (let i = 0; i < 7; i++) {
  const q = await call("POST", "/v1/auth", {query: signed({id: "999", auth_date: String(now), n: String(i)})});
  toks.push(q.body.token);
}
const cnt = db.prepare("SELECT COUNT(*) AS n FROM sessions WHERE user_id = '999'").get().n;
check(cnt <= 5, "sessions capped");
r = await call("DELETE", "/v1/session", undefined, toks[6]);
check(r.status === 200, "logout");
await new Promise(r => setTimeout(r, 2100));
r = await call("PUT", "/v1/profile", {look: "z"}, toks[6]);
check(r.status === 401, "token dead after logout");
console.log("SERVER_TESTS_OK");
