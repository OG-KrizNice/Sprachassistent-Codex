package de.kriz.sprachassistent

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun LanguageSettings() {
    val context = LocalContext.current
    val current = AppLanguage.selected(context)
    EditorialPanel {
        Text(tr(R.string.ui_sprache), style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppLanguage.choices.forEach { language ->
                FilterChip(
                    selected = current == language.tag,
                    onClick = {
                        if (AppLanguage.set(context, language.tag)) (context as? Activity)?.recreate()
                    },
                    label = { Text(language.title) }
                )
            }
        }
        Text(tr(R.string.ui_die_oberflachensprache_andert_nicht_die_sprache), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
