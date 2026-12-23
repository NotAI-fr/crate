package app.crate.player.playback

import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LineUpTest {
    /** Takes a moment to start and to go on, and lands in the wrong place, as real players do. */
    private class Slow(private val scope: TestScope, private val startsIn: Long, private val goesOnIn: Long, private val offBy: Long) : Follower {
        private var from = 0L
        private var since = 0L
        private var playing = false
        var starts = 0

        private val position get() = if (playing) from + (scope.currentTime - since).coerceAtLeast(0) else from
        val realLead get() = position - scope.currentTime

        override suspend fun lead() = realLead

        override fun pause() {
            from = position
            playing = false
        }

        override fun play() {
            since = scope.currentTime + goesOnIn
            playing = true
        }

        override fun startAhead(ms: Long) {
            starts++
            from = scope.currentTime + ms + offBy
            since = scope.currentTime + startsIn
            playing = true
        }
    }

    @Test
    fun aSlowPlayerEndsUpAtTheSamePoint() = runTest {
        val random = Random(1)
        repeat(200) {
            val slow = Slow(this, startsIn = random.nextLong(600), goesOnIn = random.nextLong(120), offBy = random.nextLong(-1500, 1500))
            val start = currentTime
            lineUp(slow)
            assertTrue("${slow.realLead}", abs(slow.realLead) <= 15)
            assertTrue("${currentTime - start} ms", currentTime - start < 9000)
        }
    }
}
