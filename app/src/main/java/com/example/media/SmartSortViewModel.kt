package com.example.media

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val TAG = "SmartSortViewModel"

/** وقت متبقٍ تقديري بصيغة عربية قصيرة. */
internal fun formatSortEta(etaMs: Long): String {
    val seconds = (etaMs / 1000L).coerceAtLeast(1L)
    return when {
        seconds < 60L -> "$seconds ثانية"
        seconds < 3600L -> "${seconds / 60L} دقيقة"
        else -> "${seconds / 3600L} ساعة و${(seconds % 3600L) / 60L} دقيقة"
    }
}

/**
 * ViewModel powering "منظّم الوسائط":
 * - Conversational Gemini tool-calling assistant (`GeminiMediaAgent`)
 * - Durable AI person folders (`AiPersonFolderStore`)
 * - Audio speaker classification using metadata + compact 6s WAV samples
 */
class SmartSortViewModel(application: Application) : AndroidViewModel(application) {

    private val store = AiPersonFolderStore(application)
    private val chatStore = OrganizerChatStore(application)
    private val sampleEncoder = AudioSampleEncoder(application)
    private val geminiSorter = GeminiMediaSorter()
    private val mediaAgent = GeminiMediaAgent()

    // أدوات ملفات فيزيائية: محرك تخزين بسجل عمليات وسلة استعادة.
    private val fileEngine: DeviceFileEngine by lazy {
        DeviceFileEngine.create(application).also { engine ->
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { engine.purgeExpiredTrash() }
                _canUndoFileOperation.value = engine.lastUndoable() != null
            }
        }
    }
    private val _canUndoFileOperation = MutableStateFlow(false)
    val canUndoFileOperation: StateFlow<Boolean> =
        _canUndoFileOperation.asStateFlow()

    private val _selectedSection = MutableStateFlow(SmartSortSection.AUDIO_PEOPLE)
    val selectedSection: StateFlow<SmartSortSection> = _selectedSection.asStateFlow()

    // 3362: عينات صوتية لا تُرفع إلا بموافقة صريحة — الافتراضي
    // false والمفتاح محفوظ عبر إعادة التشغيل.
    private val consentPrefs =
        application.getSharedPreferences(SMART_SORT_PREFS, android.content.Context.MODE_PRIVATE)
    private val _includeAudioSamples = MutableStateFlow(
        consentPrefs.getBoolean(KEY_INCLUDE_AUDIO_SAMPLES, false)
    )
    val includeAudioSamples: StateFlow<Boolean> = _includeAudioSamples.asStateFlow()

    private val _folders = MutableStateFlow(store.loadFolders())
    val folders: StateFlow<List<AiPersonFolder>> = _folders.asStateFlow()

    private val _videoHistory = MutableStateFlow(store.loadVideoHistory())
    val videoHistory: StateFlow<List<CreatedSmartPlaylistRecord>> = _videoHistory.asStateFlow()

    private val _audioState = MutableStateFlow<SmartAudioTaskState>(SmartAudioTaskState.Idle)
    val audioState: StateFlow<SmartAudioTaskState> = _audioState.asStateFlow()

    private val _videoState = MutableStateFlow<SmartVideoTaskState>(SmartVideoTaskState.Idle)
    val videoState: StateFlow<SmartVideoTaskState> = _videoState.asStateFlow()

    // Conversational Media Organizer state (persisted across restarts)
    private val initialMessages = chatStore.loadMessages()
    private val _chatMessages = MutableStateFlow(initialMessages)
    val chatMessages: StateFlow<List<OrganizerChatMessage>> = _chatMessages.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _activeToolStatus = MutableStateFlow<String?>(null)
    val activeToolStatus: StateFlow<String?> = _activeToolStatus.asStateFlow()

    private val _organizerMood = MutableStateFlow(OrganizerMood.IDLE)
    val organizerMood: StateFlow<OrganizerMood> = _organizerMood.asStateFlow()

    private var llmHistory: List<Content> = rebuildTextHistory(initialMessages)
    private var chatJob: Job? = null
    private var moodResetJob: Job? = null
    private var audioSortJob: Job? = null

    // فرز واسع النطاق: مهمة محفوظة قابلة للإيقاف/الاستئناف/التراجع.
    private val jobStore = OrganizerJobStore(application)
    @Volatile private var sortPauseRequested = false
    @Volatile private var sortCancelRequested = false
    private var currentFoldersBefore: List<AiPersonFolder> = emptyList()
    private val cachedFingerprints = mutableSetOf<String>()

    private val _canRollbackSort = MutableStateFlow(false)
    val canRollbackSort: StateFlow<Boolean> = _canRollbackSort.asStateFlow()

    private val _sortDecisionLog =
        MutableStateFlow<List<OrganizerDecision>>(emptyList())
    val sortDecisionLog: StateFlow<List<OrganizerDecision>> =
        _sortDecisionLog.asStateFlow()

    // ذاكرة قرارات المنظّم: قواعد تعلّم من تصحيحات علي
    // وسجلها — محلية بالكامل، تُطبق على المشابه بلا سؤال.
    private val learnedStore = OrganizerLearnedRuleStore(application)
    private val _learnedRules =
        MutableStateFlow(learnedStore.loadRules())
    val learnedRules: StateFlow<List<OrganizerLearnedRule>> =
        _learnedRules.asStateFlow()
    private val _learnedLog =
        MutableStateFlow(learnedStore.loadLog())
    val learnedLog: StateFlow<List<LearnedDecisionLogEntry>> =
        _learnedLog.asStateFlow()

    // فرز ليلي: مغلق افتراضياً، تفعيل صريح فقط؛ وتقرير
    // صباحي واحد ببطاقة داخل التطبيق.
    private val nightSortStore = NightSortStore(application)
    private val _nightSortEnabled =
        MutableStateFlow(nightSortStore.isEnabled())
    val nightSortEnabled: StateFlow<Boolean> =
        _nightSortEnabled.asStateFlow()
    private val _morningReport =
        MutableStateFlow(nightSortStore.loadReport())
    val morningReport: StateFlow<NightSortReport?> =
        _morningReport.asStateFlow()

    init {
        // مهمة لم تكتمل قبل إغلاق التطبيق: تُعرض للاستئناف
        // دون إعادة المنجز، ولقطتها تتيح التراجع عن الدفعة.
        jobStore.loadJob()?.let { (job, foldersBefore) ->
            currentFoldersBefore = foldersBefore
            _canRollbackSort.value = true
            _sortDecisionLog.value = job.decisions.takeLast(50)
            if (job.isResumable && job.status != OrganizerJobStatus.DONE) {
                _audioState.value = SmartAudioTaskState.Working(
                    stageLabel = "فرز متوقف: أُنجز ${job.processedItems} من " +
                        "${job.totalItems} — استئناف دون إعادة المنجز",
                    progress = if (job.totalItems > 0) {
                        job.processedItems.toFloat() / job.totalItems
                    } else 0f,
                    processedCount = job.processedItems,
                    totalCount = job.totalItems,
                    remainingCount = job.remainingItems,
                    geminiRequestsDone = job.geminiRequestsDone,
                    paused = true,
                    resumable = true,
                    canRollback = true
                )
            }
        }
    }

    private fun rebuildTextHistory(messages: List<OrganizerChatMessage>): List<Content> {
        val textTurns = messages.filter {
            it is OrganizerChatMessage.UserText || it is OrganizerChatMessage.AssistantText
        }.takeLast(20)
        val rebuilt = mutableListOf<Content>()
        for (msg in textTurns) {
            when (msg) {
                is OrganizerChatMessage.UserText -> if (msg.text.isNotBlank()) {
                    rebuilt.add(content("user") { text(msg.text) })
                }
                is OrganizerChatMessage.AssistantText -> if (msg.text.isNotBlank() && rebuilt.isNotEmpty()) {
                    rebuilt.add(content("model") { text(msg.text) })
                }
                else -> Unit
            }
        }
        return rebuilt
    }

    fun selectSection(section: SmartSortSection) {
        _selectedSection.value = section
    }

    fun setIncludeAudioSamples(enabled: Boolean) {
        _includeAudioSamples.value = enabled
        consentPrefs.edit().putBoolean(KEY_INCLUDE_AUDIO_SAMPLES, enabled).apply()
    }

    /**
     * تفعيل/إيقاف الفرز الليلي — الإيقاف يلغي العمل
     * المجدول فوراً ([NightSortScheduler.setEnabled]).
     */
    fun setNightSortEnabled(enabled: Boolean) {
        _nightSortEnabled.value = enabled
        NightSortScheduler.setEnabled(getApplication(), enabled)
    }

    /** إخفاء بطاقة التقرير الصباحي بعد قراءتها. */
    fun dismissMorningReport() {
        nightSortStore.clearReport()
        _morningReport.value = null
    }

    /** تحديث حالة الليلي/التقرير عند فتح شاشة المنظّم. */
    fun refreshNightSortState() {
        _nightSortEnabled.value = nightSortStore.isEnabled()
        _morningReport.value = nightSortStore.loadReport()
        _learnedRules.value = learnedStore.loadRules()
        _learnedLog.value = learnedStore.loadLog()
    }

    /** حذف قاعدة تعلّم بطلب صريح — لا تُطبق بعدها. */
    fun deleteLearnedRule(ruleId: String) {
        _learnedRules.value =
            learnedStore.deleteRule(ruleId, System.currentTimeMillis())
        _learnedLog.value = learnedStore.loadLog()
    }

    /** تأكيد إسناد مقطع لشخص: قاعدة تعلّم للمشابه. */
    fun confirmAssignment(item: MediaItemData, personName: String) {
        captureCorrection(
            kind = LearnedRuleKind.CONFIRM,
            targetName = personName,
            item = item,
            reason = "أكّدتَ أن «${item.title}» لـ«$personName»"
        )
    }

    /** رفض إسناد مقطع لشخص: لا يُسنَد المشابه إليه ثانية. */
    fun rejectAssignment(item: MediaItemData, personName: String) {
        captureCorrection(
            kind = LearnedRuleKind.REJECT,
            targetName = personName,
            item = item,
            reason = "رفضتَ أن «${item.title}» لـ«$personName»"
        )
    }

    /**
     * يلتقط تصحيحاً يدوياً قاعدةً محلية بإشارات المقطع
     * وبصمته المحلية إن وُجدت — بلا أي رفع. تصحيح بلا
     * إشارة قابلة للتعميم لا يصنع قاعدة.
     */
    private fun captureCorrection(
        kind: LearnedRuleKind,
        targetName: String,
        item: MediaItemData,
        reason: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val voiceprint = runCatching {
                LibraryPersistence(getApplication())
                    .loadVoiceprint(personTrackKey(item))
                    ?.takeIf { it.modelVersion == VOICEPRINT_MODEL_VERSION }
                    ?.toTrackVoiceprint()
            }.getOrNull()
            val rule = learnedRuleFromCorrection(
                kind = kind,
                targetName = targetName,
                signals = learnedSignalsOf(item, voiceprint),
                reason = reason,
                nowMs = System.currentTimeMillis()
            ) ?: return@launch
            val updated = learnedStore.recordCorrection(rule)
            withContext(Dispatchers.Main) {
                _learnedRules.value = updated
                _learnedLog.value = learnedStore.loadLog()
            }
        }
    }

    fun resetAudioState() {
        _audioState.value = SmartAudioTaskState.Idle
    }

    fun resetVideoState() {
        _videoState.value = SmartVideoTaskState.Idle
    }

    /** إيقاف مؤقت: تتوقف الطلبات الجديدة ويبقى المنجز محفوظاً. */
    fun pauseAudioSort() {
        sortPauseRequested = true
    }

    /** إلغاء المهمة: المنجز يبقى مطبقاً، والتراجع زر منفصل. */
    fun cancelAudioSort() {
        sortCancelRequested = true
        audioSortJob?.cancel()
        audioSortJob = null
        jobStore.loadJob()?.let { (job, foldersBefore) ->
            jobStore.saveJob(
                job.copy(
                    status = OrganizerJobStatus.CANCELLED,
                    updatedAtMs = System.currentTimeMillis()
                ),
                foldersBefore
            )
        }
        _audioState.value = SmartAudioTaskState.Idle
    }

    /** استئناف مهمة محفوظة دون إعادة العناقيد المنجزة. */
    fun resumeAudioSort(
        allAudios: List<MediaItemData>,
        allVideos: List<MediaItemData> = emptyList()
    ) {
        val (job, _) = jobStore.loadJob() ?: return
        if (!job.isResumable || audioSortJob?.isActive == true) return
        (FirebaseInitStatus.state.value as? FirebaseInitState.Failed)?.let { failed ->
            _audioState.value = SmartAudioTaskState.Error(failed.userMessage)
            return
        }
        sortPauseRequested = false
        sortCancelRequested = false
        audioSortJob = viewModelScope.launch {
            try {
                val summary = executeAudioSortCore(
                    allItems = (allAudios + allVideos).distinctBy { it.id },
                    // 3362: الاستئناف يحترم مفتاح الموافقة الحالي أيضاً.
                    useSamples = job.useSamples && _includeAudioSamples.value,
                    onProgress = {},
                    resumeJob = job
                )
                if (summary.error != null) {
                    _audioState.value = SmartAudioTaskState.Error(summary.error)
                }
            } finally {
                audioSortJob = null
            }
        }
    }

    /** تراجع عن دفعة الفرز كاملة إلى لقطة المجلدات قبلها. */
    fun rollbackLastSort() {
        if (audioSortJob?.isActive == true) return
        val (_, foldersBefore) = jobStore.loadJob() ?: return
        updateAndPersistFolders(foldersBefore)
        jobStore.clearJob()
        _canRollbackSort.value = false
        _sortDecisionLog.value = emptyList()
        _audioState.value = SmartAudioTaskState.Idle
    }

    fun clearChat() {
        chatJob?.cancel()
        chatJob = null
        moodResetJob?.cancel()
        moodResetJob = null
        llmHistory = emptyList()
        _isSending.value = false
        _activeToolStatus.value = null
        _organizerMood.value = OrganizerMood.IDLE
        _chatMessages.value = emptyList()
        chatStore.clear()
    }

    private fun flashMoodAndSettle(mood: OrganizerMood, holdMs: Long) {
        moodResetJob?.cancel()
        _organizerMood.value = mood
        moodResetJob = viewModelScope.launch {
            delay(holdMs)
            if (!_isSending.value && _organizerMood.value == mood) {
                _organizerMood.value = OrganizerMood.IDLE
            }
        }
    }

    fun sendChatMessage(rawText: String, mediaViewModel: MediaPlayerViewModel) {
        val text = rawText.trim()
        if (text.isBlank() || _isSending.value) return
        // 3070: فشل تهيئة Firebase يصل المستخدم بطاقة مفسَّرة، لا محاولة عمياء.
        (FirebaseInitStatus.state.value as? FirebaseInitState.Failed)?.let { failed ->
            appendMessage(
                OrganizerChatMessage.ErrorCard(message = failed.userMessage, retryPrompt = text)
            )
            return
        }

        moodResetJob?.cancel()
        appendMessage(OrganizerChatMessage.UserText(text = text))
        _isSending.value = true
        _activeToolStatus.value = "جارٍ التفكير…"
        _organizerMood.value = OrganizerMood.THINKING

        var streamingMessageId: String? = null

        chatJob = viewModelScope.launch {
            var completedSuccessfully = false
            try {
                val hooks = ToolExecutionHooks(
                    onStatusUpdate = { status -> _activeToolStatus.value = status },
                    onEmitMessage = { msg ->
                        streamingMessageId = null
                        appendMessage(msg)
                    },
                    onRunSpeakerSort = { request ->
                        val selection = selectSpeakerSortItems(
                            audios = mediaViewModel.allAudios.value,
                            videos = mediaViewModel.allVideos.value,
                            minDurationSec = request.minDurationSec,
                            maxDurationSec = request.maxDurationSec,
                            audioIds = request.audioIds
                        )
                        if (selection.items.isEmpty()) {
                            val reason = when {
                                request.audioIds.isNotEmpty() &&
                                    selection.missingIds.size == request.audioIds.distinct().size ->
                                    "لم يُعثر على أي من المعرّفات المطلوبة في المكتبة، فلم يبدأ الفرز."
                                request.minDurationSec != null ->
                                    "لا مقاطع أطول من ${request.minDurationSec / 60} دقيقة " +
                                        "ضمن المحدد (${selection.totalConsidered} مقطعاً فُحص)، فلم يبدأ الفرز."
                                else -> "لا مقاطع مطابقة لشروط الفرز، فلم يبدأ."
                            }
                            AudioSortSummary(
                                folderCount = 0, assignedCount = 0,
                                unassignedCount = 0, message = "",
                                error = reason,
                                errorCode = "empty_selection",
                                errorHint = "وسّع شرط المدة أو ابحث أولاً ثم مرّر معرّفات موجودة.",
                                retryable = false,
                                totalSelected = 0,
                                missingIds = selection.missingIds,
                                excludedByDuration = selection.excludedByDuration,
                                status = "error"
                            )
                        } else {
                            executeAudioSortCore(
                                allItems = selection.items,
                                useSamples = request.includeSamples,
                                onProgress = { label -> _activeToolStatus.value = label }
                            ).copy(
                                missingIds = selection.missingIds,
                                excludedByDuration = selection.excludedByDuration
                            )
                        }
                    },
                    onCreatePersonFolder = { name -> createManualFolder(name) },
                    onRenamePersonFolder = { id, newName -> renameFolder(id, newName) },
                    onDeletePersonFolder = { id -> deleteFolder(id) },
                    onDeleteEmptyFolders = ::deleteEmptyFolders,
                    onMoveAudioToFolder = { itemId, targetId ->
                        moveAudioToFolder(
                            itemId, targetId,
                            (mediaViewModel.allAudios.value +
                                mediaViewModel.allVideos.value)
                                .firstOrNull { it.id == itemId }
                        )
                    },
                    onMoveAudiosToFolder = { itemIds, targetId ->
                        moveAudiosToFolder(itemIds, targetId, mediaViewModel)
                    },
                    getFolders = { _folders.value },
                    getIncludeAudioSamples = { _includeAudioSamples.value },
                    fileEngine = fileEngine,
                    onDeletePersonFolders = { folderIds ->
                        deletePersonFolders(folderIds)
                    },
                    hasAllFilesAccess = {
                        DeviceFileEngine.hasAllFilesAccess(getApplication())
                    }
                )

                val result = mediaAgent.sendTurn(
                    history = llmHistory,
                    userMessage = text,
                    onPhaseChange = { phase ->
                        _organizerMood.value = phase
                        if (phase == OrganizerMood.THINKING && _activeToolStatus.value.isNullOrBlank()) {
                            _activeToolStatus.value = "جارٍ صياغة الرد…"
                        }
                    },
                    onStreamText = { partialText ->
                        val clean = partialText.trimStart()
                        if (clean.isNotEmpty()) {
                            val existingId = streamingMessageId
                            if (existingId == null) {
                                val newMsg = OrganizerChatMessage.AssistantText(text = clean)
                                streamingMessageId = newMsg.id
                                _chatMessages.value = _chatMessages.value + newMsg
                            } else {
                                _chatMessages.value = _chatMessages.value.map { msg ->
                                    if (msg is OrganizerChatMessage.AssistantText && msg.id == existingId) {
                                        msg.copy(text = clean)
                                    } else msg
                                }
                            }
                        }
                    },
                    onToolCall = { call ->
                        dispatchOrganizerTool(call, mediaViewModel, hooks)
                    }
                )
                llmHistory = result.updatedHistory
                if (result.replyText.isNotBlank()) {
                    val existingId = streamingMessageId
                    if (existingId != null) {
                        _chatMessages.value = _chatMessages.value.map { msg ->
                            if (msg is OrganizerChatMessage.AssistantText && msg.id == existingId) {
                                msg.copy(text = result.replyText)
                            } else msg
                        }
                        chatStore.saveMessages(_chatMessages.value)
                    } else {
                        appendMessage(OrganizerChatMessage.AssistantText(text = result.replyText))
                    }
                }
                completedSuccessfully = true
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Media Organizer chat timed out", e)
                appendMessage(
                    OrganizerChatMessage.ErrorCard(
                        message = "انتهت مهلة الاتصال بالمساعد. تحقّق من الإنترنت وأعد المحاولة.",
                        retryPrompt = text
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Media Organizer chat failed", e)
                appendMessage(
                    OrganizerChatMessage.ErrorCard(
                        // لا رسالة استثناء خام أبداً: سبب عربي
                        // مصنّف ومحدد (App Check مثلاً بسببه
                        // وخطوته) بدل إنجليزية Firebase العامة.
                        message = organizerErrorInfo(e).arabicMessage,
                        retryPrompt = text
                    )
                )
            } finally {
                _isSending.value = false
                _activeToolStatus.value = null
                chatJob = null
                if (completedSuccessfully) {
                    flashMoodAndSettle(OrganizerMood.SUCCESS, 2200L)
                } else {
                    flashMoodAndSettle(OrganizerMood.ERROR, 3200L)
                }
            }
        }
    }

    fun approvePendingAction(actionId: String, mediaViewModel: MediaPlayerViewModel) {
        val current = _chatMessages.value
        val card = current.filterIsInstance<OrganizerChatMessage.ConfirmationCard>()
            .firstOrNull { it.action.id == actionId && it.action.status == PendingActionStatus.PENDING }
            ?: return

        // عمليات التخزين الفيزيائية على IO حتى لا تجمد الواجهة
        // (نسخ فيديو كبير)؛ بقية الطفرات خفيفة وفورية كما كانت.
        if (card.action.mutation.isDeviceFileOperation) {
            viewModelScope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    // النقل الفيزيائي يمر بنسخة خطة التنظيم
                    // الاحتياطية قبل التنفيذ؛ فشل حفظها
                    // يوقف العملية ولا يمضي بلا نسخة.
                    if (createPlanBackup(
                            mediaViewModel,
                            "قبل عملية ملفات فيزيائية"
                        ) == null
                    ) {
                        Result.failure(
                            IllegalStateException(
                                "تعذّر حفظ نسخة خطة التنظيم الاحتياطية " +
                                    "قبل عملية الملفات، فأُوقفت ولم يتغير شيء."
                            )
                        )
                    } else {
                        commitPendingMutation(
                            card.action.mutation, mediaViewModel
                        )
                    }
                }
                _canUndoFileOperation.value =
                    fileEngine.lastUndoable() != null
                applyPendingOutcome(actionId, card, outcome)
            }
            return
        }
        applyPendingOutcome(
            actionId, card,
            commitPendingMutation(card.action.mutation, mediaViewModel)
        )
    }

    private fun commitPendingMutation(
        mutation: OrganizerMutation,
        mediaViewModel: MediaPlayerViewModel
    ): Result<String> = commitOrganizerMutation(
        mutation = mutation,
        mediaViewModel = mediaViewModel,
        onRenamePersonFolder = ::renameFolder,
        onDeletePersonFolder = ::deleteFolder,
        onDeleteEmptyFolders = ::deleteEmptyFolders,
        onMoveAudioToFolder = { itemId, targetId ->
            moveAudioToFolder(
                itemId, targetId,
                (mediaViewModel.allAudios.value +
                    mediaViewModel.allVideos.value)
                    .firstOrNull { it.id == itemId }
            )
        },
        getFolders = { _folders.value },
        onMoveAudiosToFolder = { itemIds, targetId ->
            moveAudiosToFolder(itemIds, targetId, mediaViewModel)
        },
        fileEngine = fileEngine,
        onDeletePersonFolders = { folderIds -> deletePersonFolders(folderIds) }
    )

    private fun applyPendingOutcome(
        actionId: String,
        card: OrganizerChatMessage.ConfirmationCard,
        outcome: Result<String>
    ) {
        val updatedAction = outcome.fold(
            onSuccess = { msg ->
                card.action.copy(
                    status = PendingActionStatus.APPROVED,
                    resultMessage = msg
                )
            },
            onFailure = { err ->
                card.action.copy(
                    status = PendingActionStatus.FAILED,
                    resultMessage = err.message ?: "تعذّر تنفيذ الإجراء."
                )
            }
        )
        replaceConfirmationAction(actionId, updatedAction)
    }

    /**
     * حذف جماعي لمجلدات أشخاص مؤكد من المستخدم: نتيجة لكل
     * معرّف ولقطة محفوظة للتراجع عن الدفعة كاملة. لا يمس
     * الملفات الأصلية أبداً.
     */
    fun deletePersonFolders(folderIds: List<String>): BulkPersonFolderDeletePlan {
        val plan = planBulkPersonFolderDelete(_folders.value, folderIds)
        if (plan.deleteCount > 0) {
            jobStore.saveBulkMoveUndo(
                plan.foldersBefore,
                "حذف ${plan.deleteCount} مجلد شخص"
            )
            _canUndoBulkMove.value = true
            updateAndPersistFolders(plan.foldersAfter)
        }
        return plan
    }

    /** تراجع يدوي عن آخر عملية ملفات فيزيائية من زر الواجهة. */
    fun undoLastFileOperation(mediaViewModel: MediaPlayerViewModel) {
        viewModelScope.launch {
            // التراجع نقل فيزيائي أيضاً: نسخة خطة قبل التنفيذ.
            val backedUp = withContext(Dispatchers.IO) {
                createPlanBackup(
                    mediaViewModel, "قبل التراجع عن عملية ملفات"
                ) != null
            }
            if (!backedUp) {
                appendMessage(
                    OrganizerChatMessage.ToolResultCard(
                        title = "تعذّر التراجع عن عملية الملفات",
                        subtitle = "تعذّر حفظ نسخة خطة التنظيم " +
                            "الاحتياطية قبل التراجع، فأُوقف ولم يتغير شيء.",
                        isSuccess = false
                    )
                )
                return@launch
            }
            val result = withContext(Dispatchers.IO) { fileEngine.undoLast() }
            _canUndoFileOperation.value = fileEngine.lastUndoable() != null
            appendMessage(
                OrganizerChatMessage.ToolResultCard(
                    title = if (result.allOk) {
                        "تم التراجع عن آخر عملية ملفات"
                    } else {
                        "تعذّر التراجع عن عملية الملفات"
                    },
                    subtitle = result.arabicSummary("التراجع"),
                    isSuccess = result.allOk
                )
            )
        }
    }

    fun cancelPendingAction(actionId: String) {
        val current = _chatMessages.value
        val card = current.filterIsInstance<OrganizerChatMessage.ConfirmationCard>()
            .firstOrNull { it.action.id == actionId && it.action.status == PendingActionStatus.PENDING }
            ?: return
        replaceConfirmationAction(
            actionId,
            card.action.copy(
                status = PendingActionStatus.CANCELLED,
                resultMessage = "تم إلغاء الإجراء ولم يُعدَّل شيء."
            )
        )
    }

    fun runAudioAutoSort(
        allAudios: List<MediaItemData>,
        allVideos: List<MediaItemData> = emptyList()
    ) {
        (FirebaseInitStatus.state.value as? FirebaseInitState.Failed)?.let { failed ->
            _audioState.value = SmartAudioTaskState.Error(failed.userMessage)
            return
        }
        if (allAudios.isEmpty() && allVideos.isEmpty()) {
            _audioState.value = SmartAudioTaskState.Error("لا توجد ملفات في المكتبة لفرزها.")
            return
        }
        audioSortJob?.cancel()
        sortPauseRequested = false
        sortCancelRequested = false
        val useSamples = _includeAudioSamples.value
        audioSortJob = viewModelScope.launch {
            try {
                val summary = executeAudioSortCore(
                    allItems = (allAudios + allVideos).distinctBy { it.id },
                    useSamples = useSamples,
                    onProgress = { /* StateFlow already updated inside helper */ }
                )
                if (summary.error != null) {
                    _audioState.value = SmartAudioTaskState.Error(summary.error)
                }
            } finally {
                audioSortJob = null
            }
        }
    }

    /**
     * فرز واسع النطاق: تجميع محلي (اسم/قناة/بصمة) أولاً، فلا
     * يذهب إلى Gemini إلا ممثل كل عنقود مشكوك، بطلبات مجمعة
     * متوازية محدودة وحالة محفوظة بعد كل طلب. يعمل على
     * Dispatchers.Default/IO فلا تجمد الواجهة، ويُستأنف بعد
     * إغلاق التطبيق دون إعادة المنجز. العينات للممثل وحده
     * وبموافقة صريحة قائمة لحظة الرفع (3362) — مغلقاً بيانات
     * وصفية فقط ولا رفع خفي.
     */
    private suspend fun executeAudioSortCore(
        allItems: List<MediaItemData>,
        useSamples: Boolean,
        onProgress: (String) -> Unit,
        resumeJob: OrganizerJobState? = null
    ): AudioSortSummary {
        if (allItems.isEmpty()) {
            return AudioSortSummary(0, 0, 0, "", error = "لا توجد ملفات في المكتبة لفرزها.")
        }
        val validIds = allItems.map { it.id }.toSet()
        val itemsById = allItems.associateBy { it.id }
        val foldersBefore = if (resumeJob != null) {
            jobStore.loadJob()?.second ?: _folders.value
        } else {
            _folders.value
        }
        currentFoldersBefore = foldersBefore

        return try {
            onProgress("تجميع محلي بالاسم والقناة وبصمة الصوت…")
            _audioState.value = SmartAudioTaskState.Working(
                stageLabel = "تجميع محلي بالاسم والقناة وبصمة الصوت…",
                progress = 0.02f,
                processedCount = resumeJob?.processedItems ?: 0,
                totalCount = resumeJob?.totalItems ?: allItems.size,
                remainingCount = resumeJob?.remainingItems ?: allItems.size,
                canRollback = true
            )

            val job: OrganizerJobState = if (resumeJob != null) {
                resumeJob
            } else {
                val voiceprints = withContext(Dispatchers.IO) {
                    runCatching {
                        LibraryPersistence(getApplication())
                            .loadVoiceprints()
                            .filter { it.modelVersion == VOICEPRINT_MODEL_VERSION }
                            .associate { it.trackKey to it.toTrackVoiceprint() }
                    }.getOrDefault(emptyMap())
                }
                val manualAssignments = foldersBefore
                    .filter { it.matchSource == AiAudioMatchSource.MANUAL }
                    .flatMap { folder -> folder.itemIds.map { it to folder.name } }
                    .toMap()
                val existingAssignments = foldersBefore
                    .flatMap { folder -> folder.itemIds.map { it to folder.name } }
                    .toMap()
                val cache = withContext(Dispatchers.IO) { jobStore.loadCache() }
                val plan = withContext(Dispatchers.Default) {
                    planOrganizerClusters(
                        items = allItems,
                        voiceprints = voiceprints,
                        knownFolderNames = foldersBefore.map { it.name },
                        existingAssignments = existingAssignments,
                        manualAssignments = manualAssignments,
                        cache = cache,
                        learnedRules = learnedStore.loadRules()
                    )
                }
                newOrganizerJob(
                    id = UUID.randomUUID().toString(),
                    plan = plan,
                    useSamples = useSamples,
                    nowMs = System.currentTimeMillis()
                )
            }

            // تطبيق القرارات المنجزة (محلية/مستأنفة) فوراً وحفظ الحالة.
            applyJobDecisions(job, validIds)
            withContext(Dispatchers.IO) { jobStore.saveJob(job, foldersBefore) }
            _canRollbackSort.value = true
            _sortDecisionLog.value = job.decisions.takeLast(50)
            publishSortProgress(
                OrganizerRunProgress(
                    job = job,
                    etaMs = null,
                    requestsRemaining = chunkRepresentativeClusters(
                        job.clusters.filter {
                            it.plan.needsGemini &&
                                it.status != OrganizerClusterStatus.DONE
                        },
                        job.useSamples
                    ).size
                ),
                onProgress
            )

            val knownNames = foldersBefore.map { it.name } +
                job.clusters.map { it.plan.candidateName }
            val finished = runOrganizerJob(
                initialJob = job,
                itemsById = itemsById,
                knownFolderNames = knownNames,
                classifyBatch = { requests ->
                    // 3362: عينة الممثل وحده، وبموافقة قائمة لحظة الرفع.
                    val batch = withContext(Dispatchers.IO) {
                        requests.map { request ->
                            val wav = if (request.wantSample &&
                                _includeAudioSamples.value
                            ) {
                                sampleEncoder.extractCompactWavSample(request.item)
                            } else {
                                null
                            }
                            request.item to wav
                        }
                    }
                    val hints = requests.associate { request ->
                        request.item.id to buildString {
                            append("ممثل عنقود من ${request.clusterSize} مقطعاً متشابهاً")
                            if (request.candidateName.isNotBlank()) {
                                append("؛ الاسم المرشح محلياً: ${request.candidateName}")
                            }
                            if (request.reason.isNotBlank()) {
                                append("؛ سبب التحقق: ${request.reason}")
                            }
                        }
                    }
                    geminiSorter.classifyAudioBatch(
                        batch = batch,
                        knownFolderNames = knownNames
                            .filter { it.isNotBlank() && it != AI_UNASSIGNED_FOLDER_NAME }
                            .distinct(),
                        clusterHints = hints
                    )
                },
                isTransientFailure = { e -> geminiSorter.isTransientAiFailure(e) },
                shouldPause = { sortPauseRequested },
                onUpdate = { progress ->
                    applyJobDecisions(progress.job, validIds)
                    withContext(Dispatchers.IO) {
                        jobStore.saveJob(progress.job, foldersBefore)
                        cacheFinishedClusters(progress.job)
                    }
                    _sortDecisionLog.value = progress.job.decisions.takeLast(50)
                    publishSortProgress(progress, onProgress)
                }
            )

            withContext(Dispatchers.IO) {
                jobStore.saveJob(finished, foldersBefore)
                cacheFinishedClusters(finished)
            }
            applyJobDecisions(finished, validIds)
            _sortDecisionLog.value = finished.decisions.takeLast(50)
            // عداد قواعد التعلّم المطبقة في هذا الفرز + سجلها.
            val learnedApplied = finished.clusters
                .filter {
                    it.status == OrganizerClusterStatus.DONE &&
                        it.plan.learnedRuleId.isNotBlank()
                }
                .flatMap { cluster ->
                    List(cluster.plan.itemIds.size) {
                        cluster.plan.learnedRuleId
                    }
                }
            if (learnedApplied.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    learnedStore.recordApplications(
                        appliedRuleIds = learnedApplied,
                        itemCount = learnedApplied.size,
                        nowMs = System.currentTimeMillis()
                    )
                }
                _learnedRules.value = learnedStore.loadRules()
                _learnedLog.value = learnedStore.loadLog()
            }

            val workingFolders = _folders.value
            val unassignedCount = workingFolders
                .firstOrNull { it.name == AI_UNASSIGNED_FOLDER_NAME }
                ?.itemIds?.count { it in validIds } ?: 0
            val namedFolders = workingFolders.count {
                it.name != AI_UNASSIGNED_FOLDER_NAME &&
                    it.itemIds.any { id -> id in validIds }
            }
            val assignedCount = workingFolders
                .filter { it.name != AI_UNASSIGNED_FOLDER_NAME }
                .sumOf { folder -> folder.itemIds.count { it in validIds } }
            val localCount = finished.decisions.count {
                it.source == OrganizerDecisionSource.LOCAL_NAME ||
                    it.source == OrganizerDecisionSource.LOCAL_KNOWN_FOLDER ||
                    it.source == OrganizerDecisionSource.LEARNED_RULE ||
                    it.source == OrganizerDecisionSource.CACHE
            }
            val msg = when {
                finished.status == OrganizerJobStatus.PAUSED ->
                    "أُوقف الفرز مؤقتاً: أُنجز ${finished.processedItems} من " +
                        "${finished.totalItems}، والباقي يُستأنف دون إعادة المنجز."
                finished.failedClusters > 0 ->
                    "اكتمل الفرز جزئياً: $assignedCount مقطعاً في $namedFolders مجلداً " +
                        "($localCount محلياً، ${finished.geminiRequestsDone} طلب Gemini)، " +
                        "وتعذّرت ${finished.failedClusters} مجموعة تُستأنف لاحقاً، " +
                        "و$unassignedCount غير مصنّف."
                else ->
                    "تم فرز $assignedCount مقطعاً في $namedFolders مجلد أشخاص: " +
                        "$localCount محلياً بلا طلبات، و${finished.geminiRequestsDone} " +
                        "طلب Gemini لممثلي العناقيد فقط، و$unassignedCount غير مصنّف."
            }
            if (finished.status == OrganizerJobStatus.PAUSED) {
                publishSortProgress(
                    OrganizerRunProgress(finished, etaMs = null, requestsRemaining = 0),
                    onProgress
                )
            } else {
                _audioState.value = SmartAudioTaskState.Success(
                    folderCount = namedFolders,
                    assignedCount = assignedCount,
                    unassignedCount = unassignedCount,
                    message = msg
                )
            }
            onProgress(msg)
            AudioSortSummary(
                folderCount = namedFolders,
                assignedCount = assignedCount,
                unassignedCount = unassignedCount,
                message = msg,
                totalSelected = finished.totalItems,
                processedCount = finished.processedItems,
                remainingCount = finished.remainingItems,
                geminiRequests = finished.geminiRequestsDone,
                localCount = localCount,
                status = when (finished.status) {
                    OrganizerJobStatus.PAUSED -> "paused"
                    OrganizerJobStatus.DONE ->
                        if (finished.failedClusters > 0) "partial" else "done"
                    else -> finished.status.name.lowercase()
                }
            )
        } catch (e: CancellationException) {
            // إلغاء صريح أو موت عملية: الحالة محفوظة للاستئناف/التراجع.
            jobStore.loadJob()?.let { (saved, before) ->
                jobStore.saveJob(
                    saved.copy(
                        status = if (sortCancelRequested) {
                            OrganizerJobStatus.CANCELLED
                        } else {
                            OrganizerJobStatus.PAUSED
                        },
                        updatedAtMs = System.currentTimeMillis()
                    ),
                    before
                )
            }
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Organizer scale sort failed", e)
            val info = organizerErrorInfo(e)
            val saved = jobStore.loadJob()?.first
            AudioSortSummary(
                folderCount = 0, assignedCount = 0, unassignedCount = 0,
                message = "",
                error = info.arabicMessage,
                errorCode = info.code,
                errorHint = info.hint,
                retryable = info.retryable,
                totalSelected = saved?.totalItems ?: allItems.size,
                processedCount = saved?.processedItems ?: 0,
                remainingCount = saved?.remainingItems ?: allItems.size,
                geminiRequests = saved?.geminiRequestsDone ?: 0,
                status = "error"
            )
        }
    }

    /** يطبق قرارات المهمة المنجزة على المجلدات ويحفظها. */
    private fun applyJobDecisions(job: OrganizerJobState, validIds: Set<String>) {
        if (job.decisions.isEmpty()) return
        val entries = job.decisions
            .distinctBy { it.itemId }
            .map { decision ->
                AudioClassificationEntry(
                    itemId = decision.itemId,
                    personName = decision.personName,
                    usedAudioSample = decision.usedAudioSample,
                    reason = decision.reason,
                    confidence = decision.confidence
                )
            }
        val merged = mergeAudioFolderAssignments(
            existing = _folders.value,
            assignments = entries,
            validAudioIds = validIds
        )
        updateAndPersistFolders(merged)
    }

    /** قرارات عناقيد Gemini المنجزة تدخل الكاش فلا تُطلب ثانية. */
    private fun cacheFinishedClusters(job: OrganizerJobState) {
        val now = System.currentTimeMillis()
        val fresh = job.clusters
            .filter {
                it.status == OrganizerClusterStatus.DONE &&
                    it.plan.needsGemini &&
                    it.decidedName.isNotBlank() &&
                    it.decidedName != AI_UNASSIGNED_FOLDER_NAME &&
                    it.plan.fingerprint.isNotBlank() &&
                    it.plan.fingerprint !in cachedFingerprints
            }
            .associate { cluster ->
                cachedFingerprints += cluster.plan.fingerprint
                cluster.plan.fingerprint to CachedOrganizerDecision(
                    personName = cluster.decidedName,
                    confidence = cluster.confidence,
                    reason = cluster.reason,
                    decidedAtMs = now
                )
            }
        if (fresh.isNotEmpty()) jobStore.mergeCache(fresh)
    }

    private fun publishSortProgress(
        progress: OrganizerRunProgress,
        onProgress: (String) -> Unit
    ) {
        val job = progress.job
        val paused = job.status == OrganizerJobStatus.PAUSED || sortPauseRequested
        val etaText = progress.etaMs?.let { eta ->
            if (eta <= 0L) "" else " • متبقٍ تقديرياً ${formatSortEta(eta)}"
        }.orEmpty()
        val label = if (paused && job.status != OrganizerJobStatus.DONE) {
            "فرز متوقف مؤقتاً: ${job.processedItems}/${job.totalItems} " +
                "(متبقٍ ${job.remainingItems})"
        } else {
            "فرز العناقيد: أُنجز ${job.processedItems} من ${job.totalItems} " +
                "• متبقٍ ${job.remainingItems} • طلبات Gemini " +
                "${job.geminiRequestsDone} منجزة و${progress.requestsRemaining} باقية$etaText"
        }
        onProgress(label)
        _audioState.value = SmartAudioTaskState.Working(
            stageLabel = label,
            progress = if (job.totalItems > 0) {
                (job.processedItems.toFloat() / job.totalItems).coerceIn(0f, 1f)
            } else 0f,
            processedCount = job.processedItems,
            totalCount = job.totalItems,
            remainingCount = job.remainingItems,
            etaMs = progress.etaMs,
            geminiRequestsDone = job.geminiRequestsDone,
            geminiRequestsRemaining = progress.requestsRemaining,
            paused = paused && job.status != OrganizerJobStatus.DONE,
            resumable = job.isResumable,
            canRollback = true
        )
    }

    fun renameFolder(folderId: String, newName: String) {
        val clean = normalizeAiFolderName(newName)
        if (clean == AI_UNASSIGNED_FOLDER_NAME && newName.isBlank()) return
        val oldName = _folders.value.firstOrNull { it.id == folderId }?.name
        val updated = _folders.value.map { folder ->
            if (folder.id == folderId) folder.copy(name = clean) else folder
        }
        updateAndPersistFolders(updated)
        // إعادة التسمية تصحيح دمج: المشابه باسم المجلد
        // القديم يُسنَد للجديد في الفرز التالي بلا سؤال.
        if (!oldName.isNullOrBlank() && oldName != clean &&
            clean != AI_UNASSIGNED_FOLDER_NAME
        ) {
            val rule = learnedRuleFromCorrection(
                kind = LearnedRuleKind.ASSIGN,
                targetName = clean,
                signals = LearnedItemSignals(
                    nameKey = canonicalPersonKey(oldName),
                    channelKey = ""
                ),
                reason = "أعدتَ تسمية مجلد «$oldName» إلى «$clean»",
                nowMs = System.currentTimeMillis()
            )
            if (rule != null) {
                _learnedRules.value = learnedStore.recordCorrection(rule)
                _learnedLog.value = learnedStore.loadLog()
            }
        }
    }

    fun deleteFolder(folderId: String) {
        val updated = _folders.value.filterNot { it.id == folderId }
        updateAndPersistFolders(updated)
    }

    fun deleteEmptyFolders(folderIds: List<String>): Int {
        val idSet = folderIds.toSet()
        val before = _folders.value.size
        val updated = _folders.value.filterNot { it.id in idSet && it.itemIds.isEmpty() }
        updateAndPersistFolders(updated)
        return before - updated.size
    }

    fun createManualFolder(name: String): AiPersonFolder? {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return null
        val newFolder = AiPersonFolder(
            id = UUID.randomUUID().toString(),
            name = normalizeAiFolderName(trimmed),
            itemIds = emptyList(),
            matchSource = AiAudioMatchSource.MANUAL,
            summary = "تم إنشاؤه من منظّم الوسائط"
        )
        updateAndPersistFolders(listOf(newFolder) + _folders.value)
        return newFolder
    }

    fun moveAudioToFolder(
        itemId: String,
        targetFolderId: String,
        item: MediaItemData? = null
    ) {
        val fromName = _folders.value
            .firstOrNull { itemId in it.itemIds }?.name
        val targetName = _folders.value
            .firstOrNull { it.id == targetFolderId }?.name
        val updated = _folders.value.map { folder ->
            val without = folder.itemIds.filterNot { it == itemId }
            if (folder.id == targetFolderId) {
                folder.copy(itemIds = without + itemId)
            } else {
                folder.copy(itemIds = without)
            }
        }.filter { it.itemIds.isNotEmpty() || it.matchSource == AiAudioMatchSource.MANUAL || it.id == targetFolderId }
        updateAndPersistFolders(updated)
        // نقل يدوي لشخص آخر = تصحيح يُتعلَّم للمشابه.
        if (item != null && !targetName.isNullOrBlank() &&
            targetName != AI_UNASSIGNED_FOLDER_NAME &&
            fromName != targetName
        ) {
            captureCorrection(
                kind = LearnedRuleKind.ASSIGN,
                targetName = targetName,
                item = item,
                reason = if (fromName.isNullOrBlank()) {
                    "نقلتَ «${item.title}» يدوياً إلى «$targetName»"
                } else {
                    "نقلتَ «${item.title}» من «$fromName» إلى «$targetName»"
                }
            )
        }
    }

    private val _canUndoBulkMove = MutableStateFlow(
        jobStore.loadBulkMoveUndo() != null
    )
    val canUndoBulkMove: StateFlow<Boolean> = _canUndoBulkMove.asStateFlow()

    /**
     * نقل جماعي مؤكد من المستخدم: نتيجة لكل عنصر، منع تكرار،
     * ولقطة محفوظة للتراجع عن الدفعة كاملة ولو أُغلق التطبيق.
     */
    fun moveAudiosToFolder(
        itemIds: List<String>,
        targetFolderId: String,
        mediaViewModel: MediaPlayerViewModel
    ): BulkMoveOutcome {
        val validIds = (mediaViewModel.allAudios.value +
            mediaViewModel.allVideos.value).map { it.id }.toSet()
        val outcome = planBulkMove(
            folders = _folders.value,
            itemIds = itemIds,
            targetFolderId = targetFolderId,
            validItemIds = validIds
        )
        if (outcome.movedCount > 0) {
            val targetName = _folders.value
                .firstOrNull { it.id == targetFolderId }?.name.orEmpty()
            jobStore.saveBulkMoveUndo(
                outcome.foldersBefore,
                "نقل ${outcome.movedCount} مقطعاً إلى «$targetName»"
            )
            _canUndoBulkMove.value = true
            updateAndPersistFolders(outcome.foldersAfter)
            // نقل جماعي مؤكد = تصحيح: قاعدة لكل إشارة اسم/
            // قناة مميزة بين المنقول (بسقف) لا قاعدة لكل مقطع.
            if (targetName.isNotBlank() &&
                targetName != AI_UNASSIGNED_FOLDER_NAME
            ) {
                val itemsById = (mediaViewModel.allAudios.value +
                    mediaViewModel.allVideos.value).associateBy { it.id }
                val seenSignals = mutableSetOf<String>()
                for (itemId in itemIds) {
                    val item = itemsById[itemId] ?: continue
                    val signals = learnedSignalsOf(item)
                    val signalKey = "${signals.nameKey}|${signals.channelKey}"
                    if (signalKey == "|" || !seenSignals.add(signalKey)) {
                        continue
                    }
                    if (seenSignals.size > 8) break
                    captureCorrection(
                        kind = LearnedRuleKind.ASSIGN,
                        targetName = targetName,
                        item = item,
                        reason = "نقلتَ جماعياً ${outcome.movedCount} " +
                            "مقطعاً إلى «$targetName»"
                    )
                }
            }
        }
        return outcome
    }

    /** تراجع عن آخر نقل جماعي إلى لقطة ما قبله. */
    fun undoBulkMove() {
        val (foldersBefore, _) = jobStore.loadBulkMoveUndo() ?: return
        updateAndPersistFolders(foldersBefore)
        jobStore.clearBulkMoveUndo()
        _canUndoBulkMove.value = false
    }

    // -----------------------------------------------------------------
    // دفعة 6 (اقتراحات علي): «أصلح كل شيء» + مكررات
    // بالبصمة + نسخة خطة التنظيم. تقرير قبل التنفيذ
    // دائماً، تأكيد واحد، نسخة احتياطية قبل أي نقل
    // فيزيائي، سلة بدل حذف نهائي، وتراجع كامل.
    // -----------------------------------------------------------------

    private val fixAllStore by lazy {
        OrganizerFixAllStore(getApplication())
    }

    private val _fixAllState =
        MutableStateFlow<FixAllUiState>(FixAllUiState.Idle)
    val fixAllState: StateFlow<FixAllUiState> = _fixAllState.asStateFlow()

    private val _duplicateGroups =
        MutableStateFlow<List<DuplicateGroup>>(emptyList())
    val duplicateGroups: StateFlow<List<DuplicateGroup>> =
        _duplicateGroups.asStateFlow()

    /** تغيير المستخدم للنسخة الباقية: مجموعة ← عنصر. */
    private val _duplicateKeepers =
        MutableStateFlow<Map<String, String>>(emptyMap())
    val duplicateKeepers: StateFlow<Map<String, String>> =
        _duplicateKeepers.asStateFlow()

    private val _planBackups =
        MutableStateFlow<List<OrganizerPlanBackup>>(emptyList())
    val planBackups: StateFlow<List<OrganizerPlanBackup>> =
        _planBackups.asStateFlow()

    private var fixAllJob: Job? = null

    /** هل يوجد تراجع محفوظ (نسخة + دفعة سلة) ولو بعد إغلاق؟ */
    val canUndoFixAll: Boolean
        get() = consentPrefs.getString(KEY_FIXALL_UNDO_BACKUP, null) != null

    fun refreshPlanBackups() {
        _planBackups.value = fixAllStore.loadBackups()
    }

    fun dismissFixAll() {
        if (_fixAllState.value is FixAllUiState.Executing ||
            _fixAllState.value is FixAllUiState.Scanning
        ) {
            return
        }
        _fixAllState.value = FixAllUiState.Idle
    }

    fun cancelFixAllScan() {
        fixAllJob?.cancel()
        _fixAllState.value = FixAllUiState.Idle
    }

    fun setDuplicateKeeper(groupId: String, itemId: String) {
        _duplicateKeepers.value = _duplicateKeepers.value + (groupId to itemId)
    }

    /**
     * فحص بصمات المكررات: الأحجام أولاً، والبصمة
     * للمترشحين فقط (حجم متطابق أو عنوان ومدة) فلا
     * تُقرأ مكتبة كبيرة كلها. تقدم معروض، وقابل للإلغاء.
     */
    private suspend fun scanDuplicateGroups(
        audios: List<MediaItemData>,
        videos: List<MediaItemData>,
        onProgress: (String, Float) -> Unit
    ): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        val items = (audios + videos).distinctBy { it.mediaType to it.id }
        val sized = items.mapIndexed { index, item ->
            if (index % 200 == 0) {
                currentCoroutineContext().ensureActive()
                onProgress(
                    "جارٍ جرد أحجام المكتبة… ${index + 1} من ${items.size}",
                    if (items.isEmpty()) 0f
                    else (index + 1).toFloat() / items.size * 0.3f
                )
            }
            DuplicateEntry(item = item, sizeBytes = fixAllStore.sizeOf(item))
        }
        val bySize = sized.filter { it.sizeBytes > 0 }
            .groupBy { it.item.mediaType to it.sizeBytes }
            .values.filter { it.size > 1 }.flatten()
        // العنوان وحده مرشّحاً: عنقود المدة يحسمه المنطق
        // النقي، فلا تفوت مدتان متقاربتان عند حدّ فاصل.
        val byTitle = sized
            .filter {
                it.item.durationMs > 0 &&
                    duplicateTitleKey(it.item.title).isNotBlank()
            }
            .groupBy { it.item.mediaType to duplicateTitleKey(it.item.title) }
            .values.filter { it.size > 1 }.flatten()
        val candidateIds = (bySize + byTitle).map { it.item.id }.toSet()
        val candidates = sized.filter { it.item.id in candidateIds }
        val hashed = candidates.mapIndexed { index, entry ->
            currentCoroutineContext().ensureActive()
            onProgress(
                "جارٍ حساب بصمات المكررات… ${index + 1} من ${candidates.size}",
                if (candidates.isEmpty()) 1f
                else 0.3f + 0.7f * (index + 1).toFloat() / candidates.size
            )
            entry.copy(contentHash = fixAllStore.contentHashOf(entry.item))
        }
        findDuplicateGroups(hashed)
    }

    /** زر «أصلح كل شيء»: تقرير فقط — لا تنفيذ هنا. */
    fun scanFixAll(mediaViewModel: MediaPlayerViewModel) {
        if (fixAllJob?.isActive == true) return
        val audios = mediaViewModel.allAudios.value
        val videos = mediaViewModel.allVideos.value
        fixAllJob = viewModelScope.launch {
            _fixAllState.value = FixAllUiState.Scanning(
                "جارٍ فحص المجلدات والمكررات…", 0f
            )
            try {
                val groups = scanDuplicateGroups(audios, videos) { label, p ->
                    _fixAllState.value = FixAllUiState.Scanning(label, p)
                }
                _duplicateGroups.value = groups
                val report = buildFixAllReport(
                    folders = _folders.value,
                    audios = audios,
                    videos = videos,
                    duplicateGroups = groups
                )
                _fixAllState.value = FixAllUiState.Report(report)
            } catch (_: CancellationException) {
                _fixAllState.value = FixAllUiState.Idle
            } catch (e: Exception) {
                _fixAllState.value = FixAllUiState.Error(
                    "تعذّر الفحص: ${e.message ?: "خطأ غير معروف"}"
                )
            }
        }
    }

    /** فحص المكررات وحده لورقة المكررات. */
    fun scanDuplicates(mediaViewModel: MediaPlayerViewModel) {
        if (fixAllJob?.isActive == true) return
        val audios = mediaViewModel.allAudios.value
        val videos = mediaViewModel.allVideos.value
        fixAllJob = viewModelScope.launch {
            _fixAllState.value = FixAllUiState.Scanning(
                "جارٍ فحص المكررات بالبصمة…", 0f
            )
            try {
                val groups = scanDuplicateGroups(audios, videos) { label, p ->
                    _fixAllState.value = FixAllUiState.Scanning(label, p)
                }
                _duplicateGroups.value = groups
                _duplicateKeepers.value = emptyMap()
                _fixAllState.value = FixAllUiState.DuplicatesReady(groups)
            } catch (_: CancellationException) {
                _fixAllState.value = FixAllUiState.Idle
            } catch (e: Exception) {
                _fixAllState.value = FixAllUiState.Error(
                    "تعذّر فحص المكررات: ${e.message ?: "خطأ غير معروف"}"
                )
            }
        }
    }

    /**
     * نسخة احتياطية لخطة التنظيم الآن (قبل أي نقل
     * فيزيائي). null = فشل الحفظ على القرص، وعلى
     * المستدعي إيقاف أي نقل/حذف لا المضي بلا نسخة.
     */
    fun createPlanBackup(
        mediaViewModel: MediaPlayerViewModel,
        label: String = "نسخة يدوية"
    ): OrganizerPlanBackup? {
        val backup = buildOrganizerPlanBackup(
            id = UUID.randomUUID().toString(),
            createdAtMs = System.currentTimeMillis(),
            label = label,
            folders = _folders.value,
            personOverrides = mediaViewModel.personOverrides.value,
            items = mediaViewModel.allAudios.value +
                mediaViewModel.allVideos.value
        )
        if (fixAllStore.saveBackup(backup).isFailure) return null
        refreshPlanBackups()
        return backup
    }

    /** زر النسخة اليدوية: نتيجة مصرَّح بها نجاحاً أو فشلاً. */
    fun createPlanBackupManual(mediaViewModel: MediaPlayerViewModel) {
        val backup = createPlanBackup(mediaViewModel)
        _fixAllState.value = if (backup != null) {
            FixAllUiState.Done(
                lines = listOf(
                    "أُنشئت نسخة احتياطية لخطة التنظيم: " +
                        "${backup.folders.size} مجلداً و" +
                        "${backup.assignedCount} إسناداً."
                ),
                canUndo = canUndoFixAll
            )
        } else {
            FixAllUiState.Error(
                "تعذّر حفظ النسخة الاحتياطية على الجهاز؛ لم يتغير شيء."
            )
        }
    }

    /**
     * استعادة نسخة بضغطة واحدة + تحقق معروض: المجلدات
     * والإسنادات وقرارات الشخص تعود كما كانت، وما
     * غاب ملفه من المكتبة يُصرَّح به لا يُدّعى نجاحه.
     */
    fun restorePlanBackup(
        backup: OrganizerPlanBackup,
        mediaViewModel: MediaPlayerViewModel
    ) {
        // الاستعادة نفسها قابلة للتراجع: نسخة من الحالة
        // الحالية أولاً، وفشلها يوقف الاستعادة.
        val preBackup = createPlanBackup(
            mediaViewModel, "قبل استعادة نسخة «${backup.label}»"
        )
        if (preBackup == null) {
            _fixAllState.value = FixAllUiState.Error(
                "تعذّر حفظ نسخة من الحالة الحالية قبل الاستعادة؛ " +
                    "لم تُستعد النسخة ولم يتغير شيء."
            )
            return
        }
        updateAndPersistFolders(backup.folders)
        // تثبيت ملف النسخة المستعادة حتى لا يطرده تقليم
        // النسخ القديمة الذي أحدثته نسخة ما قبل الاستعادة.
        fixAllStore.saveBackup(backup)
        refreshPlanBackups()
        mediaViewModel.restorePersonOverridesSnapshot(backup.personOverrides)
        val currentIds = (mediaViewModel.allAudios.value +
            mediaViewModel.allVideos.value).map { it.id }.toSet()
        val verification = verifyOrganizerRestore(
            backup = backup,
            foldersAfter = _folders.value,
            currentItemIds = currentIds
        )
        _fixAllState.value = FixAllUiState.Done(
            lines = listOf(
                "استُعيدت نسخة «${backup.label}» " +
                    "(حالتك قبلها محفوظة نسخةً للرجوع).",
                verification.summaryArabic()
            ),
            canUndo = canUndoFixAll
        )
    }

    private fun rememberFixAllUndo(backupId: String, batchId: String) {
        consentPrefs.edit()
            .putString(KEY_FIXALL_UNDO_BACKUP, backupId)
            .putString(KEY_FIXALL_UNDO_BATCH, batchId)
            .apply()
    }

    /**
     * تنفيذ الإصلاح بعد تأكيد واحد على التقرير:
     * نسخة احتياطية أولاً، خطة المجلدات، ثم نقل
     * زوائد المكررات المؤكدة إلى السلة بدفعات مع
     * تقدم ونتيجة لكل عنصر فشل.
     */
    fun confirmFixAll(
        selection: FixAllSelection,
        mediaViewModel: MediaPlayerViewModel
    ) {
        val report = (_fixAllState.value as? FixAllUiState.Report)?.report
            ?: return
        if (fixAllJob?.isActive == true) return
        fixAllJob = viewModelScope.launch {
            try {
                val backup = createPlanBackup(
                    mediaViewModel, "قبل «أصلح كل شيء»"
                ) ?: run {
                    _fixAllState.value = FixAllUiState.Error(
                        "تعذّر حفظ النسخة الاحتياطية قبل الإصلاح؛ " +
                            "أُوقف كل شيء ولم يتغير شيء."
                    )
                    return@launch
                }
                val validIds = (mediaViewModel.allAudios.value +
                    mediaViewModel.allVideos.value).map { it.id }.toSet()
                val outcome = applyFixAllPlan(
                    folders = _folders.value,
                    report = report,
                    selection = selection,
                    validItemIds = validIds
                )
                updateAndPersistFolders(outcome.foldersAfter)
                val lines = outcome.resultLines.toMutableList()
                val batchId = UUID.randomUUID().toString()
                if (selection.trashConfirmedDuplicates &&
                    report.confirmedDuplicateGroups.isNotEmpty()
                ) {
                    val extraEntries =
                        report.confirmedDuplicateGroups.flatMap { group ->
                            val keeper = _duplicateKeepers.value[group.id]
                                ?: group.suggestedKeeperId
                            group.entries.filter { it.item.id != keeper }
                        }
                    val trashed = trashExtrasInBatches(
                        extraEntries.map { it.item },
                        batchId, mediaViewModel, lines
                    )
                    if (trashed > 0) {
                        val freed = extraEntries
                            .filter { it.sizeBytes > 0 }
                            .sumOf { it.sizeBytes }
                        lines += "نُقل $trashed ملفاً مكرراً مؤكداً إلى السلة" +
                            " (تتحرر ${formatBytesArabic(freed)}" +
                            " عند إفراغها؛ التراجع يعيدها)."
                    }
                }
                rememberFixAllUndo(backup.id, batchId)
                _duplicateGroups.value = emptyList()
                _fixAllState.value = FixAllUiState.Done(lines, canUndo = true)
            } catch (_: CancellationException) {
                _fixAllState.value = FixAllUiState.Idle
            } catch (e: Exception) {
                _fixAllState.value = FixAllUiState.Error(
                    "تعذّر تنفيذ الإصلاح: ${e.message ?: "خطأ غير معروف"}"
                )
            }
        }
    }

    /**
     * حذف مكررات مختارة من ورقة المكررات: المؤكدة
     * كلها + المحتملة التي اختارها المستخدم صراحة فقط.
     * نسخة قبلها، سلة لا حذف نهائي، نتيجة لكل عنصر.
     */
    fun deleteSelectedDuplicates(
        selectedProbableGroupIds: Set<String>,
        mediaViewModel: MediaPlayerViewModel
    ) {
        val groups = _duplicateGroups.value.filter { group ->
            group.tier == DuplicateTier.CONFIRMED ||
                group.id in selectedProbableGroupIds
        }
        if (groups.isEmpty() || fixAllJob?.isActive == true) return
        fixAllJob = viewModelScope.launch {
            try {
                val backup = createPlanBackup(
                    mediaViewModel, "قبل حذف المكررات"
                ) ?: run {
                    _fixAllState.value = FixAllUiState.Error(
                        "تعذّر حفظ النسخة الاحتياطية قبل حذف المكررات؛ " +
                            "أُوقف كل شيء ولم يتغير شيء."
                    )
                    return@launch
                }
                val batchId = UUID.randomUUID().toString()
                val extras = groups.flatMap { group ->
                    val keeper = _duplicateKeepers.value[group.id]
                        ?: group.suggestedKeeperId
                    group.entries.filter { it.item.id != keeper }
                        .map { it.item }
                }
                val lines = mutableListOf<String>()
                val trashed = trashExtrasInBatches(
                    extras, batchId, mediaViewModel, lines
                )
                val freed = groups.sumOf { group ->
                    val keeper = _duplicateKeepers.value[group.id]
                        ?: group.suggestedKeeperId
                    group.reclaimableBytes(keeper)
                }
                lines.add(
                    0,
                    "نُقل $trashed من ${extras.size} نسخة زائدة إلى السلة؛" +
                        " مساحة تتحرر عند إفراغها: ${formatBytesArabic(freed)}."
                )
                rememberFixAllUndo(backup.id, batchId)
                _duplicateGroups.value = _duplicateGroups.value
                    .filterNot { it in groups }
                _fixAllState.value = FixAllUiState.Done(lines, canUndo = true)
            } catch (_: CancellationException) {
                _fixAllState.value = FixAllUiState.Idle
            } catch (e: Exception) {
                _fixAllState.value = FixAllUiState.Error(
                    "تعذّر حذف المكررات: ${e.message ?: "خطأ غير معروف"}"
                )
            }
        }
    }

    /** نقل زوائد للسلة بدفعات 20 مع تقدم؛ يعيد عدد المنقول. */
    private suspend fun trashExtrasInBatches(
        extras: List<MediaItemData>,
        batchId: String,
        mediaViewModel: MediaPlayerViewModel,
        lines: MutableList<String>
    ): Int {
        var trashed = 0
        val trashedIds = mutableSetOf<String>()
        extras.chunked(20).forEachIndexed { batchIndex, batch ->
            batch.forEach { item ->
                val result = withContext(Dispatchers.IO) {
                    fixAllStore.trashItem(item, batchId)
                }
                result.onSuccess {
                    trashed++
                    trashedIds += item.id
                }.onFailure { error ->
                    lines += "تعذّر نقل «${item.title}»: ${error.message}"
                }
            }
            _fixAllState.value = FixAllUiState.Executing(
                label = "جارٍ نقل المكررات إلى السلة…",
                done = minOf((batchIndex + 1) * 20, extras.size),
                total = extras.size
            )
        }
        if (trashedIds.isNotEmpty()) {
            mediaViewModel.removeItemsFromLibraryByIds(trashedIds)
            updateAndPersistFolders(
                _folders.value.map { folder ->
                    folder.copy(
                        itemIds = folder.itemIds.filterNot { it in trashedIds }
                    )
                }
            )
        }
        return trashed
    }

    /**
     * تراجع كامل عن آخر إصلاح/حذف مكررات: استعادة
     * ملفات السلة لدفعتها + نسخة الخطة، مع تحقق.
     * العناصر تعود لقوائم المكتبة عند المسح التالي.
     */
    fun undoFixAll(mediaViewModel: MediaPlayerViewModel) {
        val backupId = consentPrefs.getString(KEY_FIXALL_UNDO_BACKUP, null)
        val batchId = consentPrefs.getString(KEY_FIXALL_UNDO_BATCH, null)
        if (backupId == null || fixAllJob?.isActive == true) return
        fixAllJob = viewModelScope.launch {
            try {
                val lines = mutableListOf<String>()
                val entries = withContext(Dispatchers.IO) {
                    fixAllStore.trashEntries()
                        .filter { it.batchId == batchId }
                }
                var restored = 0
                entries.chunked(20).forEachIndexed { batchIndex, batch ->
                    batch.forEach { entry ->
                        val result = withContext(Dispatchers.IO) {
                            fixAllStore.restoreTrashEntry(entry)
                        }
                        result.onSuccess { restored++ }
                            .onFailure { error ->
                                lines += "تعذّرت استعادة «${entry.title}»: " +
                                    error.message
                            }
                    }
                    _fixAllState.value = FixAllUiState.Executing(
                        label = "جارٍ التراجع واستعادة الملفات…",
                        done = minOf((batchIndex + 1) * 20, entries.size),
                        total = entries.size
                    )
                }
                if (entries.isNotEmpty()) {
                    lines.add(
                        0,
                        "استُعيد $restored من ${entries.size} ملف من السلة؛" +
                            " تظهر في المكتبة بعد المسح التالي."
                    )
                }
                val backup = fixAllStore.loadBackups()
                    .firstOrNull { it.id == backupId }
                if (backup != null) {
                    updateAndPersistFolders(backup.folders)
                    mediaViewModel.restorePersonOverridesSnapshot(
                        backup.personOverrides
                    )
                    val currentIds = (mediaViewModel.allAudios.value +
                        mediaViewModel.allVideos.value).map { it.id }.toSet() +
                        entries.map { it.itemId }
                    lines += verifyOrganizerRestore(
                        backup, _folders.value, currentIds
                    ).summaryArabic()
                } else {
                    lines += "نسخة الخطة الاحتياطية غير موجودة؛" +
                        " استُعيدت الملفات فقط."
                }
                val fullyUndone = restored == entries.size &&
                    backup != null
                if (fullyUndone) {
                    consentPrefs.edit()
                        .remove(KEY_FIXALL_UNDO_BACKUP)
                        .remove(KEY_FIXALL_UNDO_BATCH)
                        .apply()
                } else {
                    // فشل جزئي: يبقى التراجع متاحاً لإعادة
                    // محاولة ما تعذّر، لا يُمسح سجلّه.
                    lines += "بقي التراجع متاحاً لإعادة محاولة ما تعذّر."
                }
                _fixAllState.value =
                    FixAllUiState.Done(lines, canUndo = !fullyUndone)
            } catch (_: CancellationException) {
                _fixAllState.value = FixAllUiState.Idle
            } catch (e: Exception) {
                _fixAllState.value = FixAllUiState.Error(
                    "تعذّر التراجع: ${e.message ?: "خطأ غير معروف"}"
                )
            }
        }
    }

    fun clearAllFolders() {
        updateAndPersistFolders(emptyList())
        _audioState.value = SmartAudioTaskState.Idle
    }

    private fun appendMessage(message: OrganizerChatMessage) {
        val updated = _chatMessages.value + message
        _chatMessages.value = updated
        chatStore.saveMessages(updated)
    }

    private fun replaceConfirmationAction(actionId: String, updated: PendingToolAction) {
        val next = _chatMessages.value.map { msg ->
            if (msg is OrganizerChatMessage.ConfirmationCard && msg.action.id == actionId) {
                msg.copy(action = updated)
            } else {
                msg
            }
        }
        _chatMessages.value = next
        chatStore.saveMessages(next)
    }

    private fun updateAndPersistFolders(folders: List<AiPersonFolder>) {
        _folders.value = folders
        store.saveFolders(folders)
    }
}

private const val SMART_SORT_PREFS = "smart_sort_prefs"
internal const val KEY_INCLUDE_AUDIO_SAMPLES = "include_audio_samples"

/** حالة واجهة «أصلح كل شيء»/المكررات (دفعة 6). */
sealed interface FixAllUiState {
    data object Idle : FixAllUiState
    data class Scanning(val label: String, val progress: Float) :
        FixAllUiState
    data class Report(val report: FixAllReport) : FixAllUiState
    data class DuplicatesReady(val groups: List<DuplicateGroup>) :
        FixAllUiState
    data class Executing(val label: String, val done: Int, val total: Int) :
        FixAllUiState
    data class Done(val lines: List<String>, val canUndo: Boolean) :
        FixAllUiState
    data class Error(val message: String) : FixAllUiState
}

private const val KEY_FIXALL_UNDO_BACKUP = "fixall_undo_backup_id"
private const val KEY_FIXALL_UNDO_BATCH = "fixall_undo_batch_id"
