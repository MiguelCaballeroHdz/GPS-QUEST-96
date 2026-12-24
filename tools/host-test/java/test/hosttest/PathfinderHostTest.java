package hosttest;

import com.gpsquest96.route.CollisionGrid;
import com.gpsquest96.route.CollisionPermission;
import com.gpsquest96.route.Pathfinder;
import com.gpsquest96.route.Pathfinder.Direction;

import java.util.List;

/**
 * Host test de spec 019 slice 1 (pathfinder + avance dirigido).
 * <p>
 * Sin Android, sin red y sin POCO: compila las clases reales
 * {@code com.gpsquest96.route.Pathfinder} y
 * {@code com.gpsquest96.route.CollisionGrid} contra stubs de Android.
 * <p>
 * Cubre (criterio 1 de la spec §6, verificable en host):
 *  1. Camino directo sin paredes (M3: el camino manda la dirección).
 *  2. Rodeo por un obstáculo (el BFS no atraviesa paredes).
 *  3. Mapa sin salida ⇒ sin camino, nunca un camino inventado (M4).
 *  4. Destino no transitable ⇒ sin camino (M4).
 *  5. Origen = destino ⇒ camino vacío (ya se está ahí).
 *  6. Recálculo tras cambio de mapa (otra rejilla ⇒ otro camino).
 *  7. Casilla transitable más cercana (M5: proyección del ancla).
 *  8. Permiso de paso a pie: suelo y hierba alta sí; pared y agua no;
 *     lo desconocido bloquea (conservador, M4).
 *  9. Bits de cruceta de cada dirección (mismos que
 *     MainActivity.applyJoypadFromBearing / RouteAutoAction).
 * <p>
 * No cubre (dispositivo): que caminar mueva al sprite por las calles del
 * juego sin pegarse (criterios 6 y 8: sesión de calle en POCO, con la
 * rejilla real del volcado 005).
 */
public class PathfinderHostTest {

    private static int checks = 0;

    public static void main(String[] args) {
        directPath();
        detourAroundWall();
        noExitMeansNoPath();
        unwalkableDestination();
        alreadyThere();
        recalcAfterMapChange();
        nearestWalkable();
        permission();
        dirBits();
        System.out.println("PATHFINDER HOST TEST OK (" + checks + " comprobaciones)");
    }

    // Rejilla 5x5 de suelo, con las paredes que cada test pida.
    private static CollisionGrid grid5(int[][] walls) {
        byte[] cells = new byte[25];
        for (int i = 0; i < cells.length; i++) cells[i] = (byte) CollisionPermission.FLOOR;
        for (int[] w : walls) cells[w[1] * 5 + w[0]] = (byte) CollisionPermission.WALL;
        return new CollisionGrid(1, 1, 5, 5, cells);
    }

    private static String dirs(List<Direction> path) {
        StringBuilder sb = new StringBuilder();
        for (Direction d : path) sb.append(d.name().charAt(0));
        return sb.toString();
    }

    // Aplica el camino a (x, y) y devuelve la casilla final.
    private static int[] walk(List<Direction> path, int x, int y) {
        for (Direction d : path) {
            x += d.dx;
            y += d.dy;
        }
        return new int[]{x, y};
    }

    // ------------------------------------------------------------------
    // 1. Camino directo sin paredes
    // ------------------------------------------------------------------

    private static void directPath() {
        CollisionGrid g = grid5(new int[][]{});
        List<Direction> p = Pathfinder.findPath(g, 0, 0, 4, 0);
        check("directo: 4 pasos a la derecha", p.size() == 4);
        check("directo: todo RIGHT", dirs(p).equals("RRRR"));
        check("directo: termina en destino", walk(p, 0, 0)[0] == 4
                && walk(p, 0, 0)[1] == 0);
        List<Direction> down = Pathfinder.findPath(g, 2, 2, 2, 4);
        check("directo vertical: 2 pasos abajo", down.size() == 2
                && dirs(down).equals("DD"));
    }

    // ------------------------------------------------------------------
    // 2. Rodeo por un obstáculo
    // ------------------------------------------------------------------

