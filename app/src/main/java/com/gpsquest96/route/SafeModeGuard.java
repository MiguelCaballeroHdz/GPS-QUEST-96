package com.gpsquest96.route;

import com.gpsquest96.gps.OsmDataFetcher.Kind;
import com.gpsquest96.gps.OsmDataFetcher.OsmElement;

import java.util.ArrayList;
import java.util.List;

/**
 * Modo Seguro (spec 019, slice 3; M8/M9): el juego nunca pide cruzar
 * una calle peligrosa ni caminar en sentido contrario.
 * <p>
 * Java puro, sin Android ni red: solo geometría sobre los datos OSM que
 * la app ya tiene en memoria (`OsmAccumulator`). "Vía peligrosa" ya
 * está definida por `RoadClass.isMajor()` (motorway/trunk/primary/
 * secondary, PR #13); este slice fija el radio de seguridad y aplica
 * las dos reglas:
 * <ul>
 *   <li>M8 (colocación): dos nodos consecutivos no deben exigir cruzar
 *       una vía mayor. Lo aplica {@code RouteGenerator} con
 *       {@link #segmentCrossesMajor} y {@link #nearestMajorDistanceM}.</li>
 *   <li>M9 (runtime): fix sobre o junto a una vía mayor ⇒ pausa +
 *       aviso ("Espera, camina tranquilo"); se reanuda al alejarse.
 *       Lo decide {@link #update} (con histéresis para no parpadear en
 *       el borde del radio); el cableado vive en {@code GameEngine} +
 *       {@code MainActivity}.</li>
 * </ul>
 * Sin datos OSM no hay vía mayor conocida: no se pausa (nunca se
 * inventa una pausa, como nunca se inventa un camino, M4).
 */
public final class SafeModeGuard {

    /** Radio de seguridad alrededor de una vía mayor (m): dentro ⇒ pausa (M9). */
    public static final double SAFE_RADIUS_M = 15.0;
    /** Reanudar exige alejarse más que esto (m): histéresis anti-parpadeo. */
    public static final double RESUME_RADIUS_M = 25.0;
    /** Sobre la calzada (m al eje): pausa sea cual sea el rumbo. */
    public static final double ON_ROADWAY_M = 5.0;
    /** Proyección de la marcha para detectar intención de cruce (m). */
    public static final double CROSSING_PROJECTION_M = 20.0;
    /** Un fix con peor precisión que esto (m) no puede iniciar una pausa. */
    public static final double MAX_PAUSE_ACCURACY_M = 20.0;
    /** Sin fix fresco en este tiempo, la pausa se libera sola (ms). */
    public static final long STALE_RELEASE_MS = 15000L;

    /** Qué cambió al evaluar un fix nuevo. */
    public enum Transition {
        /** Sin cambio de estado. */
        NONE,
        /** Acaba de entrar en pausa (estaba junto a una vía mayor). */
        PAUSED,
        /** Acaba de reanudarse (se alejó de la vía mayor). */
        RESUMED
    }

    private boolean paused = false;

    /** ¿La ruta está en pausa por Modo Seguro ahora mismo? (el avatar no se congela) */
    public boolean isPaused() {
        return paused;
    }

    /**
     * Evalúa un fix (compatibilidad): sin rumbo ni precisión conocidos
     * manda la proximidad clásica (pausa a {@code <= SAFE_RADIUS_M},
     * reanuda a {@code > RESUME_RADIUS_M}).
     *
     * @return la transición de esta evaluación (para avisar una sola vez)
     */
    public Transition update(double lat, double lon, List<OsmElement> elements) {
        long now = System.currentTimeMillis();
        return update(lat, lon, Double.NaN, Double.NaN, now, now, elements);
    }

