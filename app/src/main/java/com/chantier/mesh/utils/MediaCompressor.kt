package com.chantier.mesh.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File

object MediaCompressor {

    // 1. COMPRESSION PHOTO : Max 600px, poids cible < 90 Ko
    fun compressImageToBase64(context: Context, imageUri: Uri): String? {
        return try {
            val inputStream = context.contentResolver.openInputStream(imageUri) ?: return null
            val originalBitmap = BitmapFactory.decodeStream(inputStream)
            inputStream.close()

            // Calcul ratio max 600px
            val maxDim = 600
            val ratio = minOf(
                maxDim.toFloat() / originalBitmap.width,
                maxDim.toFloat() / originalBitmap.height,
                1.0f
            )
            val targetWidth = (originalBitmap.width * ratio).toInt()
            val targetHeight = (originalBitmap.height * ratio).toInt()
            val resized = Bitmap.createScaledBitmap(originalBitmap, targetWidth, targetHeight, true)

            // Compression itérative pour garantir < 90 Ko (92 160 octets)
            var quality = 80
            val baos = ByteArrayOutputStream()
            do {
                baos.reset()
                resized.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                quality -= 10
            } while (baos.size() > 90 * 1024 && quality > 15)

            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // 2. ENREGISTREMENT VOCAL ULTRA-COMPRESSÉ : AAC .m4a basse fréquence (~12 kbps -> ~30 Ko pour 20s)
    class VoiceNoteRecorder(private val context: Context) {
        private var recorder: MediaRecorder? = null
        private var outputFile: File? = null

        fun startRecording(): File {
            val dir = File(context.filesDir, "media").apply { mkdirs() }
            val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            outputFile = file

            recorder = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }).apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)             // Mono
                setAudioSamplingRate(16000)     // 16 kHz suffisant pour la voix sur chantier
                setAudioEncodingBitRate(12000)  // 12 kbps => 20 sec = ~30 Ko max
                setMaxDuration(20_000)          // Limite matérielle stricte : 20 secondes
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            return file
        }

        fun stopAndEncodeBase64(): String? {
            return try {
                recorder?.stop()
                recorder?.release()
                recorder = null
                outputFile?.let { file ->
                    if (file.exists()) {
                        val bytes = file.readBytes()
                        Base64.encodeToString(bytes, Base64.NO_WRAP)
                    } else null
                }
            } catch (e: Exception) {
                recorder?.release()
                recorder = null
                null
            }
        }
    }

    fun decodeBase64ToFile(context: Context, base64: String, extension: String): File {
        val dir = File(context.filesDir, "media").apply { mkdirs() }
        val file = File(dir, "rx_${System.currentTimeMillis()}.$extension")
        file.writeBytes(Base64.decode(base64, Base64.NO_WRAP))
        return file
    }
}
