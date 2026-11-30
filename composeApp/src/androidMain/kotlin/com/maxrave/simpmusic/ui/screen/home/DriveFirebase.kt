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
    private val token: String,
    private val roomId: String,
    private val owner: String,
    val audioSessionId: String,
    val link: String,
    val expires: Long,
    val refreshToken: String,
) {
    class OpenFailure(override val message: String) : Exception(message)
    private class HttpFailure(val status: Int) : Exception()

    suspend fun read() = JSONObject(request(roomUrl()))

    suspend fun reply(slot: String, reply: JSONObject) {
        request(roomUrl("/slots/$slot/reply"), "PUT", reply)
    }

    suspend fun publishQueue(titles: List<String>) {
        if (titles.isEmpty()) request(roomUrl("/queue"), "DELETE")
        else request(roomUrl("/queue"), "PUT", JSONArray(titles))
    }

    suspend fun close() {
        request("$database/.json?auth=$token", "PATCH",
            JSONObject().put("rooms/$roomId", JSONObject.NULL).put("activeRoomIds/$owner", JSONObject.NULL))
    }

    private fun roomUrl(path: String = "") = "$database/rooms/$roomId$path.json?auth=$token"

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
            val identity = try { if (password == null) {
                val encoded = URLEncoder.encode(requireNotNull(refreshToken), "UTF-8")
                JSONObject(request("https://securetoken.googleapis.com/v1/token?key=$key", "POST",
                    "grant_type=refresh_token&refresh_token=$encoded", "application/x-www-form-urlencoded"))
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
                        return DriveFirebase(base, token, previous, owner, identifier(), "$origin/#$previous", expiry, refresh)
                    }
                }
                val room = identifier()
                val expires = System.currentTimeMillis() + 40 * 60_000
                val update = JSONObject()
                    .put("activeRoomIds/$owner", room)
                    .put("rooms/$room", JSONObject().put("owner", owner).put("expires", expires))
                if (previous != null) update.put("rooms/$previous", JSONObject.NULL)
                try {
                    request("$base/.json?auth=$token", "PATCH", update)
                    return DriveFirebase(base, token, room, owner, identifier(), "$origin/#$room", expires, refresh)
                } catch (error: HttpFailure) {
                    if (error.status != 401 && error.status != 403) throw error
                }
            }
            throw OpenFailure("방 생성 권한을 확인하세요. Firebase 규칙 배포와 hosts의 UID 등록이 필요합니다.")
        }

        private suspend fun request(url: String, method: String = "GET", body: Any? = null, contentType: String = "application/json"): String =
            withContext(Dispatchers.IO) {
                val connection = URI(url).toURL().openConnection() as HttpURLConnection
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
                        output.toString("UTF-8")
                    }
                } finally {
                    connection.disconnect()
                }
            }
    }
}
