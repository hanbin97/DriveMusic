import { databaseOrigin, inviteId, makeRequest, pending, previewUrl, requestDelay, safePlaylists, safeQueue, safeSongs } from "./room.mjs?v=7";

const find = id => document.getElementById(id);
const connection = find("connection");
const status = find("result-status");
const resultSongs = find("songs");
const query = find("query");
const libraryStatus = find("library-status");
const libraryQuery = find("library-query");
const playlistList = find("playlists");
const playlistView = find("playlist");
const trackList = find("tracks");
const more = find("more");
const addAll = find("add-all");
const retry = find("retry");
const queueList = find("queue");
const queueStatus = find("queue-status");
const queueHelp = find("queue-help");
const controls = [query, find("search-button"), libraryQuery, find("library-button"), more, addAll];
const firstPlaylistQuery = "드라이브";
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
let database;
let apiKey;
let identityKey;
let identity;
let authenticating;
let session;
let active = false;
let busy = false;
let queueShown = "";
// The last downloaded queue, with the stamp number it belongs to.
let queueData = { q: undefined, list: null };
let queueOpen = false;
let dragging = false;
let closePreview = () => {};
let previewing;
let libraryOpened = false;
let openedList;
let loadedTracks = 0;

function setControls() {
  for (const element of [...controls, ...[resultSongs, playlistList, trackList, queueList].flatMap(list => [...list.querySelectorAll("button")])]) {
    // Listening to a preview does not talk to the host, so it never has to wait.
    element.disabled = element.className !== "preview" && (!active || busy);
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
  } else if (snapshot.value?.reply && (snapshot.value.reply.songs || snapshot.value.reply.playlists ||
      !["search", "playlists"].includes(snapshot.value.request?.kind))) {
    // The host drops old result lists, so a late reload has nothing to restore.
    // Playlist pages and additions belong to a screen that a reload has closed.
    if (!["tracks", "addall"].includes(snapshot.value.request?.kind)) show(snapshot.value.reply, snapshot.value.request);
  }
  setControls();
}

async function refreshQueue() {
  let waited = 0;
  while (active) {
    // Looked at less often while the queue is not on screen: only its tab count shows then.
    if (!document.hidden && (queueOpen || waited >= 12000 || queueData.q === undefined)) {
      waited = 0;
      try {
        await loadQueue();
      } catch {
        // A temporary connection error preserves the last visible queue.
      }
    }
    await sleep(3000);
    waited += 3000;
  }
}

// Only the small stamp is read each time; the queue is downloaded when its number has changed.
async function loadQueue(force = false) {
  const stamp = await db("stamp");
  if (!stamp.ok) return;
  const next = { ...queueData, q: stamp.value?.q ?? null };
  if (force || next.q !== queueData.q) {
    const list = await db("queue");
    if (!list.ok) return;
    next.list = list.value;
  }
  // Redrawing would pull the row out from under a finger, or undo a move still being sent.
  if (dragging || (busy && !force)) return;
  queueData = next;
  const entries = safeQueue(next.list);
  const signature = JSON.stringify(entries);
  if (!force && signature === queueShown) return;
  queueShown = signature;
  renderQueue(entries);
}

function renderQueue(entries) {
  find("queue-tab-label").textContent = entries.length ? `대기열 ${entries.length}` : "대기열";
  queueHelp.hidden = !entries.slice(1).some(entry => entry.key);
  if (!entries.length) {
    const row = document.createElement("li");
    row.textContent = "대기 중인 곡이 없습니다.";
    queueList.replaceChildren(row);
    return;
  }
  queueList.replaceChildren(...entries.map((entry, index) => {
    const row = document.createElement("li");
    const title = document.createElement("span");
    title.textContent = entry.title;
    if (!entry.key) {
      row.append(title);
      return row;
    }
    row.setAttribute("data-key", entry.key);
    // The first entry is the one playing now: it stays where it is.
    if (index === 0) {
      const info = document.createElement("small");
      info.textContent = "재생 중";
      title.append(info);
      row.append(title);
      return row;
    }
    const handle = document.createElement("button");
    handle.type = "button";
    handle.className = "handle";
    handle.textContent = "≡";
    handle.setAttribute("aria-label", `${entry.title} 순서 바꾸기. 위아래 화살표 키로도 옮깁니다.`);
    handle.onpointerdown = event => startDrag(event, row);
    handle.onkeydown = event => moveByKey(event, row);
    const remove = document.createElement("button");
    remove.type = "button";
    remove.className = "remove";
    remove.textContent = "✕";
    remove.setAttribute("aria-label", `${entry.title} 제거`);
    remove.onclick = () => {
      if (window.confirm(`‘${entry.title}’ 곡을 대기열에서 뺄까요?`)) void editQueue("remove", entry.key);
    };
    handle.disabled = remove.disabled = busy;
    row.append(title, remove, handle);
    return row;
  }));
}

const keyOf = row => row?.getAttribute("data-key");

