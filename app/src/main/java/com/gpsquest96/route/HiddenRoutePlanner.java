package com.gpsquest96.route;

import java.util.ArrayDeque;

/**
 * Ruta oculta de Vista Juego (opcion 1 elegida por Miguel el
 * 2026-12-23, sobre el diagnostico del video de ese dia).
 * <p>
 * Java puro, sin Android. Elige el destino oculto dentro del mapa ROM
 * actual: la casilla transitable alcanzable que mas avanza en la
 * direccion deseada (rumbo GPS combinado con la Meta siguiente),
 * con bono por estar en el borde del mapa (salida probable). El
 * camino lo calcula despues {@link Pathfinder} (BFS existente) y lo
 * consume {@link PathFollower} con pasos reales; la ruta nunca se
 * dibuja y el mapa de ciudad no cambia (spec 022: el jugador elige
 * la calle, sin camino visible ni flecha principal).
 * <p>
 * Reglas:
 * <ul>
 *   <li>Solo casillas alcanzables por BFS sobre la rejilla de
 *       colision: el destino siempre tiene camino real por el
 *       laberinto (entrada/salida, callejon, tunel), nunca una
 *       direccion ciega contra la pared.</li>
 *   <li>Sin casilla alcanzable que avance en la direccion deseada
 *       no hay destino (null): el llamador cae al fallback por
 *       rumbo declarandolo, nunca se inventa ruta (M4).</li>
 *   <li>Sin rumbo ni Meta validos no hay direccion deseada (NaN):
 *       no se inventa direccion (spec 021, R4).</li>
 * </ul>
 * Costo: un BFS O(casillas) por recalculo (eventos: cambio de mapa,
 * giro sostenido, fin de ruta, atasco), cero por frame en regimen.
 */
public final class HiddenRoutePlanner {

    /** Peso del rumbo GPS al combinar con la Meta (manda el caminar). */
    public static final double BEARING_WEIGHT = 0.65;
    /** Peso de la direccion a la Meta siguiente al combinar. */
    public static final double META_WEIGHT = 0.35;
    /** Bono de proyeccion (casillas) por destino en el borde del mapa. */
    public static final double BORDER_BONUS = 2.0;
    /** Giro (grados) sostenido que dispara recalculo de la ruta. */
    public static final float RECALC_TURN_DEG = 45f;
    /** Syncs seguidos con el giro nuevo para recalcular (sostenido). */
    public static final int RECALC_TURN_SYNCS = 2;

    private HiddenRoutePlanner() {
    }

    /**
     * Direccion deseada combinando rumbo GPS y direccion a la Meta.
     * Cada entrada valida aporta su vector unitario con su peso; si
     * solo una es valida manda esa; si ninguna, NaN. Si se cancelan
     * (opuestas con pesos que se anulan) manda el rumbo: el jugador
     * elige la calle y la ruta oculta sigue su caminar.
     *
     * @return rumbo deseado en grados 0..360 (0 = norte), o NaN.
     */
    public static float combineBearings(boolean bearingValid, float bearingDeg,
            boolean metaValid, float metaDeg) {
        if (!bearingValid && !metaValid) return Float.NaN;
        if (bearingValid && !metaValid) return normalize(bearingDeg);
        if (!bearingValid) return normalize(metaDeg);
        double bx = Math.sin(Math.toRadians(bearingDeg)) * BEARING_WEIGHT;
        double by = Math.cos(Math.toRadians(bearingDeg)) * BEARING_WEIGHT;
        double mx = Math.sin(Math.toRadians(metaDeg)) * META_WEIGHT;
        double my = Math.cos(Math.toRadians(metaDeg)) * META_WEIGHT;
        double x = bx + mx;
        double y = by + my;
        if (Math.hypot(x, y) < 1e-6) return normalize(bearingDeg);
        return normalize((float) Math.toDegrees(Math.atan2(x, y)));
    }

