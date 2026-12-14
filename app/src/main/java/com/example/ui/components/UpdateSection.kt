package com.example.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.util.UpdateChecker
import kotlinx.coroutines.launch

/** نص فشل التحقق بصدق: قد يكون الاتصال أو الخادم. */
internal const val UPDATE_CHECK_FAILED_TEXT: String =
    "تعذّر التحقق من التحديث الآن — قد يكون الاتصال أو " +
        "الخادم، حاول مجدداً بعد قليل"

private sealed interface UpdateSectionState {
    data object Idle : UpdateSectionState
    data object Checking : UpdateSectionState
    data object UpToDate : UpdateSectionState
    data object CheckFailed : UpdateSectionState
    data class Available(val update: UpdateChecker.UpdateInfo) : UpdateSectionState
}

/**
 * قسم «التحديثات» في شاشة الإعدادات: يعرض الإصدار الحالي وزر التحقق اليدوي
 * مع حالة التحميل، ثم «إصدارك هو الأحدث» أو «يوجد تحديث جديد X» مع زر «تحديث» —
 * أو «تعذّر التحقق» بوضوح إن لم يكن هناك اتصال، فلا يُدّعى أن الإصدار هو الأحدث.
 */
@Composable
fun UpdateSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateSectionState>(UpdateSectionState.Idle) }
    val isChecking = state is UpdateSectionState.Checking

    Column(modifier = modifier.testTag("update_section")) {
        Text(
            text = "التحديثات",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    // الجولة 4: عزل كتلة الإصدار — كانت
                    // تُعرض «(34) 1.0.34» معكوسة في السطر
                    // العربي (لقطة الإعدادات).
                    text = "الإصدار الحالي: \u2066${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\u2069",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        scope.launch {
                            state = UpdateSectionState.Checking
                            state = when (val result = UpdateChecker.fetchLatestUpdate(context)) {
                                is UpdateChecker.LatestCheckResult.Available ->
                                    UpdateSectionState.Available(result.update)
                                UpdateChecker.LatestCheckResult.UpToDate ->
                                    UpdateSectionState.UpToDate
                                UpdateChecker.LatestCheckResult.Unreachable ->
                                    UpdateSectionState.CheckFailed
                            }
                        }
                    },
                    enabled = !isChecking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("update_check_button")
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "جارٍ التحقق…")
                    } else {
                        Text(text = "التحقق من وجود تحديث")
                    }
                }
                when (val currentState = state) {
                    is UpdateSectionState.Available -> {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "يوجد تحديث جديد \u2066${currentState.update.version}\u2069",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val newsLine = UpdateChecker.firstNewsLine(currentState.update.body)
                        if (newsLine.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            // سطر أخبار التحديث يلتف كاملاً
                            // لا يُقصّ بصمت عند سطر واحد.
                            Text(
                                text = newsLine,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        UpdateDownloadButton(
                            update = currentState.update,
                            testTag = "update_section_update_button"
                        )
                    }
                    is UpdateSectionState.UpToDate -> {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "إصدارك هو الأحدث",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("update_status_text")
                        )
                    }
                    is UpdateSectionState.CheckFailed -> {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            // الجولة 32 (حزمة E): Unreachable
                            // تشمل خطأ خادم ورداً تالفاً لا
                            // انقطاع اتصال المستخدم وحده —
                            // لا نلوم اتصاله بغير علم.
                            text = UPDATE_CHECK_FAILED_TEXT,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("update_status_text")
                        )
                    }
                    else -> Unit
                }
            }
        }
    }
}
