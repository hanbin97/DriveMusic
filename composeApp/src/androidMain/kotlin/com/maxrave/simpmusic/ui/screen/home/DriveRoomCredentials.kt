package com.maxrave.simpmusic.ui.screen.home

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class DriveRoomCredentials(context: Context) {
    private val preferences = context.roomPreferences()
    private val alias = "playmate.firebase.refresh"

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun binding(host: String, email: String, youtube: String) =
        MessageDigest.getInstance("SHA-256").digest("$host\n$email\n$youtube".toByteArray())

    fun save(host: String, email: String, youtube: String, token: String) {
        val key = keyStore().getKey(alias, null) as? SecretKey
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build())
                generateKey()
            }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(binding(host, email, youtube))
        val encrypted = Base64.encodeToString(cipher.iv + cipher.doFinal(token.toByteArray()), Base64.NO_WRAP)
        preferences.edit().putString("refresh", encrypted).apply()
    }

    fun load(host: String, email: String, youtube: String): String? = runCatching {
        val encrypted = Base64.decode(preferences.getString("refresh", null) ?: return null, Base64.NO_WRAP)
        val key = keyStore().getKey(alias, null) as? SecretKey ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, encrypted.copyOfRange(0, 12)))
        cipher.updateAAD(binding(host, email, youtube))
        cipher.doFinal(encrypted, 12, encrypted.size - 12).toString(Charsets.UTF_8)
    }.getOrNull()
}
