package com.omkar.dairy.data.receipt

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object WhatsAppShareHelper {

    fun normalizeWhatsAppPhone(rawMobile: String?): String? {
        if (rawMobile.isNullOrBlank()) return null
        val digits = rawMobile.filter { it.isDigit() }
        return when {
            digits.length == 10 -> "91$digits"
            digits.length == 12 && digits.startsWith("91") -> digits
            digits.length >= 11 -> digits
            else -> null
        }
    }

    fun findInstalledWhatsAppPackage(context: Context): String? {
        val pm = context.packageManager
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            val installed = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                true
            }.getOrDefault(false)
            if (installed) return pkg
        }
        return null
    }

    /**
     * Opens WhatsApp with pre-filled customer mobile & editable message if installed,
     * otherwise falls back to Android Sharesheet. Never claims message was delivered.
     */
    fun shareText(
        context: Context,
        recipientMobile: String?,
        message: String,
        preferWhatsApp: Boolean = true
    ): Boolean {
        val whatsappPkg = if (preferWhatsApp) findInstalledWhatsAppPackage(context) else null
        val waPhone = normalizeWhatsAppPhone(recipientMobile)

        if (whatsappPkg != null && waPhone != null) {
            val directUri = Uri.parse("https://api.whatsapp.com/send?phone=$waPhone&text=${Uri.encode(message)}")
            val directIntent = Intent(Intent.ACTION_VIEW, directUri).apply {
                setPackage(whatsappPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val openedDirect = runCatching {
                context.startActivity(directIntent)
                true
            }.getOrDefault(false)
            if (openedDirect) return true
        }

        if (whatsappPkg != null) {
            val pkgIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
                setPackage(whatsappPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val openedPkg = runCatching {
                context.startActivity(pkgIntent)
                true
            }.getOrDefault(false)
            if (openedPkg) return true
        }

        return shareTextViaChooser(context, message)
    }

    fun shareTextViaChooser(context: Context, message: String): Boolean {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
        }
        val chooser = Intent.createChooser(sendIntent, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    /**
     * Shares an actual PDF file via FileProvider URI to WhatsApp (if installed and preferred)
     * or via the standard Android Sharesheet.
     */
    fun sharePdf(
        context: Context,
        pdfFile: File,
        caption: String?,
        preferWhatsApp: Boolean
    ): Boolean = shareFile(
        context = context,
        file = pdfFile,
        mimeType = "application/pdf",
        caption = caption,
        preferWhatsApp = preferWhatsApp
    )

    /**
     * Shares a generated CSV file via FileProvider URI.
     */
    fun shareCsv(
        context: Context,
        csvFile: File,
        caption: String?,
        preferWhatsApp: Boolean = false
    ): Boolean = shareFile(
        context = context,
        file = csvFile,
        mimeType = "text/csv",
        caption = caption,
        preferWhatsApp = preferWhatsApp
    )

    fun shareFile(
        context: Context,
        file: File,
        mimeType: String,
        caption: String?,
        preferWhatsApp: Boolean
    ): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return false

        val whatsappPkg = if (preferWhatsApp) findInstalledWhatsAppPackage(context) else null
        if (whatsappPkg != null) {
            val waIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                if (!caption.isNullOrBlank()) putExtra(Intent.EXTRA_TEXT, caption)
                setPackage(whatsappPkg)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = runCatching {
                context.startActivity(waIntent)
                true
            }.getOrDefault(false)
            if (opened) return true
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            if (!caption.isNullOrBlank()) putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, null).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
}

object SmsShareHelper {

    fun normalizeSmsPhone(rawMobile: String?): String {
        if (rawMobile.isNullOrBlank()) return ""
        return rawMobile.filter { it.isDigit() || it == '+' }
    }

    /**
     * Opens the device SMS app pre-filled with recipient & message via ACTION_SENDTO.
     * Requires zero SMS permissions and leaves sending confirmation with the owner.
     */
    fun openSmsComposer(
        context: Context,
        recipientMobile: String?,
        message: String
    ): Boolean {
        val cleanPhone = normalizeSmsPhone(recipientMobile)
        val smsUri = Uri.parse("smsto:$cleanPhone")
        val intent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            WhatsAppShareHelper.shareTextViaChooser(context, message)
        }
    }
}

object PdfPrintHelper {

    fun printPdfFile(
        context: Context,
        pdfFile: File,
        jobName: String
    ): Boolean {
        if (!pdfFile.exists() || pdfFile.length() <= 0L) return false
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return false

        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(pdfFile.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                try {
                    FileInputStream(pdfFile).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            input.copyTo(output)
                            output.flush()
                        }
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (t: Throwable) {
                    callback.onWriteFailed(t.message)
                }
            }
        }

        return runCatching {
            printManager.print(jobName, adapter, PrintAttributes.Builder().build())
            true
        }.getOrDefault(false)
    }
}
