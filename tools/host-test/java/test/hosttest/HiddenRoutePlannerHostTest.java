package hosttest;

import com.gpsquest96.route.CollisionGrid;
import com.gpsquest96.route.CollisionPermission;
import com.gpsquest96.route.HiddenRoutePlanner;
import com.gpsquest96.route.Pathfinder;
import com.gpsquest96.route.Pathfinder.Direction;

import java.util.List;

/**
 * Host test de la ruta oculta de Vista Juego (opcion 1 de Miguel,
 * 2026-12-23): destino oculto por BFS sobre la rejilla, sin dibujar
 * camino y sin direccion inventada.
 * <p>
 * Cubre: laberinto con entrada/salida (el destino sale por el hueco,
 * no contra la pared), sin avance posible = sin destino (M4),
 * combinacion rumbo+Meta, rumbo a la Meta desde posiciones reales y
 * recalculo por giro sostenido.
 * <p>
 * No cubre (dispositivo): salir de la zona atrapada en el POCO de
 * Miguel caminando en GPS Real; eso lo cierra su gate en calle.
 */
public class HiddenRoutePlannerHostTest {

    private static int checks = 0;

    public static void main(String[] args) {
        mazeExitEast();
        noAdvanceNoDestination();
        northDestination();
        combineBearings();
        bearingToMeta();
        recalcForTurn();
        System.out.println("HIDDEN ROUTE PLANNER HOST TEST OK ("
                + checks + " comprobaciones)");
    }

    private static void check(String name, boolean ok) {
        checks++;
        if (!ok) throw new AssertionError("FALLO: " + name);
    }

    // Rejilla w x h de suelo con las paredes pedidas (x, y).
    private static CollisionGrid grid(int w, int h, int[][] walls) {
        byte[] cells = new byte[w * h];
        for (int i = 0; i < cells.length; i++) {
            cells[i] = (byte) CollisionPermission.FLOOR;
        }
        for (int[] wall : walls) {
            cells[wall[1] * w + wall[0]] = (byte) CollisionPermission.WALL;
        }
        return new CollisionGrid(1, 1, w, h, cells);
    }

    private static int[] walk(List<Direction> path, int x, int y) {
        for (Direction d : path) {
            x += d.dx;
            y += d.dy;
        }
        return new int[]{x, y};
    }

    // Laberinto: pared vertical en x=4 con un solo hueco en y=6.
    // Caminando al este desde (1,1), el destino oculto debe ser el
    // borde este y el camino BFS debe bajar al hueco y salir, sin
    // empujar contra la pared ni regresar por sus pasos.
    private static void mazeExitEast() {
        int[][] walls = new int[8][];
        int n = 0;
        for (int y = 0; y < 9; y++) {
            if (y != 6) walls[n++] = new int[]{4, y};
        }
        CollisionGrid g = grid(9, 9, walls);
        int[] dest = HiddenRoutePlanner.chooseDestination(g, 1, 1, 90f);
        check("laberinto: hay destino al este", dest != null);
        check("laberinto: destino en el borde este",
                dest != null && dest[0] == 8);
        List<Direction> path = Pathfinder.findPath(g, 1, 1, dest[0], dest[1]);
        check("laberinto: camino BFS existe", !path.isEmpty());
        int[] end = walk(path, 1, 1);
        check("laberinto: el camino llega al destino",
                end[0] == dest[0] && end[1] == dest[1]);
        boolean throughGap = false;
        int x = 1;
        int y = 1;
        for (Direction d : path) {
            x += d.dx;
            y += d.dy;
            if (x == 4 && y == 6) throughGap = true;
            check("laberinto: ningun paso pisa pared", g.isWalkable(x, y));
        }
        check("laberinto: sale por el hueco (entrada/salida)", throughGap);
    }

