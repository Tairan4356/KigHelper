package com.ziegler.kighelper.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.Phrase
import com.ziegler.kighelper.data.PhraseGroup
import com.ziegler.kighelper.data.PhraseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * 主 ViewModel，协调 PhraseViewModel、GroupViewModel 和 DisplayViewModel
 * 使用 @HiltViewModel 注解，支持依赖注入
 */
@HiltViewModel
class MainViewModel @Inject constructor(
    private val phraseRepository: PhraseRepository, @ApplicationContext appContext: Context
) : ViewModel() {

    private val phraseViewModel = PhraseViewModel(phraseRepository)
    private val groupViewModel = GroupViewModel(
        phraseRepository, appContext.getString(R.string.default_group_name)
    )
    private val displayViewModel = DisplayViewModel()

    val phraseList get() = phraseViewModel.phraseList
    val groupList get() = groupViewModel.groupList
    val isPhrasesLoading get() = phraseViewModel.isPhrasesLoading
    val displayState get() = displayViewModel.displayState

    /**
     * 首次引导完成时调用：按用户最终选择的语言生成默认内容并刷新页面。
     * 已存在的用户数据不会被覆盖。
     */
    fun ensureLocalizedDefaults() {
        viewModelScope.launch {
            phraseRepository.ensureDefaults()
            phraseViewModel.reload()
            groupViewModel.reload()
        }
    }

    fun addPhrase(
        label: String,
        speech: String,
        groupId: String = "default",
        audioPath: String? = null,
        cardColor: Long? = null,
        imagePath: String? = null,
        videoPath: String? = null
    ) {
        phraseViewModel.addPhrase(
            label, speech, groupId, audioPath, cardColor, imagePath, videoPath
        )
    }

    fun deletePhrase(phrase: Phrase) {
        phraseViewModel.deletePhrase(phrase)
    }

    fun updatePhrase(
        id: String,
        newLabel: String,
        newSpeech: String,
        newGroupId: String? = null,
        newAudioPath: String? = null,
        newCardColor: Long? = null,
        newImagePath: String? = null,
        newVideoPath: String? = null
    ) {
        phraseViewModel.updatePhrase(
            id,
            newLabel,
            newSpeech,
            newGroupId,
            newAudioPath,
            newCardColor,
            newImagePath,
            newVideoPath
        )
    }

    fun showPhrase(phrase: Phrase) {
        displayViewModel.showPhrase(phrase)
    }

    fun clearDisplayText() {
        displayViewModel.clearDisplayText()
    }

    fun markPhraseAsUsed(phrase: Phrase) {
        phraseViewModel.markPhraseAsUsed(phrase)
    }

    fun addGroup(name: String): Boolean {
        return groupViewModel.addGroup(name)
    }

    fun deleteGroup(groupId: String) {
        groupViewModel.deleteGroup(groupId)
        // 将属于被删除分组的短语移回默认分组
        val currentPhrases = phraseViewModel.phraseList.value
        currentPhrases.filter { it.groupId == groupId }.forEach { phrase ->
            phraseViewModel.updatePhrase(phrase.id, phrase.label, phrase.speech, "default")
        }
    }

    fun renameGroup(groupId: String, newName: String) {
        groupViewModel.renameGroup(groupId, newName)
    }

    fun updateGroupsOrder(updatedGroups: List<PhraseGroup>) {
        groupViewModel.updateGroupsOrder(updatedGroups)
    }

    fun movePhraseToGroup(phraseId: String, targetGroupId: String) {
        phraseViewModel.movePhraseToGroup(phraseId, targetGroupId)
    }

    fun updatePhrasesOrder(updatedPhrases: List<Phrase>) {
        phraseViewModel.updatePhrasesOrder(updatedPhrases)
    }

    fun findPhraseById(id: String?): Phrase? {
        return phraseViewModel.findPhraseById(id)
    }

    suspend fun exportArchive(
        selectedGroupIds: Set<String>,
        includeMedia: Boolean,
        mediaDirs: Map<String, File>,
        outputStream: java.io.OutputStream
    ) {
        phraseViewModel.exportArchive(
            groupList.value, selectedGroupIds, includeMedia, mediaDirs, outputStream
        )
    }

    suspend fun importArchive(
        archiveBytes: java.io.InputStream, mediaDirs: Map<String, File>
    ): Boolean {
        val bytes = archiveBytes.readBytes()
        val phrasesImported =
            phraseViewModel.importArchive(bytes.inputStream(), groupList.value, mediaDirs)
        val pendingGroups = phraseViewModel.consumePendingNewGroups()
        for (group in pendingGroups) {
            groupViewModel.addGroupDirectly(group)
        }
        return phrasesImported
    }

    suspend fun importArchiveOverwrite(
        archiveBytes: java.io.InputStream, mediaDirs: Map<String, File>
    ): Boolean {
        val bytes = archiveBytes.readBytes()
        val phrasesImported = phraseViewModel.importArchiveOverwrite(bytes.inputStream(), mediaDirs)
        val pendingGroups = phraseViewModel.consumePendingNewGroups()
        for (group in pendingGroups) {
            groupViewModel.addGroupDirectly(group)
        }
        return phrasesImported
    }
}
