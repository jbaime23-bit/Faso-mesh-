package com.chantier.mesh.model

import java.util.UUID

data class TechnicianProfile(
    val userId: String = UUID.randomUUID().toString(),
    val fullName: String,
    val specialty: String, // Ex: Électricien, Plombier, Maçon, Chef de chantier
    val phoneWhatsApp: String
)

data class PeerNode(
    val endpointId: String,
    val profile: TechnicianProfile,
    val lastSeen: Long = System.currentTimeMillis()
)

enum class PacketType {
    SOS_BROADCAST, // Canal général
    DIRECT_MSG,    // Privé 1 à 1 avec relais
    VOICE_NOTE,    // Audio Base64 < 35 Ko
    IMAGE_SHARE    // Photo Base64 < 90 Ko
}

data class MeshPacket(
    val packetId: String = UUID.randomUUID().toString(),
    val type: PacketType,
    val sender: TechnicianProfile,
    val targetUserId: String? = null, // Null si SOS_BROADCAST
    val textContent: String? = null,
    val mediaBase64: String? = null,  // Contient le fichier compressé pour le routage multi-sauts
    val mediaExtension: String? = null,
    val ttl: Int = 5,                 // Nombre maximum de sauts (relais)
    val timestamp: Long = System.currentTimeMillis()
)

data class AdBannerConfig(
    val title: String,
    val description: String,
    val ctaText: String,
    val fileUrl: String?,      // URL distante optionnelle du PDF/Image catalogue
    val localFileName: String  // Nom du fichier stocké en local
)
