package com.chantier.mesh.ui

import android.Manifest
import android.content.Context
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chantier.mesh.model.*
import com.chantier.mesh.network.MeshNetworkManager
import com.chantier.mesh.utils.AdBannerManager
import com.chantier.mesh.utils.MediaCompressor
import com.google.gson.Gson
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                ChantierMeshApp()
            }
        }
    }
}

@Composable
fun ChantierMeshApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("user_profile", Context.MODE_PRIVATE) }
    val gson = remember { Gson() }

    var profile by remember {
        mutableStateOf(
            prefs.getString("profile", null)?.let {
                gson.fromJson(it, TechnicianProfile::class.java)
            }
        )
    }

    // Demande des permissions critiques (Android 12 à 15)
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(Unit) {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    if (profile == null) {
        OnboardingScreen { newProfile ->
            prefs.edit().putString("profile", gson.toJson(newProfile)).apply()
            profile = newProfile
        }
    } else {
        MainDashboard(profile!!)
    }
}

@Composable
fun OnboardingScreen(onComplete: (TechnicianProfile) -> Unit) {
    var name by remember { mutableStateOf("") }
    var specialty by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Identification Chantier", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Connexion instantanée sans email ni mot de passe.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom / Prénom") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = specialty, onValueChange = { specialty = it }, label = { Text("Spécialité (ex: Électricien, Maçon)") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Téléphone / WhatsApp") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))

        Button(
            onClick = {
                if (name.isNotBlank() && specialty.isNotBlank() && phone.isNotBlank()) {
                    onComplete(TechnicianProfile(fullName = name.trim(), specialty = specialty.trim(), phoneWhatsApp = phone.trim()))
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Rejoindre le réseau chantier")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainDashboard(myProfile: TechnicianProfile) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val meshManager = remember { MeshNetworkManager(context, myProfile) }
    val adManager = remember { AdBannerManager(context) }

    val peers by meshManager.peers.collectAsState()
    val messages by meshManager.messages.collectAsState()
    var adConfig by remember { mutableStateOf(adManager.getCurrentBanner()) }

    var selectedTab by remember { mutableIntStateOf(0) } // 0: Radar, 1: SOS Chantier, 2: Privé
    var selectedPrivatePeer by remember { mutableStateOf<TechnicianProfile?>(null) }

    DisposableEffect(Unit) {
        meshManager.startMesh()
        scope.launch {
            adManager.syncSilentlyIfOnline { updated -> adConfig = updated }
        }
        onDispose { meshManager.stopMesh() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ChantierMesh (${peers.size} autour)") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            )
        },
        bottomBar = {
            Column {
                // 7. BLOC PUBLICITAIRE MODULAIRE HYBRIDE (Hors-ligne + MAJ JSON)
                AdBannerFooter(adConfig) { adManager.openPromoFile(adConfig) }

                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.Radar, contentDescription = null) },
                        label = { Text("Radar (${peers.size})") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1; selectedPrivatePeer = null },
                        icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                        label = { Text("SOS Chantier") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Chat, contentDescription = null) },
                        label = { Text("Privé 1-à-1") }
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> RadarScreen(peers.values.toList()) { peer ->
                    selectedPrivatePeer = peer.profile
                    selectedTab = 2
                }
                1 -> ChatScreen(
                    title = "Canal Général - SOS Chantier",
                    myProfile = myProfile,
                    targetUser = null,
                    messages = messages.filter { it.targetUserId == null },
                    onSendPacket = { meshManager.sendPacket(it) }
                )
                2 -> {
                    if (selectedPrivatePeer == null) {
                        RadarScreen(peers.values.toList(), headerText = "Choisir un technicien (Relais actif)") {
                            selectedPrivatePeer = it.profile
                        }
                    } else {
                        ChatScreen(
                            title = "Privé : ${selectedPrivatePeer!!.fullName}",
                            myProfile = myProfile,
                            targetUser = selectedPrivatePeer,
                            messages = messages.filter {
                                (it.sender.userId == myProfile.userId && it.targetUserId == selectedPrivatePeer!!.userId) ||
                                (it.sender.userId == selectedPrivatePeer!!.userId && it.targetUserId == myProfile.userId)
                            },
                            onSendPacket = { meshManager.sendPacket(it) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RadarScreen(
    peers: List<PeerNode>,
    headerText: String = "Techniciens détectés autour",
    onSelectPeer: (PeerNode) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text(headerText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        if (peers.isEmpty()) {
            Text("Recherche Bluetooth / Wi-Fi Direct en cours...", color = Color.Gray)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(peers) { peer ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onSelectPeer(peer) }
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
