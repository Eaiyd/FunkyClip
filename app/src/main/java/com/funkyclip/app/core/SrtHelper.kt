package com.funkyclip.app.core

/**
 * Parses and trims SRT subtitle files to a specific clip time window so burned-in
 * captions align cleanly starting at 00:00:00,000, and extracts compact text snippets
 * or full-video compact transcripts for low-token AI viral scoring.
 */
object SrtHelper {

    private val timeRegex = Regex(
        "(\\d{2}):(\\d{2}):(\\d{2})[,.:](\\d{3})\\s*-->\\s*(\\d{2}):(\\d{2}):(\\d{2})[,.:](\\d{3})"
    )

    fun trimSrt(rawSrt: String, startSeconds: Long, endSeconds: Long): String {
        val startMs = startSeconds * 1000L
        val endMs = endSeconds * 1000L
        if (endMs <= startMs) return ""

        val blocks = rawSrt.replace("\r\n", "\n").replace("\r", "\n").split(Regex("\n\n+"))
        val out = StringBuilder()
        var idx = 1

        for (block in blocks) {
            val lines = block.trim().lines().filter { it.isNotBlank() }
            if (lines.size < 2) continue
            val timeLineIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeLineIdx < 0) continue

            val match = timeRegex.find(lines[timeLineIdx]) ?: continue
            val g = match.groupValues
            val cueStart = toMs(g[1], g[2], g[3], g[4])
            val cueEnd = toMs(g[5], g[6], g[7], g[8])
            if (cueEnd <= startMs || cueStart >= endMs) continue

            val adjStart = (cueStart - startMs).coerceAtLeast(0L)
            val adjEnd = (cueEnd - startMs).coerceAtMost(endMs - startMs)
            if (adjEnd <= adjStart) continue

            val text = lines.drop(timeLineIdx + 1)
                .joinToString("\n")
                .replace(Regex("<[^>]+>"), "")
                .trim()
            if (text.isBlank()) continue

            out.append(idx++).append('\n')
                .append(formatSrtTime(adjStart))
                .append(" --> ")
                .append(formatSrtTime(adjEnd))
                .append('\n')
                .append(text)
                .append("\n\n")
        }
        return out.toString()
    }

    /**
     * Returns deduplicated, compact plain text spoken between [startSeconds, endSeconds]
     * to minimize LLM token usage during viral scoring.
     */
    fun extractWindowText(rawSrt: String, startSeconds: Long, endSeconds: Long): String {
        val startMs = startSeconds * 1000L
        val endMs = endSeconds * 1000L
        if (endMs <= startMs || rawSrt.isBlank()) return ""

        val blocks = rawSrt.replace("\r\n", "\n").replace("\r", "\n").split(Regex("\n\n+"))
        val phrases = mutableListOf<String>()
        var lastLine = ""

        for (block in blocks) {
            val lines = block.trim().lines().filter { it.isNotBlank() }
            if (lines.size < 2) continue
            val timeLineIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeLineIdx < 0) continue

            val match = timeRegex.find(lines[timeLineIdx]) ?: continue
            val g = match.groupValues
            val cueStart = toMs(g[1], g[2], g[3], g[4])
            val cueEnd = toMs(g[5], g[6], g[7], g[8])
            if (cueEnd <= startMs || cueStart >= endMs) continue

            val text = lines.drop(timeLineIdx + 1)
                .joinToString(" ")
                .replace(Regex("<[^>]+>"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isBlank() || text == lastLine) continue
            phrases.add(text)
            lastLine = text
        }
        return phrases.joinToString(" ")
    }

    /**
     * Collapses a full SRT file into compact `[120s] text...` lines (grouped into buckets)
     * so an LLM can scan the whole video for quiet/hidden viral moments with low token usage.
     */
    fun buildCompactTranscript(
        rawSrt: String,
        bucketSeconds: Long = 15L,
        maxChars: Int = 6000
    ): String {
        if (rawSrt.isBlank()) return ""
        val safeBucket = bucketSeconds.coerceAtLeast(5L)
        val blocks = rawSrt.replace("\r\n", "\n").replace("\r", "\n").split(Regex("\n\n+"))
        val buckets = linkedMapOf<Long, MutableList<String>>()
        var lastLine = ""

        for (block in blocks) {
            val lines = block.trim().lines().filter { it.isNotBlank() }
            if (lines.size < 2) continue
            val timeLineIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeLineIdx < 0) continue

            val match = timeRegex.find(lines[timeLineIdx]) ?: continue
            val g = match.groupValues
            val cueStartSec = toMs(g[1], g[2], g[3], g[4]) / 1000L
            val text = lines.drop(timeLineIdx + 1)
                .joinToString(" ")
                .replace(Regex("<[^>]+>"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isBlank() || text == lastLine) continue
            lastLine = text
            val key = (cueStartSec / safeBucket) * safeBucket
            buckets.getOrPut(key) { mutableListOf() }.add(text)
        }

        val sb = StringBuilder()
        for ((sec, phrases) in buckets) {
            val line = "[${sec}s] ${phrases.joinToString(" ")}\n"
            if (sb.length + line.length > maxChars) break
            sb.append(line)
        }
        return sb.toString().trim()
    }

    private fun toMs(h: String, m: String, s: String, ms: String): Long {
        return (h.toLongOrNull() ?: 0L) * 3_600_000L +
            (m.toLongOrNull() ?: 0L) * 60_000L +
            (s.toLongOrNull() ?: 0L) * 1_000L +
            (ms.toLongOrNull() ?: 0L)
    }

    private fun formatSrtTime(totalMs: Long): String {
        val safe = totalMs.coerceAtLeast(0L)
        val h = safe / 3_600_000L
        val m = (safe % 3_600_000L) / 60_000L
        val s = (safe % 60_000L) / 1_000L
        val ms = safe % 1_000L
        return String.format("%02d:%02d:%02d,%03d", h, m, s, ms)
    }
}
