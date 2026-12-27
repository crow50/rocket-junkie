package app.rocketjunkie.weather

/**
 * Whether a place is in the US (#169): the 50 states, DC and the territories the National Weather Service forecasts
 * for (Puerto Rico, the US Virgin Islands, Guam, the Northern Mariana Islands and American Samoa). Only a place
 * here is sent to the Service; any other goes to MET Norway alone, so nothing about a place in Canada, Mexico or
 * the Caribbean reaches the Service, as the setting's text and the privacy policy say.
 *
 * It is an outline, not a survey ([US_OUTLINE], made by scripts/us_outline.py): the land widened by about 8 km so
 * a harbour or a beach just off the coast is in, less every other country, simplified to 0.02 degrees. **Tolerance:**
 * a place within about 3 km of a land border (the outline moves it by up to 2 km, and the line it was cut from is
 * itself only good to about a kilometre) can be on either side. That is deliberate: it is far finer than the 11 km
 * the place is rounded to before it is sent, and it is decided on the phone from the place itself, so which side
 * a border town falls on is never sent anywhere.
 */
object UsArea {
    private class Ring(val points: DoubleArray) {
        val south: Double
        val north: Double
        val west: Double
        val east: Double

        init {
            var s = Double.MAX_VALUE
            var n = -Double.MAX_VALUE
            var w = Double.MAX_VALUE
            var e = -Double.MAX_VALUE
            for (i in points.indices step 2) {
                s = minOf(s, points[i])
                n = maxOf(n, points[i])
                w = minOf(w, points[i + 1])
                e = maxOf(e, points[i + 1])
            }
            south = s
            north = n
            west = w
            east = e
        }

        /** Even-odd ray casting along a line of latitude, with a box test first. */
        fun contains(latitude: Double, longitude: Double): Boolean {
            if (latitude < south || latitude > north || longitude < west || longitude > east) return false
            var inside = false
            var i = 0
            val last = points.size - 2
            while (i < last) {
                val lat1 = points[i]
                val lon1 = points[i + 1]
                val lat2 = points[i + 2]
                val lon2 = points[i + 3]
                if ((lon1 > longitude) != (lon2 > longitude) && latitude < (lat2 - lat1) * (longitude - lon1) / (lon2 - lon1) + lat1) {
                    inside = !inside
                }
                i += 2
            }
            return inside
        }
    }

    private val rings: List<Ring> by lazy { US_OUTLINE.map(::Ring) }

    fun contains(latitude: Double, longitude: Double): Boolean = rings.any { it.contains(latitude, longitude) }
}
