package fr.trottplay.app

/**
 * Le « copilote » : à partir de la position GPS et de l'itinéraire, il sait
 * où on en est, quelle est la prochaine manœuvre, à quelle distance,
 * et si on est sorti de l'itinéraire (il faut alors recalculer).
 */
class Navigator(val route: RoutingClient.Route) {

    /** Ce que l'écran et la voix ont besoin de savoir à un instant donné. */
    data class Progress(
        /** La prochaine manœuvre à effectuer (null = itinéraire terminé). */
        val next: RoutingClient.Instruction?,
        /** Distance jusqu'à cette manœuvre, en mètres. */
        val distanceToNext: Double,
        /** Distance restante jusqu'à l'arrivée, en mètres. */
        val remaining: Double,
        /** Distance entre la position et le tracé, en mètres. */
        val offRouteBy: Double,
        val arrived: Boolean,
    )

    private val pts = route.points
    /** Distance cumulée depuis le départ pour chaque point du tracé. */
    private val cumul = DoubleArray(pts.size).also { c ->
        for (i in 1 until pts.size) c[i] = c[i - 1] + RoutingClient.distance(pts[i - 1], pts[i])
    }
    /** Dernier tronçon où on était : on cherche autour, pas depuis le début. */
    private var segment = 0

    fun update(here: RoutingClient.Point): Progress {
        // Tronçon du tracé le plus proche, en cherchant un peu avant et après le dernier connu
        var best = segment
        var bestDist = Double.MAX_VALUE
        var bestT = 0.0
        val from = (segment - 5).coerceAtLeast(0)
        val to = (segment + 60).coerceAtMost(pts.size - 2)
        for (i in from..to) {
            val (d, t) = distanceToSegment(here, pts[i], pts[i + 1])
            if (d < bestDist) { bestDist = d; best = i; bestT = t }
        }
        segment = best
        val along = cumul[best] + bestT * (cumul[best + 1] - cumul[best])
        val total = cumul.last()

        // Prochaine manœuvre = première consigne qui commence après notre position
        val next = route.instructions.firstOrNull { it.startIndex > best || (it.sign == 4 && it.startIndex >= best) }
        val distanceToNext = next?.let { (cumul[it.startIndex.coerceAtMost(pts.size - 1)] - along).coerceAtLeast(0.0) } ?: 0.0
        val remaining = (total - along).coerceAtLeast(0.0)

        return Progress(
            next = next,
            distanceToNext = distanceToNext,
            remaining = remaining,
            offRouteBy = bestDist,
            arrived = remaining < 20,
        )
    }

    companion object {
        /** Distance d'un point à un segment [a, b] et position relative t (0 = a, 1 = b). */
        fun distanceToSegment(p: RoutingClient.Point, a: RoutingClient.Point, b: RoutingClient.Point): Pair<Double, Double> {
            // Projection locale en mètres autour de a
            val k = Math.cos(Math.toRadians(a.lat)) * 111_320.0
            val bx = (b.lon - a.lon) * k
            val by = (b.lat - a.lat) * 111_320.0
            val px = (p.lon - a.lon) * k
            val py = (p.lat - a.lat) * 111_320.0
            val len2 = bx * bx + by * by
            val t = if (len2 == 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
            val dx = px - t * bx
            val dy = py - t * by
            return Math.sqrt(dx * dx + dy * dy) to t
        }

        /** Flèche à afficher pour un type de manœuvre GraphHopper. */
        fun arrow(sign: Int): String = when (sign) {
            -98, -8, 8 -> "⤸"      // demi-tour
            -7, -1 -> "↖"          // garder la gauche / légèrement à gauche
            -3, -2 -> "↰"          // à gauche
            0 -> "↑"               // tout droit
            1, 7 -> "↗"            // légèrement à droite / garder la droite
            2, 3 -> "↱"            // à droite
            6, -6 -> "⟳"           // rond-point
            4, 5 -> "⚑"            // arrivée / étape
            else -> "↑"
        }

        /** « 120 m », « 1,3 km » */
        fun formatDistance(m: Double): String = when {
            m < 50 -> "${(m / 5).toInt() * 5} m"
            m < 1000 -> "${(m / 10).toInt() * 10} m"
            else -> "%.1f km".format(m / 1000).replace('.', ',')
        }
    }
}
