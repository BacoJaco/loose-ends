package app.owed

import kotlin.math.abs

/** The movable line: chats that have waited longer than its limit sit above it. All positions are in dp. */
object Line {
    const val TOP_ROW = 132f
    const val ROW = 88f
    const val GAP = 64f
    const val OPEN_GAP = 124f
    private const val STEP = 18f

    data class Stop(val minutes: Int, val label: String)

    val stops = listOf(
        Stop(5760, "4 days"), Stop(2880, "2 days"), Stop(1440, "24 hours"), Stop(960, "16 hours"), Stop(720, "12 hours"),
        Stop(480, "8 hours"), Stop(240, "4 hours"), Stop(90, "90 min"), Stop(45, "45 min"), Stop(15, "15 min"),
    )
    const val DEFAULT = 4

    fun isOverdue(since: Long, now: Long, stop: Int) = now - since >= stops[stop].minutes * 60_000L

    /** Where the line rests with [above] chats over it. */
    fun restAt(above: Int) = if (above <= 0) 0f else TOP_ROW + (above - 1) * ROW

    /**
     * A pull position for every stop. Several stops often rest in the same place, because no chat falls between them,
     * so those are fanned out to keep each one reachable by dragging.
     */
    fun pulls(waitingSince: List<Long>, now: Long): List<Float> {
        val rests = stops.indices.map { s -> restAt(waitingSince.count { isOverdue(it, now, s) }) }
        val pulls = rests.mapIndexed { i, rest ->
            val tied = rests.indices.filter { rests[it] == rest }
            rest + (tied.indexOf(i) - (tied.size - 1) / 2f) * STEP
        }.toMutableList()
        for (i in 1 until pulls.size) pulls[i] = maxOf(pulls[i], pulls[i - 1] + STEP)
        return pulls
    }

    fun nearest(pulls: List<Float>, at: Float) = pulls.indices.minBy { abs(pulls[it] - at) }
}
