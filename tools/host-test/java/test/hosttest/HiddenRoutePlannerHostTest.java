package hosttest;

import com.gpsquest96.route.CollisionGrid;
import com.gpsquest96.route.CollisionPermission;
import com.gpsquest96.route.HiddenRoutePlanner;
import com.gpsquest96.route.Pathfinder.Direction;

/**
 * Host test de la ruta oculta (opcion 1 de Miguel, 2026-12-23):
 * destino de borde/salida en direccion rumbo+Meta por BFS sobre la
 * rejilla, sin camino dibujado y sin ruta inventada (M4). No cubre
 * dispositivo: salir de la zona en el POCO es el gate de Miguel.
 */
public class HiddenRoutePlannerHostTest {

    private static int checks = 0;

    public static void main(String[] args) {
        desiredBearing();
        initialBearing();
        mazeExitNorthEast();
        blockedCellAvoided();
        noRouteCases();
        recalcPolicy();
        System.out.println("HIDDEN ROUTE PLANNER HOST TEST OK ("
                + checks + " comprobaciones)");
    }

    private static void check(boolean ok, String name) {
        checks++;
        if (!ok) throw new AssertionError("FALLO: " + name);
    }

    // Laberinto 9x7: '#' pared, '.' suelo.
    private static CollisionGrid maze() {
        String[] rows = {
                "....#....",
                ".##.#.##.",
                ".#..#.#..",
                ".#.###.#.",
                ".#.....#.",
                ".#####.#.",
                "....#....",
        };
        byte[] cells = new byte[9 * 7];
        for (int y = 0; y < 7; y++) {
            for (int x = 0; x < 9; x++) {
                cells[y * 9 + x] = (byte) (rows[y].charAt(x) == '#'
                        ? CollisionPermission.WALL
                        : CollisionPermission.FLOOR);
            }
        }
        return new CollisionGrid(1, 1, 9, 7, cells);
    }

    private static void desiredBearing() {
        check(Float.isNaN(HiddenRoutePlanner.desiredBearingDeg(
                false, 0f, Float.NaN)), "sin rumbo ni Meta: NaN");
        check(Math.abs(HiddenRoutePlanner.desiredBearingDeg(
                true, 90f, Float.NaN) - 90f) < 0.01f,
                "solo rumbo: manda el rumbo");
        check(Math.abs(HiddenRoutePlanner.desiredBearingDeg(
                false, 0f, 270f) - 270f) < 0.01f,
                "solo Meta: manda la Meta");
        float both = HiddenRoutePlanner.desiredBearingDeg(true, 0f, 90f);
        check(both > 0f && both < 45f,
                "rumbo N + Meta E: sesgo al rumbo, no diagonal plena");
        float behind = HiddenRoutePlanner.desiredBearingDeg(true, 0f, 180f);
        check(Math.abs(behind) < 0.01f,
                "Meta detras: manda la caminata del jugador");
    }

    private static void initialBearing() {
        check(Math.abs(HiddenRoutePlanner.initialBearingDeg(
                19.5, -96.9, 19.6, -96.9)) < 0.01f, "meta al norte: 0");
        check(Math.abs(HiddenRoutePlanner.initialBearingDeg(
                19.5, -96.9, 19.5, -96.8) - 90f) < 0.5f, "meta al este: 90");
        check(Float.isNaN(HiddenRoutePlanner.initialBearingDeg(
                19.5, -96.9, 19.5, -96.9)), "mismo punto: NaN");
    }

    private static void mazeExitNorthEast() {
        CollisionGrid g = maze();
        HiddenRoutePlanner.Plan plan = HiddenRoutePlanner.plan(
                g, 0, 6, 45f, -1, -1);
        check(plan != null, "laberinto NE: hay ruta oculta");
        check(plan.destX == 8 || plan.destY == 0,
                "destino en borde norte o este (salida)");
        int x = 0;
        int y = 6;
        for (Direction d : plan.path) {
            x += d.dx;
            y += d.dy;
            check(g.isWalkable(x, y),
                    "ningun paso atraviesa pared en (" + x + "," + y + ")");
        }
        check(x == plan.destX && y == plan.destY,
                "el camino llega al destino elegido");
        check(plan.path.size() >= 8,
                "travesia larga, no desatasco en el sitio");
    }

    private static void blockedCellAvoided() {
        CollisionGrid g = maze();
        HiddenRoutePlanner.Plan first = HiddenRoutePlanner.plan(
                g, 0, 6, 45f, -1, -1);
        Direction d0 = first.path.get(0);
        int bx = d0.dx;
        int by = 6 + d0.dy;
        HiddenRoutePlanner.Plan plan = HiddenRoutePlanner.plan(
                g, 0, 6, 45f, bx, by);
        check(plan != null, "con casilla bloqueada sigue habiendo ruta");
        int x = 0;
        int y = 6;
        for (Direction d : plan.path) {
            x += d.dx;
            y += d.dy;
            check(!(x == bx && y == by),
                    "recalculo de atasco evita la casilla bloqueada");
        }
    }

    private static void noRouteCases() {
        CollisionGrid g = maze();
        check(HiddenRoutePlanner.plan(null, 0, 6, 45f, -1, -1) == null,
                "sin rejilla: sin ruta (M4)");
        check(HiddenRoutePlanner.plan(g, 0, 6, Float.NaN, -1, -1) == null,
                "sin rumbo: sin ruta inventada");
        // Esquina noreste mirando fuera del mapa: nada avanza al NE.
        check(HiddenRoutePlanner.plan(g, 8, 0, 45f, -1, -1) == null,
                "en el borde mirando fuera: sin destino");
    }

    private static void recalcPolicy() {
        HiddenRoutePlanner.Policy p = new HiddenRoutePlanner.Policy();
        check(p.decide(false, 7, 0f) == HiddenRoutePlanner.Reason.NEW,
                "sin ruta: NEW");
        p.noteRoute(7, 0f);
        check(p.decide(true, 7, 10f) == HiddenRoutePlanner.Reason.NONE,
                "rumbo parecido: no recalcula");
        check(p.decide(true, 8, 0f)
                == HiddenRoutePlanner.Reason.MAP_CHANGED,
                "mapa nuevo: recalcula");
        check(p.decide(true, 7, 90f) == HiddenRoutePlanner.Reason.NONE,
                "giro de un sync: aun no sostenido");
        check(p.decide(true, 7, 95f) == HiddenRoutePlanner.Reason.TURN,
                "giro sostenido 2 syncs: recalcula");
        check(p.decide(false, 7, 95f)
                == HiddenRoutePlanner.Reason.FINISHED,
                "ruta consumida: FINISHED");
        p.clear();
        check(p.decide(false, 7, 95f) == HiddenRoutePlanner.Reason.NEW,
                "tras clear: NEW");
    }
}
