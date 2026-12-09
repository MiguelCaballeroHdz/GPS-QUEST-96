package hosttest;

import com.gpsquest96.route.CollisionGrid;
import com.gpsquest96.route.CollisionPermission;
import com.gpsquest96.route.PathFollower;
import com.gpsquest96.route.Pathfinder;
import com.gpsquest96.route.Pathfinder.Direction;
import com.gpsquest96.route.UnstuckHandler;
import com.gpsquest96.route.UnstuckHandler.ButtonOutcome;
import com.gpsquest96.route.UnstuckHandler.ButtonPress;

import java.util.List;

/**
 * Host test de spec 019 slice 2 (auto-desatorar + botón Desatorar).
 * <p>
 * Sin Android, sin red y sin POCO: compila las clases reales
 * {@code com.gpsquest96.route.UnstuckHandler} y
 * {@code com.gpsquest96.route.PathFollower} contra stubs de Android.
 * <p>
 * Cubre (criterios 3 y 9 de la spec §6, verificables en host):
 *  1. Paso lateral (M6): primera dirección libre perpendicular a la
 *     del camino; nunca retroceder; null si las dos están bloqueadas.
 *  2. Una vez por atasco (M6): el intento se marca y solo se rearma
 *     cuando la posición ROM vuelve a cambiar.
 *  3. Paso atrás (M7): deshace la última dirección consumida; el
 *     siguiente paso real retoma el camino hacia adelante.
 *  4. Botón Desatorar (M7): con enfriamiento de 5 s entre usos; el
 *     enfriamiento solo corre cuando el paso se da; sin camino o sin
 *     paso que deshacer no hace nada.
 * <p>
 * No cubre (dispositivo): que el pulso lateral mueva de verdad al
 * sprite en el POCO ni que el recálculo se haga desde la casilla
 * esperada (criterio 9: sesión de calle).
 */
public class UnstuckHostTest {

    private static int checks = 0;

    public static void main(String[] args) {
        lateralStep();
        oncePerJam();
        stepBack();
        button();
        System.out.println("UNSTUCK HOST TEST OK (" + checks + " comprobaciones)");
    }

    private static CollisionGrid openGrid() {
        byte[] cells = new byte[25];
        for (int i = 0; i < cells.length; i++) cells[i] = (byte) CollisionPermission.FLOOR;
        return new CollisionGrid(1, 1, 5, 5, cells);
    }

    private static CollisionGrid gridWithWalls(int... walls) {
        byte[] cells = new byte[25];
        for (int i = 0; i < cells.length; i++) cells[i] = (byte) CollisionPermission.FLOOR;
        for (int i = 0; i + 1 < walls.length; i += 2) {
            cells[walls[i + 1] * 5 + walls[i]] = (byte) CollisionPermission.WALL;
        }
        return new CollisionGrid(1, 1, 5, 5, cells);
    }

    // ------------------------------------------------------------------
    // 1. Paso lateral (M6)
    // ------------------------------------------------------------------

