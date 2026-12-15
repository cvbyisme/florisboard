/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.core

import android.content.Context
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.lib.devtools.flogDebug
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.florisboard.lib.kotlin.collectLatestIn

val SubtypeJsonConfig = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
    isLenient = false
}

/**
 * Class which acts as a high level helper for the raw implementation of subtypes in the prefs. Additionally provides
 * helper methods for the in-keyboard language switch process.
 */
class SubtypeManager(context: Context) {
    private val prefs by FlorisPreferenceStore
    private val scope = CoroutineScope(Dispatchers.Default)

    val subtypesFlow: StateFlow<List<Subtype>>
        field = MutableStateFlow(listOf())
    inline var subtypes
        get() = subtypesFlow.value
        private set(v) { subtypesFlow.value = v }

    val activeSubtypeFlow: StateFlow<Subtype>
        field = MutableStateFlow(Subtype.DEFAULT)
    inline var activeSubtype
        get() = activeSubtypeFlow.value
        private set(v) { activeSubtypeFlow.value = v }

    init {
        prefs.localization.subtypes.asFlow().collectLatestIn(scope) { listRaw ->
            flogDebug { listRaw }
            val stored = if (listRaw.isNotBlank()) {
                SubtypeJsonConfig.decodeFromString<List<Subtype>>(listRaw)
            } else {
                emptyList()
            }
            val chinese = Subtype(
                id = -20261215L,
                primaryLocale = dev.patrickgold.florisboard.lib.FlorisLocale.from("zh", "CN"),
                secondaryLocales = emptyList(),
                nlpProviders = SubtypeNlpProviderMap(
                    suggestion = dev.patrickgold.florisboard.ime.nlp.PinyinLanguageProvider.ProviderId,
                ),
            )
            val withChinese = if (stored.any {
                it.nlpProviders.suggestion == chinese.nlpProviders.suggestion
            }) stored else stored + chinese
            val configured = if (withChinese.size >= 2) withChinese else {
                withChinese + Subtype.DEFAULT.copy(id = -20261214L)
            }
            subtypes = configured
            evaluateActiveSubtype(configured)
            if (configured != stored) persistNewSubtypeList(configured)
        }
    }

    private fun persistNewSubtypeList(list: List<Subtype>) = scope.launch {
        val listRaw = SubtypeJsonConfig.encodeToString(list)
        prefs.localization.subtypes.set(listRaw)
    }

    /**
     * Gets the active subtype and returns it. If the activeSubtypeId points to a non-existent
     * subtype, this method tries to determine a new active subtype.
     *
     * @return The active subtype or null, if the subtype list is empty or no new active subtype
     *  could be determined.
     */
    private fun evaluateActiveSubtype(list: List<Subtype>) = scope.launch {
        val activeSubtypeId = prefs.localization.activeSubtypeId.get()
        val subtype = list.find { it.id == activeSubtypeId } ?: list.firstOrNull() ?: Subtype.DEFAULT
        if (subtype.id != activeSubtypeId) {
            prefs.localization.activeSubtypeId.set(subtype.id)
        }
        activeSubtype = subtype
    }

    /**
     * Adds a given [subtype] to the subtype list, if it does not exist.
     *
     * @param subtype The subtype which should be added.
     * @return True if the subtype was added, false otherwise. A return value of false indicates
     *  that the subtype already exists.
     */
    fun addSubtype(subtype: Subtype): Boolean {
        val subtypeList = subtypes
        if (subtypeList.any { it.equalsExcludingId(subtype) }) return false
        val nextId = maxOf(System.currentTimeMillis(), (subtypeList.maxOfOrNull { it.id } ?: 0L) + 1L)
        val subtypeToAdd = subtype.copy(id = nextId)
        val newSubtypeList = subtypeList + subtypeToAdd
        subtypes = newSubtypeList
        persistNewSubtypeList(newSubtypeList)
        return true
    }

    /**
     * Gets a subtype by the given [id].
     *
     * @param id The id of the subtype you want to get.
     * @return The subtype or null, if no matching subtype could be found.
     */
    fun getSubtypeById(id: Long): Subtype? {
        val subtypeList = subtypes
        return subtypeList.find { it.id == id }
    }

    /**
     * Modifies an existing subtype with the newly provided details. In order to determine which
     * subtype should be updated, the id must be the same.
     *
     * @param subtypeToModify The subtype with the new details but same id.
     */
    fun modifySubtypeWithSameId(subtypeToModify: Subtype) {
        val subtypeList = subtypes
        val index = subtypeList.indexOfFirst { subtypeToModify.id == it.id }
        if (index in subtypeList.indices) {
            val newSubtypeList = subtypeList.mapIndexed { n, subtype ->
                if (n == index) subtypeToModify else subtype
            }
            subtypes = newSubtypeList
            if (activeSubtype.id == subtypeToModify.id) activeSubtype = subtypeToModify
            persistNewSubtypeList(newSubtypeList)
        }
    }

    /**
     * Removes a given [subtypeToRemove]. Nothing happens if the given [subtypeToRemove] does not
     * exist.
     *
     * @param subtypeToRemove The subtype which should be removed.
     */
    fun removeSubtype(subtypeToRemove: Subtype) {
        val subtypeList = subtypes
        val newSubtypeList = subtypeList.filterNot { it.id == subtypeToRemove.id }
        if (newSubtypeList.size != subtypeList.size) {
            subtypes = newSubtypeList
            persistNewSubtypeList(newSubtypeList)
            if (newSubtypeList.isEmpty()) {
                activeSubtype = Subtype.DEFAULT
                scope.launch { prefs.localization.activeSubtypeId.set(Subtype.DEFAULT.id) }
            } else if (activeSubtype.id == subtypeToRemove.id) {
                switchToSubtypeById(newSubtypeList.first().id)
            }
        }
    }

    /**
     * Switch to the previous subtype in the subtype list if possible.
     */
    fun switchToPrevSubtype() = scope.launch {
        val subtypeList = subtypes
        if (subtypeList.size < 2) return@launch
        val currentIndex = subtypeList.indexOfFirst { it.id == activeSubtype.id }
        val index = if (currentIndex < 0) 0 else (currentIndex - 1 + subtypeList.size) % subtypeList.size
        switchToSubtypeById(subtypeList[index].id)
    }

    /**
     * Switch to the next subtype in the subtype list if possible.
     */
    fun switchToNextSubtype() = scope.launch {
        val subtypeList = subtypes
        if (subtypeList.size < 2) return@launch
        val currentIndex = subtypeList.indexOfFirst { it.id == activeSubtype.id }
        val index = if (currentIndex < 0) 0 else (currentIndex + 1) % subtypeList.size
        switchToSubtypeById(subtypeList[index].id)
    }

    fun switchToSubtypeById(id: Long) = scope.launch {
        val subtype = subtypes.firstOrNull { it.id == id } ?: return@launch
        activeSubtype = subtype
        prefs.localization.activeSubtypeId.set(id)
    }
}
