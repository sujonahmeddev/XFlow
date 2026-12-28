package com.fbflow.app.data

import android.util.Xml
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Pure-Kotlin, zero-dependency Excel (.xlsx) and CSV (.csv) import/export engine.
 * - API 24+ compatible and JVM/Robolectric testable.
 * - Enforces file size, ZIP entry count, decompressed byte, and row count limits to prevent zip bombs.
 * - Disables XML DOCTYPE processing to prevent XXE.
 * - Exports strict Column A (UID), Column B (Password), Column C (Full Cookie) inline text cells.
 */
object BulkSpreadsheetCodec {
  private const val MAX_FILE_BYTES = 5 * 1024 * 1024 // 5 MB
  private const val MAX_ZIP_ENTRIES = 64
  private const val MAX_ENTRY_UNCOMPRESSED_BYTES = 10 * 1024 * 1024 // 10 MB
  private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 20 * 1024 * 1024 // 20 MB
  private const val MAX_IMPORT_ROWS = 2_000

  fun detectFormat(fileName: String, mimeType: String? = null): BulkSheetFormat? {
    val lowerName = fileName.lowercase(Locale.US)
    val lowerMime = mimeType.orEmpty().lowercase(Locale.US)
    return when {
      lowerName.endsWith(".xlsx") ||
        lowerMime.contains("spreadsheetml.sheet") -> BulkSheetFormat.XLSX
      lowerName.endsWith(".csv") ||
        lowerMime == "text/csv" ||
        lowerMime == "text/comma-separated-values" ||
        lowerMime == "application/csv" -> BulkSheetFormat.CSV
      lowerName.endsWith(".txt") ||
        lowerMime == "text/plain" -> BulkSheetFormat.TXT
      else -> null
    }
  }

  fun parseImportStream(
    inputStream: InputStream,
    fileName: String,
    format: BulkSheetFormat,
    existingEmails: Set<String>,
  ): ImportParseResult {
    return try {
      val bytes = readBoundedBytes(inputStream, MAX_FILE_BYTES)
        ?: return ImportParseResult.Error("File is too large (max 5 MB).")
      if (bytes.isEmpty()) {
        return ImportParseResult.Error("The selected sheet is empty.")
      }
      val rawCells =
        when (format) {
          BulkSheetFormat.CSV -> parseCsvColumnA(bytes)
          BulkSheetFormat.XLSX -> parseXlsxColumnA(bytes)
          BulkSheetFormat.TXT ->
            String(bytes, Charsets.UTF_8)
              .removePrefix("\uFEFF")
              .lineSequence()
              .mapIndexedNotNull { idx, line ->
                val clean = line.trim()
                if (clean.isEmpty() || clean.startsWith("#")) null else (idx + 1) to clean
              }
              .take(MAX_IMPORT_ROWS)
              .toList()
        }
      if (rawCells.isEmpty()) {
        return ImportParseResult.Error("No phone number rows were found in this file.")
      }
      classifyRows(fileName = fileName, format = format, rawCells = rawCells, existingEmails = existingEmails)
    } catch (e: InvalidSheetException) {
      ImportParseResult.Error(e.message ?: "Invalid file format.")
    } catch (_: Exception) {
      ImportParseResult.Error("Could not read this file. Make sure it is a valid .xlsx, .csv, or .txt file.")
    }
  }

