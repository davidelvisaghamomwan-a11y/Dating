package com.example.video

/**
 * Keeps only the visible Reel and the next Reel backed by an ExoPlayer.
 * Previous and further-ahead clips are served by the shared disk prefetch cache
 * and receive a player only when they become the active/next page.
 */
internal object ReelPlaybackPolicy {
    fun shouldCreatePlayer(pageIndex: Int, currentPage: Int): Boolean {
        return pageIndex == currentPage || pageIndex == currentPage + 1
    }
}