    private static void lateralStep() {
        CollisionGrid g = openGrid();
        check("lateral UP en abierto: RIGHT (horario primero)",
                UnstuckHandler.lateralStep(g, 2, 2, Direction.UP) == Direction.RIGHT);
        check("lateral DOWN en abierto: LEFT (horario primero)",
                UnstuckHandler.lateralStep(g, 2, 2, Direction.DOWN) == Direction.LEFT);
        check("lateral LEFT en abierto: UP",
                UnstuckHandler.lateralStep(g, 2, 2, Direction.LEFT) == Direction.UP);
        check("lateral RIGHT en abierto: DOWN",
                UnstuckHandler.lateralStep(g, 2, 2, Direction.RIGHT) == Direction.DOWN);

        // Una perpendicular bloqueada: se toma la otra.
        CollisionGrid oneBlocked = gridWithWalls(3, 2); // RIGHT de (2,2) es pared
        check("lateral UP con RIGHT bloqueada: LEFT",
                UnstuckHandler.lateralStep(oneBlocked, 2, 2, Direction.UP)
                        == Direction.LEFT);
        CollisionGrid otherBlocked = gridWithWalls(1, 2); // LEFT de (2,2) es pared
        check("lateral UP con LEFT bloqueada: RIGHT",
                UnstuckHandler.lateralStep(otherBlocked, 2, 2, Direction.UP)
                        == Direction.RIGHT);

        // Las dos bloqueadas: no hay paso lateral (pausa + aviso).
        CollisionGrid bothBlocked = gridWithWalls(3, 2, 1, 2);
        check("lateral UP con las dos bloqueadas: null",
                UnstuckHandler.lateralStep(bothBlocked, 2, 2, Direction.UP) == null);

        // La dirección de avance bloqueada no impide el lateral.
        CollisionGrid aheadBlocked = gridWithWalls(2, 1); // UP de (2,2) es pared
        check("lateral UP con el frente bloqueado: RIGHT",
                UnstuckHandler.lateralStep(aheadBlocked, 2, 2, Direction.UP)
                        == Direction.RIGHT);

        // Sin dirección de referencia: primera transitable en orden fijo.
        check("lateral sin referencia en abierto: UP",
                UnstuckHandler.lateralStep(g, 2, 2, null) == Direction.UP);
        check("lateral sin referencia con UP bloqueada: DOWN",
                UnstuckHandler.lateralStep(aheadBlocked, 2, 2, null) == Direction.DOWN);

        // Borde del mapa: fuera de la rejilla no es transitable.
        check("lateral UP en (0,0): RIGHT (LEFT fuera)",
                UnstuckHandler.lateralStep(g, 0, 0, Direction.UP) == Direction.RIGHT);
        check("lateral LEFT en (0,0): DOWN (UP y LEFT fuera)",
                UnstuckHandler.lateralStep(g, 0, 0, Direction.LEFT) == Direction.DOWN);

        // Sin rejilla no hay lateral (M4).
        check("lateral sin rejilla: null",
                UnstuckHandler.lateralStep(null, 2, 2, Direction.UP) == null);
    }

    // ------------------------------------------------------------------
    // 2. Una vez por atasco (M6)
    // ------------------------------------------------------------------

    private static void oncePerJam() {
        CollisionGrid g = openGrid();
        List<Direction> path = Pathfinder.findPath(g, 0, 0, 3, 0);
        PathFollower f = new PathFollower(g, path, 0, 0, 3, 0);
        check("atasco nuevo: sin intento", !f.hasUnstickAttempt());
        f.noteRomPosition(0, 0, 1000);
        check("a los 2 s: no atascado", !f.isStuck(3000));
        check("a los 3 s: atascado", f.isStuck(4000));
        check("atascado: sigue sin intento", !f.hasUnstickAttempt());
        f.markUnstickAttempted();
        check("tras marcar: intento hecho", f.hasUnstickAttempt());
        // Misma casilla: el intento no se rearma solo.
        f.noteRomPosition(0, 0, 5000);
        check("misma casilla: intento sigue marcado", f.hasUnstickAttempt());
        check("misma casilla: sigue atascado", f.isStuck(8000));
        // El sprite se mueve: el atasco terminó y el intento se rearma.
        f.noteRomPosition(1, 0, 8000);
        check("tras moverse: intento rearmado", !f.hasUnstickAttempt());
        check("tras moverse: no atascado", !f.isStuck(8500));
    }

    // ------------------------------------------------------------------
    // 3. Paso atrás por el camino (M7)
    // ------------------------------------------------------------------