function sendMove(row, before) {
  const after = keyOf(row.previousElementSibling);
  if (after && after !== before) void editQueue("move", `${keyOf(row)}:${after}`);
}

function startDrag(event, row) {
  if (busy || !active || dragging) return;
  event.preventDefault();
  dragging = true;
  const before = keyOf(row.previousElementSibling);
  const original = [...queueList.children];
  const middle = element => {
    const box = element.getBoundingClientRect();
    return box.top + box.height / 2;
  };
  row.classList.add("dragging");
  let pointer = event.clientY;
  const place = y => {
    // The first row is the playing one and nothing goes above it.
    while (row.previousElementSibling?.previousElementSibling && y < middle(row.previousElementSibling)) {
      queueList.insertBefore(row.previousElementSibling, row.nextElementSibling);
    }
    while (row.nextElementSibling && y > middle(row.nextElementSibling)) {
      queueList.insertBefore(row.nextElementSibling, row);
    }
  };
  const follow = move => {
    if (move.pointerId !== event.pointerId) return;
    pointer = move.clientY;
    place(pointer);
  };
  // Keeps scrolling while the row is held near an edge, so a long queue can be crossed.
  const scroller = setInterval(() => {
    const step = pointer < 70 ? -14 : pointer > window.innerHeight - 110 ? 14 : 0;
    if (!step) return;
    window.scrollBy(0, step);
    place(pointer);
  }, 30);
  const finish = end => {
    if (end.pointerId !== event.pointerId) return;
    window.removeEventListener("pointermove", follow);
    window.removeEventListener("pointerup", finish);
    window.removeEventListener("pointercancel", finish);
    clearInterval(scroller);
    row.classList.remove("dragging");
    dragging = false;
    if (end.type === "pointercancel") queueList.replaceChildren(...original);
    else sendMove(row, before);
  };
  window.addEventListener("pointermove", follow);
  window.addEventListener("pointerup", finish);
  window.addEventListener("pointercancel", finish);
}

function moveByKey(event, row) {
  const up = event.key === "ArrowUp";
  if ((!up && event.key !== "ArrowDown") || busy || !active) return;
  event.preventDefault();
  const rows = [...queueList.children];
  const index = rows.indexOf(row);
  const target = up ? index - 1 : index + 1;
  if (target < 1 || target >= rows.length) return;
  const before = keyOf(row.previousElementSibling);
  queueList.insertBefore(row, up ? rows[target] : rows[target].nextElementSibling);
  sendMove(row, before);
}

