package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.util.UpdateChecker

/**
 * الفحص الصامت عند فتح التطبيق (مرة واحدة في اليوم كحد أقصى) ويعرض
 * بطاقة «يوجد تحديث جديد X» عند توفر إصدار أحدث — ما لم يكن المستخدم
 * قد ضغط «لا تذكرني اليوم» لهذا الإصدار اليوم (isDismissedToday).
 */
@Composable
fun UpdateCheckHost() {
    val context = LocalContext.current
    var update by remember { mutableStateOf<UpdateChecker.UpdateInfo?>(null) }

    LaunchedEffect(Unit) {
        val found = UpdateChecker.checkUpdateForLaunch(context)
        update = if (found != null && UpdateChecker.isDismissedToday(context, found.version)) {
            null
        } else {
            found
        }
    }

    val availableUpdate = update
    if (availableUpdate == null) return

    AnimatedVisibility(
        visible = availableUpdate != null,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        availableUpdate?.let { currentUpdate ->
            UpdateAvailableCard(
                update = currentUpdate,
                onDismissToday = {
                    UpdateChecker.dismissUpdateForToday(context, currentUpdate.version)
                    update = null
                }
            )
        }
    }
}

/**
 * بطاقة «يوجد تحديث جديد X» مع سطر واحد من الجديد وزرّي «تحديث»
 * و«لا تذكرني اليوم». تظهر عند كل فتح ما دام التحديث غير مثبّت،
 * و«لا تذكرني اليوم» يخفيها حتى اليوم التالي فقط.
 */
@Composable
fun UpdateAvailableCard(
    update: UpdateChecker.UpdateInfo,
    onDismissToday: () -> Unit
) {
    val context = LocalContext.current
    val newsLine = UpdateChecker.firstNewsLine(update.body)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .testTag("update_available_card"),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = "يوجد تحديث جديد ${update.version}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            if (newsLine.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = newsLine,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { UpdateChecker.openUpdate(context, update) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("update_card_update_button")
                ) {
                    Text(text = "تحديث")
                }
                OutlinedButton(
                    onClick = onDismissToday,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("update_card_dismiss_button")
                ) {
                    Text(text = "لا تذكرني اليوم")
                }
            }
        }
    }
}