    /**
     * Evalúa un fix con rumbo, precisión y frescura (encargo calle
     * 12 dic). La pausa protege la RUTA, no congela al avatar:
     * <ul>
     *   <li>Pausa solo con intención de cruce: la marcha proyectada
     *       {@link #CROSSING_PROJECTION_M} cruza una vía mayor, o el
     *       fix está sobre la calzada ({@code <= ON_ROADWAY_M} del
     *       eje). Caminar en paralelo por la banqueta nunca pausa.</li>
     *   <li>Sin rumbo conocido se cae a la proximidad clásica.</li>
     *   <li>Un fix con precisión peor que {@link #MAX_PAUSE_ACCURACY_M}
     *       no puede iniciar una pausa; un fix viejo
     *       ({@code > STALE_RELEASE_MS}) la libera: nunca latcheada.</li>
     *   <li>Reanuda al alejarse ({@code > RESUME_RADIUS_M}) sin
     *       proyección de cruce.</li>
     * </ul>
     */
    public Transition update(double lat, double lon, double headingDeg,
            double accuracyM, long fixTimeMs, long nowMs,
            List<OsmElement> elements) {
        List<double[]> segs = collectMajorSegments(elements);
        double d = nearestSegmentDistanceM(lat, lon, segs);
        boolean stale = fixTimeMs > 0 && nowMs - fixTimeMs > STALE_RELEASE_MS;
        if (paused && stale) {
            paused = false;
            return Transition.RESUMED;
        }
        boolean crossing = crossingAhead(lat, lon, headingDeg, segs);
        if (!paused) {
            if (stale) return Transition.NONE;
            if (!Double.isNaN(accuracyM) && accuracyM > MAX_PAUSE_ACCURACY_M) {
                return Transition.NONE;
            }
            boolean danger = d <= ON_ROADWAY_M || crossing
                    || (Double.isNaN(headingDeg) && d <= SAFE_RADIUS_M);
            if (danger) {
                paused = true;
                return Transition.PAUSED;
            }
            return Transition.NONE;
        }
        if (d > RESUME_RADIUS_M && !crossing) {
            paused = false;
            return Transition.RESUMED;
        }
        return Transition.NONE;
    }

    /** Limpia la pausa sin evaluar (Sofá, ruta cancelada, cambio de mapa). */
    public Transition clearPause() {
        if (!paused) return Transition.NONE;
        paused = false;
        return Transition.RESUMED;
    }

    /**
     * ¿La marcha proyectada desde el fix cruza una vía mayor? Sin
     * rumbo (NaN) no hay proyección: false.
     */
    static boolean crossingAhead(double lat, double lon, double headingDeg,
            List<double[]> majorSegments) {
        if (Double.isNaN(headingDeg) || majorSegments == null
                || majorSegments.isEmpty()) {
            return false;
        }
        double rad = Math.toRadians(headingDeg);
        double dLat = CROSSING_PROJECTION_M * Math.cos(rad) / 111320.0;
        double cosLat = Math.cos(Math.toRadians(lat));
        double dLon = cosLat == 0.0 ? 0.0
                : CROSSING_PROJECTION_M * Math.sin(rad) / (111320.0 * cosLat);
        return segmentCrossesAny(lat, lon, lat + dLat, lon + dLon,
                majorSegments);
    }

    // ------------------------------------------------------------------
    // Geometría (estática, reutilizable por el generador y el runtime)
    // ------------------------------------------------------------------

    /**
     * Segmentos {lat0, lon0, lat1, lon1} de todas las vías mayores de la
     * lista. Se calcula una vez y se reutiliza en cada comprobación
     * (el generador la llama una sola vez por ruta).
     */
    public static List<double[]> collectMajorSegments(List<OsmElement> elements) {
        List<double[]> segs = new ArrayList<double[]>();
        if (elements == null) return segs;
        for (OsmElement el : elements) {
            if (el == null || el.kind != Kind.HIGHWAY || el.roadClass == null
                    || !el.roadClass.isMajor()) {
                continue;
            }
            if (el.lats == null || el.lons == null
                    || el.lats.length < 2 || el.lats.length != el.lons.length) {
                continue;
            }
            for (int i = 1; i < el.lats.length; i++) {
                segs.add(new double[] {el.lats[i - 1], el.lons[i - 1],
                        el.lats[i], el.lons[i]});
            }
        }
        return segs;
    }

    /** Distancia (m) del punto a la vía mayor más cercana; infinito si no hay ninguna. */
    public static double nearestMajorDistanceM(double lat, double lon,
            List<OsmElement> elements) {
        return nearestSegmentDistanceM(lat, lon, collectMajorSegments(elements));
    }

    /** Igual, sobre segmentos ya colectados con {@link #collectMajorSegments}. */
    public static double nearestSegmentDistanceM(double lat, double lon,
            List<double[]> majorSegments) {
        double best = Double.POSITIVE_INFINITY;
        if (majorSegments == null) return best;
        for (double[] s : majorSegments) {
            double d = distanceToSegmentM(lat, lon, s[0], s[1], s[2], s[3]);
            if (d < best) best = d;
        }
        return best;
    }