    private static void detourAroundWall() {
        // Pared vertical en x=2 (y=0..3); solo se pasa por y=4.
        CollisionGrid g = grid5(new int[][]{{2, 0}, {2, 1}, {2, 2}, {2, 3}});
        List<Direction> p = Pathfinder.findPath(g, 0, 0, 4, 0);
        check("rodeo: hay camino", !p.isEmpty());
        check("rodeo: no atraviesa la pared (12 pasos: 4+4+4)",
                p.size() == 12);
        int[] end = walk(p, 0, 0);
        check("rodeo: termina en destino", end[0] == 4 && end[1] == 0);
        // Ninguna casilla del camino es pared.
        int x = 0;
        int y = 0;
        boolean steppedOnWall = false;
        for (Direction d : p) {
            x += d.dx;
            y += d.dy;
            if (!g.isWalkable(x, y)) steppedOnWall = true;
        }
        check("rodeo: ninguna casilla es pared", !steppedOnWall);
    }

    // ------------------------------------------------------------------
    // 3. Mapa sin salida ⇒ sin camino (M4)
    // ------------------------------------------------------------------

    private static void noExitMeansNoPath() {
        // Destino encerrado por paredes en las 4 casillas vecinas.
        CollisionGrid g = grid5(new int[][]{{3, 2}, {4, 1}, {4, 3}});
        // (4,2) queda rodeado por (3,2), (4,1) y (4,3) + borde.
        List<Direction> p = Pathfinder.findPath(g, 0, 0, 4, 2);
        check("sin salida: camino vacío", p.isEmpty());
        // Mapa partido en dos por una pared completa: sin camino.
        CollisionGrid split = grid5(new int[][]{
                {2, 0}, {2, 1}, {2, 2}, {2, 3}, {2, 4}});
        check("mapa partido: camino vacío",
                Pathfinder.findPath(split, 0, 2, 4, 2).isEmpty());
    }

    // ------------------------------------------------------------------
    // 4. Destino no transitable ⇒ sin camino (M4)
    // ------------------------------------------------------------------

    private static void unwalkableDestination() {
        CollisionGrid g = grid5(new int[][]{{4, 4}});
        check("destino pared: camino vacío",
                Pathfinder.findPath(g, 0, 0, 4, 4).isEmpty());
        byte[] water = new byte[25];
        for (int i = 0; i < water.length; i++) water[i] = (byte) CollisionPermission.FLOOR;
        water[4 * 5 + 4] = (byte) CollisionPermission.WATER;
        CollisionGrid gw = new CollisionGrid(1, 1, 5, 5, water);
        check("destino agua: camino vacío",
                Pathfinder.findPath(gw, 0, 0, 4, 4).isEmpty());
        check("destino fuera de la rejilla: camino vacío",
                Pathfinder.findPath(g, 0, 0, 5, 5).isEmpty());
        check("origen fuera de la rejilla: camino vacío",
                Pathfinder.findPath(g, -1, 0, 4, 4).isEmpty());
        check("sin rejilla: camino vacío",
                Pathfinder.findPath(null, 0, 0, 4, 4).isEmpty());
    }

    // ------------------------------------------------------------------
    // 5. Origen = destino
    // ------------------------------------------------------------------

    private static void alreadyThere() {
        CollisionGrid g = grid5(new int[][]{});
        check("ya en destino: camino vacío",
                Pathfinder.findPath(g, 2, 2, 2, 2).isEmpty());
    }

    // ------------------------------------------------------------------
    // 6. Recálculo tras cambio de mapa
    // ------------------------------------------------------------------

    private static void recalcAfterMapChange() {
        CollisionGrid mapA = grid5(new int[][]{});
        CollisionGrid mapB = new CollisionGrid(1, 2, 5, 5,
                mapACellsWithWall());
        List<Direction> pa = Pathfinder.findPath(mapA, 0, 0, 4, 0);
        List<Direction> pb = Pathfinder.findPath(mapB, 0, 0, 4, 0);
        check("recálculo: otro mapa, otro camino",
                !dirs(pa).equals(dirs(pb)));
        check("recálculo: el nuevo camino sigue llegando",
                walk(pb, 0, 0)[0] == 4 && walk(pb, 0, 0)[1] == 0);
    }

