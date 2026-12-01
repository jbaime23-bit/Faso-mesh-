package com.chantier.mesh.model

import java.util.UUID

data class TechnicianProfile(
    val userId: String = UUID.randomUUID().toString(),
    val fullName: String,
    val specialty: String,
    val phoneWhatsApp: String
)

data class PeerNode(
    val endpointId: String,
    val profile: TechnicianProfile,
    val lastSeen: Long = System.currentTimeMillis()
)

enum class PacketType {
    SOS_BROADCAST,
    DIRECT_MSG,
    VOICE_NOTE,
    IMAGE_SHARE,
    ADMIN_BAN
}

data class MeshPacket(
    val packetId: String = UUID.randomUUID().toString(),
    val type: PacketType,
    val sender: TechnicianProfile,
    val targetUserId: String? = null,
    val textContent: String? = null,
    val mediaBase64: String? = null,
    val mediaExtension: String? = null,
    val ttl: Int = 5,
    val timestamp: Long = System.currentTimeMillis()
)

data class AdBannerConfig(
    val title: String,
    val description: String,
    val ctaText: String,
    val fileUrl: String?,
    val localFileName: String
)