    /** ¿El punto cae dentro del radio de seguridad de una vía mayor? */
    public static boolean isNearMajor(double lat, double lon,
            List<OsmElement> elements) {
        return nearestMajorDistanceM(lat, lon, elements) <= SAFE_RADIUS_M;
    }

    /**
     * ¿El tramo recto entre los dos puntos cruza alguna vía mayor?
     * Es la comprobación de colocación de M8: si cruza, ese tramo no
     * puede ser la pierna entre dos nodos consecutivos.
     */
    public static boolean segmentCrossesMajor(double lat0, double lon0,
            double lat1, double lon1, List<OsmElement> elements) {
        return segmentCrossesAny(lat0, lon0, lat1, lon1,
                collectMajorSegments(elements));
    }

    /** Igual, sobre segmentos ya colectados con {@link #collectMajorSegments}. */
    public static boolean segmentCrossesAny(double lat0, double lon0,
            double lat1, double lon1, List<double[]> majorSegments) {
        if (majorSegments == null) return false;
        for (double[] s : majorSegments) {
            if (segmentsIntersect(lat0, lon0, lat1, lon1, s[0], s[1], s[2], s[3])) {
                return true;
            }
        }
        return false;
    }

    /**
     * Distancia punto-segmento en metros (misma proyección plana que
     * {@code RouteGenerator.distanceToSegmentM}: x este con cos(lat)).
     */
    static double distanceToSegmentM(double lat, double lon,
            double la0, double lo0, double la1, double lo1) {
        double cos = Math.cos(Math.toRadians(lat));
        double ax = (lo0 - lon) * 111320.0 * cos;
        double ay = (la0 - lat) * 111320.0;
        double bx = (lo1 - lon) * 111320.0 * cos;
        double by = (la1 - lat) * 111320.0;
        double dx = bx - ax;
        double dy = by - ay;
        double len2 = dx * dx + dy * dy;
        double t = len2 <= 0.0 ? 0.0 : -(ax * dx + ay * dy) / len2;
        if (t < 0.0) t = 0.0;
        if (t > 1.0) t = 1.0;
        double px = ax + t * dx;
        double py = ay + t * dy;
        return Math.sqrt(px * px + py * py);
    }

    /**
     * Intersección de segmentos en el plano (lon, lat). Escalar lon por
     * un factor positivo (cos) no cambia si se cruzan, así que el plano
     * crudo basta. Incluye el toque en extremos y el solape colineal:
     * caminar sobre la vía mayor también cuenta como cruzarla.
     */
    static boolean segmentsIntersect(double la0, double lo0, double la1, double lo1,
            double lb0, double lob0, double lb1, double lob1) {
        double d1 = orient(lb0, lob0, lb1, lob1, la0, lo0);
        double d2 = orient(lb0, lob0, lb1, lob1, la1, lo1);
        double d3 = orient(la0, lo0, la1, lo1, lb0, lob0);
        double d4 = orient(la0, lo0, la1, lo1, lb1, lob1);
        if (((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0))
                && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))) {
            return true;
        }
        if (d1 == 0 && onSegment(lb0, lob0, lb1, lob1, la0, lo0)) return true;
        if (d2 == 0 && onSegment(lb0, lob0, lb1, lob1, la1, lo1)) return true;
        if (d3 == 0 && onSegment(la0, lo0, la1, lo1, lb0, lob0)) return true;
        if (d4 == 0 && onSegment(la0, lo0, la1, lo1, lb1, lob1)) return true;
        return false;
    }

    /** Signo del área con signo (b - a) x (p - a) en (lon, lat). */
    private static double orient(double laA, double loA, double laB, double loB,
            double laP, double loP) {
        return (loB - loA) * (laP - laA) - (laB - laA) * (loP - loA);
    }

    /** ¿p está dentro del cuadro del segmento ab? (con p colineal). */
    private static boolean onSegment(double laA, double loA, double laB, double loB,
            double laP, double loP) {
        return loP >= Math.min(loA, loB) && loP <= Math.max(loA, loB)
                && laP >= Math.min(laA, laB) && laP <= Math.max(laA, laB);
    }
}
