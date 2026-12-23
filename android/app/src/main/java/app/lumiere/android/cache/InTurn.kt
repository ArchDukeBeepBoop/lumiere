package app.lumiere.android.cache

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Work done one piece at a time, in the order asked for, whichever thread each lands on. */
internal class InTurn(private val scope: CoroutineScope) {
    private val turn = Mutex()

    /** In line before this returns, so what is asked for next waits for it. */
    fun take(work: suspend CoroutineScope.() -> Unit): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) { turn.withLock { withContext(Dispatchers.IO, work) } }
}
