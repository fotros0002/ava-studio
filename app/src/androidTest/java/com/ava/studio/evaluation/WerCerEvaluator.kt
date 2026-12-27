package com.ava.studio.evaluation

/**
 * Word- and character-level edit-distance metrics for transcript quality evaluation.
 *
 * Standard ASR QA definitions:
 *  - WER = (S + D + I) / N(reference words)
 *  - CER = (S + D + I) / N(reference characters, whitespace removed)
 *
 * Lives in androidTest sources because it exists to score on-device transcription
 * quality in the E2E pipeline test; it is not shipped in the production APK.
 */
object WerCerEvaluator {

    data class Metrics(
        val referenceWords: Int,
        val hypothesisWords: Int,
        val wordEdits: Int,
        val wer: Float,
        val referenceChars: Int,
        val hypothesisChars: Int,
        val charEdits: Int,
        val cer: Float
    )

    fun evaluate(reference: String, hypothesis: String): Metrics {
        val refWords = reference.trim().split(whitespace).filter { it.isNotEmpty() }
        val hypWords = hypothesis.trim().split(whitespace).filter { it.isNotEmpty() }
        val wordEdits = levenshtein(refWords, hypWords)

        val refChars = reference.filter { !it.isWhitespace() }.toList()
        val hypChars = hypothesis.filter { !it.isWhitespace() }.toList()
        val charEdits = levenshtein(refChars, hypChars)

        return Metrics(
            referenceWords = refWords.size,
            hypothesisWords = hypWords.size,
            wordEdits = wordEdits,
            wer = if (refWords.isEmpty()) 0f else wordEdits.toFloat() / refWords.size,
            referenceChars = refChars.size,
            hypothesisChars = hypChars.size,
            charEdits = charEdits,
            cer = if (refChars.isEmpty()) 0f else charEdits.toFloat() / refChars.size
        )
    }

    private val whitespace = Regex("\\s+")

    private fun <T> levenshtein(a: List<T>, b: List<T>): Int {
        if (a.isEmpty()) return b.size
        if (b.isEmpty()) return a.size
        var previous = IntArray(b.size + 1) { it }
        var current = IntArray(b.size + 1)
        for (i in 1..a.size) {
            current[0] = i
            for (j in 1..b.size) {
                val substitution = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, substitution)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.size]
    }
}
