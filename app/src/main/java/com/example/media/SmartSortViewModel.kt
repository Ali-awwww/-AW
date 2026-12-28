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
import kotlinx.coroutines.delay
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
                    onMoveAudioToFolder = { itemId, targetId -> moveAudioToFolder(itemId, targetId) },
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
                        message = e.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "تعذّر إتمام الطلب الآن. حاول مرة أخرى.",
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
                    commitPendingMutation(card.action.mutation, mediaViewModel)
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
        onMoveAudioToFolder = ::moveAudioToFolder,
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
    fun undoLastFileOperation() {
        viewModelScope.launch {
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
                        cache = cache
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
        val updated = _folders.value.map { folder ->
            if (folder.id == folderId) folder.copy(name = clean) else folder
        }
        updateAndPersistFolders(updated)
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

    fun moveAudioToFolder(itemId: String, targetFolderId: String) {
        val updated = _folders.value.map { folder ->
            val without = folder.itemIds.filterNot { it == itemId }
            if (folder.id == targetFolderId) {
                folder.copy(itemIds = without + itemId)
            } else {
                folder.copy(itemIds = without)
            }
        }.filter { it.itemIds.isNotEmpty() || it.matchSource == AiAudioMatchSource.MANUAL || it.id == targetFolderId }
        updateAndPersistFolders(updated)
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
