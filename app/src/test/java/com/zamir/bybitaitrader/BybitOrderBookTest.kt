package com.zamir.bybitaitrader

import org.junit.Assert.*
import org.junit.Test

class BybitOrderBookTest {
    private fun book(): BybitOrderBook {
        val b = BybitOrderBook(5)
        assertEquals(
            BookUpdateResult.APPLIED,
            b.applySnapshot(
                listOf(BookLevel(100.0, 2.0), BookLevel(99.0, 3.0)),
                listOf(BookLevel(101.0, 4.0), BookLevel(102.0, 1.0)),
                10L, 100L, 1_000L
            )
        )
        return b
    }

    @Test fun snapshotComputesSpreadImbalanceAndMicroprice() {
        val m = book().metrics(depth = 2, nowMs = 1_100L)!!
        assertEquals(100.0, m.bestBid, 0.0)
        assertEquals(101.0, m.bestAsk, 0.0)
        assertEquals((1.0 / 100.5) * 100.0, m.spreadPct, 1e-9)
        assertEquals((5.0 - 5.0) / 10.0, m.imbalance, 1e-9)
        assertEquals(100.5, m.microprice, 1e-9)
    }

    @Test fun deltaUpdatesLevelsAndZeroSizeDeletes() {
        val b = book()
        assertEquals(
            BookUpdateResult.APPLIED,
            b.applyDelta(
                listOf(BookLevel(100.0, 0.0), BookLevel(99.5, 6.0)),
                listOf(BookLevel(101.0, 2.0)),
                11L, 101L, 1_200L
            )
        )
        val m = b.metrics(depth = 2, nowMs = 1_300L)!!
        assertEquals(99.5, m.bestBid, 0.0)
        assertEquals(101.0, m.bestAsk, 0.0)
        assertEquals(9.0, m.bidDepth, 0.0)
        assertEquals(3.0, m.askDepth, 0.0)
    }

    @Test fun deltaBeforeSnapshotRequiresSnapshot() {
        assertEquals(
            BookUpdateResult.NEEDS_SNAPSHOT,
            BybitOrderBook().applyDelta(emptyList(), emptyList(), 1L, 1L, 1_000L)
        )
    }

    @Test fun oldAndDuplicateUpdatesAreIgnored() {
        val b = book()
        assertEquals(BookUpdateResult.IGNORED_OLD,
            b.applyDelta(listOf(BookLevel(100.0, 9.0)), emptyList(), 10L, 101L, 1_100L))
        assertEquals(2.0, b.metrics(depth = 1, nowMs = 1_200L)!!.bidDepth, 0.0)
    }

    @Test fun crossedBookIsRejectedAtomically() {
        val b = book()
        assertEquals(BookUpdateResult.INVALID,
            b.applyDelta(listOf(BookLevel(102.0, 1.0)), emptyList(), 11L, 101L, 1_100L))
        assertEquals(100.0, b.metrics(nowMs = 1_200L)!!.bestBid, 0.0)
    }

    @Test fun staleOrFutureBookCannotProduceMetrics() {
        val b = book()
        assertNull(b.metrics(nowMs = 7_000L))
        assertFalse(b.isFresh(nowMs = 999L))
    }

    @Test fun invalidSnapshotDoesNotInitializeBook() {
        val b = BybitOrderBook()
        assertEquals(BookUpdateResult.INVALID,
            b.applySnapshot(listOf(BookLevel(100.0, -1.0)), listOf(BookLevel(101.0, 1.0)), 1L, 1L, 1_000L))
        assertNull(b.metrics(nowMs = 1_100L))
    }

    @Test fun olderSnapshotCannotOverwriteNewerWebSocketBook() {
        val b = book()
        assertEquals(BookUpdateResult.APPLIED, b.applyDelta(listOf(BookLevel(100.0, 5.0)), emptyList(), 12L, 105L, 1_200L))
        assertEquals(BookUpdateResult.IGNORED_OLD, b.applySnapshot(
            listOf(BookLevel(100.0, 1.0)), listOf(BookLevel(101.0, 1.0)), 11L, 104L, 1_300L))
        assertEquals(5.0, b.metrics(depth = 1, nowMs = 1_400L)!!.bidDepth, 0.0)
    }
    @Test fun depthIsBoundedToConfiguredMaximum() {
        val b = BybitOrderBook(2)
        assertEquals(BookUpdateResult.APPLIED,
            b.applySnapshot(
                listOf(BookLevel(100.0, 1.0), BookLevel(99.0, 1.0), BookLevel(98.0, 1.0)),
                listOf(BookLevel(101.0, 1.0), BookLevel(102.0, 1.0), BookLevel(103.0, 1.0)),
                1L, 1L, 1_000L
            ))
        val m = b.metrics(depth = 2, nowMs = 1_100L)!!
        assertEquals(2.0, m.bidDepth, 0.0)
        assertEquals(2.0, m.askDepth, 0.0)
    }
}
