package com.example.data

import android.util.Log
import com.google.firebase.firestore.QuerySnapshot
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight, in-process estimate of Firestore document reads observed by Kindred listeners.
 *
 * This is a diagnostic signal, not a billing meter: it does not see SDK-internal retries,
 * cache/server source selection for every operation, or reads issued outside instrumented flows.
 */
object FirestoreReadMonitor {
    private const val TAG = "KindredFirestoreReads"
    private val counters = ConcurrentHashMap<String, AtomicLong>()
    private val total = AtomicLong(0L)
    @Volatile private var dayKey: String = currentUtcDay()

    private fun currentUtcDay(): String = (System.currentTimeMillis() / 86_400_000L).toString()

    @Synchronized
    private fun resetIfNewDay() {
        val today = currentUtcDay()
        if (today != dayKey) {
            counters.clear()
            total.set(0L)
            dayKey = today
            Log.i(TAG, "Daily estimated read counters reset for $today UTC")
        }
    }

    /** Records a one-shot query result using the returned document count. */
    fun recordQuerySnapshot(collection: String, snapshot: QuerySnapshot) {
        recordReads(collection, snapshot.documents.size.toLong(), "one-shot")
    }

    /** Records a one-shot document fetch (including a missing document response). */
    fun recordDocumentRead(documentPath: String) {
        recordReads(documentPath.substringBeforeLast("/", documentPath), 1L, "document")
    }

    fun recordSnapshot(collection: String, snapshot: QuerySnapshot) {
        // Listener snapshots count initial documents and subsequently added/modified documents.
        val reads = snapshot.documentChanges.count { it.type.name != "REMOVED" }.toLong()
        recordReads(collection, reads, "listener")
    }

    private fun recordReads(collection: String, reads: Long, source: String) {
        resetIfNewDay()
        if (reads <= 0L) return
        val collectionTotal = counters.getOrPut(collection) { AtomicLong(0L) }.addAndGet(reads)
        val overall = total.addAndGet(reads)
        if (overall == reads || overall % 100L < reads) {
            Log.i(TAG, "Estimated Firestore $source reads: day=$dayKey total=$overall collection=$collection collectionTotal=$collectionTotal")
        }
    }

    fun snapshot(): Map<String, Long> {
        resetIfNewDay()
        return counters.mapValues { it.value.get() } + ("__total__" to total.get())
    }
}
