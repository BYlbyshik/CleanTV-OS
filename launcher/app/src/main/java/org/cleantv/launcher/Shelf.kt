package org.cleantv.launcher

/** Package IDs only. Hidden entries retain their preferred order. */
data class Shelf(
    val order: List<String>,
    val favourites: List<String>,
    val hidden: Set<String>
) {
    companion object {
        fun read(
            packages: List<String>,
            savedOrder: List<String>,
            savedFavourites: List<String>?,
            hidden: Set<String>,
            columns: Int
        ): Shelf {
            val installed = packages.toSet()
            val ordered = (savedOrder + packages).distinct().filter { it in installed }
            val fav = savedFavourites ?: ordered.filterNot { it in hidden }.take(columns)
            return Shelf(ordered, fav.distinct().filter { it in installed }, hidden.intersect(installed))
        }
    }

    fun visible(starred: Boolean) = (if (starred) favourites else order).filterNot { it in hidden }

    fun toggle(id: String): Shelf {
        if (id !in order) return this
        return copy(favourites = if (id in favourites) favourites - id else favourites + id)
    }

    fun move(starred: Boolean, id: String, delta: Int): Shelf {
        val visible = visible(starred)
        val current = visible.indexOf(id)
        val target = current + delta
        if (current < 0 || target !in visible.indices) return this
        val list = (if (starred) favourites else order).toMutableList()
        val destination = list.indexOf(visible[target])
        list.remove(id)
        list.add(destination, id)
        return if (starred) copy(favourites = list) else copy(order = list)
    }
}

/** Maps an image into the decoder's power-of-two sample sizes. */
fun sampleSize(width: Int, height: Int): Int {
    require(width > 0 && height > 0)
    var sample = 1
    while (width / sample > 2048 || height / sample > 2048 ||
        width.toLong() * height / sample / sample > 1_500_000L
    ) {
        sample *= 2
    }
    return sample
}
