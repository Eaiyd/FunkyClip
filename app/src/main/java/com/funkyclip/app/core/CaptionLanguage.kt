package com.funkyclip.app.core

enum class CaptionLanguage(
    val label: String,
    val ytDlpArg: String
) {
    AUTO("Auto", "en.*,bn.*,hi.*,es.*,en"),
    ENGLISH("English", "en.*,en"),
    BANGLA("Bangla", "bn.*,bn,en"),
    HINDI("Hindi", "hi.*,hi,en"),
    SPANISH("Spanish", "es.*,es,en")
}
