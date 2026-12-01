package com.chantier.mesh.utils

import android.content.Context
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class SubscriptionAndBanManager(context: Context) {

    private val prefs = context.getSharedPreferences("faso_security_prefs", Context.MODE_PRIVATE)
    private val SECRET_SALT = "FASO_MESH_BURKINA_2026_KEY"
    val ADMIN_PASSWORD = "78100310" // Votre mot de passe Admin (modifiable ici)

    init {
        if (!prefs.contains("first_launch_time")) {
            prefs.edit().putLong("first_launch_time", System.currentTimeMillis()).apply()
        }
    }

    // Identifiant court unique du téléphone (ex: A4F9B2) à communiquer pour payer
    fun getDeviceShortId(userId: String): String {
        return userId.replace("-", "").take(6).uppercase()
    }

    // Génère un code d'activation à 8 caractères valable pour 30 ou 365 jours
    fun generateActivationCode(deviceShortId: String, days: Int): String {
        val cleanId = deviceShortId.trim().uppercase()
        val raw = "$cleanId|$days|$SECRET_SALT"
        val hash = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        val hex = hash.joinToString("") { "%02x".format(it) }.uppercase()
        return "$days-${hex.take(6)}"
    }

    // Vérifie et active un code saisi par l'utilisateur
    fun verifyAndActivateCode(deviceShortId: String, inputCode: String): Boolean {
        val cleanInput = inputCode.trim().uppercase()
        for (days in listOf(30, 365)) {
            if (cleanInput == generateActivationCode(deviceShortId, days)) {
                val newExpiry = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(days.toLong())
                prefs.edit().putLong("sub_expiry_time", newExpiry).apply()
                return true
            }
        }
        return false
    }

    fun isSubscriptionActive(): Boolean {
        val now = System.currentTimeMillis()
        val firstLaunch = prefs.getLong("first_launch_time", now)
        val trialExpiry = firstLaunch + TimeUnit.DAYS.toMillis(7) // 7 jours d'essai gratuit
        val subExpiry = prefs.getLong("sub_expiry_time", 0L)
        return now < maxOf(trialExpiry, subExpiry)
    }

    fun getRemainingDays(): Int {
        val now = System.currentTimeMillis()
        val firstLaunch = prefs.getLong("first_launch_time", now)
        val trialExpiry = firstLaunch + TimeUnit.DAYS.toMillis(7)
        val subExpiry = prefs.getLong("sub_expiry_time", 0L)
        val diff = maxOf(trialExpiry, subExpiry) - now
        return maxOf(0, TimeUnit.MILLISECONDS.toDays(diff).toInt())
    }

    // Gestion des bannissements (Liste noire)
    fun banUser(userId: String) {
        val current = getBannedUsers().toMutableSet()
        current.add(userId)
        prefs.edit().putStringSet("banned_users", current).apply()
    }

    fun isUserBanned(userId: String): Boolean {
        return getBannedUsers().contains(userId)
    }

    fun getBannedUsers(): Set<String> {
        return prefs.getStringSet("banned_users", emptySet()) ?: emptySet()
    }
}
