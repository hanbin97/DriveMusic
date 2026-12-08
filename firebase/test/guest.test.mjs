import assert from "node:assert/strict";
import test from "node:test";
import { setImmediate } from "node:timers/promises";

class Element {
  children = [];
  textContent = "";
  value = "";
  classList = { add() {}, remove() {} };
  append(...children) { this.children.push(...children); }
  replaceChildren(...children) { this.children = children; }
  attributes = {};
  setAttribute(name, value) { this.attributes[name] = value; }
  getAttribute(name) { return this.attributes[name]; }
  remove() { this.removed = true; }
  querySelectorAll(tag) {
    return this.children.flatMap(child => child.tag === tag ? [child] : child.querySelectorAll(tag));
  }
}

test("QR invite joins anonymously, searches, submits and shows the host queue", async () => {
  const elements = new Map();
  let room = "a".repeat(32);
  const storage = new Map();
  const element = id => {
    if (!elements.has(id)) elements.set(id, new Element());
    return elements.get(id);
  };
  globalThis.document = {
    getElementById: element,
    createElement: tag => Object.assign(new Element(), { tag }),
  };
  globalThis.location = { hash: "#" + room };
  globalThis.window = { addEventListener() {}, confirm: () => true };
  globalThis.localStorage = { getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value) };
  const originalTimeout = globalThis.setTimeout;
  const originalFetch = globalThis.fetch;
  const replyPollIntervals = [];
  globalThis.setTimeout = (callback, delay, ...args) => {
    if (delay < 2000) {
      replyPollIntervals.push(delay);
      queueMicrotask(() => callback(...args));
      return;
    }
    return originalTimeout(callback, delay, ...args).unref();
  };
  let slot = null;
  let searchReply = null;
  let searchReads = 0;
  let signups = 0;
  let refreshes = 0;
  const kinds = [];
  globalThis.fetch = async (address, options) => {
    const url = new URL(address, "https://project.web.app");
    const body = options.body instanceof URLSearchParams ? options.body : options.body ? JSON.parse(options.body) : null;
    const respond = (value, status = 200) => ({ ok: status === 200, status, json: async () => value });
    if (url.pathname === "/__/firebase/init.json") {
      return respond({ apiKey: "a".repeat(39), databaseURL: "https://project.firebaseio.com" });
    }
    if (url.hostname === "identitytoolkit.googleapis.com") {
      signups++;
      assert.deepEqual(body, { returnSecureToken: true });
      return respond({ idToken: "guest-token", localId: "guest", refreshToken: "refresh" });
    }
    if (url.hostname === "securetoken.googleapis.com") {
      refreshes++;
      assert.equal(body.get("refresh_token"), "refresh");
      return respond({ user_id: "guest", id_token: "guest-token", refresh_token: "refresh" });
    }
    assert.equal(url.hostname, "project.firebaseio.com");
    assert.equal(url.searchParams.get("auth"), "guest-token");
    assert.ok(url.pathname.startsWith(`/rooms/${room}/`));
    const path = url.pathname.split("/").slice(3).join("/");
    if (path === "expires.json") return respond(Date.now() + 60_000);
    if (path === "stamp.json") return respond({ q: 1 });
    if (path === "queue.json") {
      return respond([{ key: "00000001", title: "호스트 곡" }, { key: "00000002", title: "대기 곡" }]);
    }
    if (path === "slots/0.json") {
      if (options.method === "PUT") slot = body;
      if (searchReply && ++searchReads === 3) {
        slot.reply = searchReply;
        searchReply = null;
      }
      return slot ? respond(slot) : respond(null, 401);
    }
    if (path === "slots/0/seen.json") return respond(Date.now());
    if (path === "slots/0/request.json") {
      kinds.push(body.kind);
      slot.request = body;
      if (body.kind === "search") {
        searchReply = { seq: body.seq, message: "검색 결과", songs: [{ id: "dQw4w9WgXcQ", title: "검색곡" }] };
      } else if (body.kind === "playlists") {
        slot.reply = { seq: body.seq, message: "플레이리스트", playlists: [{ id: "VLPL0123456789", title: "드라이브 모음", subtitle: "누군가" }] };
      } else if (body.kind === "tracks") {
        const first = body.value.endsWith(":0");
        slot.reply = { seq: body.seq, message: "수록곡", more: first, songs: [{ id: "dQw4w9WgXcQ", title: first ? "첫 곡" : "다음 곡" }] };
      } else {
        slot.reply = { seq: body.seq, message: "신청곡을 대기열에 추가했습니다." };
      }
      return respond(body);
    }
    if (/^slots\/[1-9][0-9]?\.json$/.test(path)) return respond(null, 401);
    assert.fail("Unexpected guest API path");
  };

  try {
    await import("../public/guest.mjs");
    await setImmediate();
    assert.match(element("connection").textContent, /연결되었습니다/);
    assert.equal(element("queue").children[0].children[0].textContent, "호스트 곡");
    // The playing entry has no controls; the waiting one can be moved and removed.
    assert.equal(element("queue").children[0].querySelectorAll("button").length, 0);
    assert.deepEqual(element("queue").children[1].querySelectorAll("button").map(button => button.textContent), ["✕", "≡"]);
    element("query").value = "검색어";
    element("search").onsubmit({ preventDefault() {} });
    await setImmediate();
    const [listen, request] = element("songs").querySelectorAll("button");
    assert.equal(request.textContent, "신청");
    listen.onclick();
    const frame = element("songs").children[0].children.at(-1);
    assert.match(frame.attributes.src, /youtube-nocookie\.com\/embed\/dQw4w9WgXcQ/);
    listen.onclick();
    assert.ok(frame.removed);
    assert.deepEqual(replyPollIntervals, [400, 800]);
    request.onclick();
    await setImmediate();
    assert.deepEqual(kinds, ["search", "request"]);
    assert.equal(element("result-status").textContent, "신청곡을 대기열에 추가했습니다.");
    // The edit waits for the guest rate limit, which the fake clock below lets pass.
    slot.request.at = 0;
    element("queue").children[1].querySelectorAll("button")[0].onclick();
    await setImmediate();
    assert.deepEqual(kinds, ["search", "request", "remove"]);
    assert.equal(slot.request.value, "00000002");
    // The library tab searches once, opens a playlist and pages through it.
    slot.request.at = 0;
    element("tab-library").onclick();
    await setImmediate();
    assert.equal(element("panel-search").hidden, true);
    assert.equal(kinds.at(-1), "playlists");
    slot.request.at = 0;
    element("playlists").children[0].children[0].onclick();
    await setImmediate();
    assert.equal(slot.request.value, "VLPL0123456789:0");
    assert.equal(element("tracks").children.length, 1);
    assert.equal(element("more").hidden, false);
    slot.request.at = 0;
    element("more").onclick();
    await setImmediate();
    assert.equal(slot.request.value, "VLPL0123456789:1");
    assert.equal(element("tracks").children.length, 2);
    assert.equal(element("more").hidden, true);
    // Adding the whole playlist shows its result on the button.
    slot.request.at = 0;
    assert.equal(element("add-all").hidden, false);
    element("add-all").onclick();
    await setImmediate();
    assert.equal(slot.request.kind, "addall");
    assert.equal(slot.request.value, "VLPL0123456789");
    assert.equal(element("add-all").textContent, "신청곡을 대기열에 추가했습니다.");
    room = "b".repeat(32);
    slot = null;
    globalThis.location.hash = "#" + room;
    const [key, value] = [...storage.entries()][0];
    storage.set(key, JSON.stringify({ ...JSON.parse(value), expires: 0 }));
    await import("../public/guest.mjs?second-room");
    await setImmediate();
    assert.equal(signups, 1);
    assert.equal(refreshes, 1);
    assert.equal(slot.uid, "guest");
  } finally {
    globalThis.fetch = originalFetch;
    globalThis.setTimeout = originalTimeout;
  }
});
