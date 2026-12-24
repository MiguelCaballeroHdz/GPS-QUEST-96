package com.gpsquest96.route;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ruta oculta de Vista Juego (opcion 1 elegida por Miguel,
 * 2026-12-23): el avatar atraviesa el laberinto de tiles en sentido
 * correcto sin dibujar camino ni flecha en el mapa de ciudad.
 * <p>
 * Java puro, sin Android. Un solo barrido BFS sobre la rejilla de
 * colision elige destino oculto (casilla transitable de borde/salida
 * en la direccion que combinan rumbo GPS y Meta siguiente) y devuelve
 * las direcciones; un paso real consume una ({@link PathFollower}).
 * Sin rejilla o sin salida en esa direccion no hay ruta: null, nunca
 * ruta inventada (M4); el llamador cae al fallback por rumbo y lo
 * declara en log/HUD.
 * <p>
 * Costo: O(casillas) por recalculo (techo 256x256), cero por frame en
 * regimen. El recalculo es por eventos ({@link Policy}): cambio de
 * mapa, giro sostenido {@literal >=}45 grados, fin de ruta o atasco.
 */
public final class HiddenRoutePlanner {

    /** Peso del rumbo GPS al combinar con el rumbo a la Meta. */
    public static final double BEARING_WEIGHT = 0.65;
    /** Peso del rumbo a la Meta siguiente al combinar. */
    public static final double META_WEIGHT = 0.35;
    /** Giro sostenido que obliga a recalcular (grados). */
    public static final float TURN_RECALC_DEG = 45f;
    /** Syncs seguidos con el giro nuevo para darlo por sostenido. */
    public static final int TURN_SUSTAIN_SYNCS = 2;
    /** Avance minimo en la direccion deseada para que haya destino. */
    public static final double MIN_PROGRESS_TILES = 1.0;

    private HiddenRoutePlanner() {
    }

    /** Plan oculto: destino elegido + direcciones BFS hasta el. */
    public static final class Plan {
        public final int destX;
        public final int destY;
        public final List<Pathfinder.Direction> path;

        Plan(int destX, int destY, List<Pathfinder.Direction> path) {
            this.destX = destX;
            this.destY = destY;
            this.path = path;
        }
    }

    /** Motivo de recalculo de la ruta oculta. */
    public enum Reason {
        NONE, NEW, MAP_CHANGED, TURN, FINISHED
    }

    /**
     * Politica pura de recalculo por eventos. El llamador alimenta un
     * tick por sync (1 s) con si hay ruta activa, la clave del mapa y
     * el rumbo deseado; la politica dice si toca recalcular. El atasco
     * (3 s sin mover la casilla ROM) lo detecta PathFollower y el
     * llamador recalcula excluyendo la casilla bloqueada.
     */
    public static final class Policy {
        private int routeMapKey;
        private float routeBearingDeg = Float.NaN;
        private boolean hasRoute;
        private float turnCandidateDeg = Float.NaN;
        private int turnTicks;

        /** Registra la ruta recien calculada (mapa y rumbo de diseno). */
        public void noteRoute(int mapKey, float bearingDeg) {
            routeMapKey = mapKey;
            routeBearingDeg = bearingDeg;
            hasRoute = true;
            turnCandidateDeg = Float.NaN;
            turnTicks = 0;
        }

        /** Olvida la ruta (fin, pausa segura, cambio de modo). */
        public void clear() {
            hasRoute = false;
            routeBearingDeg = Float.NaN;
            turnCandidateDeg = Float.NaN;
            turnTicks = 0;
        }

        /**
         * Decide el recalculo de este sync. Sin ruta activa siempre
         * toca intentar (NEW/FINISHED); con ruta, solo mapa nuevo o
         * giro sostenido contra el rumbo de diseno.
         */
        public Reason decide(boolean hasActivePath, int mapKey,
                float desiredBearingDeg) {
            if (!hasActivePath) {
                return hasRoute ? Reason.FINISHED : Reason.NEW;
            }
            if (hasRoute && mapKey != routeMapKey) {
                return Reason.MAP_CHANGED;
            }
            if (Float.isNaN(desiredBearingDeg)
                    || Float.isNaN(routeBearingDeg)) {
                turnCandidateDeg = Float.NaN;
                turnTicks = 0;
                return Reason.NONE;
            }
            if (angularDiff(desiredBearingDeg, routeBearingDeg)
                    < TURN_RECALC_DEG) {
                turnCandidateDeg = Float.NaN;
                turnTicks = 0;
                return Reason.NONE;
            }
            // Giro grande: sostenido si el rumbo nuevo se mantiene
            // parecido TURN_SUSTAIN_SYNCS syncs seguidos (el temblor
            // urbano de un sync no recalcula).
            if (!Float.isNaN(turnCandidateDeg)
                    && angularDiff(desiredBearingDeg, turnCandidateDeg)
                            <= TURN_RECALC_DEG / 2f) {
                turnTicks++;
            } else {
                turnCandidateDeg = desiredBearingDeg;
                turnTicks = 1;
            }
            return turnTicks >= TURN_SUSTAIN_SYNCS
                    ? Reason.TURN : Reason.NONE;
        }
    }

