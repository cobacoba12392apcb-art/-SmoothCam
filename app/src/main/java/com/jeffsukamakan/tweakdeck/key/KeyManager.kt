package com.jeffsukamakan.tweakdeck.key

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

object KeyManager {
    private fun prefs(ctx: Context) = EncryptedSharedPreferences.create(
        ctx, "tweakdeck_auth",
        MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    fun isVerified(ctx: Context) = prefs(ctx).getBoolean("verified", false)
    fun save(ctx: Context, k: String) = prefs(ctx).edit().putString("key", k).putBoolean("verified", true).apply()
    fun logout(ctx: Context) = prefs(ctx).edit().clear().apply()
    fun validate(i: String): String? {
        val k = i.trim().uppercase()
        if (k.length < 3) return "Key minimal 3 karakter"
        if (k.contains(" ")) return "Key tidak boleh ada spasi"
        return null
    }
}
