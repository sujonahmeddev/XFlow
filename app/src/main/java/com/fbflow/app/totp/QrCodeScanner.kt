package com.fbflow.app.totp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.InvertedLuminanceSource
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import org.json.JSONObject

sealed interface PageScanResult {
  data class Found(val secret: String, val source: ScanSource) : PageScanResult

  data object NotFound : PageScanResult

  data class Error(val message: String) : PageScanResult
}

enum class ScanSource {
  PAGE_OTPAUTH,
  PAGE_QR_IMAGE,
  PAGE_VIEWPORT_QR,
  PAGE_TEXT_KEY,
  IMPORTED_IMAGE_QR,
}

data class WebPageDomSnapshot(
  val otpAuthUris: List<String>,
  val imageDataUrls: List<String>,
  val pageText: String,
)

object QrCodeScanner {

  private val otpAuthRegex = Regex("""otpauth://totp/[^\s"'<>]+""", RegexOption.IGNORE_CASE)
  private val groupedBase32Regex = Regex("""\b([A-Z2-7]{4}(?:[\s-]?[A-Z2-7]{4}){3,15})\b""")
  private val continuousBase32Regex = Regex("""\b([A-Z2-7]{16,64})\b""")

  private val decodeHints =
    mapOf(
      DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
      DecodeHintType.TRY_HARDER to true,
    )

  fun decodeQrFromBitmap(bitmap: Bitmap): String? {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return null

    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val source = RGBLuminanceSource(width, height, pixels)
    return decodeFromLuminanceSource(source)
      ?: decodeFromLuminanceSource(InvertedLuminanceSource(source))
  }

  private fun decodeFromLuminanceSource(source: LuminanceSource): String? {
    val reader = MultiFormatReader().apply { setHints(decodeHints) }
    val attempts =
      listOf(
        BinaryBitmap(HybridBinarizer(source)),
        BinaryBitmap(GlobalHistogramBinarizer(source)),
      )
    for (binaryBitmap in attempts) {
      try {
        val result = reader.decodeWithState(binaryBitmap)
        if (!result?.text.isNullOrBlank()) {
          return result.text
        }
      } catch (_: Exception) {
        // Try next binarizer
      } finally {
        reader.reset()
      }
    }
    return null
  }

  fun decodeQrFromDataUrl(dataUrl: String): String? {
    val commaIndex = dataUrl.indexOf(',')
    if (commaIndex <= 0) return null
    val header = dataUrl.substring(0, commaIndex).lowercase()
    if (!header.contains("base64")) return null

    val base64Payload = dataUrl.substring(commaIndex + 1)
    return try {
      val bytes = Base64.decode(base64Payload, Base64.DEFAULT)
      val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
      try {
        decodeQrFromBitmap(bitmap)
      } finally {
        bitmap.recycle()
      }
    } catch (_: Exception) {
      null
    }
  }

  fun decodeQrFromUri(context: Context, uri: Uri): String? {
    return try {
      val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, boundsOptions)
      }

      val maxDim = maxOf(boundsOptions.outWidth, boundsOptions.outHeight)
      var sampleSize = 1
      while (maxDim / sampleSize > 1600) {
        sampleSize *= 2
      }

      val decodeOptions =
        BitmapFactory.Options().apply {
          inSampleSize = sampleSize
          inPreferredConfig = Bitmap.Config.ARGB_8888
        }
      val bitmap =
        context.contentResolver.openInputStream(uri)?.use { stream ->
          BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return null

      try {
        decodeQrFromBitmap(bitmap)
      } finally {
        bitmap.recycle()
      }
    } catch (_: Exception) {
      null
    }
  }

  fun extractSecretFromPayload(payload: String): String? {
    val trimmed = payload.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("otpauth://", ignoreCase = true)) {
      return OtpAuthParser.parse(trimmed)?.secret
    }
    val normalized = Base32Codec.normalize(trimmed)
    return if (normalized.length >= 16 && Base32Codec.decode(normalized) != null) {
      normalized
    } else {
      null
    }
  }

  fun extractCandidateSecretFromText(pageText: String): String? {
    if (pageText.isBlank()) return null

    otpAuthRegex.find(pageText)?.value?.let { uri ->
      OtpAuthParser.parse(uri)?.secret?.let { return it }
    }

    val candidates = buildList {
      // Prefer exact uppercase Base32 setup keys so surrounding lowercase words aren't merged
      groupedBase32Regex.findAll(pageText).forEach { add(it.groupValues[1]) }
      continuousBase32Regex.findAll(pageText).forEach { add(it.groupValues[1]) }
    }

    for (rawCandidate in candidates) {
      val normalized = Base32Codec.normalize(rawCandidate)
      if (normalized.length in 16..64 && Base32Codec.decode(normalized) != null) {
        return normalized
      }
    }

    // Fallback for lowercase keys (require at least one Base32 digit 2-7 to avoid plain English words)
    val upper = pageText.uppercase()
    val fallbackCandidates = buildList {
      groupedBase32Regex.findAll(upper).forEach { add(it.groupValues[1]) }
      continuousBase32Regex.findAll(upper).forEach { add(it.groupValues[1]) }
    }
    for (rawCandidate in fallbackCandidates) {
      val normalized = Base32Codec.normalize(rawCandidate)
      if (
        normalized.length in 16..64 &&
          normalized.any { it in '2'..'7' } &&
          Base32Codec.decode(normalized) != null
      ) {
        return normalized
      }
    }
    return null
  }

  fun parseDomSnapshotJson(rawResult: String?): WebPageDomSnapshot {
    if (rawResult.isNullOrBlank() || rawResult == "null") {
      return WebPageDomSnapshot(emptyList(), emptyList(), "")
    }
    return try {
      // evaluateJavascript returns a JSON-encoded string when JS returns JSON.stringify(...)
      val jsonString =
        if (rawResult.startsWith("\"") && rawResult.endsWith("\"")) {
          org.json.JSONTokener(rawResult).nextValue() as? String ?: rawResult
        } else {
          rawResult
        }
      val json = JSONObject(jsonString)
      val otpAuthArray = json.optJSONArray("otpauthUris")
      val imageArray = json.optJSONArray("imageDataUrls")
      val otpAuthUris =
        List(otpAuthArray?.length() ?: 0) { idx -> otpAuthArray?.optString(idx).orEmpty() }
          .filter { it.isNotBlank() }
      val imageDataUrls =
        List(imageArray?.length() ?: 0) { idx -> imageArray?.optString(idx).orEmpty() }
          .filter { it.isNotBlank() }
      val pageText = json.optString("pageText", "")
      WebPageDomSnapshot(otpAuthUris, imageDataUrls, pageText)
    } catch (_: Exception) {
      WebPageDomSnapshot(emptyList(), emptyList(), "")
    }
  }

  fun scanDomSnapshot(snapshot: WebPageDomSnapshot): PageScanResult? {
    for (uri in snapshot.otpAuthUris) {
      extractSecretFromPayload(uri)?.let { secret ->
        return PageScanResult.Found(secret, ScanSource.PAGE_OTPAUTH)
      }
    }
    for (dataUrl in snapshot.imageDataUrls) {
      val decoded = decodeQrFromDataUrl(dataUrl) ?: continue
      extractSecretFromPayload(decoded)?.let { secret ->
        return PageScanResult.Found(secret, ScanSource.PAGE_QR_IMAGE)
      }
    }
    extractCandidateSecretFromText(snapshot.pageText)?.let { secret ->
      return PageScanResult.Found(secret, ScanSource.PAGE_TEXT_KEY)
    }
    return null
  }
}
