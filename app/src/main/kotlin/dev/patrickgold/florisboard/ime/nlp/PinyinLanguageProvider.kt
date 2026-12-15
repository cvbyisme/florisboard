package dev.patrickgold.florisboard.ime.nlp

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import dev.patrickgold.florisboard.ime.core.Subtype
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.k3lp.runtime.K3Content
import java.io.File
import java.util.Locale

/** Offline full-pinyin candidates. No user input is persisted or sent over the network. */
class PinyinLanguageProvider(context: Context) : SuggestionProvider {
    companion object {
        const val ProviderId = "org.florisboard.nlp.providers.han.pinyin"
    }
    private val context = context.applicationContext
    private var database: SQLiteDatabase? = null
    override val providerId = ProviderId
    override val forcesSuggestionOn = true

    override suspend fun create() = withContext(Dispatchers.IO) {
        val file = File(context.filesDir, "pinyin-v1.sqlite3")
        if (!file.exists()) {
            val temporary = File(context.filesDir, "pinyin-v1.sqlite3.tmp")
            context.assets.open("ime/dict/pinyin-v1.sqlite3").use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            }
            check(temporary.renameTo(file)) { "Cannot install built-in pinyin dictionary" }
        }
        database = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
    }
    override suspend fun preload(subtype: Subtype) = Unit

    override suspend fun suggest(
        subtype: Subtype,
        content: K3Content,
        maxCandidateCount: Int,
        allowPossiblyOffensive: Boolean,
        isPrivateSession: Boolean,
    ): List<SuggestionCandidate> = withContext(Dispatchers.IO) {
        val code = (content.compositionText ?: return@withContext emptyList()).toString().lowercase(Locale.ROOT)
            .replace("ü", "v").replace("'", "")
        if (code.isEmpty() || code.any { it !in 'a'..'z' } || maxCandidateCount <= 0) {
            return@withContext emptyList()
        }
        val db = database ?: return@withContext emptyList()
        buildList {
            db.rawQuery(
                "SELECT text FROM words WHERE code = ? ORDER BY weight DESC, text LIMIT ?",
                arrayOf(code, maxCandidateCount.coerceAtMost(32).toString()),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    add(WordSuggestionCandidate(
                        text = cursor.getString(0),
                        secondaryText = code,
                        confidence = 1.0,
                        isEligibleForAutoCommit = false,
                        isEligibleForUserRemoval = false,
                        sourceProvider = this@PinyinLanguageProvider,
                    ))
                }
            }
        }
    }
    override suspend fun notifySuggestionAccepted(subtype: Subtype, candidate: SuggestionCandidate) = Unit
    override suspend fun notifySuggestionReverted(subtype: Subtype, candidate: SuggestionCandidate) = Unit
    override suspend fun removeSuggestion(subtype: Subtype, candidate: SuggestionCandidate) = false
    override suspend fun getListOfWords(subtype: Subtype): List<String> = emptyList()
    override suspend fun getFrequencyForWord(subtype: Subtype, word: String) = 0.0
    override suspend fun destroy() {
        database?.close()
        database = null
    }
}
