package com.example.media

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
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
 * ViewModel dedicated to Gemini-powered Smart Sorting:
 * 1) Automatically sorts audio items into durable person folders (metadata + short WAV samples).
 * 2) Sorts videos by natural-language user request and creates real saved playlists directly.
 */
class SmartSortViewModel(application: Application) : AndroidViewModel(application) {

    private val store = AiPersonFolderStore(application)
    private val sampleEncoder = AudioSampleEncoder(application)
    private val geminiSorter = GeminiMediaSorter()

    private val _selectedSection = MutableStateFlow(SmartSortSection.AUDIO_PEOPLE)
    val selectedSection: StateFlow<SmartSortSection> = _selectedSection.asStateFlow()

    private val _includeAudioSamples = MutableStateFlow(true)
    val includeAudioSamples: StateFlow<Boolean> = _includeAudioSamples.asStateFlow()

    private val _folders = MutableStateFlow(store.loadFolders())
    val folders: StateFlow<List<AiPersonFolder>> = _folders.asStateFlow()

    private val _videoHistory = MutableStateFlow(store.loadVideoHistory())
    val videoHistory: StateFlow<List<CreatedSmartPlaylistRecord>> = _videoHistory.asStateFlow()

    private val _audioState = MutableStateFlow<SmartAudioTaskState>(SmartAudioTaskState.Idle)
    val audioState: StateFlow<SmartAudioTaskState> = _audioState.asStateFlow()

    private val _videoState = MutableStateFlow<SmartVideoTaskState>(SmartVideoTaskState.Idle)
    val videoState: StateFlow<SmartVideoTaskState> = _videoState.asStateFlow()

    private var audioSortJob: Job? = null

    fun selectSection(section: SmartSortSection) {
        _selectedSection.value = section
    }

