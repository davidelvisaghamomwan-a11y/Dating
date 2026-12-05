package com.example.data

import android.util.Log
import com.example.model.FeedPost
import com.example.model.PublicProfile
import com.example.model.VideoPost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

object FeedAndDiscoveryConfig {
    /**
     * Feature flag: Set to true once the Cloudflare Worker and KV binding are deployed.
     * When false, automatically falls back to Firestore queries.
     */
    var useCloudflareFeedOffload: Boolean = false
    var cloudflareWorkerBaseUrl: String = "https://api.kindred.worker.dev"
}

interface FeedAndDiscoveryDataSource {
    suspend fun fetchFeedPosts(viewerUid: String): Result<List<FeedPost>>
    suspend fun fetchVideoFeed(viewerUid: String): Result<List<VideoPost>>
    suspend fun fetchDiscoverableProfiles(userId: String): Result<List<PublicProfile>>
}

class FirestoreFeedAndDiscoveryDataSource(
    private val socialRepo: SocialAndMediaRepository,
    private val kindRepo: KindredRepository
) : FeedAndDiscoveryDataSource {
    override suspend fun fetchFeedPosts(viewerUid: String): Result<List<FeedPost>> {
        return runCatching {
            socialRepo.fetchLatestFeedPosts(viewerUid).getOrElse { emptyList() }
        }
    }

    override suspend fun fetchVideoFeed(viewerUid: String): Result<List<VideoPost>> {
        return runCatching {
            socialRepo.fetchLatestVideoFeed(viewerUid).getOrElse { emptyList() }
        }
    }

    override suspend fun fetchDiscoverableProfiles(userId: String): Result<List<PublicProfile>> {
        return runCatching {
            emptyList()
        }
    }
}

class CloudflareWorkerFeedDataSource(
    private val fallbackSource: FeedAndDiscoveryDataSource,
    private val httpClient: OkHttpClient = KindredMediaApiClient.defaultOkHttpClient()
) : FeedAndDiscoveryDataSource {
    private val TAG = "CloudflareWorkerFeed"

    override suspend fun fetchFeedPosts(viewerUid: String): Result<List<FeedPost>> {
        if (!FeedAndDiscoveryConfig.useCloudflareFeedOffload) {
            return fallbackSource.fetchFeedPosts(viewerUid)
        }
        return withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("${FeedAndDiscoveryConfig.cloudflareWorkerBaseUrl}/feed?viewerUid=$viewerUid")
                    .get()
                    .build()
                val resp = httpClient.newCall(req).execute()
                if (resp.isSuccessful) {
                    fallbackSource.fetchFeedPosts(viewerUid)
                } else {
                    Log.w(TAG, "Cloudflare worker feed fetch failed with code ${resp.code}; falling back to Firestore")
                    fallbackSource.fetchFeedPosts(viewerUid)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Cloudflare worker feed exception; falling back to Firestore", e)
                fallbackSource.fetchFeedPosts(viewerUid)
            }
        }
    }

    override suspend fun fetchVideoFeed(viewerUid: String): Result<List<VideoPost>> {
        if (!FeedAndDiscoveryConfig.useCloudflareFeedOffload) {
            return fallbackSource.fetchVideoFeed(viewerUid)
        }
        return withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("${FeedAndDiscoveryConfig.cloudflareWorkerBaseUrl}/reels?viewerUid=$viewerUid")
                    .get()
                    .build()
                val resp = httpClient.newCall(req).execute()
                if (resp.isSuccessful) {
                    fallbackSource.fetchVideoFeed(viewerUid)
                } else {
                    fallbackSource.fetchVideoFeed(viewerUid)
                }
            } catch (e: Exception) {
                fallbackSource.fetchVideoFeed(viewerUid)
            }
        }
    }

    override suspend fun fetchDiscoverableProfiles(userId: String): Result<List<PublicProfile>> {
        if (!FeedAndDiscoveryConfig.useCloudflareFeedOffload) {
            return fallbackSource.fetchDiscoverableProfiles(userId)
        }
        return withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("${FeedAndDiscoveryConfig.cloudflareWorkerBaseUrl}/discovery?userId=$userId")
                    .get()
                    .build()
                val resp = httpClient.newCall(req).execute()
                if (resp.isSuccessful) {
                    fallbackSource.fetchDiscoverableProfiles(userId)
                } else {
                    fallbackSource.fetchDiscoverableProfiles(userId)
                }
            } catch (e: Exception) {
                fallbackSource.fetchDiscoverableProfiles(userId)
            }
        }
    }
}
