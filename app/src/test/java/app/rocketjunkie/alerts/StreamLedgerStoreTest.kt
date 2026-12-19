package app.rocketjunkie.alerts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Seam: what the phone remembers of the Streams it has told of, across a restart of the app. */
@RunWith(RobolectricTestRunner::class)
class StreamLedgerStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun whatWasToldIsKeptForANewLedgerOverTheSameStorage() {
        SharedPreferencesStreamLedger(context).save("7", setOf("a", "b"), setOf("b"))

        val again = SharedPreferencesStreamLedger(context)

        assertEquals(setOf("a", "b"), again.told("7"))
        assertEquals(setOf("b"), again.open("7"))
        assertEquals(emptySet<String>(), again.told("8"))
    }

    @Test
    fun onlyTheMostRecentlyChangedLaunchesAreKept() {
        val ledger = SharedPreferencesStreamLedger(context, keep = 2)

        ledger.save("1", setOf("a"), emptySet())
        ledger.save("2", setOf("b"), emptySet())
        ledger.save("3", setOf("c"), emptySet())

        assertEquals(emptySet<String>(), ledger.told("1"))
        assertEquals(setOf("b"), ledger.told("2"))
        assertEquals(setOf("c"), ledger.told("3"))
    }
}
