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

    // Remplacez par votre URL JSON publique (ex: GitHub Gist, S3, Firebase Hosting)
    private val REMOTE_JSON_URL = "https://exemple-chantier.com"

    init {
        ensureDefaultLocalAsset()
    }

    // Crée un fichier local par défaut pour que le bouton fonctionne immédiatement hors-ligne
    private fun ensureDefaultLocalAsset() {
        val defaultFile = File(promoDir, "catalogue_chantier.txt")
        if (!defaultFile.exists()) {
            defaultFile.writeText(
                "CATALOGUE MATÉRIAUX & OUTILLAGE PRO - OFFRE SPÉCIALE CHANTIER\n" +
                "- Ciment CPA 42.5 : Tarifs dégressifs palette\n" +
                "- Câbles électriques & Gaines ICTA : -15% sur présentation de l'app\n" +
                "Contact dépôt central : +226 00 00 00 00"
            )
        }
    }

    fun getCurrentBanner(): AdBannerConfig {
        val savedJson = prefs.getString("cached_banner", null)
        return if (savedJson != null) {
            gson.fromJson(savedJson, AdBannerConfig::class.java)
        } else {
            AdBannerConfig(
                title = "Quincaillerie Centrale - Promo Chantier",
                description = "Tarifs pros sur outillage, câbles et ciment. Disponible hors-ligne.",
                ctaText = "Ouvrir la fiche tarifs",
                fileUrl = null,
                localFileName = "catalogue_chantier.txt"
            )
        }
    }

    // Synchronisation silencieuse en arrière-plan si réseau détecté
    suspend fun syncSilentlyIfOnline(onUpdated: (AdBannerConfig) -> Unit) {
        if (!isInternetAvailable()) return

        withContext(Dispatchers.IO) {
            try {
                val jsonText = URL(REMOTE_JSON_URL).readText()
                val newConfig = gson.fromJson(jsonText, AdBannerConfig::class.java)

                // Télécharger le support associé (PDF/Image) si renseigné
                if (!newConfig.fileUrl.isNullOrBlank()) {
                    val targetFile = File(promoDir, newConfig.localFileName)
                    val bytes = URL(newConfig.fileUrl).readBytes()
                    targetFile.writeBytes(bytes)
                }

                prefs.edit().putString("cached_banner", gson.toJson(newConfig)).apply()
                withContext(Dispatchers.Main) {
                    onUpdated(newConfig)
                }
            } catch (_: Exception) {
                // Échec silencieux : l'application conserve le cache local sans perturber l'utilisateur
            }
        }
    }

    // Ouverture locale sécurisée via FileProvider
    fun openPromoFile(config: AdBannerConfig) {
        val file = File(promoDir, config.localFileName)
        if (!file.exists()) return

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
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
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
