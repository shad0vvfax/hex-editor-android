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
    userTemplates: List<com.hexeditor.data.UserTemplates.Loaded> = emptyList(),
    onImportTemplate: () -> Unit = {},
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
            "Built-in parsers are compiled into the app. You can also drop " +
                "your own templates in the app's files/templates directory " +
                "(*.hxt) or tap Import to copy one in.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "User templates (${userTemplates.size})",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.TextButton(onClick = onImportTemplate) { Text("Import…") }
        }
        if (userTemplates.isEmpty()) {
            Text(
                "None yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.heightIn(max = 180.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(userTemplates, key = { it.source.absolutePath }) { u ->
                    TemplateCard(u.template, active = u.template.id == activeTemplateId)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text(
            "Built-in templates",
            style = MaterialTheme.typography.labelLarge,
        )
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
    "jpeg" -> "JPEG image. Walks the FF-marker stream, pulls size out of " +
        "the SOF segment, and flags each APP segment (APP1 typically holds EXIF)."
    "gif" -> "GIF 87a/89a. Logical screen descriptor, optional global " +
        "color table, image descriptors and extensions (graphic control, comment, …)."
    "bmp" -> "Windows BMP. BITMAPFILEHEADER + DIB header (BITMAPINFOHEADER " +
        "and friends), compression type, pixel-data offset."
    "elf" -> "Linux/Android ELF binary (32- and 64-bit). Parses e_ident, " +
        "the ELF header, program headers, and section headers with names " +
        "resolved from .shstrtab."
    "pe" -> "Windows PE executable or DLL. DOS stub → PE signature → " +
        "COFF header → optional header (PE32/PE32+) → section table."
    "javaclass" -> "Java .class file. Header, constant pool, class / " +
        "super-class names, access flags, field + method counts."
    "macho" -> "Mach-O (macOS / iOS). Single-arch or FAT universal, walks " +
        "the mach header and every load command (LC_SEGMENT, LC_LOAD_DYLIB, …)."
    "dex" -> "Android DEX (Dalvik Executable). 112-byte header with the " +
        "string / type / proto / field / method / class tables and their offsets."
    "zip" -> "ZIP container — also covers APK, JAR, IPA, and Office " +
        "documents. Scans the end-of-central-directory record and walks " +
        "the central directory."
    "mp4" -> "ISO Base Media File Format — MP4, MOV, 3GP, HEIC, HEIF, AVIF. " +
        "Recursive box tree: ftyp, moov/trak/mdia/minf/stbl, mdat, …"
    "riff" -> "RIFF container — covers WAV, AVI and WebP. Walks the FourCC " +
        "chunk list, decodes the fmt chunk for WAV, flags VP8/VP8L/VP8X for WebP."
    "gzip" -> "gzip stream. Header (flags, mtime, OS), optional FNAME / " +
        "FCOMMENT, DEFLATE body, and the CRC32 + ISIZE trailer."
    "tar" -> "POSIX / GNU tar archive. 512-byte block headers for each " +
        "entry — name, mode, octal size, typeflag, uname / gname, link target."
    "pdf" -> "PDF document. Header + version, trailer dict, startxref offset, " +
        "and the %%EOF marker scanned from the tail."
    "sqlite" -> "SQLite 3 database. 100-byte header with page size, encoding, " +
        "schema cookie, user version, application id and SQLite version."
    "ttf" -> "TrueType / OpenType font. Offset table + table directory with " +
        "every table (cmap, glyf, head, hhea, name, OS/2, GSUB, GPOS, …)."
    "mbr" -> "MBR + optional GPT disk image. Four MBR partition entries " +
        "(type, LBA start / count, bootable flag) and, if GPT, the LBA-1 " +
        "header and partition entries with GUID + UTF-16 name."
    else -> "Built-in template."
}

private fun magic(id: String) = when (id) {
    "png" -> "89 50 4E 47 0D 0A 1A 0A"
    "jpeg" -> "FF D8 FF"
    "gif" -> "47 49 46 38 [37|39] 61  (\"GIF87a\" / \"GIF89a\")"
    "bmp" -> "42 4D  (\"BM\")"
    "elf" -> "7F 45 4C 46  (\"\\x7FELF\")"
    "pe" -> "4D 5A  (\"MZ\")  +  50 45 00 00 at e_lfanew"
    "javaclass" -> "CA FE BA BE  (major_version in 45..80)"
    "macho" -> "CE/CF FA ED FE  (LE)  ·  FE ED FA CE/CF  (BE)  ·  CA FE BA BE  (fat)"
    "dex" -> "64 65 78 0A nn nn nn 00  (\"dex\\n<ver>\\0\")"
    "zip" -> "50 4B 03 04  (\"PK\\x03\\x04\")"
    "mp4" -> "?? ?? ?? ?? 66 74 79 70  (\"ftyp\" at offset 4)"
    "riff" -> "52 49 46 46  (\"RIFF\")"
    "gzip" -> "1F 8B 08"
    "tar" -> "\"ustar\" at offset 257"
    "pdf" -> "25 50 44 46 2D  (\"%PDF-\")"
    "sqlite" -> "\"SQLite format 3\\0\"  (16 bytes)"
    "ttf" -> "00 01 00 00  ·  \"OTTO\"  ·  \"ttcf\"  ·  \"true\""
    "mbr" -> "55 AA at offsets 510..511  (\"EFI PART\" at 512 for GPT)"
    else -> "—"
}
