package com.example.service

import android.content.Context
import com.example.R
import com.example.data.OperationType
import com.example.data.handleFirestoreError
import com.example.data.toObjectsSafe
import com.example.model.DiscoveryCandidate
import com.example.model.PublicProfile
import com.example.util.GeoHashUtils
import com.example.util.LocationAndGeoHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Transaction
import com.google.firebase.firestore.WriteBatch
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.math.roundToInt

data class GeoHashSpatialSnapshot(
    val centerGeoHash: String,
    val queryPrecision: Int,
    val queriedCells: List<String>,
    val profiles: List<PublicProfile>
)

data class GeoProximitySearchResult(
    val centerGeoHash: String,
    val queriedCells: List<String>,
    val candidates: List<DiscoveryCandidate>
)

/**
 * Firestore-backed spatial proximity matching service using GeoHash cell partitioning
 * (/geoCells/{cellId}/profiles/{userId}) and Haversine refinement.
 */
class GeoHashMatchingService(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        runCatching {
            val dbId = context.applicationContext.getString(R.string.firestore_database_id).trim()
            if (dbId.isNotBlank() && dbId != "(default)") {
                FirebaseFirestore.getInstance(dbId)
            } else {
                FirebaseFirestore.getInstance()
            }
        }.getOrElse { FirebaseFirestore.getInstance() }
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before querying GeoHash cells.")
    }

    /**
     * Opens real-time Firestore snapshot listeners across the 9 GeoHash cells (center + 8 neighbors)
     * covering [latitude], [longitude] at the precision selected for [maxDistanceKm].
     */
    fun observeSpatialNeighborhood(
        userId: String,
        latitude: Double,
        longitude: Double,
        maxDistanceKm: Double
    ): Flow<GeoHashSpatialSnapshot> {
        val centerGeoHash = GeoHashUtils.encode(latitude, longitude, precision = 7)
        val precision = GeoHashUtils.precisionForRadiusKm(maxDistanceKm)
        val centerCell = centerGeoHash.take(precision)
        val cells = GeoHashUtils.neighborhood(centerCell)

        if (cells.isEmpty()) {
            return flowOf(
                GeoHashSpatialSnapshot(
                    centerGeoHash = centerGeoHash,
                    queryPrecision = precision,
                    queriedCells = emptyList(),
                    profiles = emptyList()
                )
            )
        }

        val cellFlows = cells.map { cellId ->
            val path = "geoCells/$cellId/profiles"
            flow {
                emitAll(
                    db.collection("geoCells")
                        .document(cellId)
                        .collection("profiles")
                        .whereEqualTo("discoverable", true)
                        .snapshots()
                        .map { snap ->
                            com.example.data.FirestoreReadMonitor.recordSnapshot("geoCells", snap)
                            snap.toObjectsSafe<PublicProfile>()
                        }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val exceptionToLog = firestoreError ?: (error as? Exception)
                            if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                                handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                            }
                            throw error
                        }
                )
            }
        }

        return combine(cellFlows) { cellLists ->
            val deduplicated = LinkedHashMap<String, PublicProfile>()
            for (list in cellLists) {
                for (profile in list) {
                    if (profile.userId.isNotBlank()) {
                        deduplicated[profile.userId] = profile
                    }
                }
            }
            GeoHashSpatialSnapshot(
                centerGeoHash = centerGeoHash,
                queryPrecision = precision,
                queriedCells = cells,
                profiles = deduplicated.values.toList()
            )
        }
    }

    /**
     * One-shot GeoHash proximity search against Firestore /geoCells/{cellId}/profiles.
     */
    suspend fun findNearbyMatches(
        latitude: Double,
        longitude: Double,
        maxDistanceKm: Double,
        minAge: Int,
        maxAge: Int,
        interestedIn: String,
        myInterests: List<String>,
        excludedUserIds: Set<String>,
        blockedUserIds: Set<String> = emptySet()
    ): Result<GeoProximitySearchResult> {
        val centerGeoHash = GeoHashUtils.encode(latitude, longitude, precision = 7)
        val precision = GeoHashUtils.precisionForRadiusKm(maxDistanceKm)
        val cells = GeoHashUtils.neighborhood(centerGeoHash.take(precision))
        var activePath = "geoCells"

        return try {
            val uid = requireUserId()
            val snapshots = coroutineScope {
                cells.map { cellId ->
                    async {
                        val path = "geoCells/$cellId/profiles"
                        activePath = path
                        val snapshot = db.collection("geoCells")
                            .document(cellId)
                            .collection("profiles")
                            .whereEqualTo("discoverable", true)
                            .get()
                            .await()
                        com.example.data.FirestoreReadMonitor.recordQuerySnapshot(path, snapshot)
                        snapshot.toObjectsSafe<PublicProfile>()
                    }
                }.awaitAll()
            }

            val deduplicated = LinkedHashMap<String, PublicProfile>()
            snapshots.flatten().forEach { profile ->
                if (profile.userId.isNotBlank()) {
                    deduplicated[profile.userId] = profile
                }
            }

            val candidates = rankAndFilterCandidates(
                rawProfiles = deduplicated.values.toList(),
                currentUserId = uid,
                myLat = latitude,
                myLng = longitude,
                myGeoHash = centerGeoHash,
                maxDistanceKm = maxDistanceKm,
                minAge = minAge,
                maxAge = maxAge,
                interestedIn = interestedIn,
                myInterests = myInterests,
                excludedUserIds = excludedUserIds,
                blockedUserIds = blockedUserIds
            )

            Result.success(
                GeoProximitySearchResult(
                    centerGeoHash = centerGeoHash,
                    queriedCells = cells,
                    candidates = candidates
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, activePath)
            Result.failure(e)
        }
    }

    /**
     * Appends atomic GeoCell index writes/deletes onto [batch] for both precision-3 and precision-4
     * GeoHash buckets so wide and local proximity queries remain up to date.
     */
    fun stageGeoCellIndexMutations(
        batch: WriteBatch,
        userId: String,
        geohash: String,
        discoverable: Boolean,
        previousGeoHash3: String?,
        previousGeoHash4: String?,
        baseProfileFields: Map<String, Any>,
        createMissingCells: Boolean = true
    ) {
        val cell3 = geohash.take(3)
        val cell4 = geohash.take(4)

        if (!previousGeoHash3.isNullOrBlank() && (previousGeoHash3 != cell3 || !discoverable)) {
            batch.delete(db.collection("geoCells").document(previousGeoHash3).collection("profiles").document(userId))
        }
        if (!previousGeoHash4.isNullOrBlank() && (previousGeoHash4 != cell4 || !discoverable)) {
            batch.delete(db.collection("geoCells").document(previousGeoHash4).collection("profiles").document(userId))
        }

        if (discoverable && cell3.length == 3 && cell4.length == 4) {
            if (createMissingCells) {
                val payload3 = baseProfileFields.toMutableMap().apply {
                    put("geohash", geohash)
                    put("cellPrecision", 3L)
                }
                val payload4 = baseProfileFields.toMutableMap().apply {
                    put("geohash", geohash)
                    put("cellPrecision", 4L)
                }
                batch.set(db.collection("geoCells").document(cell3).collection("profiles").document(userId), payload3)
                batch.set(db.collection("geoCells").document(cell4).collection("profiles").document(userId), payload4)
            }
        }
    }

    fun stageGeoCellIndexMutations(
        transaction: Transaction,
        userId: String,
        geohash: String,
        discoverable: Boolean,
        previousGeoHash3: String?,
        previousGeoHash4: String?,
        baseProfileFields: Map<String, Any>,
        createMissingCells: Boolean = true
    ) {
        val cell3 = geohash.take(3)
        val cell4 = geohash.take(4)

        if (!previousGeoHash3.isNullOrBlank() && (previousGeoHash3 != cell3 || !discoverable)) {
            transaction.delete(db.collection("geoCells").document(previousGeoHash3).collection("profiles").document(userId))
        }
        if (!previousGeoHash4.isNullOrBlank() && (previousGeoHash4 != cell4 || !discoverable)) {
            transaction.delete(db.collection("geoCells").document(previousGeoHash4).collection("profiles").document(userId))
        }

        if (discoverable && cell3.length == 3 && cell4.length == 4 && createMissingCells) {
            val payload3 = baseProfileFields.toMutableMap().apply {
                put("geohash", geohash)
                put("cellPrecision", 3L)
            }
            val payload4 = baseProfileFields.toMutableMap().apply {
                put("geohash", geohash)
                put("cellPrecision", 4L)
            }
            transaction.set(db.collection("geoCells").document(cell3).collection("profiles").document(userId), payload3)
            transaction.set(db.collection("geoCells").document(cell4).collection("profiles").document(userId), payload4)
        }
    }

    fun rankAndFilterCandidates(
        rawProfiles: List<PublicProfile>,
        currentUserId: String,
        myLat: Double?,
        myLng: Double?,
        myGeoHash: String,
        maxDistanceKm: Double,
        minAge: Int,
        maxAge: Int,
        interestedIn: String,
        myInterests: List<String>,
        excludedUserIds: Set<String>,
        blockedUserIds: Set<String> = emptySet()
    ): List<DiscoveryCandidate> = Companion.rankAndFilterCandidates(
        rawProfiles = rawProfiles,
        currentUserId = currentUserId,
        myLat = myLat,
        myLng = myLng,
        myGeoHash = myGeoHash,
        maxDistanceKm = maxDistanceKm,
        minAge = minAge,
        maxAge = maxAge,
        interestedIn = interestedIn,
        myInterests = myInterests,
        excludedUserIds = excludedUserIds,
        blockedUserIds = blockedUserIds
    )

    companion object {
        fun rankAndFilterCandidates(
            rawProfiles: List<PublicProfile>,
            currentUserId: String,
            myLat: Double?,
            myLng: Double?,
            myGeoHash: String,
            maxDistanceKm: Double,
            minAge: Int,
            maxAge: Int,
            interestedIn: String,
            myInterests: List<String>,
            excludedUserIds: Set<String>,
            blockedUserIds: Set<String> = emptySet()
        ): List<DiscoveryCandidate> = MatchingLogicService.filterAndRankCandidates(
            rawProfiles = rawProfiles,
            criteria = com.example.model.MatchingCriteria(
                currentUserId = currentUserId,
                latitude = myLat,
                longitude = myLng,
                geoHash = myGeoHash,
                maxDistanceKm = maxDistanceKm,
                minAge = minAge,
                maxAge = maxAge,
                interestedIn = interestedIn,
                myInterests = myInterests,
                excludedUserIds = excludedUserIds,
                blockedUserIds = blockedUserIds
            )
        )
    }
}