    private static void stepBack() {
        CollisionGrid g = openGrid();
        List<Direction> path = Pathfinder.findPath(g, 0, 0, 3, 0);
        PathFollower f = new PathFollower(g, path, 0, 0, 3, 0);
        check("sin consumir: nextDirection RIGHT", f.nextDirection() == Direction.RIGHT);
        check("sin consumir: lastDirection null", f.lastDirection() == null);
        check("sin consumir: stepBack null", f.stepBack() == null);
        check("peek no consume", f.remaining() == 3);
        check("paso 1: RIGHT", f.consumeStep() == Direction.RIGHT);
        check("tras 1 paso: lastDirection RIGHT", f.lastDirection() == Direction.RIGHT);
        check("paso 2: RIGHT", f.consumeStep() == Direction.RIGHT);
        check("tras 2 pasos: casilla (2,0)",
                f.currentTile()[0] == 2 && f.currentTile()[1] == 0);
        check("stepBack: LEFT (opuesta al último paso)",
                f.stepBack() == Direction.LEFT);
        check("tras stepBack: quedan 2 direcciones", f.remaining() == 2);
        check("tras stepBack: casilla (1,0)",
                f.currentTile()[0] == 1 && f.currentTile()[1] == 0);
        check("el siguiente paso retoma el camino: RIGHT",
                f.consumeStep() == Direction.RIGHT);
        check("stepBack: LEFT", f.stepBack() == Direction.LEFT);
        check("stepBack: LEFT", f.stepBack() == Direction.LEFT);
        check("sin pasos consumidos: stepBack null", f.stepBack() == null);
        check("sin pasos consumidos: lastDirection null", f.lastDirection() == null);
    }

    // ------------------------------------------------------------------
    // 4. Botón Desatorar (M7)
    // ------------------------------------------------------------------

    private static void button() {
        UnstuckHandler h = new UnstuckHandler();
        check("botón sin seguidor: NO_PATH",
                h.pressButton(null, 10000).outcome == ButtonOutcome.NO_PATH);

        CollisionGrid g = openGrid();
        List<Direction> path = Pathfinder.findPath(g, 0, 0, 3, 0);
        PathFollower f = new PathFollower(g, path, 0, 0, 3, 0);
        ButtonPress noStep = h.pressButton(f, 10000);
        check("botón sin pasos consumidos: NO_STEP",
                noStep.outcome == ButtonOutcome.NO_STEP);
        check("intento fallido: no arranca el enfriamiento",
                h.cooldownRemainingMs(10000) == 0);

        f.consumeStep();
        f.consumeStep();
        f.consumeStep();
        ButtonPress first = h.pressButton(f, 10000);
        check("botón con 3 pasos: STEPPED_BACK",
                first.outcome == ButtonOutcome.STEPPED_BACK);
        check("botón: dirección LEFT (atrás por el camino)",
                first.direction == Direction.LEFT);
        check("botón: enfriamiento 5000 ms tras el uso",
                h.cooldownRemainingMs(10000) == UnstuckHandler.BUTTON_COOLDOWN_MS);
        check("botón: quedan 3000 ms a los 2 s",
                h.cooldownRemainingMs(12000) == 3000);
        ButtonPress cooling = h.pressButton(f, 12000);
        check("botón en enfriamiento: COOLDOWN",
                cooling.outcome == ButtonOutcome.COOLDOWN);
        check("botón en enfriamiento: quedan 3000 ms",
                cooling.cooldownRemainingMs == 3000);
        check("botón en enfriamiento: sin dirección", cooling.direction == null);
        check("botón en enfriamiento: no consume paso", f.remaining() == 1);
        check("intento en enfriamiento: no alarga el enfriamiento",
                h.cooldownRemainingMs(12000) == 3000);
        ButtonPress second = h.pressButton(f, 15000);
        check("botón tras el enfriamiento: STEPPED_BACK",
                second.outcome == ButtonOutcome.STEPPED_BACK);
        check("botón tras el enfriamiento: LEFT", second.direction == Direction.LEFT);
        check("botón: enfriamiento rearrancado",
                h.cooldownRemainingMs(15000) == UnstuckHandler.BUTTON_COOLDOWN_MS);
        ButtonPress third = h.pressButton(f, 20000);
        check("botón tras 5 s: STEPPED_BACK",
                third.outcome == ButtonOutcome.STEPPED_BACK);
        ButtonPress empty = h.pressButton(f, 25000);
        check("botón sin pasos que deshacer: NO_STEP",
                empty.outcome == ButtonOutcome.NO_STEP);
        check("botón sin pasos: no arranca enfriamiento",
                h.cooldownRemainingMs(25000) == 0);
    }

    private static void check(String name, boolean ok) {
        checks++;
        System.out.println((ok ? "  OK   " : "  FALLO") + "  " + name);
        if (!ok) throw new AssertionError("Fallo: " + name);
    }
}
