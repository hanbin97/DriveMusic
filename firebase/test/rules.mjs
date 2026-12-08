import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { setTimeout } from "node:timers/promises";

const endpoint = "http://127.0.0.1:19000";
const ns = "demo-drivemusic-default-rtdb";
const project = "demo-drivemusic";
const room = `rooms/${"a".repeat(32)}`;
const slot = `${room}/slots/0`;
const timestamp = { ".sv": "timestamp" };

function identity(uid, provider) {
  const encode = value => Buffer.from(JSON.stringify(value)).toString("base64url");
  const issued = Math.floor(Date.now() / 1000);
  return [
    encode({ alg: "none", typ: "JWT" }),
    encode({
      iss: `https://securetoken.google.com/${project}`, aud: project, iat: issued,
      exp: issued + 3600, auth_time: issued, sub: uid, user_id: uid,
      firebase: { identities: {}, sign_in_provider: provider },
    }),
    "",
  ].join(".");
}

const host = identity("host", "password");
const guest = identity("guest", "anonymous");
const other = identity("other", "anonymous");

async function db(path, token, method = "GET", body) {
  const url = new URL(`/${path}.json`, endpoint);
  url.searchParams.set("ns", ns);
  if (token && token !== "owner") url.searchParams.set("auth", token);
  const response = await fetch(url, {
    method: method === "PATCH" ? "POST" : method,
    headers: {
      ...(method === "PATCH" ? { "X-HTTP-Method-Override": "PATCH" } : {}),
      ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      ...(token === "owner" ? { Authorization: "Bearer owner" } : {}),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return { code: response.status, body: await response.json() };
}

let ready = false;
for (let attempt = 0; attempt < 40; attempt++) {
  try { ready = (await db("", "owner")).code === 200; } catch { /* wait for startup */ }
  if (ready) break;
  await setTimeout(250);
}
assert.ok(ready, "Database emulator failed to start");
let assertions = 0;
async function expect(code, name, path, token, method, body) {
  const result = await db(path, token, method, body);
  assert.equal(result.code, code, `${name}: ${JSON.stringify(result.body)}`);
  assertions++;
  return result.body;
}

const rules = JSON.parse(await readFile(new URL("../database.rules.json", import.meta.url), "utf8"));
await expect(200, "compile rules", ".settings/rules", "owner", "PUT", rules);
await expect(200, "seed host role", "hosts/host", "owner", "PUT", true);
const pointer = "activeRoomIds/host";
const metadata = { owner: "host", expires: Date.now() + 60_000 };
await expect(401, "unlisted host", room, other, "PUT", { ...metadata, owner: "other" });
await expect(200, "host creates room", "", host, "PATCH", { [room]: metadata, [pointer]: room.slice(6) });
await expect(401, "duplicate room rejected", "", host, "PATCH", { [`rooms/${"b".repeat(32)}`]: metadata, [pointer]: "b".repeat(32) });
await expect(401, "room listing private", "rooms", guest);
await expect(401, "room private", room, guest);
await expect(401, "expiry requires auth", `${room}/expires`, null);
await expect(200, "invited guest reads expiry", `${room}/expires`, guest);
await expect(401, "invalid slot rejected", `${room}/slots/12`, guest, "PUT", { uid: "guest" });
await expect(401, "foreign UID rejected", slot, other, "PUT", { uid: "guest" });
await expect(200, "guest joins", slot, guest, "PUT", { uid: "guest" });
await expect(401, "guest cannot write queue", `${room}/queue`, guest, "PUT", ["Changed"]);
await expect(200, "host publishes queue titles", `${room}/queue`, host, "PUT", ["Song"]);
assert.deepEqual(await expect(200, "guest reads queue titles", `${room}/queue`, guest), ["Song"]);
await expect(401, "other guest cannot read slot", slot, other);
await expect(401, "conflicting join rejected", slot, other, "PUT", { uid: "other" });
await expect(200, "guest heartbeat", `${slot}/seen`, guest, "PUT", timestamp);
await expect(401, "heartbeat rate limit", `${slot}/seen`, guest, "PUT", timestamp);
const search = { seq: 1, kind: "search", value: "music", at: timestamp };
await expect(401, "oversized query rejected", `${slot}/request`, guest, "PUT", { ...search, value: "x".repeat(81) });
await expect(401, "guest cannot add fields", `${slot}/request`, guest, "PUT", { ...search, extra: true });
await expect(200, "search request accepted", `${slot}/request`, guest, "PUT", search);
await expect(401, "pending request cannot be replaced", `${slot}/request`, guest, "PUT", { ...search, seq: 2 });
await expect(401, "guest cannot forge reply", `${slot}/reply`, guest, "PUT", { seq: 1, message: "fake" });
await expect(401, "reply rejects other fields", `${slot}/reply`, host, "PUT", { seq: 1, message: "results", extra: true });
await expect(200, "host replies", `${slot}/reply`, host, "PUT", { seq: 1, message: "results", songs: [{ id: "dQw4w9WgXcQ", title: "Song", artist: "" }] });
await expect(401, "request cooldown", `${slot}/request`, guest, "PUT", { ...search, seq: 2 });
await setTimeout(3100);
await expect(401, "partial update cannot reuse a stale timestamp", `${slot}/request/seq`, guest, "PUT", 2);
await expect(401, "bad video ID rejected", `${slot}/request`, guest, "PUT", { ...search, seq: 2, kind: "request", value: "bad" });
await expect(200, "song request transmitted", `${slot}/request`, guest, "PUT", { ...search, seq: 2, kind: "request", value: "dQw4w9WgXcQ" });
await expect(200, "host publishes keyed queue", `${room}/queue`, host, "PUT", [{ key: "0123abcd", title: "Song" }]);
await expect(401, "queue entry rejects other fields", `${room}/queue`, host, "PUT", [{ key: "0123abcd", title: "Song", extra: true }]);
await expect(401, "queue entry needs a valid key", `${room}/queue`, host, "PUT", [{ key: "bad", title: "Song" }]);
const long = Array.from({ length: 100 }, (_, i) => ({ key: i.toString(16).padStart(8, "0"), title: "Song" }));
await expect(200, "host publishes a hundred songs with its stamp", room, host, "PATCH", { queue: long, "stamp/q": 1 });
await expect(401, "queue stops at a hundred songs", `${room}/queue/100`, host, "PUT", long[0]);
await expect(200, "guest reads the stamp", `${room}/stamp`, guest);
await expect(401, "guest cannot write the stamp", `${room}/stamp/q`, guest, "PUT", 2);
await expect(200, "host reads only the slots", `${room}/slots`, host);
await expect(200, "host empties the queue", room, host, "PATCH", { queue: null, "stamp/q": 2 });
const answered = seq => expect(200, "host answers queue edit", `${slot}/reply`, host, "PUT", { seq, message: "ok" });
await answered(2);
await setTimeout(3100);
await expect(401, "bad remove key rejected", `${slot}/request`, guest, "PUT", { ...search, seq: 3, kind: "remove", value: "bad" });
await expect(200, "remove request accepted", `${slot}/request`, guest, "PUT", { ...search, seq: 3, kind: "remove", value: "0123abcd" });
await answered(3);
await setTimeout(3100);
await expect(401, "bad move value rejected", `${slot}/request`, guest, "PUT", { ...search, seq: 4, kind: "move", value: "0123abcd" });
await expect(200, "move request accepted", `${slot}/request`, guest, "PUT", { ...search, seq: 4, kind: "move", value: "0123abcd:89abcdef" });
await answered(4);
await setTimeout(3100);
await expect(200, "playlist search accepted", `${slot}/request`, guest, "PUT", { ...search, seq: 5, kind: "playlists" });
const playlist = { id: "VLPL0123456789", title: "Drive", subtitle: "someone" };
await expect(401, "playlist reply rejects other fields", `${slot}/reply`, host, "PUT", { seq: 5, message: "ok", playlists: [{ ...playlist, extra: true }] });
await expect(200, "host replies with playlists", `${slot}/reply`, host, "PUT", { seq: 5, message: "ok", playlists: [playlist] });
await setTimeout(3100);
await expect(401, "bad playlist page rejected", `${slot}/request`, guest, "PUT", { ...search, seq: 6, kind: "tracks", value: "VLPL0123456789" });
await expect(200, "playlist page accepted", `${slot}/request`, guest, "PUT", { ...search, seq: 6, kind: "tracks", value: "VLPL0123456789:12" });
await expect(401, "song rejects other fields", `${slot}/reply`, host, "PUT", { seq: 6, message: "ok", songs: [{ id: "dQw4w9WgXcQ", title: "Song", artist: "", quality: "checking" }] });
await expect(200, "host replies with a page", `${slot}/reply`, host, "PUT", { seq: 6, message: "ok", more: true, songs: [{ id: "dQw4w9WgXcQ", title: "Song", artist: "" }] });
await setTimeout(3100);
await expect(401, "add all needs a playlist ID", `${slot}/request`, guest, "PUT", { ...search, seq: 7, kind: "addall", value: "a/b" });
await expect(200, "add all accepted", `${slot}/request`, guest, "PUT", { ...search, seq: 7, kind: "addall", value: "VLPL0123456789" });
await expect(401, "non-owner cannot close room", room, other, "DELETE");
await expect(200, "host closes room", "", host, "PATCH", { [room]: null, [pointer]: null });
await expect(401, "closed room unreadable", `${room}/expires`, guest);

const started = Date.now() + 60_000;
await expect(200, "host creates extendable room", "", host, "PATCH", { [room]: { owner: "host", expires: started }, [pointer]: room.slice(6) });
await expect(200, "host extends live room", `${room}/expires`, host, "PUT", started + 60_000);
await expect(401, "guest cannot extend room", `${room}/expires`, guest, "PUT", started + 120_000);
await expect(401, "expiry cannot be shortened", `${room}/expires`, host, "PUT", started);
await expect(401, "extension is bounded", `${room}/expires`, host, "PUT", Date.now() + 3_000_000);
await expect(200, "host closes extended room", "", host, "PATCH", { [room]: null, [pointer]: null });

const expiresSoon = Date.now() + 1700;
await expect(200, "host creates short-lived room", "", host, "PATCH", { [room]: { owner: "host", expires: expiresSoon }, [pointer]: room.slice(6) });
await setTimeout(1800);
await expect(401, "expired room rejects new guests", slot, guest, "PUT", { uid: "guest" });
await expect(401, "expired room cannot be revived", `${room}/expires`, host, "PUT", Date.now() + 60_000);
const replacementId = "b".repeat(32);
const replacement = `rooms/${replacementId}`;
await expect(200, "replace expired room atomically", "", host, "PATCH", {
  [room]: null,
  [replacement]: { owner: "host", expires: Date.now() + 60_000 },
  [pointer]: replacementId,
});
assert.equal(await expect(200, "owner reads current room ID", pointer, host), replacementId);
await expect(401, "guest cannot read room index", pointer, guest);
await expect(401, "stale close cannot clear current room", "", host, "PATCH", { [room]: null, [pointer]: null });
await expect(200, "guest can join replacement in the twelfth seat", `${replacement}/slots/11`, guest, "PUT", { uid: "guest" });
console.log(`PASS: ${assertions} Firebase rule assertions`);
