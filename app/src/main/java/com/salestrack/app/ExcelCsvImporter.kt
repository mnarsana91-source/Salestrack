package com.salestrack.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.util.zip.ZipInputStream

/**
 * Offline CSV, TSV, and XLSX parser using only Android/Java stdlib (no third-party libraries).
 */
object ExcelCsvImporter {
    private const val MAX_ENTRY_BYTES = 12 * 1024 * 1024
    private const val MAX_ROWS = 5000

    fun readRowsAsJson(ctx: Context, uri: Uri): String {
        return try {
            val fileName = getDisplayName(ctx, uri) ?: "dealers"
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_ENTRY_BYTES) {
                        return JSONObject().put("ok", false).put("error", "File is too large (max 12 MB)").toString()
                    }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            } ?: return JSONObject().put("ok", false).put("error", "Could not open file").toString()

            val isZip = bytes.size >= 4 &&
                bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
                (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte())

            val rows: List<List<String>> = when {
                isZip || fileName.lowercase().endsWith(".xlsx") -> parseXlsx(bytes)
                fileName.lowercase().endsWith(".xls") -> {
                    return JSONObject()
                        .put("ok", false)
                        .put("error", "Legacy .xls files aren't supported. Please save as .xlsx or .csv and try again.")
                        .toString()
                }
                else -> parseDelimited(String(bytes, Charsets.UTF_8))
            }

