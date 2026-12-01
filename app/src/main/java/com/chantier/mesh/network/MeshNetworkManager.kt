package com.chantier.mesh.network

import android.content.Context
import android.util.Log
import com.chantier.mesh.model.*
import com.chantier.mesh.utils.SubscriptionAndBanManager
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.charset.StandardCharsets

class MeshNetworkManager(
    private val context: Context,
    private val myProfile: TechnicianProfile,
    private val securityManager: SubscriptionAndBanManager
) {
    private val SERVICE_ID = "com.chantier.mesh.CLUSTER_V1"
    private val STRATEGY = Strategy.P2P_CLUSTER
    private val connectionsClient = Nearby.getConnectionsClient(context)
    private val gson = Gson()

    private val _peers = MutableStateFlow<Map<String, PeerNode>>(emptyMap())
    val peers: StateFlow<Map<String, PeerNode>> = _peers

    private val _messages = MutableStateFlow<List<MeshPacket>>(emptyList())
    val messages: StateFlow<List<MeshPacket>> = _messages

    private val seenPacketIds = LinkedHashSet<String>()

    // Format compact (< 80 octets) pour garantir la compatibilité Bluetooth sur tous les téléphones
    private fun buildCompactEndpointName(): String {
        val cleanName = myProfile.fullName.replace("|", " ").take(20)
        val cleanSpec = myProfile.specialty.replace("|", " ").take(15)
        val cleanPhone = myProfile.phoneWhatsApp.replace("|", " ").take(15)
        return "${myProfile.userId}|$cleanName|$cleanSpec|$cleanPhone"
    }

    private fun parseEndpointName(raw: String): TechnicianProfile {
        val parts = raw.split("|")
        return if (parts.size >= 4) {
            TechnicianProfile(userId = parts[0], fullName = parts[1], specialty = parts[2], phoneWhatsApp = parts[3])
        } else {
            TechnicianProfile(fullName = raw, specialty = "Technicien", phoneWhatsApp = "")
        }
    }

    fun startMesh() {
        stopMesh()
        val endpointName = buildCompactEndpointName()

        connectionsClient.startAdvertising(
            endpointName, SERVICE_ID, connectionLifecycleCallback,
            AdvertisingOptions.Builder().setStrategy(STRATEGY).build()
        ).addOnFailureListener { e ->
            Log.e("FasoMesh", "Erreur Advertising: ${e.message}")
        }

        connectionsClient.startDiscovery(
            SERVICE_ID, endpointDiscoveryCallback,
            DiscoveryOptions.Builder().setStrategy(STRATEGY).build()
        ).addOnFailureListener { e ->
            Log.e("FasoMesh", "Erreur Discovery: ${e.message}")
        }
    }

    fun stopMesh() {
        connectionsClient.stopAdvertising()
        connectionsClient.stopDiscovery()
        connectionsClient.stopAllEndpoints()
    }

    fun broadcastAdminBan(targetUserId: String) {
        securityManager.banUser(targetUserId)
        _peers.value = _peers.value.filterValues { it.profile.userId != targetUserId }
        sendPacket(
            MeshPacket(
                type = PacketType.ADMIN_BAN,
                sender = myProfile,
                targetUserId = targetUserId,
                textContent = "ADMIN_BAN_SIGNED"
            )
        )
    }

    fun sendPacket(packet: MeshPacket) {
        recordPacketAsSeen(packet.packetId)
        if (packet.type != PacketType.ADMIN_BAN) {
            _messages.value = _messages.value + packet
        }
        broadcastPayloadToConnectedPeers(packet, excludeEndpointId = null)
    }

    private fun broadcastPayloadToConnectedPeers(packet: MeshPacket, excludeEndpointId: String?) {
        val connectedEndpoints = _peers.value.keys.filter { it != excludeEndpointId }
        if (connectedEndpoints.isEmpty()) return
        val payload = Payload.fromBytes(gson.toJson(packet).toByteArray(StandardCharsets.UTF_8))
        connectionsClient.sendPayload(connectedEndpoints, payload)
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val peerProfile = parseEndpointName(info.endpointName)
            if (securityManager.isUserBanned(peerProfile.userId)) return

            // Évite les collisions de connexion simultanée : seul l'ID le plus grand initie la demande
            if (myProfile.userId > peerProfile.userId) {
                connectionsClient.requestConnection(buildCompactEndpointName(), endpointId, connectionLifecycleCallback)
            }
        }

        override fun onEndpointLost(endpointId: String) {
            _peers.value = _peers.value - endpointId
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            val peerProfile = parseEndpointName(info.endpointName)
            if (securityManager.isUserBanned(peerProfile.userId)) {
                connectionsClient.rejectConnection(endpointId)
                return
            }
            connectionsClient.acceptConnection(endpointId, payloadCallback)
            _peers.value = _peers.value + (endpointId to PeerNode(endpointId, peerProfile))
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (!result.status.isSuccess) {
                _peers.value = _peers.value - endpointId
            }
        }

        override fun onDisconnected(endpointId: String) {
            _peers.value = _peers.value - endpointId
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type != Payload.Type.BYTES) return
            val bytes = payload.asBytes() ?: return
            try {
                val packet = gson.fromJson(String(bytes, StandardCharsets.UTF_8), MeshPacket::class.java)
                if (seenPacketIds.contains(packet.packetId)) return
                recordPacketAsSeen(packet.packetId)

                if (packet.type == PacketType.ADMIN_BAN && packet.targetUserId != null) {
                    securityManager.banUser(packet.targetUserId)
                    _peers.value = _peers.value.filterValues { it.profile.userId != packet.targetUserId }
                    if (packet.ttl > 1) {
                        broadcastPayloadToConnectedPeers(packet.copy(ttl = packet.ttl - 1), endpointId)
                    }
                    return
                }

                if (securityManager.isUserBanned(packet.sender.userId)) return

                if (packet.targetUserId == null || packet.targetUserId == myProfile.userId) {
                    _messages.value = _messages.value + packet
                }
                if (packet.ttl > 1 && (packet.targetUserId == null || packet.targetUserId != myProfile.userId)) {
                    broadcastPayloadToConnectedPeers(packet.copy(ttl = packet.ttl - 1), endpointId)
                }
            } catch (_: Exception) { }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    private fun recordPacketAsSeen(packetId: String) {
        if (seenPacketIds.size > 500) seenPacketIds.remove(seenPacketIds.first())
        seenPacketIds.add(packetId)
    }
}
