package com.nexcontrol.protocol.freerdp

/**
 * The desktop areas that changed since the last frame. Boxes stay separate unless merging them wastes little
 * area, so a window moving across the desktop uploads only its old and new place, not everything in between.
 * Not thread-safe: the renderer guards it.
 */
class DirtyRegion(private val maxBoxes: Int = DEFAULT_MAX_BOXES) {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val area: Long get() = width.toLong() * height

        fun union(other: Box) = Box(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
    }

    private val boxes = ArrayList<Box>()

    val isEmpty: Boolean get() = boxes.isEmpty()

    fun add(left: Int, top: Int, right: Int, bottom: Int) {
        if (right <= left || bottom <= top) return
        var box = Box(left, top, right, bottom)
        var merged = true
        while (merged) {
            merged = false
            val iterator = boxes.iterator()
            while (iterator.hasNext()) {
                val other = iterator.next()
                val union = box.union(other)
                // Overlapping or adjacent boxes merge when the union adds at most a quarter of extra area.
                if (union.area * MERGE_DENOMINATOR <= (box.area + other.area) * MERGE_NUMERATOR) {
                    box = union
                    iterator.remove()
                    merged = true
                }
            }
        }
        boxes += box
        if (boxes.size > maxBoxes) {
            val all = boxes.reduce(Box::union)
            boxes.clear()
            boxes += all
        }
    }

    fun add(box: Box) = add(box.left, box.top, box.right, box.bottom)

    /** Returns the boxes and empties the region. */
    fun take(): List<Box> = boxes.toList().also { boxes.clear() }

    private companion object {
        const val DEFAULT_MAX_BOXES = 8
        const val MERGE_NUMERATOR = 5L
        const val MERGE_DENOMINATOR = 4L
    }
}