  /**
   * Writes bulk runner results using the required schema:
   * number,status,attempts,timestamp,fail_reason
   * (Distinct from Client Manager's UID / Password / Full Cookie export.)
   */
  fun writeBulkResultsCsv(
    outputStream: OutputStream,
    items: List<BulkQueueItemUi>,
  ) {
    val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
      timeZone = java.util.TimeZone.getTimeZone("UTC")
    }
    val sb = StringBuilder()
    sb.append("number,status,attempts,timestamp,fail_reason\r\n")
    for (item in items) {
      val tsMs = if (item.lastStepTimestamp > 0L) item.lastStepTimestamp else item.updatedAtMillis
      val ts = isoFmt.format(Date(tsMs))
      val reason = item.failReason.ifBlank { item.lastError }
      val status = item.queueStatus.name.lowercase(Locale.US)
      val attempts = item.retryCount.coerceAtLeast(if (item.queueStatus == BulkQueueStatus.READY) 0 else 1)
      sb.append(csvEscapeSafe(item.email)).append(',')
      sb.append(csvEscapeSafe(status)).append(',')
      sb.append(attempts).append(',')
      sb.append(csvEscapeSafe(ts)).append(',')
      sb.append(csvEscapeSafe(reason)).append("\r\n")
    }
    outputStream.write(sb.toString().toByteArray(Charsets.UTF_8))
    outputStream.flush()
  }

  private fun csvEscapeSafe(value: String): String {
    val cleaned = value.replace("\r", " ").replace("\n", " ")
    val neutralized =
      if (cleaned.isNotEmpty() && cleaned[0] in charArrayOf('=', '+', '-', '@')) {
        "'$cleaned"
      } else {
        cleaned
      }
    return "\"" + neutralized.replace("\"", "\"\"") + "\""
  }

  internal fun classifyRows(
    fileName: String,
    format: BulkSheetFormat,
    rawCells: List<Pair<Int, String>>,
    existingEmails: Set<String>,
  ): ImportParseResult.Success {
    val normalizedExisting =
      existingEmails.map { AutomationInputValidator.normalizePhoneNumber(it).ifBlank { it.trim().lowercase(Locale.US) } }
        .filter { it.isNotEmpty() }
        .toSet()
    val seenInSheet = mutableSetOf<String>()

    var skippedHeader = false
    val startIndex =
      if (rawCells.isNotEmpty() && looksLikeHeader(rawCells.first().second)) {
        skippedHeader = true
        1
      } else {
        0
      }

    val previewRows = ArrayList<ImportPreviewRow>(rawCells.size)
    for (idx in startIndex until rawCells.size) {
      if (previewRows.size >= MAX_IMPORT_ROWS) break
      val (rowNumber, rawValue) = rawCells[idx]
      val trimmed = rawValue.trim()
      val normalized = AutomationInputValidator.normalizePhoneNumber(trimmed)
      val status =
        when {
          trimmed.isEmpty() -> ImportRowStatus.EMPTY
          !AutomationInputValidator.isValidPhoneNumber(trimmed) -> ImportRowStatus.INVALID
          normalized in normalizedExisting -> ImportRowStatus.DUPLICATE_EXISTING
          !seenInSheet.add(normalized) -> ImportRowStatus.DUPLICATE_IN_SHEET
          else -> ImportRowStatus.VALID
        }
      if (status != ImportRowStatus.EMPTY || idx < rawCells.lastIndex) {
        previewRows.add(
          ImportPreviewRow(
            rowNumber = rowNumber,
            rawEmail = trimmed,
            normalizedEmail = normalized,
            status = status,
            selected = status == ImportRowStatus.VALID,
          )
        )
      }
    }

    return ImportParseResult.Success(
      fileName = fileName,
      format = format,
      rows = previewRows,
      skippedHeader = skippedHeader,
    )
  }

  private fun looksLikeHeader(rawValue: String): Boolean {
    val clean = rawValue.trim().lowercase(Locale.US)
    if (clean.isEmpty() || clean.any { it.isDigit() } && clean.length >= 7) return false
    val knownHeaders =
      setOf(
        "phone", "number", "mobile", "phone number", "mobile number", "phone_number",
        "numbers", "phones", "contact", "tel", "email", "client email", "client_email",
        "column a", "a", "information",
      )
    return clean in knownHeaders || clean.contains("phone") || clean.contains("mobile") || clean.contains("number")
  }

  internal fun parseCsvColumnA(bytes: ByteArray): List<Pair<Int, String>> {
    var text = String(bytes, Charsets.UTF_8)
    if (text.startsWith("\uFEFF")) {
      text = text.substring(1)
    }
    if (text.isBlank()) return emptyList()

    val delimiter = detectCsvDelimiter(text)
    val rows = ArrayList<Pair<Int, String>>()
    var rowNum = 1
    var i = 0
    val len = text.length

    while (i < len && rows.size < MAX_IMPORT_ROWS + 1) {
      val firstCell = StringBuilder()
      var inQuotes = false
      var readingFirstCol = true
      var lineHasChars = false

      while (i < len) {
        val ch = text[i]
        if (inQuotes) {
          if (ch == '"') {
            if (i + 1 < len && text[i + 1] == '"') {
              if (readingFirstCol) firstCell.append('"')
              i += 2
              continue
            } else {
              inQuotes = false
            }
          } else {
            if (readingFirstCol) firstCell.append(ch)
          }
          lineHasChars = true
          i++
        } else {
          when (ch) {
            '"' -> {
              inQuotes = true
              lineHasChars = true
              i++
            }
            delimiter -> {
              readingFirstCol = false
              lineHasChars = true
              i++
            }
            '\r' -> {
              if (i + 1 < len && text[i + 1] == '\n') i += 2 else i++
              break
            }
            '\n' -> {
              i++
              break
            }
            else -> {
              if (readingFirstCol) firstCell.append(ch)
              if (!ch.isWhitespace()) lineHasChars = true
              i++
            }
          }
        }
      }
      if (lineHasChars || firstCell.isNotEmpty()) {
        rows.add(rowNum to firstCell.toString().trim())
      }
      rowNum++
    }
    return rows
  }

  private fun detectCsvDelimiter(text: String): Char {
    val firstLineEnd = text.indexOfAny(charArrayOf('\r', '\n')).let { if (it == -1) text.length else it }
    val firstLine = text.substring(0, firstLineEnd)
    val commas = firstLine.count { it == ',' }
    val semicolons = firstLine.count { it == ';' }
    val tabs = firstLine.count { it == '\t' }
    return when {
      tabs > commas && tabs > semicolons -> '\t'
      semicolons > commas -> ';'
      else -> ','
    }
  }

  internal fun parseXlsxColumnA(bytes: ByteArray): List<Pair<Int, String>> {
    val entries = LinkedHashMap<String, ByteArray>()
    var totalUncompressed = 0L
    var entryCount = 0

    ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
      while (true) {
        val entry = zis.nextEntry ?: break
        entryCount++
        if (entryCount > MAX_ZIP_ENTRIES) {
          throw InvalidSheetException("Invalid spreadsheet archive: too many entries.")
        }
        if (entry.isDirectory) {
          zis.closeEntry()
          continue
        }
        val name = entry.name.replace('\\', '/')
        if (
          name == "xl/sharedStrings.xml" ||
            name == "xl/workbook.xml" ||
            name == "xl/_rels/workbook.xml.rels" ||
            (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))
        ) {
          val data = readBoundedBytes(zis, MAX_ENTRY_UNCOMPRESSED_BYTES)
            ?: throw InvalidSheetException("Invalid spreadsheet archive: XML entry too large.")
          totalUncompressed += data.size
          if (totalUncompressed > MAX_TOTAL_UNCOMPRESSED_BYTES) {
            throw InvalidSheetException("Invalid spreadsheet archive: decompressed size exceeded limit.")
          }
          entries[name] = data
        }
        zis.closeEntry()
      }
    }

    val sheetPath = resolveFirstSheetPath(entries)
      ?: throw InvalidSheetException("No worksheet found inside this .xlsx file.")
    val sheetBytes = entries[sheetPath]
      ?: throw InvalidSheetException("Worksheet data missing inside this .xlsx file.")
    val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStringsXml(it) }.orEmpty()

    return parseWorksheetColumnAXml(sheetBytes, sharedStrings)
  }

  private fun resolveFirstSheetPath(entries: Map<String, ByteArray>): String? {
    val workbookBytes = entries["xl/workbook.xml"]
    val relsBytes = entries["xl/_rels/workbook.xml.rels"]
    if (workbookBytes != null && relsBytes != null) {
      val firstRid = parseFirstSheetRid(workbookBytes)
      if (!firstRid.isNullOrBlank()) {
        val target = parseRelationshipTarget(relsBytes, firstRid)
        if (!target.isNullOrBlank()) {
          val clean = target.removePrefix("/").removePrefix("xl/")
          val candidate = if (clean.startsWith("worksheets/")) "xl/$clean" else "xl/$clean"
          if (entries.containsKey(candidate)) return candidate
        }
      }
    }
    return entries.keys
      .filter { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }
      .sorted()
      .firstOrNull()
  }

  private fun createSafeParser(bytes: ByteArray): XmlPullParser {
    val parser =
      try {
        Xml.newPullParser()
      } catch (_: Throwable) {
        XmlPullParserFactory.newInstance().newPullParser()
      }
    // Disable DOCTYPE / external entity processing where supported
    runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
    runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false) }
    runCatching { parser.setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false) }
    parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
    return parser
  }

  private fun parseFirstSheetRid(bytes: ByteArray): String? {
    val parser = createSafeParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && localName(parser.name) == "sheet") {
        for (i in 0 until parser.attributeCount) {
          if (localName(parser.getAttributeName(i)) == "id") {
            return parser.getAttributeValue(i)
          }
        }
      }
      event = parser.next()
    }
    return null
  }

  private fun parseRelationshipTarget(bytes: ByteArray, rid: String): String? {
    val parser = createSafeParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && localName(parser.name) == "Relationship") {
        val id = parser.getAttributeValue(null, "Id")
        val target = parser.getAttributeValue(null, "Target")
        if (id == rid && !target.isNullOrBlank()) {
          return target
        }
      }
      event = parser.next()
    }
    return null
  }

  private fun parseSharedStringsXml(bytes: ByteArray): List<String> {
    val parser = createSafeParser(bytes)
    val strings = ArrayList<String>()
    var inSi = false
    var inText = false
    val current = StringBuilder()

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (localName(parser.name)) {
            "si" -> {
              inSi = true
              current.setLength(0)
            }
            "t" -> if (inSi) inText = true
          }
        }
        XmlPullParser.TEXT -> {
          if (inSi && inText) {
            current.append(parser.text.orEmpty())
          }
        }
        XmlPullParser.END_TAG -> {
          when (localName(parser.name)) {
            "t" -> inText = false
            "si" -> {
              strings.add(current.toString())
              inSi = false
              inText = false
            }
          }
        }
      }
      event = parser.next()
    }
    return strings
  }

  private fun parseWorksheetColumnAXml(
    bytes: ByteArray,
    sharedStrings: List<String>,
  ): List<Pair<Int, String>> {
    val parser = createSafeParser(bytes)
    val results = ArrayList<Pair<Int, String>>()

    var currentRowNum = 0
    var inColumnACell = false
    var currentCellType = ""
    var inValue = false
    var inInlineText = false
    val cellText = StringBuilder()

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT && results.size < MAX_IMPORT_ROWS + 1) {
      when (event) {
        XmlPullParser.START_TAG -> {
          when (localName(parser.name)) {
            "row" -> {
              currentRowNum = parser.getAttributeValue(null, "r")?.toIntOrNull() ?: (currentRowNum + 1)
            }
            "c" -> {
              val ref = parser.getAttributeValue(null, "r").orEmpty()
              val col = ref.takeWhile { it.isLetter() }.uppercase(Locale.US)
              inColumnACell = (col == "A")
              currentCellType = parser.getAttributeValue(null, "t").orEmpty()
              cellText.setLength(0)
            }
            "v" -> if (inColumnACell) inValue = true
            "t" -> if (inColumnACell) inInlineText = true
          }
        }
        XmlPullParser.TEXT -> {
          if (inColumnACell && (inValue || inInlineText)) {
            cellText.append(parser.text.orEmpty())
          }
        }
        XmlPullParser.END_TAG -> {
          when (localName(parser.name)) {
            "v" -> inValue = false
            "t" -> inInlineText = false
            "c" -> {
              if (inColumnACell) {
                val raw = cellText.toString().trim()
                val resolved =
                  if (currentCellType == "s") {
                    val idx = raw.toIntOrNull()
                    if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                  } else {
                    raw
                  }
                if (resolved.isNotBlank()) {
                  results.add(currentRowNum to resolved.trim())
                }
                inColumnACell = false
              }
            }
          }
        }
      }
      event = parser.next()
    }
    return results
  }

  private fun localName(tag: String?): String {
    if (tag == null) return ""
    val idx = tag.indexOf(':')
    return if (idx >= 0) tag.substring(idx + 1) else tag
  }

  private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray? {
    val buffer = ByteArray(8192)
    val out = ByteArrayOutputStream()
    var total = 0
    while (true) {
      val read = stream.read(buffer)
      if (read == -1) break
      total += read
      if (total > maxBytes) return null
      out.write(buffer, 0, read)
    }
    return out.toByteArray()
  }

  // region Export

  fun buildExportFilename(
    format: BulkSheetFormat,
    mode: ExportMode,
    singleUsername: String? = null,
    date: Date = Date(),
  ): String {
    val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(date)
    val prefix =
      when (mode) {
        ExportMode.ALL_COMPLETED -> "fbflow_all_clients"
        ExportMode.SELECTED -> "fbflow_selected_clients"
        ExportMode.SINGLE -> {
          val safeUser =
            UsernameNormalizer.normalize(singleUsername.orEmpty())
              .ifBlank { "client" }
              .take(20)
          "fbflow_client_$safeUser"
        }
      }
    return "${prefix}_$stamp.${format.extension}"
  }

  fun writeExport(
    outputStream: OutputStream,
    rows: List<ExportRow>,
    format: BulkSheetFormat,
  ) {
    when (format) {
      BulkSheetFormat.CSV -> writeCsvExport(outputStream, rows)
      BulkSheetFormat.XLSX -> writeXlsxExport(outputStream, rows)
      BulkSheetFormat.TXT -> writeTxtExport(outputStream, rows)
    }
  }

  private fun writeTxtExport(outputStream: OutputStream, rows: List<ExportRow>) {
    val sb = StringBuilder()
    rows.forEach { row ->
      sb.append(row.uid.trim())
        .append('\t')
        .append(row.password)
        .append('\t')
        .append(row.fullCookie.trim())
        .append("\r\n")
    }
    outputStream.write(sb.toString().toByteArray(Charsets.UTF_8))
    outputStream.flush()
  }

  fun encodeCsvBytes(rows: List<ExportRow>): ByteArray {
    val out = ByteArrayOutputStream()
    writeCsvExport(out, rows)
    return out.toByteArray()
  }

  fun encodeXlsxBytes(rows: List<ExportRow>): ByteArray {
    val out = ByteArrayOutputStream()
    writeXlsxExport(out, rows)
    return out.toByteArray()
  }

  private fun writeCsvExport(outputStream: OutputStream, rows: List<ExportRow>) {
    val sb = StringBuilder()
    sb.append("UID,Password,Full Cookie\r\n")
    rows.forEach { row ->
      val safeUid = csvEscape(neutralizeFormula(row.uid))
      // Password starts with uppercase ASCII letter when generated by RandomPasswordGenerator;
      // preserve exact characters without silently altering the password string.
      val safePassword = csvEscape(row.password)
      val safeCookie = csvEscape(neutralizeFormula(row.fullCookie))
      sb.append(safeUid).append(',').append(safePassword).append(',').append(safeCookie).append("\r\n")
    }
    outputStream.write(sb.toString().toByteArray(Charsets.UTF_8))
    outputStream.flush()
  }

  private fun neutralizeFormula(value: String): String {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return ""
    val first = trimmed.first()
    return if (first == '=' || first == '+' || first == '-' || first == '@') {
      "'$trimmed"
    } else {
      trimmed
    }
  }

  private fun csvEscape(value: String): String {
    val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
    return if (needsQuotes) {
      "\"${value.replace("\"", "\"\"")}\""
    } else {
      value
    }
  }

  private fun writeXlsxExport(outputStream: OutputStream, rows: List<ExportRow>) {
    ZipOutputStream(outputStream).use { zos ->
      putZipEntry(zos, "[Content_Types].xml", CONTENT_TYPES_XML)
      putZipEntry(zos, "_rels/.rels", ROOT_RELS_XML)
      putZipEntry(zos, "xl/workbook.xml", WORKBOOK_XML)
      putZipEntry(zos, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML)
      putZipEntry(zos, "xl/styles.xml", STYLES_XML)
      putZipEntry(zos, "xl/worksheets/sheet1.xml", buildWorksheetXml(rows))
    }
  }

  private fun putZipEntry(zos: ZipOutputStream, name: String, content: String) {
    val entry = ZipEntry(name)
    zos.putNextEntry(entry)
    zos.write(content.toByteArray(Charsets.UTF_8))
    zos.closeEntry()
  }

  private fun buildWorksheetXml(rows: List<ExportRow>): String {
    val sb = StringBuilder()
    sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
    sb.append("""<cols>""")
    sb.append("""<col min="1" max="1" width="22" customWidth="1"/>""")
    sb.append("""<col min="2" max="2" width="24" customWidth="1"/>""")
    sb.append("""<col min="3" max="3" width="54" customWidth="1"/>""")
    sb.append("""</cols>""")
    sb.append("""<sheetData>""")

    // Header Row (Column A: UID, Column B: Password, Column C: Full Cookie)
    sb.append("""<row r="1">""")
    sb.append(inlineStringCell("A1", "UID", styleIndex = 1))
    sb.append(inlineStringCell("B1", "Password", styleIndex = 1))
    sb.append(inlineStringCell("C1", "Full Cookie", styleIndex = 1))
    sb.append("""</row>""")

    rows.forEachIndexed { index, row ->
      val excelRow = index + 2
      sb.append("""<row r="$excelRow">""")
      sb.append(inlineStringCell("A$excelRow", neutralizeFormula(row.uid), styleIndex = 2))
      sb.append(inlineStringCell("B$excelRow", row.password, styleIndex = 2))
      sb.append(inlineStringCell("C$excelRow", neutralizeFormula(row.fullCookie), styleIndex = 2))
      sb.append("""</row>""")
    }

    sb.append("""</sheetData>""")
    sb.append("""</worksheet>""")
    return sb.toString()
  }

  private fun inlineStringCell(cellRef: String, value: String, styleIndex: Int): String {
    val escaped = xmlEscape(value)
    return """<c r="$cellRef" s="$styleIndex" t="inlineStr"><is><t xml:space="preserve">$escaped</t></is></c>"""
  }

  private fun xmlEscape(value: String): String =
    buildString(value.length + 8) {
      value.forEach { ch ->
        when (ch) {
          '&' -> append("&amp;")
          '<' -> append("&lt;")
          '>' -> append("&gt;")
          '"' -> append("&quot;")
          '\'' -> append("&apos;")
          else -> if (ch.code >= 0x20 || ch == '\t' || ch == '\n' || ch == '\r') append(ch)
        }
      }
    }

  private class InvalidSheetException(message: String) : Exception(message)

  private const val CONTENT_TYPES_XML =
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

  private const val ROOT_RELS_XML =
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

  private const val WORKBOOK_XML =
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Clients" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""

  private const val WORKBOOK_RELS_XML =
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

  private const val STYLES_XML =
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><name val="Calibri"/></font>
  </fonts>
  <fills count="2">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
  </fills>
  <borders count="1">
    <border><left/><right/><top/><bottom/><diagonal/></border>
  </borders>
  <cellStyleXfs count="1">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
  </cellStyleXfs>
  <cellXfs count="3">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>
    <xf numFmtId="49" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
  </cellXfs>
</styleSheet>"""

  // endregion
}