    // Encerrado sin avance en la direccion deseada: sin destino,
    // nunca ruta inventada (M4). Sin rejilla o sin direccion: igual.
    private static void noAdvanceNoDestination() {
        // Columna unica vertical: al este no hay avance posible.
        int[][] walls = new int[10][];
        int n = 0;
        for (int y = 0; y < 5; y++) {
            walls[n++] = new int[]{0, y};
            walls[n++] = new int[]{2, y};
        }
        CollisionGrid g = grid(3, 5, walls);
        check("sin avance al este: sin destino",
                HiddenRoutePlanner.chooseDestination(g, 1, 2, 90f) == null);
        check("sin rejilla: sin destino",
                HiddenRoutePlanner.chooseDestination(null, 1, 2, 90f) == null);
        check("sin direccion (NaN): sin destino",
                HiddenRoutePlanner.chooseDestination(g, 1, 2, Float.NaN) == null);
        check("origen fuera de la rejilla: sin destino",
                HiddenRoutePlanner.chooseDestination(g, 9, 2, 0f) == null);
    }

    // Al norte el destino es el borde norte (y=0), no el sur.
    private static void northDestination() {
        CollisionGrid g = grid(7, 7, new int[][]{});
        int[] dest = HiddenRoutePlanner.chooseDestination(g, 3, 5, 0f);
        check("norte: destino en el borde norte",
                dest != null && dest[1] == 0);
        int[] south = HiddenRoutePlanner.chooseDestination(g, 3, 1, 180f);
        check("sur: destino en el borde sur",
                south != null && south[1] == 6);
    }

    private static void combineBearings() {
        check("sin rumbo ni Meta: NaN, no se inventa",
                Float.isNaN(HiddenRoutePlanner.combineBearings(
                        false, 0f, false, 0f)));
        check("solo rumbo: manda el rumbo",
                Math.abs(HiddenRoutePlanner.combineBearings(
                        true, 90f, false, 0f) - 90f) < 1e-4);
        check("solo Meta: manda la Meta",
                Math.abs(HiddenRoutePlanner.combineBearings(
                        false, 0f, true, 270f) - 270f) < 1e-4);
        float both = HiddenRoutePlanner.combineBearings(true, 0f, true, 90f);
        check("rumbo norte + Meta este: entre ambos, mas cerca del rumbo",
                both > 0f && both < 45f);
        float opposite = HiddenRoutePlanner.combineBearings(
                true, 90f, true, 270f);
        check("Meta opuesta: el caminar del jugador manda (este)",
                Math.abs(opposite - 90f) < 1e-4);
    }

    private static void bearingToMeta() {
        double lat = 19.54;
        double lon = -96.92;
        float north = HiddenRoutePlanner.bearingTo(
                lat, lon, lat + 0.01, lon);
        check("Meta al norte: rumbo ~0", Math.abs(north) < 1.0f);
        float east = HiddenRoutePlanner.bearingTo(
                lat, lon, lat, lon + 0.01);
        check("Meta al este: rumbo ~90", Math.abs(east - 90f) < 1.0f);
        check("Meta encima: NaN, sin direccion inventada",
                Float.isNaN(HiddenRoutePlanner.bearingTo(lat, lon, lat, lon)));
    }

    private static void recalcForTurn() {
        check("giro 90 sostenido: recalcular",
                HiddenRoutePlanner.shouldRecalcForTurn(0f, 90f, 2));
        check("giro 90 de un solo sync: aun no (sostenido)",
                !HiddenRoutePlanner.shouldRecalcForTurn(0f, 90f, 1));
        check("giro chico sostenido: no recalcular",
                !HiddenRoutePlanner.shouldRecalcForTurn(0f, 30f, 5));
        check("sin ruta planificada: no es giro, se planifica",
                !HiddenRoutePlanner.shouldRecalcForTurn(Float.NaN, 90f, 5));
        check("diferencia angular cruza el 360",
                Math.abs(HiddenRoutePlanner.angularDiff(350f, 10f) - 20f)
                        < 1e-4);
    }
}
