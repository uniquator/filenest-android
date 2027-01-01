package me.uq.filenest

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.*

enum class QrPageSize(val displayName: String, val widthPt: Float, val heightPt: Float) {
    A4("A4", 595f, 842f),
    LETTER("Letter", 612f, 792f),
    A3("A3", 842f, 1191f),
    LEGAL("Legal", 612f, 1008f);

    val aspectRatio: Float
        get() = widthPt / heightPt
}

object QrUtils {

    fun generateQrBitmap(
        content: String,
        size: Int,
        errorCorrectionLevel: ErrorCorrectionLevel = ErrorCorrectionLevel.M
    ): Bitmap? {
        if (content.isEmpty()) return null
        
        return try {
            val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java).apply {
                put(EncodeHintType.ERROR_CORRECTION, errorCorrectionLevel)
                put(EncodeHintType.MARGIN, 1) // Default margin
            }
            
            val writer = QRCodeWriter()
            val bitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, size, size, hints)
            
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            for (x in 0 until size) {
                for (y in 0 until size) {
                    bitmap.setPixel(x, y, if (bitMatrix.get(x, y)) Color.BLACK else Color.WHITE)
                }
            }
            bitmap
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun generateQrSvg(
        content: String,
        errorCorrectionLevel: ErrorCorrectionLevel = ErrorCorrectionLevel.M
    ): String? {
        if (content.isEmpty()) return null
        
        return try {
            val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java).apply {
                put(EncodeHintType.ERROR_CORRECTION, errorCorrectionLevel)
                put(EncodeHintType.MARGIN, 1)
            }
            
            val writer = QRCodeWriter()
            // Encode at a small size to get the module structure (e.g. 0x0)
            val bitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
            val width = bitMatrix.width
            val height = bitMatrix.height
            
            val svg = StringBuilder()
            svg.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" version=\"1.1\" viewBox=\"0 0 $width $height\">\n")
            svg.append("  <rect width=\"100%\" height=\"100%\" fill=\"#FFFFFF\"/>\n")
            svg.append("  <path d=\"")
            
            for (y in 0 until height) {
                for (x in 0 until width) {
                    if (bitMatrix.get(x, y)) {
                        svg.append("M$x ${y}h1v1h-1z ")
                    }
                }
            }
            
            svg.append("\" fill=\"#000000\"/>\n")
            svg.append("</svg>")
            svg.toString()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun renderQrPageToCanvas(
        canvas: Canvas,
        width: Float,
        height: Float,
        qrBitmap: Bitmap,
        title: String,
        subtitle: String,
        description: String
    ) {
        // Fill white background
        val bgPaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, width, height, bgPaint)

        val topMargin = height * 0.06f
        val bottomMargin = height * 0.06f
        val sideMargin = width * 0.08f
        val maxTextWidth = (width - 2 * sideMargin).toInt()

        var currentY = topMargin

        // Draw Title (on top, biggest size)
        if (title.isNotBlank()) {
            val titleTextPaint = TextPaint().apply {
                color = Color.BLACK
                textSize = height * 0.045f
                isAntiAlias = true
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val titleLayout = createStaticLayout(title, titleTextPaint, maxTextWidth)
            canvas.save()
            canvas.translate((width - maxTextWidth) / 2f, currentY)
            titleLayout.draw(canvas)
            canvas.restore()
            currentY += titleLayout.height + height * 0.012f
        }

        // Draw Subtitle (under title, smaller than title's size)
        if (subtitle.isNotBlank()) {
            val subtitleTextPaint = TextPaint().apply {
                color = Color.DKGRAY
                textSize = height * 0.026f
                isAntiAlias = true
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val subtitleLayout = createStaticLayout(subtitle, subtitleTextPaint, maxTextWidth)
            canvas.save()
            canvas.translate((width - maxTextWidth) / 2f, currentY)
            subtitleLayout.draw(canvas)
            canvas.restore()
            currentY += subtitleLayout.height + height * 0.02f
        }

        // Measure Description (under the QR code, small font but readable)
        var descHeight = 0f
        var descLayout: StaticLayout? = null
        if (description.isNotBlank()) {
            val descTextPaint = TextPaint().apply {
                color = Color.DKGRAY
                textSize = height * 0.02f
                isAntiAlias = true
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val layout = createStaticLayout(description, descTextPaint, maxTextWidth)
            descLayout = layout
            descHeight = layout.height.toFloat()
        }

        val descY = height - bottomMargin - descHeight

        // Draw QR Code centered vertically and horizontally between Subtitle/Title bottom and Description top
        val availableTopY = currentY
        val availableBottomY = if (descHeight > 0) descY - height * 0.02f else height - bottomMargin
        val availableHeight = maxOf(100f, availableBottomY - availableTopY)
        val availableWidth = maxTextWidth.toFloat()

        val qrDimension = minOf(availableWidth * 0.75f, availableHeight * 0.85f)
        val qrX = (width - qrDimension) / 2f
        val qrY = availableTopY + (availableHeight - qrDimension) / 2f

        val srcRect = Rect(0, 0, qrBitmap.width, qrBitmap.height)
        val dstRect = RectF(qrX, qrY, qrX + qrDimension, qrY + qrDimension)
        val bitmapPaint = Paint().apply {
            isAntiAlias = true
            isFilterBitmap = true
        }
        canvas.drawBitmap(qrBitmap, srcRect, dstRect, bitmapPaint)

        // Draw Description below QR
        if (descLayout != null) {
            canvas.save()
            canvas.translate((width - maxTextWidth) / 2f, descY)
            descLayout.draw(canvas)
            canvas.restore()
        }
    }

    private fun createStaticLayout(
        text: String,
        paint: TextPaint,
        width: Int
    ): StaticLayout {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1f)
                .setIncludePad(false)
                .build()
        } else {
            @Suppress("DEPRECATION")
            StaticLayout(text, paint, width, Layout.Alignment.ALIGN_CENTER, 1f, 0f, false)
        }
    }

