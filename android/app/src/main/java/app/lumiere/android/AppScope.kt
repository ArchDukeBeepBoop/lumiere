package app.lumiere.android

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** For work that has to outlive the window that began it: where a film was left is sent as the Quest's theater closes with it. */
internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
