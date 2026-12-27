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
private const val AUDIO_BATCH_WITH_SAMPLES = 4
private const val AUDIO_BATCH_METADATA_ONLY = 18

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

    fun cancelAudioSort() {
        audioSortJob?.cancel()
        audioSortJob = null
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
                    onRunSpeakerSort = { includeSamples ->
                        executeAudioSortCore(
                            allAudios = mediaViewModel.allAudios.value,
                            useSamples = includeSamples,
                            onProgress = { label -> _activeToolStatus.value = label }
                        )
                    },
                    onCreatePersonFolder = { name -> createManualFolder(name) },
                    onRenamePersonFolder = { id, newName -> renameFolder(id, newName) },
                    onDeletePersonFolder = { id -> deleteFolder(id) },
                    onDeleteEmptyFolders = ::deleteEmptyFolders,
                    onMoveAudioToFolder = { itemId, targetId -> moveAudioToFolder(itemId, targetId) },
                    getFolders = { _folders.value },
                    getIncludeAudioSamples = { _includeAudioSamples.value }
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

        val outcome = commitOrganizerMutation(
            mutation = card.action.mutation,
            mediaViewModel = mediaViewModel,
            onRenamePersonFolder = ::renameFolder,
            onDeletePersonFolder = ::deleteFolder,
            onDeleteEmptyFolders = ::deleteEmptyFolders,
            onMoveAudioToFolder = ::moveAudioToFolder,
            getFolders = { _folders.value }
        )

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

    fun runAudioAutoSort(allAudios: List<MediaItemData>) {
        (FirebaseInitStatus.state.value as? FirebaseInitState.Failed)?.let { failed ->
            _audioState.value = SmartAudioTaskState.Error(failed.userMessage)
            return
        }
        if (allAudios.isEmpty()) {
            _audioState.value = SmartAudioTaskState.Error("لا توجد ملفات صوتية في المكتبة لفرزها.")
            return
        }
        audioSortJob?.cancel()
        val useSamples = _includeAudioSamples.value
        audioSortJob = viewModelScope.launch {
            try {
                val summary = executeAudioSortCore(
                    allAudios = allAudios,
                    useSamples = useSamples,
                    onProgress = { /* StateFlow already updated inside helper */ }
                )
                if (summary.error != null) {
                    _audioState.value = SmartAudioTaskState.Error(summary.error)
                } else {
                    _audioState.value = SmartAudioTaskState.Success(
                        folderCount = summary.folderCount,
                        assignedCount = summary.assignedCount,
                        unassignedCount = summary.unassignedCount,
                        message = summary.message
                    )
                }
            } finally {
                audioSortJob = null
            }
        }
    }

    private suspend fun executeAudioSortCore(
        allAudios: List<MediaItemData>,
        useSamples: Boolean,
        onProgress: (String) -> Unit
    ): AudioSortSummary {
        if (allAudios.isEmpty()) {
            return AudioSortSummary(0, 0, 0, "", error = "لا توجد ملفات صوتية في المكتبة لفرزها.")
        }
        val batchSize = if (useSamples) AUDIO_BATCH_WITH_SAMPLES else AUDIO_BATCH_METADATA_ONLY
        val validIds = allAudios.map { it.id }.toSet()

        return try {
            val total = allAudios.size
            val batches = allAudios.chunked(batchSize)
            var processed = 0
            var workingFolders = _folders.value.filter { folder ->
                folder.itemIds.any { it in validIds } || folder.matchSource == AiAudioMatchSource.MANUAL
            }

            for ((batchIndex, batchItems) in batches.withIndex()) {
                val stagePrep = if (useSamples) {
                    "تجهيز عينات صوتية (${batchIndex + 1}/${batches.size})…"
                } else {
                    "تجهيز بيانات الدفعة (${batchIndex + 1}/${batches.size})…"
                }
                onProgress(stagePrep)
                _audioState.value = SmartAudioTaskState.Working(
                    stageLabel = stagePrep,
                    progress = (processed.toFloat() / total).coerceIn(0.05f, 0.95f),
                    processedCount = processed,
                    totalCount = total
                )

                val batchWithSamples = if (useSamples) {
                    withContext(Dispatchers.IO) {
                        batchItems.map { item ->
                            item to sampleEncoder.extractCompactWavSample(item)
                        }
                    }
                } else {
                    batchItems.map { item -> item to null }
                }

                val stageAnalyze = "تحليل المتحدثين عبر Gemini (${batchIndex + 1}/${batches.size})…"
                onProgress(stageAnalyze)
                _audioState.value = SmartAudioTaskState.Working(
                    stageLabel = stageAnalyze,
                    progress = ((processed + batchItems.size * 0.4f) / total).coerceIn(0.08f, 0.96f),
                    processedCount = processed,
                    totalCount = total
                )

                val knownNames = workingFolders
                    .map { it.name }
                    .filter { it != AI_UNASSIGNED_FOLDER_NAME }
                    .distinct()

                val entries = geminiSorter.classifyAudioBatch(batchWithSamples, knownNames)
                workingFolders = mergeAudioFolderAssignments(
                    existing = workingFolders,
                    assignments = entries,
                    validAudioIds = validIds
                )
                updateAndPersistFolders(workingFolders)
                processed += batchItems.size
            }

            val assignedIds = workingFolders.flatMap { it.itemIds }.toSet()
            val missingEntries = allAudios
                .filter { it.id !in assignedIds }
                .map { item ->
                    AudioClassificationEntry(
                        itemId = item.id,
                        personName = AI_UNASSIGNED_FOLDER_NAME,
                        usedAudioSample = false,
                        reason = "لم يتم تحديد المتحدث بثقة كافية"
                    )
                }
            if (missingEntries.isNotEmpty()) {
                workingFolders = mergeAudioFolderAssignments(
                    existing = workingFolders,
                    assignments = missingEntries,
                    validAudioIds = validIds
                )
                updateAndPersistFolders(workingFolders)
            }

            val unassignedCount = workingFolders
                .firstOrNull { it.name == AI_UNASSIGNED_FOLDER_NAME }
                ?.itemIds?.size ?: 0
            val namedFolders = workingFolders.count { it.name != AI_UNASSIGNED_FOLDER_NAME }
            val assignedCount = workingFolders
                .filter { it.name != AI_UNASSIGNED_FOLDER_NAME }
                .sumOf { it.itemIds.size }
            val msg = if (namedFolders > 0) {
                "تم إنشاء $namedFolders مجلد أشخاص وفرز $assignedCount مقطع صوتي تلقائياً."
            } else {
                "اكتمل الفرز ولم يُعثر على متحدثين واضحين لإنشاء مجلدات جديدة."
            }
            _audioState.value = SmartAudioTaskState.Success(
                folderCount = namedFolders,
                assignedCount = assignedCount,
                unassignedCount = unassignedCount,
                message = msg
            )
            AudioSortSummary(namedFolders, assignedCount, unassignedCount, msg)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Audio sorting timed out", e)
            AudioSortSummary(0, 0, 0, "", error = "انتهت مهلة الاتصال بـ Gemini. تحقّق من الشبكة وأعد المحاولة.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Audio auto-sort failed", e)
            AudioSortSummary(
                0, 0, 0, "",
                error = e.localizedMessage ?: "تعذّر فرز الأصوات عبر Gemini. حاول مرة أخرى."
            )
        }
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
