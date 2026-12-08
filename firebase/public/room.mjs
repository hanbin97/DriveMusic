const roomId = /^[0-9a-f]{32}$/;
const videoId = /^[A-Za-z0-9_-]{11}$/;
const queueKey = /^[0-9a-f]{8}$/;
const playlistId = /^[A-Za-z0-9_-]{2,64}$/;
const values = {
  search: /^[\s\S]+$/,
  playlists: /^[\s\S]+$/,
  tracks: /^[A-Za-z0-9_-]{2,64}:[0-9]{1,3}$/,
  request: videoId,
  addall: playlistId,
  remove: queueKey,
  move: /^[0-9a-f]{8}:[0-9a-f]{8}$/,
};
const databaseHost = /^[a-z0-9-]+(?:\.[a-z0-9-]+)?\.(firebaseio\.com|firebasedatabase\.app)$/;

export function inviteId(fragment) {
  const id = fragment.replace(/^#/, "");
  if (!roomId.test(id)) throw new Error("유효한 참여 링크가 필요합니다.");
  return id;
}

export function databaseOrigin(value) {
  let url;
  try { url = new URL(value); }
  catch { throw new Error("Firebase 데이터베이스 설정을 확인하세요."); }
  if (url.protocol !== "https:" || !databaseHost.test(url.hostname) ||
      url.username || url.password || url.port || url.pathname !== "/" || url.search || url.hash) {
    throw new Error("Firebase 데이터베이스 설정을 확인하세요.");
  }
  return url.origin;
}

export function makeRequest(previous, kind, value) {
  const seq = (previous?.seq ?? 0) + 1;
  const text = value.trim();
  if (seq > 2000) throw new Error("이 참여 방에서 요청 한도에 도달했습니다.");
  if (!Object.hasOwn(values, kind) || !text || text.length > 80 || !values[kind].test(text)) {
    throw new Error("요청 내용을 확인하세요.");
  }
  return { seq, kind, value: text, at: { ".sv": "timestamp" } };
}

export function pending(slot) {
  return slot?.request && slot.request.seq !== slot.reply?.seq ? slot.request : null;
}

export function requestDelay(previous, now = Date.now()) {
  if (!Number.isFinite(previous?.at)) return 0;
  return Math.min(3100, Math.max(0, previous.at + 3100 - now));
}

// Anything else, including nothing from an older host app, gets no badge.
export function qualityLabel(quality, expected = false) {
  const label = quality === "premium" ? "Premium 고음질" : quality === "normal" ? "일반 음질" : quality === "low" ? "저음질" : "";
  if (expected) return label ? `${label} 예상` : "";
  return quality === "checking" ? "음질 확인 중" : label;
}

// Entries from a host app without queue editing are plain titles and get no key.
export function safeQueue(value) {
  if (!Array.isArray(value)) return [];
  return value.slice(0, 12).flatMap(entry => {
    if (typeof entry === "string") return [{ title: entry }];
    return entry && queueKey.test(entry.key) && typeof entry.title === "string"
      ? [{ key: entry.key, title: entry.title, ...(qualityLabel(entry.quality) && { quality: entry.quality }) }]
      : [];
  });
}

export function previewUrl(id) {
  if (!videoId.test(id)) throw new Error("곡 정보를 확인하세요.");
  return `https://www.youtube-nocookie.com/embed/${id}?autoplay=1&playsinline=1&rel=0`;
}

export function safePlaylists(reply) {
  return Array.isArray(reply?.playlists)
    ? reply.playlists.filter(list => list && playlistId.test(list.id) && typeof list.title === "string").slice(0, 12)
    : [];
}

export function safeSongs(reply) {
  return Array.isArray(reply?.songs)
    ? reply.songs.filter(song => song && videoId.test(song.id) && typeof song.title === "string").slice(0, 12)
    : [];
}
