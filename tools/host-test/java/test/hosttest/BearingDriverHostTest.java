package hosttest;

import com.gpsquest96.route.BearingDriver;
import com.gpsquest96.route.BearingDriver.Action;
import com.gpsquest96.route.BearingDriver.Output;
import com.gpsquest96.route.Pathfinder.Direction;

/**
 * Host test de la spec 021 (conductor por rumbo sin atasco retenido).
 *
 * Cubre los criterios host de la spec: histeresis de cardinal (el
 * temblor diagonal no alterna y el giro real cambia en <= 2 syncs),
 * anti-atasco (3 s sin cambio de posicion ROM con movimiento real
 * dispara liberacion + perpendicular una sola vez por atasco; sin
 * movimiento real no dispara) y sin rumbo valido no hay cardinal.
 * Mas la pausa tras atasco doble y su despertar con cambio de rumbo.
 */
public class BearingDriverHostTest {

    private static int checks = 0;

    private static void check(boolean cond, String what) {
        checks++;
        if (!cond) throw new AssertionError("FALLO: " + what);
    }

    private static Output tick(BearingDriver d, long nowMs, float bearing,
            boolean moving, int romX, int romY) {
        return d.tick(nowMs, true, bearing, moving, true, romX, romY, 1);
    }

    private static boolean presses(Output out, Direction dir) {
        return out.action == Action.PRESS && out.direction == dir;
    }

