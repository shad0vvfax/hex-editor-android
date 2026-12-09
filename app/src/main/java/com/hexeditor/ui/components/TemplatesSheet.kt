package com.hexeditor.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexeditor.data.FileTemplate
import com.hexeditor.data.Templates

/**
 * Bottom sheet that lists the built-in file-format templates with
 * their id, label, magic bytes and a one-line description. Templates
 * are compiled into the app (Kotlin), not user-editable yet — the
 * sheet calls that out so people don't go looking for an editor.
 */
@Composable
fun TemplatesSheet(
    activeTemplateId: String?,
) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Text(
            "File templates",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            "These parsers are compiled into the app. When you open a file, " +
                "its first bytes are matched against each template's magic " +
                "signature; the first hit drives the Structure pane.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "Custom user templates (ImHex-style pattern language) aren't " +
                "supported yet — adding a new format means a Kotlin file in " +
                "com/hexeditor/data/.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.padding(vertical = 12.dp))

        LazyColumn(
            modifier = Modifier.heightIn(max = 420.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(Templates.all, key = { it.id }) { tpl ->
                TemplateCard(tpl, active = tpl.id == activeTemplateId)
            }
        }
    }
}

@Composable
private fun TemplateCard(tpl: FileTemplate, active: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        tonalElevation = if (active) 6.dp else 1.dp,
        color = if (active) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tpl.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "[${tpl.id}]",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (active) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "active",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Text(
                describe(tpl.id),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(2.dp))
            Text(
                "Magic: ${magic(tpl.id)}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun describe(id: String) = when (id) {
    "png" -> "PNG image. Walks the chunk list (IHDR, IDAT, IEND, …) and " +
        "pulls width, height, bit depth and colour type out of IHDR."
    "elf" -> "Linux/Android ELF binary (32- and 64-bit). Parses e_ident, " +
        "the ELF header, program headers, and section headers with names " +
        "resolved from .shstrtab."
    "pe" -> "Windows PE executable or DLL. DOS stub → PE signature → " +
        "COFF header → optional header (PE32/PE32+) → section table."
    "zip" -> "ZIP container — also covers APK, JAR, IPA, and Office " +
        "documents. Scans the end-of-central-directory record and walks " +
        "the central directory."
    else -> "Built-in template."
}

private fun magic(id: String) = when (id) {
    "png" -> "89 50 4E 47 0D 0A 1A 0A"
    "elf" -> "7F 45 4C 46  (\"\\x7FELF\")"
    "pe" -> "4D 5A  (\"MZ\")  +  50 45 00 00 at e_lfanew"
    "zip" -> "50 4B 03 04  (\"PK\\x03\\x04\")"
    else -> "—"
}