    /**
     * Rumbo deseado combinando rumbo GPS y rumbo a la Meta (vectores
     * unitarios ponderados). Sin rumbo GPS manda la Meta; sin Meta
     * manda el rumbo; sin ninguno, NaN (no se inventa direccion).
     * Si se cancelan (Meta justo detras), manda el rumbo GPS: el
     * jugador elige la calle y la ruta oculta sigue su caminata.
     */
    public static float desiredBearingDeg(boolean bearingValid,
            float bearingDeg, float metaBearingDeg) {
        boolean metaValid = !Float.isNaN(metaBearingDeg);
        if (!bearingValid && !metaValid) return Float.NaN;
        if (!metaValid) return normalize(bearingDeg);
        if (!bearingValid) return normalize(metaBearingDeg);
        double bx = Math.sin(Math.toRadians(bearingDeg)) * BEARING_WEIGHT;
        double by = Math.cos(Math.toRadians(bearingDeg)) * BEARING_WEIGHT;
        double mx = Math.sin(Math.toRadians(metaBearingDeg)) * META_WEIGHT;
        double my = Math.cos(Math.toRadians(metaBearingDeg)) * META_WEIGHT;
        double x = bx + mx;
        double y = by + my;
        if (Math.hypot(x, y) < 1e-6) return normalize(bearingDeg);
        return normalize((float) Math.toDegrees(Math.atan2(x, y)));
    }

    /** Rumbo inicial de (lat1,lon1) a (lat2,lon2), 0=N, 90=E. */
    public static float initialBearingDeg(double lat1, double lon1,
            double lat2, double lon2) {
        double dLon = Math.toRadians(lon2 - lon1);
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double x = Math.sin(dLon) * Math.cos(p2);
        double y = Math.cos(p1) * Math.sin(p2)
                - Math.sin(p1) * Math.cos(p2) * Math.cos(dLon);
        if (Math.abs(x) < 1e-12 && Math.abs(y) < 1e-12) return Float.NaN;
        return normalize((float) Math.toDegrees(Math.atan2(x, y)));
    }

    /** Diferencia angular absoluta 0..180 entre dos rumbos. */
    public static float angularDiff(float aDeg, float bDeg) {
        float d = Math.abs(normalize(aDeg) - normalize(bDeg)) % 360f;
        return d > 180f ? 360f - d : d;
    }

    static float normalize(float deg) {
        float d = deg % 360f;
        return d < 0f ? d + 360f : d;
    }

    /**
     * Calcula la ruta oculta desde (startX,startY) hacia el rumbo
     * deseado. Un BFS marca distancias y padres evitando la casilla
     * bloqueada (atasco: NPC/puerta que la rejilla no ve; -1,-1 si
     * ninguna); el destino es la casilla alcanzable con mejor avance
     * en la direccion deseada, penalizando desvio lateral y premiando
     * borde/salida del mapa. null si no hay rejilla, rumbo invalido o
     * ninguna casilla avanza lo minimo en esa direccion (M4).
     */
    public static Plan plan(CollisionGrid grid, int startX, int startY,
            float desiredBearingDeg, int blockedX, int blockedY) {
        if (grid == null || Float.isNaN(desiredBearingDeg)) return null;
        if (!grid.inBounds(startX, startY)) return null;
        int w = grid.width;
        int h = grid.height;
        int[] parent = new int[w * h];
        int[] dist = new int[w * h];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = -1;
            dist[i] = -1;
        }
        ArrayDeque<Integer> queue = new ArrayDeque<Integer>();
        int start = startY * w + startX;
        parent[start] = start;
        dist[start] = 0;
        queue.add(start);
        Pathfinder.Direction[] order = {
                Pathfinder.Direction.UP, Pathfinder.Direction.DOWN,
                Pathfinder.Direction.LEFT, Pathfinder.Direction.RIGHT};
        while (!queue.isEmpty()) {
            int cur = queue.remove();
            int cx = cur % w;
            int cy = cur / w;
            for (Pathfinder.Direction d : order) {
                int nx = cx + d.dx;
                int ny = cy + d.dy;
                if (nx == blockedX && ny == blockedY) continue;
                if (!grid.isWalkable(nx, ny)) continue;
                int next = ny * w + nx;
                if (parent[next] != -1) continue;
                parent[next] = cur;
                dist[next] = dist[cur] + 1;
                queue.add(next);
            }
        }
        // Direccion deseada en casillas: x este, y sur (rumbo 0=N).
        double ux = Math.sin(Math.toRadians(desiredBearingDeg));
        double uy = -Math.cos(Math.toRadians(desiredBearingDeg));
        int best = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int idx = y * w + x;
                if (dist[idx] <= 0) continue;
                double dx = x - startX;
                double dy = y - startY;
                double progress = dx * ux + dy * uy;
                if (progress <= MIN_PROGRESS_TILES) continue;
                double lateral = Math.abs(dx * uy - dy * ux);
                boolean border = x == 0 || y == 0
                        || x == w - 1 || y == h - 1;
                double score = progress * 2.0 - lateral * 0.75
                        - dist[idx] * 0.05 + (border ? 6.0 : 0.0);
                if (score > bestScore) {
                    bestScore = score;
                    best = idx;
                }
            }
        }
        if (best < 0) return null;
        ArrayList<Pathfinder.Direction> path =
                new ArrayList<Pathfinder.Direction>();
        int cur = best;
        while (cur != start) {
            int prev = parent[cur];
            if (prev < 0) return null;
            int ddx = (cur % w) - (prev % w);
            int ddy = (cur / w) - (prev / w);
            path.add(ddx == 1 ? Pathfinder.Direction.RIGHT
                    : ddx == -1 ? Pathfinder.Direction.LEFT
                    : ddy == 1 ? Pathfinder.Direction.DOWN
                    : Pathfinder.Direction.UP);
            cur = prev;
        }
        Collections.reverse(path);
        if (path.isEmpty()) return null;
        return new Plan(best % w, best / w, path);
    }
}
