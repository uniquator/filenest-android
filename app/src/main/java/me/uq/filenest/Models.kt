package me.uq.filenest

import android.net.Uri

data class PdfInfo(
    val uri: Uri,
    val name: String,
    val pageCount: Int,
    val size: Long = 0,
    val isEncrypted: Boolean = false
)

data class SpecialDay(
    val name: String,
    val date: String, // dd/MM
    val description: String,
    val link: String,
    val country: String? = null
)
