package com.maxrave.simpmusic.ui.screen.home

import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.SecureRandom
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray

internal class DriveFirebase private constructor(
    private val database: String,
    private val apiKey: String,
    private var token: String,
    private var tokenExpires: Long,
    private val roomId: String,
    private val owner: String,
    val audioSessionId: String,
    val link: String,
    expires: Long,
    refreshToken: String,
) {
    var expires: Long = expires
        private set
    var refreshToken: String = refreshToken
        private set

    class OpenFailure(override val message: String) : Exception(message)
    private class HttpFailure(val status: Int) : Exception()

    /** Only the guest slots: reading the whole room would download the queue on every poll. */
    suspend fun readSlots(): Any = org.json.JSONTokener(request(roomUrl("/slots"))).nextValue()

    suspend fun extend(until: Long) {
        request(silent("/expires"), "PUT", until)
        expires = until
    }

    suspend fun reply(slot: String, reply: JSONObject) {
        request(silent("/slots/$slot/reply"), "PUT", reply)
    }

    /** [entries] are (key, title) pairs, the playing one first. */
    suspend fun publishQueue(entries: List<Pair<String, String>>) {
        val queue: Any = if (entries.isEmpty()) JSONObject.NULL
        else JSONArray(entries.map { (key, title) -> JSONObject().put("key", key).put("title", title) })
        // Guests watch the small stamp and download the queue only when its number changes.
        request(silent(""), "PATCH", JSONObject().put("queue", queue).put("stamp/q", System.currentTimeMillis()))
    }

    suspend fun close() {
        request("$database/.json?auth=${idToken()}", "PATCH",
            JSONObject().put("rooms/$roomId", JSONObject.NULL).put("activeRoomIds/$owner", JSONObject.NULL))
    }

    private suspend fun roomUrl(path: String = "") = "$database/rooms/$roomId$path.json?auth=${idToken()}"

    // Firebase then answers a write without sending the written data back.
    private suspend fun silent(path: String) = roomUrl(path) + "&print=silent"

    // Firebase ID tokens last an hour, and a room can now outlive that.
    private suspend fun idToken(): String {
        if (System.currentTimeMillis() >= tokenExpires - 5 * 60_000) {
            val identity = refresh(apiKey, refreshToken)
            val renewed = identity.getString("id_token")
            require(renewed.matches(tokenPattern))
            token = renewed
            refreshToken = identity.getString("refresh_token")
            tokenExpires = System.currentTimeMillis() + identity.getString("expires_in").toLong() * 1_000
        }
        return token
    }

    companion object {
        private val hostingName = Regex("[a-z0-9][a-z0-9-]{1,79}\\.(web\\.app|firebaseapp\\.com)")
        private val databaseName = Regex("[a-z0-9-]+(?:\\.[a-z0-9-]+)?\\.(firebaseio\\.com|firebasedatabase\\.app)")
        private val apiKeyPattern = Regex("[A-Za-z0-9_-]{20,100}")
        private val tokenPattern = Regex("[A-Za-z0-9_.-]{20,10000}")

        suspend fun open(host: String, email: String, password: String?, refreshToken: String?): DriveFirebase {
            val origin = "https://$host"
            if (!host.matches(hostingName)) throw OpenFailure("Firebase Hosting 주소를 확인하세요. 예: project.web.app")
            val config = try {
                JSONObject(request("$origin/__/firebase/init.json"))
            } catch (_: HttpFailure) {
                throw OpenFailure("Firebase Hosting 설정을 읽을 수 없습니다. 주소와 웹 배포 상태를 확인하세요.")
            }
            val key = config.getString("apiKey")
            require(key.matches(apiKeyPattern))
            val database = URI(config.getString("databaseURL"))
            require(
                database.scheme == "https" && database.host?.matches(databaseName) == true &&
                    database.rawAuthority == database.host && database.path in listOf("", "/") &&
                    database.rawQuery == null && database.rawFragment == null,
            )
            val signedIn = System.currentTimeMillis()
            val identity = try { if (password == null) {
                refresh(key, requireNotNull(refreshToken))
            } else JSONObject(
                request(
                    "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$key",
                    "POST",
                    JSONObject().put("email", email).put("password", password).put("returnSecureToken", true),
                ),
            ) } catch (error: HttpFailure) {
                if (error.status == 429) throw OpenFailure("로그인 요청이 너무 많습니다. 잠시 후 다시 시도하세요.")
                throw OpenFailure("Firebase에 로그인하지 못했습니다. 호스트 이메일과 비밀번호, 이메일 로그인 설정을 확인하세요.")
            }
            val token = identity.getString(if (password == null) "id_token" else "idToken")
            require(token.matches(tokenPattern))
            val random = SecureRandom()
            fun identifier() = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
            val owner = identity.getString(if (password == null) "user_id" else "localId")
            require(owner.matches(Regex("[A-Za-z0-9_-]{1,128}")))
            val base = "https://${database.host}"
            val refresh = identity.getString(if (password == null) "refresh_token" else "refreshToken")
            val tokenExpires = signedIn + identity.getString(if (password == null) "expires_in" else "expiresIn").toLong() * 1_000
            repeat(2) {
                val previous = (org.json.JSONTokener(request("$base/activeRoomIds/$owner.json?auth=$token")).nextValue() as? String)
                    ?.takeIf { it.matches(Regex("[0-9a-f]{32}")) }
                if (previous != null) {
                    val existing = try {
                        request("$base/rooms/$previous.json?auth=$token")
                    } catch (error: HttpFailure) {
                        if (error.status == 401 || error.status == 403) return@repeat
                        throw error
                    }
                    val expiry = JSONObject(existing).getLong("expires")
                    if (expiry > System.currentTimeMillis()) {
                        return DriveFirebase(base, key, token, tokenExpires, previous, owner, identifier(), "$origin/#$previous", expiry, refresh)
                    }
                }
                val room = identifier()
                val expires = System.currentTimeMillis() + DRIVE_ROOM_LIFETIME_MS
                val update = JSONObject()
                    .put("activeRoomIds/$owner", room)
                    .put("rooms/$room", JSONObject().put("owner", owner).put("expires", expires))
                if (previous != null) update.put("rooms/$previous", JSONObject.NULL)
                try {
                    request("$base/.json?auth=$token", "PATCH", update)
                    return DriveFirebase(base, key, token, tokenExpires, room, owner, identifier(), "$origin/#$room", expires, refresh)
                } catch (error: HttpFailure) {
                    if (error.status != 401 && error.status != 403) throw error
                }
            }
            throw OpenFailure("방 생성 권한을 확인하세요. Firebase 규칙 배포와 hosts의 UID 등록이 필요합니다.")
        }

        private suspend fun refresh(apiKey: String, refreshToken: String): JSONObject {
            val encoded = URLEncoder.encode(refreshToken, "UTF-8")
            return JSONObject(request("https://securetoken.googleapis.com/v1/token?key=$apiKey", "POST",
                "grant_type=refresh_token&refresh_token=$encoded", "application/x-www-form-urlencoded"))
        }

        private suspend fun request(url: String, method: String = "GET", body: Any? = null, contentType: String = "application/json"): String =
            withContext(Dispatchers.IO) {
                val connection = URI(url).toURL().openConnection() as HttpURLConnection
                var reusable = false
                try {
                    connection.requestMethod = if (method == "PATCH") "POST" else method
                    if (method == "PATCH") connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 5_000
                    connection.readTimeout = 5_000
                    connection.useCaches = false
                    if (body != null) {
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", contentType)
                        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    }
                    val status = connection.responseCode
                    if (status !in 200..299) throw HttpFailure(status)
                    connection.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var count = input.read(buffer)
                        while (count != -1) {
                            check(output.size() + count <= 256 * 1024)
                            output.write(buffer, 0, count)
                            count = input.read(buffer)
                        }
                        reusable = true
                        output.toString("UTF-8")
                    }
                } finally {
                    // A fully read answer keeps the connection for the next poll, saving a TLS handshake.
                    if (!reusable) connection.disconnect()
                }
            }
    }
}
