package com.chantier.mesh.utils

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.FileProvider
import com.chantier.mesh.model.AdBannerConfig
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

class AdBannerManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("ad_banner_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val promoDir = File(context.filesDir, "promo").apply { mkdirs() }
    private val REMOTE_JSON_URL = "https://exemple-chantier.com"

    init {
        ensureDefaultLocalAsset()
    }

    private fun ensureDefaultLocalAsset() {
        val defaultFile = File(promoDir, "catalogue_chantier.txt")
        if (!defaultFile.exists()) {
            defaultFile.writeText(
                "ESPACE ANNONCEUR & MATÉRIAUX CHANTIER\n" +
                "Contact Régie Publicitaire / Abonnements : 78 10 03 10\n" +
                "Diffusez vos offres directement auprès des techniciens sur chantier."
            )
        }
    }

    fun getCurrentBanner(): AdBannerConfig {
        val savedJson = prefs.getString("cached_banner", null)
        return if (savedJson != null) {
            gson.fromJson(savedJson, AdBannerConfig::class.java)
        } else {
            AdBannerConfig(
                title = "Annonce Chantier - Régie Pro",
                description = "Publiez votre annonce ici ou renouvelez votre accès. Contact : 78 10 03 10",
                ctaText = "Voir la fiche",
                fileUrl = null,
                localFileName = "catalogue_chantier.txt"
            )
        }
    }

    // Permet à l'administrateur de modifier l'annonce directement depuis son téléphone
    fun updateBannerLocally(title: String, description: String, ctaText: String, documentContent: String): AdBannerConfig {
        val defaultFile = File(promoDir, "catalogue_chantier.txt")
        if (documentContent.isNotBlank()) {
            defaultFile.writeText(documentContent)
        }
        val newConfig = AdBannerConfig(
            title = title.trim(),
            description = description.trim(),
            ctaText = ctaText.trim().ifBlank { "Ouvrir" },
            fileUrl = null,
            localFileName = "catalogue_chantier.txt"
        )
        prefs.edit().putString("cached_banner", gson.toJson(newConfig)).apply()
        return newConfig
    }

    suspend fun syncSilentlyIfOnline(onUpdated: (AdBannerConfig) -> Unit) {
        if (!isInternetAvailable()) return
        withContext(Dispatchers.IO) {
            try {
                val jsonText = URL(REMOTE_JSON_URL).readText()
                val newConfig = gson.fromJson(jsonText, AdBannerConfig::class.java)
                if (!newConfig.fileUrl.isNullOrBlank()) {
                    val targetFile = File(promoDir, newConfig.localFileName)
                    targetFile.writeBytes(URL(newConfig.fileUrl).readBytes())
                }
                prefs.edit().putString("cached_banner", gson.toJson(newConfig)).apply()
                withContext(Dispatchers.Main) { onUpdated(newConfig) }
            } catch (_: Exception) { }
        }
    }

    fun openPromoFile(config: AdBannerConfig) {
        val file = File(promoDir, config.localFileName)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mimeType = when {
            file.name.endsWith(".pdf", true) -> "application/pdf"
            file.name.endsWith(".jpg", true) || file.name.endsWith(".png", true) -> "image/*"
            else -> "text/plain"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Ouvrir le document").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Exception) { }
    }

    private fun isInternetAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
