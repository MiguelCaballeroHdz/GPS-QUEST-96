package hosttest;

import com.gpsquest96.route.CollisionGrid;
import com.gpsquest96.route.CollisionPermission;
import com.gpsquest96.route.PathFollower;
import com.gpsquest96.route.Pathfinder;
import com.gpsquest96.route.Pathfinder.Direction;

import java.util.List;

/**
 * Host test de spec 019 slice 1 (seguidor del camino).
 * <p>
 * Sin Android, sin red y sin POCO: compila la clase real
 * {@code com.gpsquest96.route.PathFollower} contra stubs de Android.
 * <p>
 * Cubre (criterio 2 de la spec §6, verificable en host):
 *  1. Un paso real consume una dirección del camino (M3).
 *  2. Sin camino, el paso no mueve nada (M3: el sprite espera).
 *  3. Al terminar el camino, el siguiente paso no devuelve dirección.
 *  4. Cambio de mapa invalida el camino (recálculo, §3.4).
 *  5. Señal de atasco (M6): pasos sin cambio de posición ROM durante
 *     más de 3 s; el movimiento rearma la señal (el auto-desatorar es
 *     el slice 2, aquí solo se verifica la señal).
 * <p>
 * No cubre (dispositivo): que el sprite avance de verdad una casilla
 * por paso en el POCO (criterio 8: sesión de calle).
 */
public class PathFollowerHostTest {

    private static int checks = 0;

    public static void main(String[] args) {
        consumeOneDirectionPerStep();
        noPathMeansNoMovement();
        finishedPath();
        mapChangeInvalidates();
        stuckSignal();
        System.out.println("PATH FOLLOWER HOST TEST OK (" + checks + " comprobaciones)");
    }

    private static CollisionGrid openGrid() {
        byte[] cells = new byte[25];
        for (int i = 0; i < cells.length; i++) cells[i] = (byte) CollisionPermission.FLOOR;
        return new CollisionGrid(1, 1, 5, 5, cells);
    }

    // ------------------------------------------------------------------
    // 1. Un paso real = una dirección (M3)
    // ------------------------------------------------------------------

    private static void consumeOneDirectionPerStep() {
        CollisionGrid g = openGrid();
        List<Direction> path = Pathfinder.findPath(g, 0, 0, 3, 0);
        PathFollower f = new PathFollower(g, path, 0, 0, 3, 0);
        check("seguidor: 3 direcciones pendientes", f.remaining() == 3);
        check("paso 1: RIGHT", f.consumeStep() == Direction.RIGHT);
        check("paso 2: RIGHT", f.consumeStep() == Direction.RIGHT);
        int[] tile = f.currentTile();
        check("tras 2 pasos, casilla (2,0)", tile[0] == 2 && tile[1] == 0);
        check("paso 3: RIGHT", f.consumeStep() == Direction.RIGHT);
        check("camino terminado", f.isFinished());
        check("quedan 0 direcciones", f.remaining() == 0);
        tile = f.currentTile();
        check("casilla final = destino", tile[0] == 3 && tile[1] == 0);
    }

    // ------------------------------------------------------------------
    // 2. Sin camino, el paso no mueve nada (M3)
    // ------------------------------------------------------------------

    private static void noPathMeansNoMovement() {
        CollisionGrid g = openGrid();
        PathFollower f = new PathFollower(g,
                Pathfinder.findPath(g, 0, 0, 0, 0), 0, 0, 0, 0);
        check("sin camino: consumeStep null", f.consumeStep() == null);
        check("sin camino: terminado desde el inicio", f.isFinished());
    }

    // ------------------------------------------------------------------
    // 3. Al terminar, el siguiente paso no devuelve dirección
    // ------------------------------------------------------------------

    private static void finishedPath() {
        CollisionGrid g = openGrid();
        List<Direction> path = Pathfinder.findPath(g, 0, 0, 1, 0);
        PathFollower f = new PathFollower(g, path, 0, 0, 1, 0);
        check("único paso: RIGHT", f.consumeStep() == Direction.RIGHT);
        check("segundo paso: null", f.consumeStep() == null);
        check("tercer paso: null", f.consumeStep() == null);
    }

    // ------------------------------------------------------------------
    // 4. Cambio de mapa invalida el camino
    // ------------------------------------------------------------------

    private static void mapChangeInvalidates() {
        CollisionGrid g = openGrid();
        List<Direction> path = Pathfinder.findPath(g, 0, 0, 3, 0);
        PathFollower f = new PathFollower(g, path, 0, 0, 3, 0);
        check("mismo mapa: vigente", !f.isStaleForMap(1, 1));
        check("otro mapa: obsoleto", f.isStaleForMap(1, 2));
        check("otro grupo: obsoleto", f.isStaleForMap(2, 1));
        check("destino guardado", f.destX() == 3 && f.destY() == 0);
        check("rejilla guardada", f.grid() == g);
    }

    // ------------------------------------------------------------------
    // 5. Señal de atasco (M6, el desatorar es el slice 2)
    // ------------------------------------------------------------------

    private static void stuckSignal() {
        CollisionGrid g = openGrid();
        List<Direction> path = Pathfinder.findPath(g, 0, 0, 3, 0);
        PathFollower f = new PathFollower(g, path, 0, 0, 3, 0);
        check("sin posición ROM: -1", f.millisWithoutRomMovement(1000) == -1);
        check("sin posición ROM: no atascado", !f.isStuck(100000));
        f.noteRomPosition(0, 0, 1000);
        check("a los 2 s: no atascado", !f.isStuck(3000));
        check("a los 2999 ms: no atascado", !f.isStuck(3999));
        check("a los 3000 ms: atascado", f.isStuck(4000));
        check("a los 10 s: atascado", f.isStuck(11000));
        // El sprite se mueve: la señal se rearma.
        f.noteRomPosition(1, 0, 11000);
        check("tras moverse: no atascado", !f.isStuck(11500));
        check("tras moverse: 500 ms quieto", f.millisWithoutRomMovement(11500) == 500);
        // Misma posición: el temporizador no se rearma.
        f.noteRomPosition(1, 0, 12000);
        check("misma casilla: sigue contando desde el movimiento",
                f.millisWithoutRomMovement(14000) == 3000);
        check("misma casilla 3 s: atascado", f.isStuck(14000));
    }

    private static void check(String name, boolean ok) {
        checks++;
        System.out.println((ok ? "  OK   " : "  FALLO") + "  " + name);
        if (!ok) throw new AssertionError("Fallo: " + name);
    }
}