async function editQueue(kind, value) {
  if (busy || !active) return;
  queueStatus.textContent = "반영하는 중입니다.";
  await submit(kind, value, queueStatus);
  try { await loadQueue(true); } catch { queueShown = ""; }
  setControls();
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

function preview(song, row, button) {
  const wasOpen = previewing === button;
  closePreview();
  if (wasOpen) return;
  const frame = document.createElement("iframe");
  // YouTube refuses to play without knowing the embedding site. Only the origin is sent, never the room.
  frame.setAttribute("referrerpolicy", "strict-origin-when-cross-origin");
  frame.setAttribute("allow", "autoplay; encrypted-media");
  frame.setAttribute("title", `${song.title} 미리듣기`);
  frame.setAttribute("src", previewUrl(song.id));
  row.append(frame);
  button.textContent = "■";
  previewing = button;
  closePreview = () => {
    frame.remove();
    button.textContent = "▶";
    previewing = undefined;
    closePreview = () => {};
  };
}

function songRow(song, notice) {
  const row = document.createElement("li");
  const title = document.createElement("span");
  const artist = document.createElement("small");
  title.textContent = song.title;
  artist.textContent = song.artist || "";
  title.append(artist);
  const listen = document.createElement("button");
  listen.type = "button";
  listen.className = "preview";
  listen.textContent = "▶";
  listen.setAttribute("aria-label", `${song.title} 미리듣기`);
  listen.onclick = () => preview(song, row, listen);
  const button = document.createElement("button");
  button.type = "button";
  button.className = "add";
  button.textContent = "신청";
  button.setAttribute("aria-label", `${song.title} 신청`);
  button.onclick = () => void submit("request", song.id, notice);
  row.append(title, listen, button);
  return row;
}

function resetAddAll() {
  addAll.textContent = "대기열에 모두 추가";
  addAll.classList.remove("done");
}

// The button itself shows that it was pressed: sending, then the result for a moment.
async function addWholePlaylist() {
  if (busy || !active || !openedList) return;
  const list = openedList;
  addAll.textContent = "추가하는 중…";
  const reply = await submit("addall", list, libraryStatus);
  if (list !== openedList) return;
  if (!reply) {
    resetAddAll();
    return;
  }
  addAll.textContent = reply.message;
  addAll.classList.add("done");
  await sleep(2500);
  if (list === openedList) resetAddAll();
}

function showPlaylists() {
  closePreview();
  openedList = undefined;
  playlistView.hidden = true;
  playlistList.hidden = false;
  libraryStatus.textContent = "";
}

async function openPlaylist(list) {
  if (busy || !active) return;
  closePreview();
  openedList = list.id;
  loadedTracks = 0;
  find("playlist-title").textContent = list.title;
  trackList.replaceChildren();
  more.hidden = true;
  addAll.hidden = true;
  resetAddAll();
  playlistList.hidden = true;
  playlistView.hidden = false;
  await submit("tracks", `${list.id}:0`, libraryStatus);
}

function show(reply, request, notice) {
  const kind = request?.kind;
  if (kind === "remove" || kind === "move") {
    queueStatus.textContent = reply.message || "";
    return;
  }
  if (kind === "request" || kind === "addall") {
    (notice || status).textContent = reply.message || "";
    return;
  }
  if (kind === "playlists") {
    showPlaylists();
    libraryOpened = true;
    libraryStatus.textContent = reply.message || "";
    playlistList.replaceChildren(...safePlaylists(reply).map(list => {
      const row = document.createElement("li");
      const button = document.createElement("button");
      button.type = "button";
      button.textContent = list.title;
      const subtitle = document.createElement("small");
      subtitle.textContent = list.subtitle || "";
      button.append(subtitle);
      button.onclick = () => void openPlaylist(list);
      row.append(button);
      return row;
    }));
    return;
  }
  if (kind === "tracks") {
    const [id, offset] = String(request.value).split(":");
    // A page for a playlist that was closed meanwhile is dropped.
    if (id !== openedList || Number(offset) !== loadedTracks) return;
    const songs = safeSongs(reply);
    libraryStatus.textContent = songs.length ? "" : reply.message || "";
    for (const song of songs) trackList.append(songRow(song, libraryStatus));
    loadedTracks += songs.length;
    addAll.hidden = !loadedTracks;
    more.hidden = !(reply.more === true && songs.length);
    return;
  }
  if (kind !== "search") return;
  status.textContent = reply.message || "응답을 받았습니다.";
  closePreview();
  resultSongs.replaceChildren(...safeSongs(reply).map(song => songRow(song, status)));
}

async function waitForReply(seq, notice) {
  const until = Date.now() + 30000;
  let pollInterval = 400;
  while (active && Date.now() < until) {
    const snapshot = await slotRequest();
    if (!snapshot.ok) throw new Error("참여 방과 연결이 끊겼습니다.");
    if (snapshot.value?.reply?.seq === seq) {
      show(snapshot.value.reply, snapshot.value.request, notice);
      return snapshot.value.reply;
    }
    await sleep(pollInterval);
    pollInterval = Math.min(pollInterval * 2, 2000);
  }
  throw new Error("호스트 응답을 기다리는 중입니다. 잠시 후 다시 시도하세요.");
}

async function submit(kind, value, notice = status) {
  if (busy || !active || !value.trim()) return;
  busy = true;
  setControls();
  if (notice !== queueStatus) notice.textContent = "호스트 응답을 기다리는 중입니다.";
  try {
    const snapshot = await slotRequest();
    if (!snapshot.ok) throw new Error("참여 방과 연결이 끊겼습니다.");
    if (pending(snapshot.value)) {
      await waitForReply(snapshot.value.request.seq);
      notice.textContent = "이전 요청을 마쳤습니다. 다시 눌러 주세요.";
      return;
    }
    const request = makeRequest(snapshot.value?.request, kind, value);
    const cooldown = requestDelay(snapshot.value?.request);
    if (cooldown > 0) await sleep(cooldown);
    if (!active) throw new Error("참여 방이 종료되었습니다.");
    const sent = await slotRequest("/request", "PUT", request);
    if (!sent.ok) throw new Error("요청을 보내지 못했습니다. 잠시 후 다시 시도하세요.");
    return await waitForReply(request.seq, notice);
  } catch (error) {
    notice.textContent = error.message;
  } finally {
    busy = false;
    setControls();
  }
}

find("search").onsubmit = event => { event.preventDefault(); void submit("search", query.value); };
find("library").onsubmit = event => {
  event.preventDefault();
  void submit("playlists", libraryQuery.value.trim() || firstPlaylistQuery, libraryStatus);
};
find("playlist-back").onclick = showPlaylists;
addAll.onclick = () => void addWholePlaylist();
more.onclick = () => void submit("tracks", `${openedList}:${loadedTracks}`, libraryStatus);

function selectTab(name) {
  closePreview();
  queueOpen = name === "queue";
  if (queueOpen && active) void loadQueue().catch(() => {});
  for (const tab of ["search", "library", "queue"]) {
    find(`panel-${tab}`).hidden = tab !== name;
    find(`tab-${tab}`).setAttribute("aria-pressed", String(tab === name));
  }
  if (name === "library" && !libraryOpened && !busy && active) void submit("playlists", firstPlaylistQuery, libraryStatus);
}
for (const tab of ["search", "library", "queue"]) find(`tab-${tab}`).onclick = () => selectTab(tab);
retry.onclick = () => location.reload();
window.addEventListener("hashchange", () => location.reload());
connect().catch(error => {
  connection.textContent = error.message;
  retry.hidden = false;
});
