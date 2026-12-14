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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.collectAsState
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
/**
 * الجولة 26 (حزمة E): «لا تذكرني اليوم» يختفي أثناء
 * تنزيل هذا الإصدار أو جاهزيته للتثبيت — إخفاء البطاقة
 * حينها يقطع طريق التثبيت حتى الغد رغم أن المستخدم
 * اختار التحديث فعلاً (درز نقي).
 */
internal fun shouldShowUpdateDismiss(
    state: com.example.util.UpdateDownloader.State,
    version: String
): Boolean {
    if (!com.example.util.UpdateDownloader
            .isStateForVersion(state, version)
    ) {
        return true
    }
    return state !is
        com.example.util.UpdateDownloader.State.Downloading &&
        state !is
        com.example.util.UpdateDownloader.State.ReadyToInstall
}

@Composable
fun UpdateAvailableCard(
    update: UpdateChecker.UpdateInfo,
    onDismissToday: () -> Unit
) {
    val context = LocalContext.current
    val newsLine = UpdateChecker.firstNewsLine(update.body)
    val downloadState by com.example.util.UpdateDownloader.state
        .collectAsState()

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
                    text = "يوجد تحديث جديد \u2066${update.version}\u2069",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            if (newsLine.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = newsLine,
                    // جولة 25: سطر الجديد يلتف كاملاً لا
                    // يُقصّ بصمت (كما أُصلح قسم الإعدادات).
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                UpdateDownloadButton(
                    update = update,
                    modifier = Modifier.weight(1f),
                    testTag = "update_card_update_button"
                )
                if (shouldShowUpdateDismiss(
                        downloadState, update.version
                    )
                ) {
                    OutlinedButton(
                        onClick = onDismissToday,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("update_card_dismiss_button")
                    ) {
                        Text(text = "لا تذكرني اليوم")
                    }
                }
            }
        }
    }
}

/**
 * زر «تحديث» المشترك (بطاقة التحديث وقسم الإعدادات):
 * ينزّل APK داخل التطبيق مع شريط تقدم وعدّاد، ثم يثبّت؛
 * عند غياب إذن التثبيت يطلب الإذن ثم يثبّت، والفشل
 * رسالة صادقة مع إعادة محاولة.
 */
@androidx.compose.runtime.Composable
fun UpdateDownloadButton(
    update: UpdateChecker.UpdateInfo,
    modifier: Modifier = Modifier,
    testTag: String = "update_download_button"
) {
    val context = LocalContext.current
    val state by com.example.util.UpdateDownloader.state
        .collectAsState()
    // الجولة 26 (حزمة E): العودة من إعدادات إذن التثبيت
    // لا تغيّر حالة التنزيل فلا إعادة تركيب — كان نص الزر
    // يبقى «السماح بالتثبيت…» بعد منح الإذن. نبضة عند
    // كل استئناف تعيد قراءة canInstall بصدق.
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner =
        androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver {
                _, event ->
            if (event ==
                androidx.lifecycle.Lifecycle.Event.ON_RESUME
            ) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    @Suppress("UNUSED_EXPRESSION") resumeTick
    Column(modifier = modifier) {
        // جولة 25 (حزمة E): حالة إصدار آخر لا تُعرض
        // كأنها لهذا الإصدار — تنزيل جارٍ لإصدار سابق
        // يُقال باسمه، وجاهز/فاشل سابق لا يمنع زر
        // «تحديث» لهذا الإصدار ولا يثبّت ملفه.
        val current = state
        if (current is
            com.example.util.UpdateDownloader.State.Downloading &&
            !com.example.util.UpdateDownloader
                .isStateForVersion(current, update.version)
        ) {
            androidx.compose.material3.LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "جارٍ تنزيل تحديث ${current.version} في الخلفية…",
                style = MaterialTheme.typography.bodyMedium
            )
            // الجولة 27 (حزمة E): إيقاف السابق لبدء
            // الأحدث — كان طريقاً مسدوداً بلا أي زر.
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    com.example.util.UpdateDownloader
                        .cancelDownload(context)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("update_cancel_button")
            ) {
                Text(text = "إيقاف تنزيل ${current.version}")
            }
            return@Column
        }
        when (val current = state.takeIf {
            com.example.util.UpdateDownloader
                .isStateForVersion(it, update.version)
        }) {
            is com.example.util.UpdateDownloader.State.Downloading -> {
                val fraction = com.example.util.UpdateDownloader
                    .progressFraction(current.doneBytes, current.totalBytes)
                if (fraction != null) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    androidx.compose.material3.LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (fraction != null) {
                        "جارٍ تنزيل التحديث… ${(fraction * 100).toInt()}%"
                    } else {
                        "جارٍ تنزيل التحديث…"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                // الجولة 27 (حزمة E): إيقاف التنزيل الجاري
                // متاح دائماً؛ الجزئي يبقى للاستئناف.
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        com.example.util.UpdateDownloader
                            .cancelDownload(context)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("update_cancel_button")
                ) {
                    Text(text = "إيقاف التنزيل")
                }
            }
            is com.example.util.UpdateDownloader.State.ReadyToInstall -> {
                Button(
                    onClick = {
                        if (com.example.util.UpdateDownloader.canInstall(context)) {
                            com.example.util.UpdateDownloader
                                .install(
                                    context, current.apkFile,
                                    update.version
                                )
                        } else {
                            com.example.util.UpdateDownloader
                                .requestInstallPermission(context)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag(testTag)
                ) {
                    Text(
                        text = if (
                            com.example.util.UpdateDownloader.canInstall(context)
                        ) {
                            "تثبيت التحديث"
                        } else {
                            "السماح بالتثبيت ثم التثبيت"
                        }
                    )
                }
            }
            is com.example.util.UpdateDownloader.State.Failed -> {
                Text(
                    text = current.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        // الجولة 21 (حزمة F): تنزيل خلفي
                        // معجَّل لا يموت بمغادرة الشاشة.
                        com.example.util.UpdateDownloader
                            .enqueueDownload(context, update)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag(testTag)
                ) {
                    Text(text = "إعادة محاولة التحديث")
                }
            }
            else -> {
                Button(
                    onClick = {
                        // الجولة 21 (حزمة F): تنزيل خلفي
                        // معجَّل لا يموت بمغادرة الشاشة.
                        com.example.util.UpdateDownloader
                            .enqueueDownload(context, update)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag(testTag)
                ) {
                    Text(text = "تحديث")
                }
            }
        }
    }
}