    /**
     * Rumbo en linea recta de (lat, lon) al punto siguiente, en
     * grados 0..360. Es direccion derivada de posiciones reales,
     * no brujula: si el jugador se mueve, se recalcula del fix vivo.
     */
    public static float bearingTo(double lat, double lon,
            double destLat, double destLon) {
        double dxM = (destLon - lon) * 111320.0
                * Math.cos(Math.toRadians(lat));
        double dyM = (destLat - lat) * 111320.0;
        if (Math.hypot(dxM, dyM) < 1e-6) return Float.NaN;
        return normalize((float) Math.toDegrees(Math.atan2(dxM, dyM)));
    }

    /** Diferencia angular absoluta 0..180 entre dos rumbos. */
    public static float angularDiff(float aDeg, float bDeg) {
        float d = Math.abs(normalize(aDeg) - normalize(bDeg)) % 360f;
        return d > 180f ? 360f - d : d;
    }

    /**
     * true si el rumbo deseado giro al menos {@link #RECALC_TURN_DEG}
     * respecto al rumbo con el que se planifico la ruta vigente y el
     * giro lleva sostenido {@link #RECALC_TURN_SYNCS} syncs. Sin ruta
     * planificada (NaN) no hay giro que recalcular: se planifica.
     */
    public static boolean shouldRecalcForTurn(float plannedDeg,
            float desiredDeg, int sustainedSyncs) {
        if (Float.isNaN(plannedDeg) || Float.isNaN(desiredDeg)) return false;
        return sustainedSyncs >= RECALC_TURN_SYNCS
                && angularDiff(plannedDeg, desiredDeg) >= RECALC_TURN_DEG;
    }

    /**
     * Destino oculto: casilla transitable alcanzable desde
     * (startX, startY) que maximiza el avance en la direccion
     * deseada, con bono de borde y desempate por camino mas corto.
     * El origen puede ser no transitable (puerta, hierba pisada):
     * el BFS sale de ahi igual que en {@link Pathfinder}.
     *
     * @return int[]{x, y} del destino, o null si no hay rejilla, el
     *         origen cae fuera, la direccion es NaN o ninguna
     *         casilla alcanzable avanza en esa direccion (M4).
     */
    public static int[] chooseDestination(CollisionGrid grid,
            int startX, int startY, float desiredDeg) {
        if (grid == null || Float.isNaN(desiredDeg)) return null;
        if (!grid.inBounds(startX, startY)) return null;
        double ux = Math.sin(Math.toRadians(desiredDeg));
        double uy = -Math.cos(Math.toRadians(desiredDeg));
        int w = grid.width;
        int h = grid.height;
        int[] dist = new int[w * h];
        for (int i = 0; i < dist.length; i++) dist[i] = -1;
        ArrayDeque<Integer> queue = new ArrayDeque<Integer>();
        int start = startY * w + startX;
        dist[start] = 0;
        queue.add(start);
        Pathfinder.Direction[] order = {
                Pathfinder.Direction.UP, Pathfinder.Direction.DOWN,
                Pathfinder.Direction.LEFT, Pathfinder.Direction.RIGHT};
        int best = -1;
        double bestScore = 0.0;
        int bestDist = Integer.MAX_VALUE;
        while (!queue.isEmpty()) {
            int cur = queue.remove();
            int cx = cur % w;
            int cy = cur / w;
            if (cur != start) {
                double projection = (cx - startX) * ux + (cy - startY) * uy;
                boolean border = cx == 0 || cy == 0
                        || cx == w - 1 || cy == h - 1;
                double score = projection + (border ? BORDER_BONUS : 0.0);
                // Avance real exigido: sin proyeccion positiva el
                // destino caminaria contra el sentido del jugador.
                if (projection > 0.5 && (score > bestScore + 1e-9
                        || (Math.abs(score - bestScore) <= 1e-9
                                && dist[cur] < bestDist))) {
                    best = cur;
                    bestScore = score;
                    bestDist = dist[cur];
                }
            }
            for (Pathfinder.Direction d : order) {
                int nx = cx + d.dx;
                int ny = cy + d.dy;
                if (!grid.isWalkable(nx, ny)) continue;
                int next = ny * w + nx;
                if (dist[next] != -1) continue;
                dist[next] = dist[cur] + 1;
                queue.add(next);
            }
        }
        if (best < 0) return null;
        return new int[]{best % w, best / w};
    }

    private static float normalize(float deg) {
        float d = deg % 360f;
        return d < 0f ? d + 360f : d;
    }
}
