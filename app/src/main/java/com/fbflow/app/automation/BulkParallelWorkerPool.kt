package com.fbflow.app.automation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class ParallelBulkProgress(
  val isRunning: Boolean = false,
  val totalCount: Int = 0,
  val activeWorkers: Int = 0,
  val completedCount: Int = 0,
  val failedCount: Int = 0,
  val maxParallelWorkers: Int = DEFAULT_MAX_WORKERS,
) {
  companion object {
    const val DEFAULT_MAX_WORKERS = 3
    const val MAX_ALLOWED_WORKERS = 4
  }
}

/**
 * Coordinates parallel execution of Bulk queue items using a bounded [Semaphore]
 * (1..4 concurrent workers) to maximize throughput while staying safe on Android RAM
 * and iVAS SMS's 10 req/min account-wide rate limit.
 */
class BulkParallelWorkerPool(
  private val scope: CoroutineScope,
  maxWorkers: Int = ParallelBulkProgress.DEFAULT_MAX_WORKERS,
) {
  private val boundedWorkers = maxWorkers.coerceIn(1, ParallelBulkProgress.MAX_ALLOWED_WORKERS)
  private val _progress = MutableStateFlow(ParallelBulkProgress(maxParallelWorkers = boundedWorkers))
  val progress: StateFlow<ParallelBulkProgress> = _progress.asStateFlow()

  private var activeJob: Job? = null

  fun runBatch(
    itemIds: List<String>,
    workerTask: suspend (itemId: String, workerSlot: Int) -> Boolean,
    onBatchFinished: () -> Unit = {},
  ) {
    if (itemIds.isEmpty()) {
      onBatchFinished()
      return
    }
    activeJob?.cancel()
    val semaphore = Semaphore(boundedWorkers)
    _progress.value =
      ParallelBulkProgress(
        isRunning = true,
        totalCount = itemIds.size,
        activeWorkers = 0,
        completedCount = 0,
        failedCount = 0,
        maxParallelWorkers = boundedWorkers,
      )

    activeJob =
      scope.launch {
        try {
          coroutineScope {
            itemIds.mapIndexed { index, itemId ->
              async {
                semaphore.withPermit {
                  val slot = (index % boundedWorkers) + 1
                  _progress.update { it.copy(activeWorkers = it.activeWorkers + 1) }
                  val ok =
                    try {
                      workerTask(itemId, slot)
                    } catch (_: Exception) {
                      false
                    }
                  _progress.update {
                    it.copy(
                      activeWorkers = (it.activeWorkers - 1).coerceAtLeast(0),
                      completedCount = if (ok) it.completedCount + 1 else it.completedCount,
                      failedCount = if (!ok) it.failedCount + 1 else it.failedCount,
                    )
                  }
                }
              }
            }.awaitAll()
          }
        } finally {
          _progress.update { it.copy(isRunning = false, activeWorkers = 0) }
          onBatchFinished()
        }
      }
  }

  fun cancel() {
    activeJob?.cancel()
    activeJob = null
    _progress.update { it.copy(isRunning = false, activeWorkers = 0) }
  }
}
