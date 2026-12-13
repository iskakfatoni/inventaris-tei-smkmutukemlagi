package id.sch.smkmutukemlagi.pinjamtei.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.sch.smkmutukemlagi.pinjamtei.BuildConfig
import id.sch.smkmutukemlagi.pinjamtei.data.UpdateInfo
import id.sch.smkmutukemlagi.pinjamtei.ui.theme.DarkCard
import id.sch.smkmutukemlagi.pinjamtei.ui.theme.OrangePrimary
import id.sch.smkmutukemlagi.pinjamtei.ui.theme.PurplePrimary
import id.sch.smkmutukemlagi.pinjamtei.ui.theme.TextDim
import id.sch.smkmutukemlagi.pinjamtei.ui.theme.TextMain
import id.sch.smkmutukemlagi.pinjamtei.ui.theme.TextMuted

@Composable
fun UpdateDialog(
    updateInfo: UpdateInfo,
    isDownloading: Boolean,
    statusMessage: String?,
    onInstallUpdate: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        containerColor = DarkCard,
        icon = {
            Icon(
                imageVector = Icons.Default.SystemUpdate,
                contentDescription = null,
                tint = OrangePrimary,
                modifier = Modifier.size(34.dp)
            )
        },
        title = {
            Text(
                text = "Update Tersedia: v${updateInfo.latestVersionName}",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextMain
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Versi terpasang: v${BuildConfig.VERSION_NAME} • Versi terbaru dari GitHub Releases siap diunduh.",
                    fontSize = 12.sp,
                    color = TextMuted
                )

                if (updateInfo.releaseNotes.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Catatan Rilis:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = OrangePrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = updateInfo.releaseNotes,
                        fontSize = 12.sp,
                        color = TextDim
                    )
                }

                if (isDownloading || !statusMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isDownloading) {
                            CircularProgressIndicator(
                                color = OrangePrimary,
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Text(
                            text = statusMessage ?: "Memproses pembaruan...",
                            fontSize = 12.sp,
                            color = TextMain
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onInstallUpdate,
                enabled = !isDownloading,
                colors = ButtonDefaults.buttonColors(containerColor = PurplePrimary)
            ) {
                Text(if (isDownloading) "Mengunduh..." else "Update Sekarang", color = TextMain)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDownloading
            ) {
                Text("Nanti", color = TextDim)
            }
        }
    )
}
