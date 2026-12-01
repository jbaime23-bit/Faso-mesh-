package com.chantier.mesh.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chantier.mesh.model.AdBannerConfig

@Composable
fun AdBannerFooter(config: AdBannerConfig, onOpenFile: () -> Unit) {
    Surface(color = Color(0xFFFFF3E0), tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(config.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color(0xFFE65100))
                Text(config.description, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onOpenFile, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                Text(config.ctaText, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
