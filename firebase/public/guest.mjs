import { databaseOrigin, inviteId, makeRequest, pending, requestDelay, safeSongs } from "./room.mjs";

const find = id => document.getElementById(id);
const connection = find("connection");
const status = find("result-status");
const resultSongs = find("songs");
const resultArtists = find("artists");
const query = find("query");
const retry = find("retry");
const controls = [query, find("search-button"), find("popular")];
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
let database;
let apiKey;
let identityKey;
let identity;
let authenticating;
let session;
let active = false;
let busy = false;

function setControls() {
  for (const element of [...controls, ...resultSongs.querySelectorAll("button"), ...resultArtists.querySelectorAll("button")]) {
    element.disabled = !active || busy;
  }
}

async function json(url, method = "GET", body) {
  try {
    const response = await fetch(url, {
      method,
      body: body instanceof URLSearchParams || body === undefined ? body : JSON.stringify(body),
      headers: body === undefined || body instanceof URLSearchParams ? undefined : { "Content-Type": "application/json" },
      cache: "no-store",
      redirect: "error",
      referrerPolicy: "no-referrer",
      signal: AbortSignal.timeout(8000),
    });
    return response.ok ? { ok: true, value: await response.json() } : { ok: false, status: response.status, error: (await response.json().catch(() => null))?.error?.message };
  } catch {
    throw new Error("네트워크 연결을 확인하고 다시 시도하세요.");
  }
}

async function db(path, method, body) {
  await authenticate();
  return json(`${database}/rooms/${session.room}/${path}.json?auth=${encodeURIComponent(identity.token)}`, method, body);
}

async function renewIdentity(allowSignup) {
  if (identity?.refresh) {
    const result = await json(`https://securetoken.googleapis.com/v1/token?key=${apiKey}`, "POST",
      new URLSearchParams({ grant_type: "refresh_token", refresh_token: identity.refresh }));
    if (result.ok && result.value.user_id === identity.uid) {
      identity = { uid: result.value.user_id, token: result.value.id_token, refresh: result.value.refresh_token };
    } else if (allowSignup && ["USER_NOT_FOUND", "TOKEN_EXPIRED", "INVALID_REFRESH_TOKEN"].includes(result.error)) {
      identity = null;
    } else {
      throw new Error("참여 인증을 갱신하지 못했습니다. 다시 시도하세요.");
    }
  }
  if (!identity?.refresh) {
    if (!allowSignup) throw new Error("참여 인증이 만료되었습니다. 다시 참여하세요.");
    const result = await json(`https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${apiKey}`, "POST", { returnSecureToken: true });
    if (!result.ok) throw new Error("참여 인증에 실패했습니다.");
    identity = { uid: result.value.localId, token: result.value.idToken, refresh: result.value.refreshToken };
  }
  identity.expires = Date.now() + 55 * 60000;
  try { localStorage.setItem(identityKey, JSON.stringify(identity)); } catch { /* Storage can be disabled. */ }
}

async function authenticate(allowSignup = false) {
  if (identity?.token && identity.expires > Date.now()) return;
  authenticating ??= renewIdentity(allowSignup).finally(() => { authenticating = undefined; });
  await authenticating;
}

const slotRequest = (child = "", method, body) => db(`slots/${session.slot}${child}`, method, body);

async function connect() {
  const room = inviteId(location.hash);
  const config = await json("/__/firebase/init.json");
  if (!config.ok || !/^[A-Za-z0-9_-]{20,100}$/.test(config.value.apiKey)) throw new Error("Firebase Hosting 설정을 확인하세요.");
  database = databaseOrigin(config.value.databaseURL);
  apiKey = config.value.apiKey;
  identityKey = `drivemusic:guest:${database}`;
  try { identity = JSON.parse(localStorage.getItem(identityKey)); } catch { identity = null; }
  session = { room };
  await authenticate(true);
  const expiry = await db("expires");
  if (!expiry.ok || typeof expiry.value !== "number") throw new Error("참여 방이 종료되었거나 링크가 잘못되었습니다.");
  const slots = Array.from({ length: 12 }, (_, index) => index);
  const existing = await Promise.all(slots.map(index => db(`slots/${index}`)));
  session.slot = slots.find(index => existing[index].value?.uid === identity.uid);
  for (const index of slots) {
    if (session.slot !== undefined) break;
    const joined = await db(`slots/${index}`, "PUT", { uid: identity.uid });
    if (joined.ok) {
      session.slot = index;
    } else if ([401, 403].includes(joined.status)) {
      const current = await db(`slots/${index}`);
      if (current.ok && current.value?.uid === identity.uid) session.slot = index;
    } else {
      throw new Error("참여 상태를 확인하지 못했습니다.");
    }
  }
  if (session.slot === undefined) throw new Error("이 방의 참여 인원이 가득 찼습니다.");
  const snapshot = await slotRequest();
  if (!snapshot.ok) throw new Error("참여 상태를 확인하지 못했습니다.");
  active = true;
  connection.textContent = "참여 방에 연결되었습니다.";
  void heartbeat();
  void refreshQueue();
  if (pending(snapshot.value)) {
    busy = true;
    try { await waitForReply(snapshot.value.request.seq); }
    catch (error) { status.textContent = error.message; }
    finally { busy = false; }
  } else if (snapshot.value?.reply) {
    show(snapshot.value.reply, snapshot.value.request?.kind);
  }
  setControls();
}

