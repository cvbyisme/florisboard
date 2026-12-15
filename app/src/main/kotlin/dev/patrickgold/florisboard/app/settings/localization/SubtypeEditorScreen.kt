package dev.patrickgold.florisboard.app.settings.localization

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.LocalNavController
import dev.patrickgold.florisboard.app.components.FlorisScreen
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.lib.FlorisLocale
import dev.patrickgold.florisboard.subtypeManager
import org.florisboard.lib.compose.stringRes

@Composable
fun SubtypeEditorScreen(id: Long?) = FlorisScreen {
    title = stringRes(if (id == null) R.string.settings__localization__subtype_add_title else R.string.settings__localization__subtype_edit_title)
    val context = LocalContext.current
    val manager by context.subtypeManager()
    val navController = LocalNavController.current
    val original = id?.let { manager.getSubtypeById(it) }
    var languageTag by rememberSaveable(id) { mutableStateOf(original?.primaryLocale?.languageTag() ?: "zh-CN") }
    val valid = Regex("[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*").matches(languageTag)
    content {
        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(value = languageTag, onValueChange = { languageTag = it.trim() }, label = { Text(stringRes(R.string.fcboard__language_tag)) }, supportingText = { Text("zh-CN / en-US / ja-JP") }, singleLine = true, isError = !valid)
            Button(enabled = valid, onClick = {
                val subtype = (original ?: Subtype.DEFAULT).copy(
                    id = original?.id ?: 0L,
                    primaryLocale = FlorisLocale.fromTag(languageTag),
                    nlpProviders = dev.patrickgold.florisboard.ime.core.SubtypeNlpProviderMap(
                        suggestion = if (languageTag.startsWith("zh", ignoreCase = true))
                            dev.patrickgold.florisboard.ime.nlp.PinyinLanguageProvider.ProviderId
                        else dev.patrickgold.florisboard.ime.nlp.latin.LatinLanguageProvider.ProviderId,
                    ),
                )
                if (original == null) {
                    manager.addSubtype(subtype)
                } else {
                    manager.modifySubtypeWithSameId(subtype)
                }
                navController.popBackStack()
            }) { Text(stringRes(R.string.action__save)) }
        }
    }
}