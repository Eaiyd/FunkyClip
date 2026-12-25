package com.funkyclip.app.core

/**
 * Parses and trims SRT subtitle files, extracts compact text snippets, and splits long
 * transcripts into overlapping chunks so AI scans the ENTIRE video with no cutoff.
 */
object SrtHelper {

    data class SubtitleCue(
        val startMs: Long,
        val endMs: Long,
        val text: String
    )

    data class TranscriptChunk(
        val chunkIndex: Int,
        val startSeconds: Long,
        val endSeconds: Long,
        val text: String
    )

    private val timeRegex = Regex(
        "(\\d{2}):(\\d{2}):(\\d{2})[,.:](\\d{3})\\s*-->\\s*(\\d{2}):(\\d{2}):(\\d{2})[,.:](\\d{3})"
    )

    fun parseCues(rawSrt: String): List<SubtitleCue> {
        if (rawSrt.isBlank()) return emptyList()
        val blocks = rawSrt.replace("\r\n", "\n").replace("\r", "\n").split(Regex("\n\n+"))
        val cues = mutableListOf<SubtitleCue>()
        var lastText = ""
        for (block in blocks) {
            val lines = block.trim().lines().filter { it.isNotBlank() }
            if (lines.size < 2) continue
            val timeLineIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeLineIdx < 0) continue
            val match = timeRegex.find(lines[timeLineIdx]) ?: continue
            val g = match.groupValues
            val cueStart = toMs(g[1], g[2], g[3], g[4])
            val cueEnd = toMs(g[5], g[6], g[7], g[8])
            if (cueEnd <= cueStart) continue
            val text = lines.drop(timeLineIdx + 1)
                .joinToString(" ")
                .replace(Regex("<[^>]+>"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isBlank() || text == lastText) continue
            lastText = text
            cues.add(SubtitleCue(cueStart, cueEnd, text))
        }
        return cues
    }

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

    fun extractWindowText(rawSrt: String, startSeconds: Long, endSeconds: Long): String {
        val startMs = startSeconds * 1000L
        val endMs = endSeconds * 1000L
        if (endMs <= startMs || rawSrt.isBlank()) return ""
        return parseCues(rawSrt)
            .filter { it.endMs > startMs && it.startMs < endMs }
            .joinToString(" ") { it.text }
    }

    fun buildCompactTranscript(
        rawSrt: String,
        bucketSeconds: Long = 15L,
        maxChars: Int = 6000
    ): String {
        val lines = buildBucketLines(rawSrt, bucketSeconds)
        val sb = StringBuilder()
        for ((_, line) in lines) {
            if (sb.length + line.length + 1 > maxChars) break
            sb.append(line).append('\n')
        }
        return sb.toString().trim()
    }

    /**
     * Splits the ENTIRE video transcript into overlapping chunks so no high-value moment
     * late in a long podcast or video gets truncated.
     */
    fun buildTranscriptChunks(
        rawSrt: String,
        bucketSeconds: Long = 15L,
        chunkMaxChars: Int = 4500,
        overlapBuckets: Int = 2,
        maxChunks: Int = 6
    ): List<TranscriptChunk> {
        val lines = buildBucketLines(rawSrt, bucketSeconds)
        if (lines.isEmpty()) return emptyList()

        val chunks = mutableListOf<TranscriptChunk>()
        var idx = 0
        while (idx < lines.size && chunks.size < maxChunks) {
            val startIdx = idx
            val sb = StringBuilder()
            val startSec = lines[startIdx].first
            var endSec = startSec
            while (idx < lines.size) {
                val (sec, line) = lines[idx]
                if (sb.isNotEmpty() && sb.length + line.length + 1 > chunkMaxChars) break
                sb.append(line).append('\n')
                endSec = sec + bucketSeconds
                idx++
            }
            chunks.add(
                TranscriptChunk(
                    chunkIndex = chunks.size,
                    startSeconds = startSec,
                    endSeconds = endSec,
                    text = sb.toString().trim()
                )
            )
            if (idx >= lines.size) break
            idx = (idx - overlapBuckets).coerceAtLeast(startIdx + 1)
        }
        return chunks
    }

    private fun buildBucketLines(rawSrt: String, bucketSeconds: Long): List<Pair<Long, String>> {
        if (rawSrt.isBlank()) return emptyList()
        val safeBucket = bucketSeconds.coerceAtLeast(5L)
        val buckets = linkedMapOf<Long, MutableList<String>>()
        for (cue in parseCues(rawSrt)) {
            val key = ((cue.startMs / 1000L) / safeBucket) * safeBucket
            buckets.getOrPut(key) { mutableListOf() }.add(cue.text)
        }
        return buckets.map { (sec, phrases) ->
            sec to "[${sec}s] ${phrases.joinToString(" ")}"
        }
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
