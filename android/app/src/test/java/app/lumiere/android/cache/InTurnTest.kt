package app.lumiere.android.cache

import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class InTurnTest {
    /** regression: signing out cleared the library's copy while the sync was still writing to it. */
    @Test fun `regression - the copy is cleared after the sync has let go of it, never during`() = runBlocking {
        val did = Collections.synchronizedList(mutableListOf<String>())
        val line = InTurn(CoroutineScope(Dispatchers.Default))
        val sync = line.take { try { delay(60_000) } finally { withContext(NonCancellable) { delay(50) }; did += "sync ended" } }
        delay(20)
        sync.cancel()
        withTimeout(5_000) { line.take { did += "cleared" }.join() }
        assertEquals(listOf("sync ended", "cleared"), did.toList())
    }
}
