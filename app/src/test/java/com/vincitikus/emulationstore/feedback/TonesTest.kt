package com.vincitikus.emulationstore.feedback

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TonesTest {
    /** The step from the loop's last sample back to its first is no bigger than the steps inside it, so repeating it cannot click. */
    @Test fun `music loop joins its end to its start without a jump`() {
        val pcm = Tones.ambientLoop()
        val biggestInside = (1 until pcm.size).maxOf { abs(pcm[it] - pcm[it - 1]) }
        val atTheJoin = abs(pcm.first() - pcm.last())
        assertTrue("join $atTheJoin, inside $biggestInside", atTheJoin <= biggestInside)
        // And it is not silent around the join, which would be heard as a pause.
        val loudest = pcm.maxOf { abs(it.toInt()) }
        val nearJoin = (pcm.takeLast(Tones.SampleRate) + pcm.take(Tones.SampleRate)).maxOf { abs(it.toInt()) }
        assertTrue("near join $nearJoin, loudest $loudest", nearJoin > loudest / 4)
    }
}
