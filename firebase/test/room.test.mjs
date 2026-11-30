import test from "node:test";
import assert from "node:assert/strict";
import { databaseOrigin, inviteId, makeRequest, pending, requestDelay, safeSongs } from "../public/room.mjs";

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
  assert.throws(() => makeRequest({ seq: 200 }, "popular", "KR"));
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