    fun generateEditedQrPdf(
        context: Context,
        qrBitmap: Bitmap,
        pageSize: QrPageSize,
        title: String,
        subtitle: String,
        description: String,
        fileName: String
    ): Uri? {
        val targetUri = FileUtils.getTargetUri(context, fileName, "application/pdf", "PDF") ?: return null
        var pdfDocument: PdfDocument? = null
        return try {
            pdfDocument = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(
                pageSize.widthPt.toInt(),
                pageSize.heightPt.toInt(),
                1
            ).create()
            val page = pdfDocument.startPage(pageInfo)
            renderQrPageToCanvas(
                canvas = page.canvas,
                width = pageSize.widthPt,
                height = pageSize.heightPt,
                qrBitmap = qrBitmap,
                title = title,
                subtitle = subtitle,
                description = description
            )
            pdfDocument.finishPage(page)
            
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                pdfDocument.writeTo(out)
            }
            targetUri
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            try { pdfDocument?.close() } catch (e: Exception) {}
        }
    }

    fun generateEditedQrBitmap(
        qrBitmap: Bitmap,
        pageSize: QrPageSize,
        title: String,
        subtitle: String,
        description: String,
        scaleFactor: Float = 3.0f
    ): Bitmap? {
        return try {
            val targetWidth = (pageSize.widthPt * scaleFactor).toInt()
            val targetHeight = (pageSize.heightPt * scaleFactor).toInt()
            val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            renderQrPageToCanvas(
                canvas = canvas,
                width = targetWidth.toFloat(),
                height = targetHeight.toFloat(),
                qrBitmap = qrBitmap,
                title = title,
                subtitle = subtitle,
                description = description
            )
            bitmap
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun generateVCard(
        fullName: String,
        mobile: String,
        company: String? = null,
        title: String? = null,
        email: String? = null,
        website: String? = null,
        address: String? = null
    ): String {
        val vCard = StringBuilder()
        vCard.append("BEGIN:VCARD\n")
        vCard.append("VERSION:3.0\n")
        vCard.append("FN:$fullName\n")
        vCard.append("TEL;TYPE=CELL:$mobile\n")
        if (!company.isNullOrEmpty()) vCard.append("ORG:$company\n")
        if (!title.isNullOrEmpty()) vCard.append("TITLE:$title\n")
        if (!email.isNullOrEmpty()) vCard.append("EMAIL:$email\n")
        if (!website.isNullOrEmpty()) vCard.append("URL:$website\n")
        if (!address.isNullOrEmpty()) vCard.append("ADR:;;$address;;;;\n")
        vCard.append("END:VCARD")
        return vCard.toString()
    }

    fun generateUpiUrl(
        upiId: String,
        payeeName: String,
        amount: String? = null,
        note: String? = null
    ): String {
        val upi = StringBuilder("upi://pay?pa=${Uri.encode(upiId)}&pn=${Uri.encode(payeeName)}")
        if (!amount.isNullOrEmpty()) upi.append("&am=${Uri.encode(amount)}")
        if (!note.isNullOrEmpty()) upi.append("&tn=${Uri.encode(note)}")
        return upi.toString()
    }

    fun generateWhatsAppUrl(phone: String, message: String? = null): String {
        val cleanPhone = phone.replace("+", "").replace(" ", "").replace("-", "").replace("(", "").replace(")", "")
        val url = "whatsapp://send?phone=$cleanPhone"
        return if (!message.isNullOrEmpty()) {
            "$url&text=${Uri.encode(message)}"
        } else {
            url
        }
    }

    fun generateWifiUrl(
        ssid: String,
        password: String? = null,
        securityType: String = "WPA",
        isHidden: Boolean = false
    ): String {
        fun escapeWifiValue(value: String): String = value
            .replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace(":", "\\:")
            .replace("\"", "\\\"")

        val wifi = StringBuilder("WIFI:")
        wifi.append("S:").append(escapeWifiValue(ssid)).append(";")
        wifi.append("T:").append(securityType).append(";")
        if (!password.isNullOrEmpty()) {
            wifi.append("P:").append(escapeWifiValue(password)).append(";")
        }
        if (isHidden) {
            wifi.append("H:true;")
        }
        wifi.append(";")
        return wifi.toString()
    }
}
