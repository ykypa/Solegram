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
      async run() { db.prepare(sql).run(...st.args); return {}; },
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
// login through the bot
async function hook(update, secret) {
  const r = await worker.fetch(new Request("https://x.workers.dev/tg/webhook", {method: "POST", headers: {"content-type": "application/json", "x-telegram-bot-api-secret-token": secret}, body: JSON.stringify(update)}), env);
  return r.status;
}
r = await call("POST", "/v1/auth/start", {});
check(r.status === 200 && /^[0-9a-f]{32}$/.test(r.body.nonce), "nonce");
const nonce = r.body.nonce;
r = await call("POST", "/v1/auth/claim", {nonce});
check(r.status === 202, "pending before the bot");
check(await hook({message: {text: "/start " + nonce, from: {id: 444, is_bot: false}, chat: {type: "private", id: 444}}}, "wrong") === 403, "webhook secret");
r = await call("POST", "/v1/auth/claim", {nonce});
check(r.status === 202, "forged webhook ignored");
check(await hook({message: {text: "/start " + nonce, from: {id: 444, is_bot: false}, chat: {type: "private", id: 444}}}, "whsecret") === 200, "webhook ok");
await hook({message: {text: "/start " + nonce, from: {id: 555, is_bot: false}, chat: {type: "private", id: 555}}}, "whsecret");
r = await call("POST", "/v1/auth/claim", {nonce});
check(r.status === 200 && r.body.user_id === "444" && r.body.token, "claimed by the first sender");
const botTok = r.body.token;
r = await call("POST", "/v1/auth/claim", {nonce});
check(r.status === 404, "nonce used once");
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
console.log("SERVER_TESTS_OK");