            val arr = JSONArray()
            rows.take(MAX_ROWS).forEach { row ->
                val r = JSONArray()
                row.forEach { cell -> r.put(cell) }
                arr.put(r)
            }
            JSONObject()
                .put("ok", true)
                .put("fileName", fileName)
                .put("rows", arr)
                .toString()
        } catch (e: Exception) {
            JSONObject()
                .put("ok", false)
                .put("error", e.localizedMessage ?: "Failed to read file")
                .toString()
        }
    }

    private fun getDisplayName(ctx: Context, uri: Uri): String? {
        return try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseDelimited(rawText: String): List<List<String>> {
        val text = rawText.removePrefix("\uFEFF")
        if (text.isBlank()) return emptyList()
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return emptyList()
        val delim = when {
            firstLine.count { it == '\t' } > firstLine.count { it == ',' } -> '\t'
            firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
            else -> ','
        }
        val rows = ArrayList<List<String>>()
        val currentRow = ArrayList<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        cell.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    cell.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    delim -> {
                        currentRow.add(cell.toString().trim())
                        cell.setLength(0)
                    }
                    '\r' -> {
                        // handle \r\n cleanly
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                        currentRow.add(cell.toString().trim())
                        cell.setLength(0)
                        if (currentRow.any { it.isNotEmpty() }) rows.add(ArrayList(currentRow))
                        currentRow.clear()
                    }
                    '\n' -> {
                        currentRow.add(cell.toString().trim())
                        cell.setLength(0)
                        if (currentRow.any { it.isNotEmpty() }) rows.add(ArrayList(currentRow))
                        currentRow.clear()
                    }
                    else -> cell.append(ch)
                }
            }
            i++
        }
        if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(cell.toString().trim())
            if (currentRow.any { it.isNotEmpty() }) rows.add(ArrayList(currentRow))
        }
        return rows
    }

    private fun parseXlsx(bytes: ByteArray): List<List<String>> {
        val entries = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (name == "xl/sharedStrings.xml" ||
                    name == "xl/workbook.xml" ||
                    name == "xl/_rels/workbook.xml.rels" ||
                    (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))
                ) {
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = zis.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_ENTRY_BYTES) break
                        out.write(buf, 0, n)
                    }
                    entries[name] = out.toByteArray()
                }
                zis.closeEntry()
            }
        }

        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
        val sheetPath = resolveFirstSheetPath(entries)
            ?: entries.keys.filter { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }.sorted().firstOrNull()
            ?: throw IllegalStateException("No worksheet found inside Excel file")
        val sheetBytes = entries[sheetPath]
            ?: throw IllegalStateException("Worksheet missing inside Excel file")

        return parseWorksheet(sheetBytes, sharedStrings)
    }

    private fun resolveFirstSheetPath(entries: Map<String, ByteArray>): String? {
        val wb = entries["xl/workbook.xml"] ?: return null
        val rels = entries["xl/_rels/workbook.xml.rels"] ?: return null
        var firstRid: String? = null
        try {
            val p = newParser(wb)
            while (p.eventType != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG && p.name == "sheet") {
                    for (i in 0 until p.attributeCount) {
                        if (p.getAttributeName(i) == "id" || p.getAttributeName(i).endsWith(":id")) {
                            firstRid = p.getAttributeValue(i)
                            break
                        }
                    }
                    if (firstRid != null) break
                }
                p.next()
            }
            if (firstRid == null) return null
            val rp = newParser(rels)
            while (rp.eventType != XmlPullParser.END_DOCUMENT) {
                if (rp.eventType == XmlPullParser.START_TAG && rp.name == "Relationship") {
                    val id = rp.getAttributeValue(null, "Id")
                    val target = rp.getAttributeValue(null, "Target")
                    if (id == firstRid && target != null) {
                        val clean = target.removePrefix("/")
                        return if (clean.startsWith("xl/")) clean else "xl/$clean"
                    }
                }
                rp.next()
            }
        } catch (_: Exception) {
            return null
        }
        return null
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val result = ArrayList<String>()
        val p = newParser(bytes)
        var inSi = false
        var inT = false
        val sb = StringBuilder()
        while (p.eventType != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "si" -> { inSi = true; sb.setLength(0) }
                    "t" -> if (inSi) inT = true
                }
                XmlPullParser.TEXT -> if (inSi && inT) sb.append(p.text ?: "")
                XmlPullParser.END_TAG -> when (p.name) {
                    "t" -> inT = false
                    "si" -> { inSi = false; result.add(sb.toString()) }
                }
            }
            p.next()
        }
        return result
    }

    private fun parseWorksheet(bytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = ArrayList<List<String>>()
        val p = newParser(bytes)
        var currentRow: MutableMap<Int, String>? = null
        var maxCol = -1
        var cellCol = -1
        var cellType = ""
        var inValue = false
        var inInlineText = false
        val sb = StringBuilder()

        while (p.eventType != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "row" -> {
                        currentRow = HashMap()
                        maxCol = -1
                    }
                    "c" -> {
                        val ref = p.getAttributeValue(null, "r") ?: ""
                        cellCol = colRefToIndex(ref).let { if (it >= 0) it else maxCol + 1 }
                        cellType = p.getAttributeValue(null, "t") ?: ""
                        sb.setLength(0)
                    }
                    "v" -> { inValue = true; sb.setLength(0) }
                    "t" -> if (cellType == "inlineStr") { inInlineText = true }
                }
                XmlPullParser.TEXT -> {
                    if (inValue || inInlineText) sb.append(p.text ?: "")
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "v" -> inValue = false
                    "t" -> inInlineText = false
                    "c" -> {
                        val raw = sb.toString().trim()
                        val value = when (cellType) {
                            "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                            "inlineStr", "str" -> raw
                            "b" -> if (raw == "1") "TRUE" else "FALSE"
                            else -> normalizeNumber(raw)
                        }.trim()
                        if (currentRow != null && cellCol >= 0) {
                            currentRow[cellCol] = value
                            if (cellCol > maxCol) maxCol = cellCol
                        }
                        cellCol = -1
                        cellType = ""
                    }
                    "row" -> {
                        if (currentRow != null && maxCol >= 0) {
                            val list = ArrayList<String>(maxCol + 1)
                            for (i in 0..maxCol) list.add(currentRow[i] ?: "")
                            if (list.any { it.isNotEmpty() }) rows.add(list)
                        }
                        currentRow = null
                        if (rows.size >= MAX_ROWS) break
                    }
                }
            }
            p.next()
        }
        return rows
    }

    private fun colRefToIndex(ref: String): Int {
        var idx = 0
        var seenLetter = false
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                seenLetter = true
                idx = idx * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                seenLetter = true
                idx = idx * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return if (seenLetter) idx - 1 else -1
    }

    private fun normalizeNumber(raw: String): String {
        if (raw.isEmpty()) return ""
        return try {
            val bd = BigDecimal(raw).stripTrailingZeros()
            // Keep plain format so 10-digit Indian mobile numbers never show as 9.820112233E9
            if (bd.scale() <= 0) bd.toPlainString() else raw
        } catch (_: Exception) {
            raw
        }
    }

    private fun newParser(bytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(bytes), "UTF-8")
        }
    }
}
