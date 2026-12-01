package com.chantier.mesh.network

import android.content.Context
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

    fun startMesh() {
        val endpointName = gson.toJson(myProfile)
        connectionsClient.startAdvertising(
            endpointName, SERVICE_ID, connectionLifecycleCallback,
            AdvertisingOptions.Builder().setStrategy(STRATEGY).build()
        )
        connectionsClient.startDiscovery(
            SERVICE_ID, endpointDiscoveryCallback,
            DiscoveryOptions.Builder().setStrategy(STRATEGY).build()
        )
    }

    fun stopMesh() {
        connectionsClient.stopAdvertising()
        connectionsClient.stopDiscovery()
        connectionsClient.stopAllEndpoints()
    }

    fun broadcastAdminBan(targetUserId: String) {
        securityManager.banUser(targetUserId)
        _peers.value = _peers.value.filterValues { it.profile.userId != targetUserId }
        val banPacket = MeshPacket(
            type = PacketType.ADMIN_BAN,
            sender = myProfile,
            targetUserId = targetUserId,
            textContent = "ADMIN_BAN_SIGNED"
        )
        sendPacket(banPacket)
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
            connectionsClient.requestConnection(gson.toJson(myProfile), endpointId, connectionLifecycleCallback)
        }
        override fun onEndpointLost(endpointId: String) {
            _peers.value = _peers.value - endpointId
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            try {
                val peerProfile = gson.fromJson(info.endpointName, TechnicianProfile::class.java)
                if (securityManager.isUserBanned(peerProfile.userId)) {
                    connectionsClient.rejectConnection(endpointId)
                    return
                }
                connectionsClient.acceptConnection(endpointId, payloadCallback)
                _peers.value = _peers.value + (endpointId to PeerNode(endpointId, peerProfile))
            } catch (_: Exception) {
                connectionsClient.rejectConnection(endpointId)
            }
        }
        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (!result.status.isSuccess) _peers.value = _peers.value - endpointId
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

                // Traitement d'un ordre de bannissement administrateur
                if (packet.type == PacketType.ADMIN_BAN && packet.targetUserId != null) {
                    securityManager.banUser(packet.targetUserId)
                    _peers.value = _peers.value.filterValues { it.profile.userId != packet.targetUserId }
                    if (packet.ttl > 1) {
                        broadcastPayloadToConnectedPeers(packet.copy(ttl = packet.ttl - 1), endpointId)
                    }
                    return
                }

                // Ignorer tout message provenant d'un utilisateur banni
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
