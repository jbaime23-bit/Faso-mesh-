package com.chantier.mesh.ui

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chantier.mesh.model.TechnicianProfile
import com.chantier.mesh.network.MeshNetworkManager
import com.chantier.mesh.utils.AdBannerManager
import com.chantier.mesh.utils.SubscriptionAndBanManager
import com.google.gson.Gson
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
    val securityManager = remember { SubscriptionAndBanManager(context) }
    val gson = remember { Gson() }

    var profile by remember {
        mutableStateOf(
            prefs.getString("profile", null)?.let { gson.fromJson(it, TechnicianProfile::class.java) }
        )
    }
    var isSubActive by remember { mutableStateOf(securityManager.isSubscriptionActive()) }
    var adminOverride by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(Unit) {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.RECORD_AUDIO)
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
    } else if (securityManager.isUserBanned(profile!!.userId) && !adminOverride) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("Accès suspendu par l'administrateur du réseau Faso-Mesh.", color = Color.Red, fontWeight = FontWeight.Bold)
        }
    } else if (!isSubActive && !adminOverride) {
        SubscriptionLockScreen(
            deviceShortId = securityManager.getDeviceShortId(profile!!.userId),
            securityManager = securityManager,
            onUnlocked = { isSubActive = true },
            onOpenAdminBypass = { adminOverride = true }
        )
    } else {
        MainDashboard(profile!!, securityManager)
    }
}

@Composable
fun OnboardingScreen(onComplete: (TechnicianProfile) -> Unit) {
    var name by remember { mutableStateOf("") }
    var specialty by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Identification Faso-Mesh", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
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
        ) { Text("Rejoindre le réseau chantier") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainDashboard(myProfile: TechnicianProfile, securityManager: SubscriptionAndBanManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val meshManager = remember { MeshNetworkManager(context, myProfile, securityManager) }
    val adManager = remember { AdBannerManager(context) }

    val peers by meshManager.peers.collectAsState()
    val messages by meshManager.messages.collectAsState()
    var adConfig by remember { mutableStateOf(adManager.getCurrentBanner()) }
    var showAdminDialog by remember { mutableStateOf(false) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedPrivatePeer by remember { mutableStateOf<TechnicianProfile?>(null) }

    val canGoBack = showAdminDialog || selectedPrivatePeer != null || selectedTab != 0
    BackHandler(enabled = canGoBack) {
        when {
            showAdminDialog -> showAdminDialog = false
            selectedPrivatePeer != null -> selectedPrivatePeer = null
            selectedTab != 0 -> selectedTab = 0
        }
    }

    DisposableEffect(Unit) {
        meshManager.startMesh()
        scope.launch { adManager.syncSilentlyIfOnline { updated -> adConfig = updated } }
        onDispose { meshManager.stopMesh() }
    }

    if (showAdminDialog) {
        AdminPanelDialog(
            peers = peers.values.toList(),
            currentAd = adConfig,
            adManager = adManager,
            securityManager = securityManager,
            onAdUpdated = { adConfig = it },
            onBanUser = { targetId -> meshManager.broadcastAdminBan(targetId) },
            onDismiss = { showAdminDialog = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (selectedPrivatePeer != null || selectedTab != 0) {
                        IconButton(onClick = {
                            if (selectedPrivatePeer != null) {
                                selectedPrivatePeer = null
                            } else {
                                selectedTab = 0
                            }
                        }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Retour")
                        }
                    }
                },
                title = {
                    Column {
                        Text(
                            if (selectedPrivatePeer != null) "Privé : ${selectedPrivatePeer!!.fullName}"
                            else "Faso-Mesh (${peers.size} autour)"
                        )
                        Text("ID: ${securityManager.getDeviceShortId(myProfile.userId)} • ${securityManager.getRemainingDays()}j restants", style = MaterialTheme.typography.labelSmall)
                    }
                },
                actions = {
                    IconButton(onClick = { showAdminDialog = true }) {
                        Icon(Icons.Default.AdminPanelSettings, contentDescription = "Admin")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            )
        },
        bottomBar = {
            Column {
                AdBannerFooter(adConfig) { adManager.openPromoFile(adConfig) }
                NavigationBar {
                    NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0; selectedPrivatePeer = null }, icon = { Icon(Icons.Default.Radar, null) }, label = { Text("Radar (${peers.size})") })
                    NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Default.Chat, null) }, label = { Text("Privé 1-à-1") })
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> RadarScreen(peers.values.toList()) { peer -> selectedPrivatePeer = peer.profile; selectedTab = 1 }
                1 -> {
                    if (selectedPrivatePeer == null) {
                        RadarScreen(peers.values.toList(), "Choisir un technicien (Relais actif)") { selectedPrivatePeer = it.profile }
                    } else {
                        ChatScreen(
                            title = "Privé : ${selectedPrivatePeer!!.fullName}",
                            myProfile = myProfile,
                            targetPeer = selectedPrivatePeer,
                            messages = messages.filter {
                                (it.sender.userId == myProfile.userId && it.targetUserId == selectedPrivatePeer!!.userId) ||
                            (it.sender.userId == selectedPrivatePeer!!.userId && it.targetUserId == myProfile.userId)
                        }) { meshManager.sendPacket(it) }
                    }
                }
            }
        }
    }
}