async function refreshQueue() {
  const list = find("queue");
  while (active) {
    try {
      const result = await db("queue");
      if (result.ok) {
        const rows = Array.isArray(result.value) ? result.value.filter(title => typeof title === "string").slice(0, 12) : [];
        list.replaceChildren(...(rows.length ? rows : ["대기 중인 곡이 없습니다."]).map(title => {
          const row = document.createElement("li");
          row.textContent = title;
          return row;
        }));
      }
    } catch {
      // A temporary connection error preserves the last visible queue.
    }
    await sleep(6000);
  }
}

async function heartbeat() {
  while (active) {
    try {
      const result = await slotRequest("/seen", "PUT", { ".sv": "timestamp" });
      if (!result.ok && !(await db("expires")).ok) {
        active = false;
        connection.textContent = "참여 방이 종료되었습니다.";
        setControls();
      }
    } catch {
      // Retry on the next heartbeat.
    }
    await sleep(30000);
  }
}

function show(reply, kind) {
  status.textContent = reply.message || "응답을 받았습니다.";
  if (kind === "request") return;
  resultSongs.replaceChildren();
  resultArtists.replaceChildren();
  for (const artist of Array.isArray(reply.artists) ? reply.artists.slice(0, 8) : []) {
    if (typeof artist !== "string") continue;
    const row = document.createElement("li");
    const button = document.createElement("button");
    button.textContent = artist;
    button.onclick = () => { query.value = artist; void submit("search", artist); };
    row.append(button);
    resultArtists.append(row);
  }
  for (const song of safeSongs(reply)) {
    const row = document.createElement("li");
    const title = document.createElement("span");
    const artist = document.createElement("small");
    title.textContent = song.title;
    artist.textContent = song.artist || "";
    title.append(artist);
    const button = document.createElement("button");
    button.textContent = "신청";
    button.setAttribute("aria-label", `${song.title} 신청`);
    button.onclick = () => void submit("request", song.id);
    row.append(title, button);
    resultSongs.append(row);
  }
}

async function waitForReply(seq) {
  const until = Date.now() + 30000;
  let pollInterval = 400;
  while (active && Date.now() < until) {
    const snapshot = await slotRequest();
    if (!snapshot.ok) throw new Error("참여 방과 연결이 끊겼습니다.");
    if (snapshot.value?.reply?.seq === seq) {
      show(snapshot.value.reply, snapshot.value.request.kind);
      return;
    }
    await sleep(pollInterval);
    pollInterval = Math.min(pollInterval * 2, 2000);
  }
  throw new Error("호스트 응답을 기다리는 중입니다. 잠시 후 다시 시도하세요.");
}

async function submit(kind, value) {
  if (busy || !active || (kind === "search" && !value.trim())) return;
  busy = true;
  setControls();
  status.textContent = "호스트 응답을 기다리는 중입니다.";
  try {
    const snapshot = await slotRequest();
    if (!snapshot.ok) throw new Error("참여 방과 연결이 끊겼습니다.");
    if (pending(snapshot.value)) {
      await waitForReply(snapshot.value.request.seq);
      return;
    }
    const request = makeRequest(snapshot.value?.request, kind, value);
    const cooldown = requestDelay(snapshot.value?.request);
    if (cooldown > 0) await sleep(cooldown);
    if (!active) throw new Error("참여 방이 종료되었습니다.");
    const sent = await slotRequest("/request", "PUT", request);
    if (!sent.ok) throw new Error("요청을 보내지 못했습니다. 잠시 후 다시 시도하세요.");
    await waitForReply(request.seq);
  } catch (error) {
    status.textContent = error.message;
  } finally {
    busy = false;
    setControls();
  }
}

find("search").onsubmit = event => { event.preventDefault(); void submit("search", query.value); };
find("popular").onclick = () => void submit("popular", "KR");
retry.onclick = () => location.reload();
window.addEventListener("hashchange", () => location.reload());
connect().catch(error => {
  connection.textContent = error.message;
  retry.hidden = false;
});
