package com.gpsquest96.route;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pathfinder de la spec 019, slice 1 (GPS = avance, no dirección).
 * <p>
 * Java puro, sin Android: BFS sobre la rejilla de casillas transitables
 * del mapa actual (spec §3.4). Los mapas son pequeños; A* no aporta nada
 * y es más difícil de probar en host. La salida es la lista de
 * direcciones por casilla, del origen al destino; un paso real consume
 * una dirección ({@link PathFollower}).
 * <p>
 * Reglas (spec §4):
 * <ul>
 *   <li>M3 — un paso real = una dirección del camino; sin camino no hay
 *       avance por GPS.</li>
 *   <li>M4 — sin datos de colisión, o sin salida, NO hay camino: se
 *       devuelve lista vacía, nunca un camino inventado.</li>
 *   <li>M5 — el destino lo elige el jugador; por defecto, el siguiente
 *       nodo (cuando la 005 declare destinos reales, el destino declarado
 *       pasa a ser el destino por defecto sin cambiar código de camino).</li>
 * </ul>
 * El camino no persiste: se recalcula por mapa y por destino.
 */
public final class Pathfinder {

    /** Dirección cardinal del D-Pad, con su desplazamiento y sus bits. */
    public enum Direction {
        UP(0, -1, RouteAutoAction.DIR_UP),
        DOWN(0, 1, RouteAutoAction.DIR_DOWN),
        LEFT(-1, 0, RouteAutoAction.DIR_LEFT),
        RIGHT(1, 0, RouteAutoAction.DIR_RIGHT);

        /** Desplazamiento en x por casilla. */
        public final int dx;
        /** Desplazamiento en y por casilla. */
        public final int dy;
        /** Máscara del bit de cruceta (0 = presionado, como en Mmu.setJoypad). */
        private final int dirMask;

        Direction(int dx, int dy, int dirMask) {
            this.dx = dx;
            this.dy = dy;
            this.dirMask = dirMask;
        }

        /** Bits de cruceta con solo esta dirección presionada (0xF0 base). */
        public int dirBits() {
            return 0xF0 & ~dirMask;
        }

        /** Dirección opuesta (para el botón Desatorar del slice 2). */
        public Direction opposite() {
            switch (this) {
                case UP: return DOWN;
                case DOWN: return UP;
                case LEFT: return RIGHT;
                default: return LEFT;
            }
        }
    }

    /** Radio máximo de búsqueda de la casilla transitable más cercana. */
    public static final int NEAREST_SEARCH_RADIUS = 64;

    private Pathfinder() {
    }

    /**
     * Camino del origen al destino por casillas transitables (BFS).
     *
     * @return lista de direcciones (una por casilla); vacía si no hay
     *         camino, si el destino no es transitable, o si origen y
     *         destino son la misma casilla (ya se está ahí). Nunca null.
     */
    public static List<Direction> findPath(CollisionGrid grid,
            int startX, int startY, int destX, int destY) {
        List<Direction> empty = Collections.emptyList();
        if (grid == null) return empty;
        if (!grid.inBounds(startX, startY) || !grid.inBounds(destX, destY)) {
            return empty;
        }
        if (!grid.isWalkable(destX, destY)) return empty;
        if (startX == destX && startY == destY) return empty;
        // El origen puede ser una casilla no transitable (p. ej. el jugador
        // está parado sobre hierba alta pisada o en una puerta): el BFS
        // sale de ahí igualmente; solo el destino debe ser transitable.
        int w = grid.width;
        int h = grid.height;
        int[] parent = new int[w * h];
        for (int i = 0; i < parent.length; i++) parent[i] = -1;
        ArrayDeque<Integer> queue = new ArrayDeque<Integer>();
        int start = startY * w + startX;
        int dest = destY * w + destX;
        parent[start] = start;
        queue.add(start);
        Direction[] order = {Direction.UP, Direction.DOWN, Direction.LEFT, Direction.RIGHT};
        while (!queue.isEmpty()) {
            int cur = queue.remove();
            if (cur == dest) break;
            int cx = cur % w;
            int cy = cur / w;
            for (Direction d : order) {
                int nx = cx + d.dx;
                int ny = cy + d.dy;
                if (!grid.isWalkable(nx, ny)) continue;
                int next = ny * w + nx;
                if (parent[next] != -1) continue;
                parent[next] = cur;
                queue.add(next);
            }
        }
        if (parent[dest] == -1) return empty; // sin salida: no se inventa (M4)
        ArrayList<Direction> path = new ArrayList<Direction>();
        int cur = dest;
        while (cur != start) {
            int prev = parent[cur];
            int px = prev % w;
            int py = prev / w;
            int cx = cur % w;
            int cy = cur / w;
            path.add(directionFromDelta(cx - px, cy - py));
            cur = prev;
        }
        Collections.reverse(path);
        return path;
    }

    /**
     * Casilla transitable más cercana a (x, y), por anillos (BFS).
     * Para proyectar el ancla del siguiente nodo a la rejilla (M5).
     *
     * @return int[]{x, y} de la casilla, o null si no hay ninguna
     *         transitable dentro del radio de búsqueda.
     */
    public static int[] nearestWalkable(CollisionGrid grid, int x, int y) {
        return nearestWalkable(grid, x, y, NEAREST_SEARCH_RADIUS);
    }

    public static int[] nearestWalkable(CollisionGrid grid, int x, int y, int maxRadius) {
        if (grid == null || maxRadius < 0) return null;
        if (grid.isWalkable(x, y)) return new int[]{x, y};
        int w = grid.width;
        int h = grid.height;
        boolean[] seen = new boolean[w * h];
        ArrayDeque<int[]> queue = new ArrayDeque<int[]>();
        if (grid.inBounds(x, y)) {
            seen[y * w + x] = true;
            queue.add(new int[]{x, y, 0});
        } else {
            // Ancla fuera de la rejilla: empezar por el borde más cercano.
            int cx = Math.max(0, Math.min(w - 1, x));
            int cy = Math.max(0, Math.min(h - 1, y));
            seen[cy * w + cx] = true;
            queue.add(new int[]{cx, cy, 0});
        }
        Direction[] order = {Direction.UP, Direction.DOWN, Direction.LEFT, Direction.RIGHT};
        while (!queue.isEmpty()) {
            int[] cur = queue.remove();
            int cx = cur[0];
            int cy = cur[1];
            int dist = cur[2];
            if (dist >= maxRadius) continue;
            for (Direction d : order) {
                int nx = cx + d.dx;
                int ny = cy + d.dy;
                if (!grid.inBounds(nx, ny)) continue;
                int idx = ny * w + nx;
                if (seen[idx]) continue;
                seen[idx] = true;
                if (grid.isWalkable(nx, ny)) return new int[]{nx, ny};
                queue.add(new int[]{nx, ny, dist + 1});
            }
        }
        return null;
    }

    private static Direction directionFromDelta(int dx, int dy) {
        if (dx == 1) return Direction.RIGHT;
        if (dx == -1) return Direction.LEFT;
        if (dy == 1) return Direction.DOWN;
        return Direction.UP;
    }
}