    fun setIncludeAudioSamples(enabled: Boolean) {
        _includeAudioSamples.value = enabled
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

    fun runAudioAutoSort(allAudios: List<MediaItemData>) {
        if (allAudios.isEmpty()) {
            _audioState.value = SmartAudioTaskState.Error("لا توجد ملفات صوتية في المكتبة لفرزها.")
            return
        }
        audioSortJob?.cancel()
        val useSamples = _includeAudioSamples.value
        val batchSize = if (useSamples) AUDIO_BATCH_WITH_SAMPLES else AUDIO_BATCH_METADATA_ONLY
        val validIds = allAudios.map { it.id }.toSet()

        audioSortJob = viewModelScope.launch {
            try {
                val total = allAudios.size
                val batches = allAudios.chunked(batchSize)
                var processed = 0
                var workingFolders = _folders.value.filter { folder ->
                    folder.itemIds.any { it in validIds } || folder.matchSource == AiAudioMatchSource.MANUAL
                }
                val collectedAssignments = mutableListOf<AudioClassificationEntry>()

                for ((batchIndex, batchItems) in batches.withIndex()) {
                    val stagePrep = if (useSamples) {
                        "تجهيز عينات صوتية (${batchIndex + 1}/${batches.size})…"
                    } else {
                        "تجهيز بيانات الدفعة (${batchIndex + 1}/${batches.size})…"
                    }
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

                    _audioState.value = SmartAudioTaskState.Working(
                        stageLabel = "تحليل المتحدثين عبر Gemini (${batchIndex + 1}/${batches.size})…",
                        progress = ((processed + batchItems.size * 0.4f) / total).coerceIn(0.08f, 0.96f),
                        processedCount = processed,
                        totalCount = total
                    )

                    val knownNames = workingFolders
                        .map { it.name }
                        .filter { it != AI_UNASSIGNED_FOLDER_NAME }
                        .distinct()

                    val entries = geminiSorter.classifyAudioBatch(batchWithSamples, knownNames)
                    collectedAssignments.addAll(entries)

                    // Automatically create/update folders immediately after each batch.
                    workingFolders = mergeAudioFolderAssignments(
                        existing = workingFolders,
                        assignments = entries,
                        validAudioIds = validIds
                    )
                    updateAndPersistFolders(workingFolders)

                    processed += batchItems.size
                }

                // Place any audio item missing from the model response into unassigned transparently.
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

                _audioState.value = SmartAudioTaskState.Success(
                    folderCount = namedFolders,
                    assignedCount = assignedCount,
                    unassignedCount = unassignedCount,
                    message = if (namedFolders > 0) {
                        "تم إنشاء $namedFolders مجلد أشخاص ونقل $assignedCount مقطع صوتي تلقائياً."
                    } else {
                        "اكتمل الفرز ولم يُعثر على متحدثين واضحين لإنشاء مجلدات جديدة."
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Audio sorting timed out", e)
                _audioState.value = SmartAudioTaskState.Error(
                    "انتهت مهلة الاتصال بـ Gemini. تحقّق من الشبكة وأعد المحاولة."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio auto-sort failed", e)
                _audioState.value = SmartAudioTaskState.Error(
                    e.localizedMessage ?: "تعذّر فرز الأصوات عبر Gemini. حاول مرة أخرى."
                )
            } finally {
                audioSortJob = null
            }
        }
    }

    fun runVideoSortByRequest(
        userRequest: String,
        allVideos: List<MediaItemData>,
        onCreatePlaylists: (List<SmartVideoPlaylistPlan>) -> List<Playlist>
    ) {
        val trimmedRequest = userRequest.trim()
        if (trimmedRequest.isBlank()) {
            _videoState.value = SmartVideoTaskState.Error("اكتب طلب الفرز أولاً أو اختر اقتراحاً جاهزاً.")
            return
        }
        if (allVideos.isEmpty()) {
            _videoState.value = SmartVideoTaskState.Error("لا توجد فيديوهات في المكتبة لفرزها.")
            return
        }

        viewModelScope.launch {
            _videoState.value = SmartVideoTaskState.Working("يحلّل Gemini طلبك ومكتبة الفيديو…")
            try {
                val rawPlans = geminiSorter.sortVideosIntoPlaylists(trimmedRequest, allVideos)
                val validVideoIds = allVideos.map { it.id }.toSet()
                val validPlans = sanitizeVideoPlaylistPlans(rawPlans, validVideoIds)

                if (validPlans.isEmpty()) {
                    _videoState.value = SmartVideoTaskState.Error(
                        "لم يعثر Gemini على فيديوهات مطابقة لطلبك الحالي. جرّب صياغة أوضح."
                    )
                    return@launch
                }

                val createdPlaylists = onCreatePlaylists(validPlans)
                val records = createdPlaylists.map { pl ->
                    CreatedSmartPlaylistRecord(
                        playlistId = pl.id,
                        name = pl.name,
                        description = pl.description,
                        prompt = trimmedRequest,
                        videoCount = pl.items.size
                    )
                }
                val updatedHistory = (records + _videoHistory.value).distinctBy { it.playlistId }
                _videoHistory.value = updatedHistory
                store.saveVideoHistory(updatedHistory)

                _videoState.value = SmartVideoTaskState.Success(
                    created = records,
                    message = "تم إنشاء ${records.size} قائمة تشغيل تلقائياً بناءً على طلبك."
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Video sorting timed out", e)
                _videoState.value = SmartVideoTaskState.Error(
                    "انتهت مهلة الاتصال بـ Gemini. حاول مرة أخرى."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video sorting failed", e)
                _videoState.value = SmartVideoTaskState.Error(
                    e.localizedMessage ?: "تعذّر فرز الفيديوهات عبر Gemini. حاول مرة أخرى."
                )
            }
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

    fun createManualFolder(name: String): AiPersonFolder? {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return null
        val newFolder = AiPersonFolder(
            id = UUID.randomUUID().toString(),
            name = normalizeAiFolderName(trimmed),
            itemIds = emptyList(),
            matchSource = AiAudioMatchSource.MANUAL,
            summary = "أنشأته يدوياً"
        )
        updateAndPersistFolders(listOf(newFolder) + _folders.value)
        return newFolder
    }

    fun moveAudioToFolder(itemId: String, targetFolderId: String) {
        val updated = _folders.value.map { folder ->
            val without = folder.itemIds.filterNot { it == itemId }
            if (folder.id == targetFolderId) {
                folder.copy(
                    itemIds = without + itemId,
                    matchSource = if (folder.matchSource == AiAudioMatchSource.MANUAL) {
                        AiAudioMatchSource.MANUAL
                    } else {
                        folder.matchSource
                    }
                )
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

    fun removeVideoHistoryRecord(playlistId: String) {
        val updated = _videoHistory.value.filterNot { it.playlistId == playlistId }
        _videoHistory.value = updated
        store.saveVideoHistory(updated)
    }

    private fun updateAndPersistFolders(folders: List<AiPersonFolder>) {
        _folders.value = folders
        store.saveFolders(folders)
    }
}