    public static void main(String[] args) {
        // Cuadrantes dominantes (mismos que la cruceta historica).
        check(BearingDriver.dominant(0f) == Direction.UP, "0 -> UP");
        check(BearingDriver.dominant(44f) == Direction.UP, "44 -> UP");
        check(BearingDriver.dominant(45f) == Direction.RIGHT, "45 -> RIGHT");
        check(BearingDriver.dominant(180f) == Direction.DOWN, "180 -> DOWN");
        check(BearingDriver.dominant(270f) == Direction.LEFT, "270 -> LEFT");
        check(BearingDriver.dominant(359f) == Direction.UP, "359 -> UP");

        // Criterio 1a: oscilacion +-5 sobre la frontera 45 no alterna.
        BearingDriver d = new BearingDriver();
        check(presses(tick(d, 0, 40f, true, 5, 5), Direction.UP), "arranca UP");
        check(presses(tick(d, 1000, 50f, true, 5, 4), Direction.UP),
                "50 (5 tras la frontera): retiene UP");
        check(presses(tick(d, 2000, 40f, true, 5, 3), Direction.UP), "40: UP");
        check(presses(tick(d, 3000, 50f, true, 5, 2), Direction.UP),
                "50 otra vez: sigue UP, sin alternar");
        check(presses(tick(d, 4000, 40f, true, 5, 1), Direction.UP), "40: UP");
        check(d.retainedDirection() == Direction.UP, "retenida UP (indicador R5)");

        // Criterio 1b: sostenido 2 syncs cambia aunque no haya margen.
        check(presses(tick(d, 5000, 50f, true, 5, 0), Direction.UP),
                "50 primer sync: aun UP");
        check(presses(tick(d, 6000, 50f, true, 6, 0), Direction.RIGHT),
                "50 segundo sync: cambia a RIGHT");

        // Criterio 1c: giro real de 90 cambia en el mismo sync (margen).
        BearingDriver turn = new BearingDriver();
        check(presses(tick(turn, 0, 0f, true, 5, 5), Direction.UP), "norte UP");
        check(presses(tick(turn, 1000, 90f, true, 6, 5), Direction.RIGHT),
                "giro 90: RIGHT en 1 sync");
        check(presses(tick(turn, 2000, 270f, true, 5, 5), Direction.LEFT),
                "giro 180: LEFT en 1 sync");

        // Criterio 3: sin rumbo valido no hay cardinal (nada de 180).
        BearingDriver noBearing = new BearingDriver();
        Output out = noBearing.tick(0, false, 180f, true, true, 5, 5, 1);
        check(out.action == Action.RELEASE, "sin rumbo: cruceta liberada");
        check(noBearing.retainedDirection() == null, "sin rumbo: sin retenida");
        check(presses(tick(noBearing, 1000, 90f, true, 6, 5), Direction.RIGHT),
                "con rumbo despues: adopta RIGHT limpio");
        out = noBearing.tick(2000, false, 0f, true, true, 6, 5, 1);
        check(out.action == Action.RELEASE, "rumbo perdido: libera, no inventa");

        // Sin movimiento real no hay cardinal ni anti-atasco.
        BearingDriver still = new BearingDriver();
        check(presses(tick(still, 0, 0f, true, 5, 5), Direction.UP), "camina UP");
        out = tick(still, 1000, 0f, false, 5, 5);
        check(out.action == Action.RELEASE, "parado: libera");
        out = tick(still, 9000, 0f, false, 5, 5);
        check(out.action == Action.RELEASE, "parado 8 s: no dispara anti-atasco");

        // Criterio 2: 3 s sin cambio ROM con cardinal y movimiento
        // dispara liberacion 300 ms + perpendicular hacia el rumbo.
        BearingDriver stuck = new BearingDriver();
        check(presses(tick(stuck, 0, 40f, true, 5, 5), Direction.UP),
                "atasco: arranca UP con rumbo 40");
        check(presses(tick(stuck, 1000, 40f, true, 5, 5), Direction.UP), "1 s quieto");
        check(presses(tick(stuck, 2000, 40f, true, 5, 5), Direction.UP), "2 s quieto");
        out = tick(stuck, 3000, 40f, true, 5, 5);
        check(out.action == Action.RELEASE, "3 s quieto: libera la cruceta");
        check(out.wakeAtMs == 3300, "despertar a los 300 ms de liberacion");
        out = tick(stuck, 3100, 40f, true, 5, 5);
        check(out.action == Action.RELEASE && out.wakeAtMs == 3300,
                "durante la liberacion sigue liberada");
        out = tick(stuck, 3300, 40f, true, 5, 5);
        check(presses(out, Direction.RIGHT),
                "perpendicular hacia el rumbo 40 (NE): RIGHT, nunca retroceder");

        // La perpendicular mueve al sprite: atasco resuelto, vuelve
        // la cardinal del rumbo por histeresis.
        out = tick(stuck, 4000, 40f, true, 6, 5);
        check(presses(out, Direction.UP), "ROM se movio: retoma UP");
        check(presses(tick(stuck, 5000, 40f, true, 6, 4), Direction.UP),
                "sigue caminando UP");

        // Una sola vez por atasco: si la perpendicular tambien
        // bloquea 3 s, pausa (no repite la perpendicular).
        BearingDriver doubleStuck = new BearingDriver();
        tick(doubleStuck, 0, 40f, true, 5, 5);
        tick(doubleStuck, 3000, 40f, true, 5, 5);
        check(presses(tick(doubleStuck, 3300, 40f, true, 5, 5), Direction.RIGHT),
                "doble atasco: perpendicular RIGHT");
        check(presses(tick(doubleStuck, 5000, 40f, true, 5, 5), Direction.RIGHT),
                "perpendicular aun en su ventana");
        out = tick(doubleStuck, 6300, 40f, true, 5, 5);
        check(out.action == Action.PAUSED, "perpendicular bloqueada: pausa R3");
        check(doubleStuck.isPaused(), "conductor pausado");
        out = tick(doubleStuck, 7300, 50f, true, 5, 5);
        check(out.action == Action.PAUSED, "rumbo parecido: sigue pausado");
        out = tick(doubleStuck, 8300, 130f, true, 5, 5);
        check(presses(out, Direction.RIGHT),
                "rumbo cambio >= 45: despierta y conduce RIGHT");

        // Perpendicular hacia el rumbo: empate en cardinal exacta
        // va horaria (orden fijo de la 019); con rumbo al otro lado
        // va la otra. Nunca la opuesta (retroceder).
        check(BearingDriver.perpendicularToward(Direction.UP, 0f) == Direction.RIGHT,
                "UP con rumbo 0: RIGHT (horaria)");
        check(BearingDriver.perpendicularToward(Direction.UP, 350f) == Direction.LEFT,
                "UP con rumbo 350: LEFT");
        check(BearingDriver.perpendicularToward(Direction.DOWN, 180f) == Direction.LEFT,
                "DOWN con rumbo 180: LEFT (horaria)");
        check(BearingDriver.perpendicularToward(Direction.LEFT, 270f) == Direction.UP,
                "LEFT con rumbo 270: UP (horaria)");
        check(BearingDriver.perpendicularToward(Direction.RIGHT, 90f) == Direction.DOWN,
                "RIGHT con rumbo 90: DOWN (horaria)");

        // Sin posicion ROM no hay deteccion de atasco, pero la
        // histeresis conduce igual.
        BearingDriver noRom = new BearingDriver();
        out = noRom.tick(0, true, 0f, true, false, 0, 0, 0);
        check(presses(out, Direction.UP), "sin ROM: conduce UP");
        out = noRom.tick(10000, true, 0f, true, false, 0, 0, 0);
        check(presses(out, Direction.UP), "sin ROM 10 s: no inventa atasco");

        // Cambio de mapa cuenta como movimiento: rearma el atasco.
        BearingDriver mapChange = new BearingDriver();
        mapChange.tick(0, true, 0f, true, true, 5, 5, 1);
        out = mapChange.tick(3000, true, 0f, true, true, 5, 5, 2);
        check(presses(out, Direction.UP), "cambio de mapa: no es atasco");

        // Sin ROM en plena sonda lateral: se abandona la sonda y
        // manda la dominante, no se queda presionada la perpendicular.
        BearingDriver lateralNoRom = new BearingDriver();
        tick(lateralNoRom, 0, 40f, true, 5, 5);
        tick(lateralNoRom, 3000, 40f, true, 5, 5);
        check(presses(tick(lateralNoRom, 3300, 40f, true, 5, 5), Direction.RIGHT),
                "sonda lateral RIGHT");
        out = lateralNoRom.tick(4000, true, 40f, true, false, 0, 0, 0);
        check(presses(out, Direction.UP), "sin ROM: abandona sonda, manda UP");

        // Giro real durante la sonda lateral: la perpendicular era
        // para el rumbo anterior; manda el rumbo nuevo en el sync.
        BearingDriver lateralTurn = new BearingDriver();
        tick(lateralTurn, 0, 40f, true, 5, 5);
        tick(lateralTurn, 3000, 40f, true, 5, 5);
        check(presses(tick(lateralTurn, 3300, 40f, true, 5, 5), Direction.RIGHT),
                "sonda lateral RIGHT antes del giro");
        check(presses(tick(lateralTurn, 4300, 180f, true, 5, 5), Direction.DOWN),
                "giro 180 en sonda: DOWN ya, no espera la ventana");
        check(presses(tick(lateralTurn, 5300, 180f, true, 5, 6), Direction.DOWN),
                "sigue DOWN tras el giro");

        // Liberacion R3 caduca: si entre el atasco y el siguiente
        // tick hubo un evento largo, no se presiona la perpendicular
        // vieja; se adopta el rumbo actual.
        BearingDriver stale = new BearingDriver();
        tick(stale, 0, 0f, true, 5, 5);
        out = tick(stale, 3000, 0f, true, 5, 5);
        check(out.action == Action.RELEASE, "atasco: libera");
        check(presses(tick(stale, 60000, 180f, true, 5, 5), Direction.DOWN),
                "57 s despues: DOWN del rumbo actual, no la sonda vieja");

        // Reset: cede la cruceta (eventos del slice 5).
        BearingDriver reset = new BearingDriver();
        tick(reset, 0, 90f, true, 5, 5);
        check(reset.isPressing(), "presionando antes del reset");
        reset.reset();
        check(!reset.isPressing() && reset.retainedDirection() == null,
                "reset: sin presion ni retenida");

        // Video 2026-12-23: rumbo oscilando tras la frontera 45 con
        // la posicion ROM quieta (esquina de arboles/NPC). Adoptar
        // cardinal por histeresis no reinicia el reloj de atasco:
        // a los 3 s de inmovilidad ROM con movimiento real, R3
        // libera igual aunque la retenida haya alternado.
        BearingDriver corner = new BearingDriver();
        check(presses(tick(corner, 0, 40f, true, 5, 5), Direction.UP),
                "esquina: arranca UP");
        check(presses(tick(corner, 1000, 60f, true, 5, 5), Direction.RIGHT),
                "esquina: 60 adopta RIGHT, ROM quieta");
        check(presses(tick(corner, 2000, 30f, true, 5, 5), Direction.UP),
                "esquina: 30 adopta UP, ROM quieta");
        out = tick(corner, 3000, 60f, true, 5, 5);
        check(out.action == Action.RELEASE,
                "esquina: 3 s ROM quieta libera pese a alternar cardinal");
        check(out.wakeAtMs == 3300, "esquina: despertar R3 a los 300 ms");

        System.out.println("BearingDriverHostTest OK (" + checks + " comprobaciones)");
    }
}

