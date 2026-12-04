package com.example.data

import android.util.Log
import com.google.firebase.firestore.QuerySnapshot
import java.time.LocalDate
import java.time.ZoneOffset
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

    private fun currentUtcDay(): String = LocalDate.now(ZoneOffset.UTC).toString()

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

    fun recordSnapshot(collection: String, snapshot: QuerySnapshot) {
        resetIfNewDay()
        // Initial snapshots are ADDED; subsequent snapshots count only changed/added docs.
        val reads = snapshot.documentChanges.count { it.type.name != "REMOVED" }.toLong()
        if (reads <= 0L) return
        val collectionTotal = counters.getOrPut(collection) { AtomicLong(0L) }.addAndGet(reads)
        val overall = total.addAndGet(reads)
        if (overall == reads || overall % 100L < reads) {
            Log.i(TAG, "Estimated Firestore listener reads: day=$dayKey total=$overall collection=$collection collectionTotal=$collectionTotal")
        }
    }

    fun snapshot(): Map<String, Long> {
        resetIfNewDay()
        return counters.mapValues { it.value.get() } + ("__total__" to total.get())
    }
}
