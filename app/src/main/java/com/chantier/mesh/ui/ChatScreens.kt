package com.chantier.mesh.ui

import android.content.Intent
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.core.content.FileProvider
import com.chantier.mesh.model.*
import com.chantier.mesh.utils.MediaCompressor
import kotlinx.coroutines.delay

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
                                Text(peer.profile.fullName, fontWeight = FontWeight.Bold)
                                Text("Spécialité : ${peer.profile.specialty}", style = MaterialTheme.typography.bodyMedium)
                                Text("Tél/WA : ${peer.profile.phoneWhatsApp}", style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.Send, contentDescription = "Discuter")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatScreen(
    title: String,
    myProfile: TechnicianProfile,
    targetUser: TechnicianProfile?,
    messages: List<MeshPacket>,
    onSendPacket: (MeshPacket) -> Unit
) {
    val context = LocalContext.current
    var inputText by remember { mutableStateOf("") }
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    val voiceRecorder = remember { MediaCompressor.VoiceNoteRecorder(context) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            val base64 = MediaCompressor.compressImageToBase64(context, it)
            if (base64 != null) {
                onSendPacket(
                    MeshPacket(
                        type = PacketType.IMAGE_SHARE,
                        sender = myProfile,
                        targetUserId = targetUser?.userId,
                        textContent = "Photo compressée (< 90 Ko)",
                        mediaBase64 = base64,
                        mediaExtension = "jpg"
                    )
                )
            }
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordSeconds = 0
            while (isRecording && recordSeconds < 20) {
                delay(1000)
                recordSeconds++
            }
            if (isRecording) {
                isRecording = false
                voiceRecorder.stopAndEncodeBase64()?.let { b64 ->
                    onSendPacket(
                        MeshPacket(
                            type = PacketType.VOICE_NOTE,
                            sender = myProfile,
                            targetUserId = targetUser?.userId,
                            textContent = "Note vocale (${recordSeconds}s)",
                            mediaBase64 = b64,
                            mediaExtension = "m4a"
                        )
                    )
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { msg ->
                val isMine = msg.sender.userId == myProfile.userId
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isMine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("${msg.sender.fullName} (${msg.sender.specialty})", style = MaterialTheme.typography.labelSmall)
                        msg.textContent?.let { Text(it) }

                        if (msg.type == PacketType.VOICE_NOTE && msg.mediaBase64 != null) {
                            TextButton(onClick = {
                                val file = MediaCompressor.decodeBase64ToFile(context, msg.mediaBase64, "m4a")
                                MediaPlayer().apply {
                                    setDataSource(file.absolutePath)
                                    prepare()
                                    start()
                                }
                            }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Text("Écouter l'audio")
                            }
                        }

                        if (msg.type == PacketType.IMAGE_SHARE && msg.mediaBase64 != null) {
                            TextButton(onClick = {
                                val file = MediaCompressor.decodeBase64ToFile(context, msg.mediaBase64, "jpg")
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "image/jpeg")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(intent)
                            }) {
                                Icon(Icons.Default.Image, contentDescription = null)
                                Text("Voir la photo")
                            }
                        }
                    }
                }
            }
        }

        if (isRecording) {
            Text("Enregistrement vocal : $recordSeconds / 20s...", color = Color.Red, fontWeight = FontWeight.Bold)
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = { photoPicker.launch("image/*") }) {
                Icon(Icons.Default.PhotoCamera, contentDescription = "Photo")
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(if (isRecording) Color.Red else MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                isRecording = true
                                voiceRecorder.startRecording()
                                tryAwaitRelease()
                                if (isRecording) {
                                    isRecording = false
                                    voiceRecorder.stopAndEncodeBase64()?.let { b64 ->
                                        onSendPacket(
                                            MeshPacket(
                                                type = PacketType.VOICE_NOTE,
                                                sender = myProfile,
                                                targetUserId = targetUser?.userId,
                                                textContent = "Note vocale (${recordSeconds}s)",
                                                mediaBase64 = b64,
                                                mediaExtension = "m4a"
                                            )
                                        )
                                    }
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Mic, contentDescription = "Maintenir pour parler", tint = if (isRecording) Color.White else Color.Black)
            }

            Spacer(Modifier.width(8.dp))

            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text(if (targetUser == null) "Alerte SOS..." else "Message...") },
                modifier = Modifier.weight(1f)