    private static byte[] mapACellsWithWall() {
        byte[] cells = new byte[25];
        for (int i = 0; i < cells.length; i++) cells[i] = (byte) CollisionPermission.FLOOR;
        cells[0 * 5 + 2] = (byte) CollisionPermission.WALL;
        cells[1 * 5 + 2] = (byte) CollisionPermission.WALL;
        return cells;
    }

    // ------------------------------------------------------------------
    // 7. Casilla transitable más cercana (M5)
    // ------------------------------------------------------------------

    private static void nearestWalkable() {
        CollisionGrid g = grid5(new int[][]{{2, 2}});
        int[] near = Pathfinder.nearestWalkable(g, 2, 2);
        check("cercana: hay casilla", near != null);
        check("cercana: es transitable", near != null && g.isWalkable(near[0], near[1]));
        check("cercana: a distancia 1", near != null
                && Math.abs(near[0] - 2) + Math.abs(near[1] - 2) == 1);
        int[] self = Pathfinder.nearestWalkable(g, 0, 0);
        check("cercana: si ya es transitable, es ella misma",
                self != null && self[0] == 0 && self[1] == 0);
        // Todo pared salvo una esquina: la encuentra.
        byte[] cells = new byte[25];
        for (int i = 0; i < cells.length; i++) cells[i] = (byte) CollisionPermission.WALL;
        cells[4 * 5 + 4] = (byte) CollisionPermission.FLOOR;
        CollisionGrid mostlyWall = new CollisionGrid(1, 1, 5, 5, cells);
        int[] far = Pathfinder.nearestWalkable(mostlyWall, 0, 0);
        check("cercana: encuentra la única transitable",
                far != null && far[0] == 4 && far[1] == 4);
        // Todo pared: null, sin inventar.
        byte[] allWall = new byte[25];
        for (int i = 0; i < allWall.length; i++) allWall[i] = (byte) CollisionPermission.WALL;
        CollisionGrid noFloor = new CollisionGrid(1, 1, 5, 5, allWall);
        check("cercana: sin transitable, null",
                Pathfinder.nearestWalkable(noFloor, 2, 2) == null);
        check("cercana: sin rejilla, null",
                Pathfinder.nearestWalkable(null, 2, 2) == null);
    }

    // ------------------------------------------------------------------
    // 8. Permiso de paso a pie
    // ------------------------------------------------------------------

    private static void permission() {
        check("suelo transitable", CollisionPermission.isWalkableOnFoot(0x00));
        check("hierba alta transitable", CollisionPermission.isWalkableOnFoot(0x18));
        check("pared bloqueada", !CollisionPermission.isWalkableOnFoot(0x07));
        check("agua bloqueada", !CollisionPermission.isWalkableOnFoot(0x29));
        check("desconocido bloquea (conservador)",
                !CollisionPermission.isWalkableOnFoot(0x42));
        CollisionGrid g = grid5(new int[][]{});
        check("rejilla: fuera de rango no es transitable",
                !g.isWalkable(-1, 0) && !g.isWalkable(5, 5));
        check("rejilla: celda fuera de rango es -1", g.cell(9, 9) == -1);
    }

    // ------------------------------------------------------------------
    // 9. Bits de cruceta
    // ------------------------------------------------------------------

    private static void dirBits() {
        check("UP limpia 0x40", Direction.UP.dirBits() == (0xF0 & ~0x40));
        check("DOWN limpia 0x80", Direction.DOWN.dirBits() == (0xF0 & ~0x80));
        check("LEFT limpia 0x20", Direction.LEFT.dirBits() == (0xF0 & ~0x20));
        check("RIGHT limpia 0x10", Direction.RIGHT.dirBits() == (0xF0 & ~0x10));
        check("opuesta de UP es DOWN", Direction.UP.opposite() == Direction.DOWN);
        check("opuesta de LEFT es RIGHT", Direction.LEFT.opposite() == Direction.RIGHT);
    }

    private static void check(String name, boolean ok) {
        checks++;
        System.out.println((ok ? "  OK   " : "  FALLO") + "  " + name);
        if (!ok) throw new AssertionError("Fallo: " + name);
    }
}
