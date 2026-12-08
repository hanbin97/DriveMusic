import test from "node:test";
import assert from "node:assert/strict";
import { databaseOrigin, inviteId, makeRequest, pending, previewUrl, requestDelay, safePlaylists, safeQueue, safeSongs, qualityLabel } from "../public/room.mjs";

test("invite and database inputs are restricted to their expected origins", () => {
  assert.equal(inviteId("#" + "a".repeat(32)), "a".repeat(32));
  assert.throws(() => inviteId("#room/slots"));
  assert.equal(databaseOrigin("https://music.asia-southeast1.firebasedatabase.app/"), "https://music.asia-southeast1.firebasedatabase.app");
  for (const url of ["http://music.firebaseio.com", "https://music.firebaseio.com.example.org", "https://evil@music.firebaseio.com", "https://music.firebaseio.com/data"]) {
    assert.throws(() => databaseOrigin(url));
  }
});

test("request sequence, limits and pending response are matched", () => {
  const next = makeRequest({ seq: 2 }, "search", " 음악 ");
  assert.deepEqual(next, { seq: 3, kind: "search", value: "음악", at: { ".sv": "timestamp" } });
  assert.equal(pending({ request: next, reply: { seq: 2 } }), next);
  assert.equal(pending({ request: next, reply: { seq: 3 } }), null);
  assert.throws(() => makeRequest({ seq: 2000 }, "playlists", "drive"));
  assert.throws(() => makeRequest(null, "request", "https://example.com"));
  assert.throws(() => makeRequest(null, "search", "a".repeat(81)));
});

test("only bounded song data with valid IDs reaches the UI", () => {
  const valid = { id: "dQw4w9WgXcQ", title: "Song" };
  assert.deepEqual(safeSongs({ songs: [null, { id: "bad" }, valid] }), [valid]);
  assert.equal(safeSongs({ songs: Array(24).fill(valid) }).length, 12);
});

test("an immediate request waits for the existing guest rate limit", () => {
  assert.equal(requestDelay(null, 1500), 0);
  assert.equal(requestDelay({ at: 1000 }, 1500), 2600);
  assert.equal(requestDelay({ at: 1000 }, 4100), 0);
  assert.equal(requestDelay({ at: 1500 }, 1000), 3100);
});

test("queue edits, queue entries and preview links are validated", () => {
  assert.equal(makeRequest(null, "remove", "0123abcd").value, "0123abcd");
  assert.equal(makeRequest(null, "move", "0123abcd:89abcdef").kind, "move");
  assert.throws(() => makeRequest(null, "remove", "nope"));
  assert.throws(() => makeRequest(null, "move", "0123abcd"));
  assert.deepEqual(safeQueue([{ key: "0123abcd", title: "A" }, { key: "bad", title: "B" }, null, "Old host"]),
    [{ key: "0123abcd", title: "A" }, { title: "Old host" }]);
  assert.deepEqual(safeQueue(null), []);
  assert.match(previewUrl("dQw4w9WgXcQ"), /^https:\/\/www\.youtube-nocookie\.com\/embed\/dQw4w9WgXcQ\?/);
  assert.throws(() => previewUrl("../watch?v=x"));
});

test("quality badges accept only known values", () => {
  assert.equal(qualityLabel("premium"), "Premium 고음질");
  assert.equal(qualityLabel("normal", true), "일반 음질 예상");
  assert.equal(qualityLabel("low"), "저음질");
  assert.equal(makeRequest(null, "addall", "VLPL0123456789").kind, "addall");
  assert.throws(() => makeRequest(null, "addall", "../x"));
  assert.equal(qualityLabel("checking"), "음질 확인 중");
  assert.equal(qualityLabel("checking", true), "");
  assert.equal(qualityLabel("toString"), qualityLabel(undefined));
  assert.deepEqual(safeQueue([{ key: "0123abcd", title: "A", quality: "premium" }, { key: "89abcdef", title: "B", quality: "<b>" }]),
    [{ key: "0123abcd", title: "A", quality: "premium" }, { key: "89abcdef", title: "B" }]);
});

test("playlist requests and results are validated", () => {
  assert.equal(makeRequest(null, "tracks", "VLPL0123456789:12").kind, "tracks");
  assert.throws(() => makeRequest(null, "tracks", "VLPL0123456789"));
  assert.throws(() => makeRequest(null, "tracks", "../x:0"));
  const valid = { id: "VLPL0123456789", title: "Drive", subtitle: "" };
  assert.deepEqual(safePlaylists({ playlists: [null, { id: "a/b", title: "x" }, valid] }), [valid]);
  assert.deepEqual(safePlaylists({}), []);
});
