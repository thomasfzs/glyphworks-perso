package space.linuxct.glyphworks.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.ui.theme.dialogSurface
import space.linuxct.glyphworks.ui.theme.glyphCorner

private enum class ImportStep { MENU, PASTE, AI }

/** Import a design: from a file, a photo/GIF/video, pasted text, or with the help of an AI. */
@Composable
internal fun DesignImportSheet(onDismiss: () -> Unit, onFile: () -> Unit, onMedia: () -> Unit, onText: (String) -> Unit) {
    val context = LocalContext.current
    var step by remember { mutableStateOf(ImportStep.MENU) }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        containerColor = dialogSurface(), onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.create_import)) },
        text = {
            when (step) {
                ImportStep.MENU -> Column {
                    ImportRow(Icons.Outlined.FileOpen, stringResource(R.string.import_file), stringResource(R.string.import_file_detail), onFile)
                    ImportRow(Icons.Outlined.PhotoLibrary, stringResource(R.string.import_media), stringResource(R.string.import_media_detail), onMedia)
                    ImportRow(Icons.Outlined.ContentPaste, stringResource(R.string.import_paste), stringResource(R.string.import_paste_detail)) { step = ImportStep.PASTE }
                    ImportRow(Icons.Outlined.AutoAwesome, stringResource(R.string.import_ai), stringResource(R.string.import_ai_detail)) { step = ImportStep.AI }
                }
                ImportStep.PASTE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.import_paste_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 260.dp), textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), placeholder = { Text("{ \"format\": \"glyph.design\", … }") })
                    TextButton(onClick = {
                        val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                        clip?.getItemAt(0)?.coerceToText(context)?.toString()?.let { text = it }
                    }) { Icon(Icons.Outlined.ContentPaste, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.import_paste_clipboard)) }
                }
                ImportStep.AI -> {
                    val prompt = aiPrompt(context)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.import_ai_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(shape = glyphCorner(12.dp, 16.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .06f)) {
                            SelectionContainer(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(10.dp)) {
                                Text(prompt, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (step) {
                ImportStep.MENU -> TextButton(onClick = onDismiss) { Text(stringResource(R.string.create_cancel)) }
                ImportStep.PASTE -> Row {
                    TextButton(onClick = { step = ImportStep.MENU }) { Text(stringResource(R.string.simple_rules_back)) }
                    TextButton(onClick = { onText(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.import_paste_go)) }
                }
                ImportStep.AI -> Row {
                    TextButton(onClick = { step = ImportStep.MENU }) { Text(stringResource(R.string.simple_rules_back)) }
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("GlyphWorks", aiPrompt(context)))
                        Toast.makeText(context, R.string.import_ai_copied, Toast.LENGTH_SHORT).show()
                        step = ImportStep.PASTE
                    }) { Text(stringResource(R.string.import_ai_copy)) }
                }
            }
        },
    )
}

@Composable
private fun ImportRow(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A ready-made instruction for any AI chat, sized for this phone's Matrix. */
internal fun aiPrompt(context: Context): String {
    val size = Core.glyphLink.size
    val codename = (PokemonCodename.ofSize(size) ?: PokemonCodename.BELLSPROUT).codename
    val example = """{"format":"glyph.design","formatVersion":1,"id":"my-design","name":"My design","createdAt":"2026-11-13T12:00:00Z","modifiedAt":"2026-11-13T12:00:00Z","createdWith":"AI","kind":"dynamic","loop":true,"levels":[0,2048,4095],"variants":{"$codename":{"frames":[{"durationMs":120,"cells":"…"}]}}}"""
    return context.getString(R.string.import_ai_prompt, size, example, size * size)
}
