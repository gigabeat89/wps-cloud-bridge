package th.gigabeat.wpscloudbridge.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import th.gigabeat.wpscloudbridge.domain.model.IncomingShareBatch

/** One slot for all mutations. A staged share stays at the head until success or explicit dismissal. */
internal class TransferSlot(private val scope: CoroutineScope) {
    private val shares = ArrayDeque<IncomingShareBatch>()
    private val head = MutableStateFlow<IncomingShareBatch?>(null)
    val incomingShare = head.asStateFlow()
    private var job: Job? = null
    private var uploading: String? = null

    @Synchronized
    fun enqueue(batch: IncomingShareBatch) {
        shares.addLast(batch)
        head.value = shares.first()
    }

    @Synchronized
    fun dismiss(sessionId: String): IncomingShareBatch? {
        if (uploading == sessionId || head.value?.sessionId != sessionId) return null
        return pop()
    }

    private fun pop(): IncomingShareBatch {
        val removed = shares.removeFirst()
        head.value = shares.firstOrNull()
        return removed
    }

    @Synchronized
    fun completeUpload(sessionId: String) {
        check(uploading == sessionId && head.value?.sessionId == sessionId)
        pop()
    }

    @Synchronized
    fun start(batch: IncomingShareBatch? = null, block: suspend CoroutineScope.() -> Unit): Boolean {
        if (job?.isCompleted == false || (batch != null && head.value !== batch)) return false
        val next = scope.launch(start = CoroutineStart.LAZY, block = block)
        job = next
        uploading = batch?.sessionId
        next.invokeOnCompletion {
            synchronized(this) {
                if (job === next) {
                    job = null
                    uploading = null
                }
            }
        }
        return next.start()
    }

    @Synchronized
    fun cancel() {
        job?.cancel()
    }
}
