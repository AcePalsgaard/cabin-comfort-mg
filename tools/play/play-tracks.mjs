// Read-only: lists Google Play tracks and their releases via the Play Developer API.
// Usage: node tools/play/play-tracks.mjs [packageName]
// Key: PLAY_CREDENTIALS env, else local.properties playCredentials, else ~/.keys/<default>.json
// (same lookup as app/build.gradle.kts). The key is never printed or copied.
import { readFileSync, existsSync } from "node:fs";
import { createSign } from "node:crypto";
import { homedir } from "node:os";
import { join } from "node:path";

const pkg = process.argv[2] ?? "dk.rhea.cabincomfort";

function keyPath() {
  if (process.env.PLAY_CREDENTIALS) return process.env.PLAY_CREDENTIALS;
  if (existsSync("local.properties")) {
    const m = readFileSync("local.properties", "utf8").match(/^playCredentials=(.+)$/m);
    if (m) return m[1].trim();
  }
  return join(homedir(), ".keys", "gen-lang-client-0418284192-29ae594645cb.json");
}

const b64 = (b) => Buffer.from(b).toString("base64url");
const key = JSON.parse(readFileSync(keyPath(), "utf8"));
const now = Math.floor(Date.now() / 1000);
const unsigned = b64(JSON.stringify({ alg: "RS256", typ: "JWT" })) + "." + b64(JSON.stringify({
  iss: key.client_email, scope: "https://www.googleapis.com/auth/androidpublisher",
  aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3600 }));
const jwt = unsigned + "." + createSign("RSA-SHA256").update(unsigned).sign(key.private_key, "base64url");

const tok = await (await fetch("https://oauth2.googleapis.com/token", {
  method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" },
  body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: jwt }) })).json();
if (!tok.access_token) { console.error("Auth failed:", tok.error_description ?? tok.error); process.exit(1); }

const base = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${pkg}`;
const h = { Authorization: `Bearer ${tok.access_token}` };
const api = async (method, path) => {
  const r = await fetch(base + path, { method, headers: h });
  if (!r.ok) throw new Error(`${method} ${path}: ${r.status} ${await r.text()}`);
  return method === "DELETE" ? null : r.json();
};

const edit = await api("POST", "/edits");           // temporary, read-only use
try {
  const { tracks = [] } = await api("GET", `/edits/${edit.id}/tracks`);
  const names = { production: "Production", beta: "Open testing (beta)", alpha: "Closed testing (alpha)", internal: "Internal testing" };
  for (const t of tracks) {
    console.log(`${names[t.track] ?? t.track}:`);
    if (!t.releases?.length) console.log("  (no releases)");
    for (const r of t.releases ?? [])
      console.log(`  ${r.name ?? "?"} — versionCode ${(r.versionCodes ?? []).join(",")} — ${r.status}` +
        (r.userFraction ? ` — ${r.userFraction * 100}% rollout` : ""));
  }
} finally {
  await api("DELETE", `/edits/${edit.id}`).catch(() => {});
}
