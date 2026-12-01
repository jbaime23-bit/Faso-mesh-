package com.chantier.mesh.network

import android.content.Context
import com.chantier.mesh.model.MeshPacket
import com.chantier.mesh.model.PeerNode
import com.chantier.mesh.model.TechnicianProfile
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.charset.StandardCharsets

class MeshNetworkManager(
    private val context: Context,
    private val myProfile: TechnicianProfile
) {
    private val SERVICE_ID = "com.chantier.mesh.CLUSTER_V1"
    private val STRATEGY = Strategy.P2P_CLUSTER // Topologie maillée N-à-N
    private val connectionsClient = Nearby.getConnectionsClient(context)
    private val gson = Gson()

    // État temps réel des pairs détectés autour
    private val _peers = MutableStateFlow<Map<String, PeerNode>>(emptyMap())
    val peers: StateFlow<Map<String, PeerNode>> = _peers

    // Historique des paquets reçus/envoyés
    private val _messages = MutableStateFlow<List<MeshPacket>>(emptyList())
    val messages: StateFlow<List<MeshPacket>> = _messages

    // Cache anti-boucle infinie pour le routage relais
    private val seenPacketIds = LinkedHashSet<String>()

    fun startMesh() {
        val endpointName = gson.toJson(myProfile)

        // 1. Advertising (Se rendre visible aux autres techniciens)
        val advertisingOptions = AdvertisingOptions.Builder().setStrategy(STRATEGY).build()
        connectionsClient.startAdvertising(
            endpointName,
            SERVICE_ID,
            connectionLifecycleCallback,
            advertisingOptions
        )

        // 2. Discovery (Scanner les techniciens à proximité)
        val discoveryOptions = DiscoveryOptions.Builder().setStrategy(STRATEGY).build()
        connectionsClient.startDiscovery(
            SERVICE_ID,
            endpointDiscoveryCallback,
            discoveryOptions
        )
    }

    fun stopMesh() {
        connectionsClient.stopAdvertising()
        connectionsClient.stopDiscovery()
        connectionsClient.stopAllEndpoints()
    }

    fun sendPacket(packet: MeshPacket) {
        recordPacketAsSeen(packet.packetId)
        _messages.value = _messages.value + packet
        broadcastPayloadToConnectedPeers(packet, excludeEndpointId = null)
    }

    private fun broadcastPayloadToConnectedPeers(packet: MeshPacket, excludeEndpointId: String?) {
        val connectedEndpoints = _peers.value.keys.filter { it != excludeEndpointId }
        if (connectedEndpoints.isEmpty()) return

        val jsonBytes = gson.toJson(packet).toByteArray(StandardCharsets.UTF_8)
        val payload = Payload.fromBytes(jsonBytes)
        connectionsClient.sendPayload(connectedEndpoints, payload)
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            // Connexion automatique sans friction entre techniciens du même réseau
            connectionsClient.requestConnection(
                gson.toJson(myProfile),
                endpointId,
                connectionLifecycleCallback
            )
        }

        override fun onEndpointLost(endpointId: String) {
            _peers.value = _peers.value - endpointId
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            // Acceptation automatique sur le réseau local chantier
            connectionsClient.acceptConnection(endpointId, payloadCallback)
            try {
                val peerProfile = gson.fromJson(info.endpointName, TechnicianProfile::class.java)
                _peers.value = _peers.value + (endpointId to PeerNode(endpointId, peerProfile))
            } catch (_: Exception) { }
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
                val json = String(bytes, StandardCharsets.UTF_8)
                val packet = gson.fromJson(json, MeshPacket::class.java)

                // Ignorer si déjà traité (évite les boucles dans le maillage)
                if (seenPacketIds.contains(packet.packetId)) return
                recordPacketAsSeen(packet.packetId)

                // Est-ce pour moi ou pour tout le monde ?
                val isForMe = packet.targetUserId == null || packet.targetUserId == myProfile.userId
                if (isForMe) {
                    _messages.value = _messages.value + packet
                }

                // LOGIQUE DE RELAIS MULTI-SAUTS (Mesh Routing) :
                // Si c'est un SOS général ou un message privé destiné à un autre nœud, on relaie
                if (packet.ttl > 1 && (packet.targetUserId == null || packet.targetUserId != myProfile.userId)) {
                    val relayedPacket = packet.copy(ttl = packet.ttl - 1)
                    broadcastPayloadToConnectedPeers(relayedPacket, excludeEndpointId = endpointId)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    private fun recordPacketAsSeen(packetId: String) {
        if (seenPacketIds.size > 500) {
            seenPacketIds.remove(seenPacketIds.first())
        }
        seenPacketIds.add(packetId)
    }
}
