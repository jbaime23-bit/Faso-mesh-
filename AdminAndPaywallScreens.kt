package com.chantier.mesh.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.chantier.mesh.model.AdBannerConfig
import com.chantier.mesh.model.PeerNode
import com.chantier.mesh.utils.AdBannerManager
import com.chantier.mesh.utils.SubscriptionAndBanManager

@Composable
fun SubscriptionLockScreen(
    deviceShortId: String,
    securityManager: SubscriptionAndBanManager,
    onUnlocked: () -> Unit,
    onOpenAdminBypass: () -> Unit
) {
    var codeInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Période d'essai terminée", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Pour continuer à utiliser le réseau Faso-Mesh sur chantier, activez votre abonnement.")
        Spacer(Modifier.height(12.dp))
        Text("Votre ID Appareil : $deviceShortId", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text("Envoyez cet ID par WhatsApp au 78 10 03 10 pour obtenir votre code d'activation.")
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = codeInput,
            onValueChange = { codeInput = it; errorMsg = false },
            label = { Text("Code d'activation (ex: 30-XXXXXX)") },
            modifier = Modifier.fillMaxWidth()
        )
        if (errorMsg) {
            Text("Code invalide. Vérifiez auprès de l'administrateur.", color = Color.Red)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                if (securityManager.verifyAndActivateCode(deviceShortId, codeInput)) {
                    onUnlocked()
                } else {
                    errorMsg = true
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Activer l'application")
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onOpenAdminBypass) {
            Text("Accès Administrateur", color = Color.Gray)
        }
    }
}

@Composable
fun AdminPanelDialog(
    peers: List<PeerNode>,
    currentAd: AdBannerConfig,
    adManager: AdBannerManager,
    securityManager: SubscriptionAndBanManager,
    onAdUpdated: (AdBannerConfig) -> Unit,
    onBanUser: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var isAuthenticated by remember { mutableStateOf(false) }
    var passwordInput by remember { mutableStateOf("") }
    var wrongPass by remember { mutableStateOf(false) }

    var clientIdInput by remember { mutableStateOf("") }
    var generatedCode by remember { mutableStateOf("") }

    var adTitle by remember { mutableStateOf(currentAd.title) }
    var adDesc by remember { mutableStateOf(currentAd.description) }
    var adCta by remember { mutableStateOf(currentAd.ctaText) }
    var adDocText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (!isAuthenticated) "Connexion Administrateur" else "Panneau Admin Faso-Mesh") },
        text = {
            if (!isAuthenticated) {
                Column {
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it; wrongPass = false },
                        label = { Text("Mot de passe Admin") },
                        visualTransformation = PasswordVisualTransformation()
                    )
                    if (wrongPass) Text("Mot de passe incorrect", color = Color.Red)
                }
            } else {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("1. Générateur Code Abonnement", fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = clientIdInput,
                        onValueChange = { clientIdInput = it },
                        label = { Text("ID Appareil client (6 car.)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (clientIdInput.isNotBlank()) generatedCode = securityManager.generateActivationCode(clientIdInput, 30)
                        }) { Text("Code 1 Mois") }
                        Button(onClick = {
                            if (clientIdInput.isNotBlank()) generatedCode = securityManager.generateActivationCode(clientIdInput, 365)
                        }) { Text("Code 1 An") }
                    }
                    if (generatedCode.isNotEmpty()) {
                        Text("Code généré : $generatedCode", fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                    }

                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("2. Bannir un utilisateur connecté", fontWeight = FontWeight.Bold)
                    if (peers.isEmpty()) {
                        Text("Aucun technicien détecté autour.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        peers.forEach { peer ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${peer.profile.fullName} (${securityManager.getDeviceShortId(peer.profile.userId)})")
                                TextButton(onClick = { onBanUser(peer.profile.userId) }) {
                                    Text("Bannir", color = Color.Red)
                                }
                            }
                        }
                    }

                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("3. Modifier la Publicité Bas d'Écran", fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = adTitle, onValueChange = { adTitle = it }, label = { Text("Titre pub") })
                    OutlinedTextField(value = adDesc, onValueChange = { adDesc = it }, label = { Text("Texte annonce") })
                    OutlinedTextField(value = adCta, onValueChange = { adCta = it }, label = { Text("Texte bouton") })
                    OutlinedTextField(value = adDocText, onValueChange = { adDocText = it }, label = { Text("Contenu fiche tarifs (optionnel)") })
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = {
                        val updated = adManager.updateBannerLocally(adTitle, adDesc, adCta, adDocText)
                        onAdUpdated(updated)
                    }) {
                        Text("Publier l'annonce")
                    }
                }
            }
        },
        confirmButton = {
            if (!isAuthenticated) {
                Button(onClick = {
                    if (passwordInput == securityManager.ADMIN_PASSWORD) isAuthenticated = true
                    else wrongPass = true
                }) { Text("Entrer") }
            } else {
                TextButton(onClick = onDismiss) { Text("Fermer") }
            }
        },
        dismissButton = {
            if (!isAuthenticated) TextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}
