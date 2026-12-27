package com.ava.studio.evaluation

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

/** Sanity checks for the WER/CER evaluator used by the on-device E2E report. */
@RunWith(AndroidJUnit4::class)
class WerCerEvaluatorTest {

    @Test
    fun identicalTranscriptsScoreZero() {
        val m = WerCerEvaluator.evaluate("سلام دنیا", "سلام دنیا")
        assertEquals(0.0f, m.wer, 1e-6f)
        assertEquals(0.0f, m.cer, 1e-6f)
        assertEquals(2, m.referenceWords)
        assertEquals(0, m.wordEdits)
    }

    @Test
    fun oneSubstitutionInFourWordsIsQuarterWer() {
        val m = WerCerEvaluator.evaluate("یک دو سه چهار", "یک دو سه پنج")
        assertEquals(1, m.wordEdits)
        assertEquals(0.25f, m.wer, 1e-6f)
    }

    @Test
    fun emptyHypothesisScoresFullWer() {
        val m = WerCerEvaluator.evaluate("سلام دنیا خوبی", "")
        assertEquals(3, m.referenceWords)
        assertEquals(3, m.wordEdits)
        assertEquals(1.0f, m.wer, 1e-6f)
    }

    @Test
    fun insertionAndDeletionAreCounted() {
        val m = WerCerEvaluator.evaluate("من رفتم خانه", "من هم رفتم به خانه")
        // ref 3 words, hyp 4 words: alignment = 1 insertion + 1 insertion = 2 edits
        assertEquals(2, m.wordEdits)
        assertEquals(2f / 3f, m.wer, 1e-6f)
    }

    @Test
    fun characterEditsIgnoreWhitespace() {
        val m = WerCerEvaluator.evaluate("سلام", "سلاام")
        assertEquals(1, m.charEdits)
        assertEquals(0.25f, m.cer, 1e-6f)
    }

    @Test
    fun persianZwnjIsOneCharacter() {
        // می‌رویم contains ZWNJ; it must count as a single extra char edit vs میرویم.
        val m = WerCerEvaluator.evaluate("می‌رویم", "میرویم")
        assertEquals(1, m.charEdits)
        assertEquals(1f / 6f, m.cer, 1e-6f)
    }
}
