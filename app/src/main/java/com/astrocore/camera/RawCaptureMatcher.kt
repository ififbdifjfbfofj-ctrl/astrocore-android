package com.astrocore.camera

/** A timestamp-matched pair of an acquired RAW image and its capture result. */
data class RawFrameMatch<I, R>(
    val timestamp: Long,
    val image: I,
    val result: R
)

/**
 * Hardware-independent pairing for asynchronous Camera2 callbacks.
 *
 * Images and results may arrive in either order. The matcher never fabricates a pair:
 * [takeMatch] returns a value only when both sides have the same sensor timestamp.
 * Callers own the image objects and must close images returned by [clear] or displaced
 * by a duplicate [putImage].
 */
class RawCaptureMatcher<I, R> {
    private val images = mutableMapOf<Long, I>()
    private val results = mutableMapOf<Long, R>()

    /** Returns the previous image when a duplicate timestamp replaces it. */
    fun putImage(timestamp: Long, image: I): I? = images.put(timestamp, image)

    fun putResult(timestamp: Long, result: R) {
        results[timestamp] = result
    }

    fun takeMatch(): RawFrameMatch<I, R>? {
        val timestamp = images.keys.firstOrNull { results.containsKey(it) } ?: return null
        val image = images.remove(timestamp) ?: return null
        val result = results.remove(timestamp) ?: return null
        return RawFrameMatch(timestamp, image, result)
    }

    /** Returns all pending images and clears both sides for resource-owning callers. */
    fun clear(): List<I> {
        val pendingImages = images.values.toList()
        images.clear()
        results.clear()
        return pendingImages
    }

    val pendingImageCount: Int
        get() = images.size

    val pendingResultCount: Int
        get() = results.size
}
