package hosttest;

import com.gpsquest96.route.Route;
import com.gpsquest96.route.RouteFormatException;
import com.gpsquest96.route.RouteNode;
import com.gpsquest96.route.RouteProgress;
import com.gpsquest96.route.RouteValidator.GpsFix;
import com.gpsquest96.route.RouteValidator.RomSnapshot;
import com.gpsquest96.ui.ViewModeContract;
import com.gpsquest96.ui.ViewModeContract.Mode;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Host test de spec 019 slice 4 (contrato de modo blindado M10 +
 * auditoría de checkpoints M1/M2).
 * <p>
 * Sin Android, sin red y sin POCO: compila las clases reales
 * {@code com.gpsquest96.ui.ViewModeContract} y
 * {@code com.gpsquest96.route.RouteProgress} contra stubs de Android.
 * <p>
 * Cubre (criterios 4 y 11 de la spec §6, verificables en host):
 *  1. Modo manual blindado: ningún estado del emulador (batalla, mapa,
 *     menú, pausa, intro) ni un encuentro cambian la vista; solo el
 *     jugador vuelve al mapa, y al volver reentra en modo auto.
 *  2. Modo auto: batalla abre el emulador, al terminar (MAP) vuelve al
 *     mapa solo; BOOT/INTRO/MENU/PAUSE no cambian la vista.
 *  3. Restauración: la elección manual persiste entre aperturas; sin
 *     elección manda auto (intro a pantalla completa con ROM, mapa
 *     sin ROM).
 *  4. Checkpoints: matar y reabrir restaura posicion/resueltos/
 *     saltados idénticos; progreso corrupto se rechaza con motivo; si
 *     el principal falta o está corrupto pero el respaldo .bak vale,
 *     se restaura el checkpoint anterior en vez de empezar en 0.
 * <p>
 * No cubre (dispositivo): el blindaje real en el POCO entrando en
 * batalla (criterio 11) ni matar el proceso de verdad (criterio 4 en
 * calle); eso lo prueba Miguel.
 */
public class ModeContractHostTest {

    private static int checks = 0;

    public static void main(String[] args) throws Exception {
        manualShielded();
        autoTransitions();
        restoredChoice();
        checkpointsSurviveReopen();
        System.out.println("MODE CONTRACT HOST TEST OK (" + checks
                + " comprobaciones)");
    }

    // ------------------------------------------------------------------
    // 1. Modo manual blindado (M10)
    // ------------------------------------------------------------------

    private static void manualShielded() {
        ViewModeContract vc = new ViewModeContract(Mode.MAPA_AUTO, false);
        check("auto en mapa: el jugador entra en manual blindado",
                Boolean.TRUE.equals(vc.onPlayerToggle())
                        && vc.isManual() && vc.shownFull());
        int[] states = {
            ViewModeContract.STATE_BOOT, ViewModeContract.STATE_INTRO,
            ViewModeContract.STATE_MAP, ViewModeContract.STATE_BATTLE,
            ViewModeContract.STATE_MENU, ViewModeContract.STATE_PAUSE, 99
        };
        for (int state : states) {
            check("manual: estado " + state + " no cambia la vista",
                    vc.onEmulatorState(state) == null && vc.shownFull());
        }
        check("manual: un encuentro no cambia la vista",
                vc.onWildEncounter() == null && vc.shownFull());
        check("manual: cargar ROM no cambia la vista",
                vc.onRomLoaded() == null && vc.shownFull());
        check("solo el jugador vuelve al mapa, y reentra en auto",
                Boolean.FALSE.equals(vc.onPlayerToggle())
                        && !vc.isManual() && !vc.shownFull());
        check("tras volver, el auto manda otra vez (batalla abre)",
                Boolean.TRUE.equals(vc.onEmulatorState(
                        ViewModeContract.STATE_BATTLE)));
    }

    // ------------------------------------------------------------------
    // 2. Modo auto (M10)
    // ------------------------------------------------------------------

    private static void autoTransitions() {
        ViewModeContract vc = new ViewModeContract(Mode.MAPA_AUTO, false);
        check("auto: BOOT no abre el mapa ni el emulador",
                vc.onEmulatorState(ViewModeContract.STATE_BOOT) == null
                        && !vc.shownFull());
        check("auto: INTRO no cambia la vista",
                vc.onEmulatorState(ViewModeContract.STATE_INTRO) == null);
        check("auto: batalla abre el emulador",
                Boolean.TRUE.equals(vc.onEmulatorState(
                        ViewModeContract.STATE_BATTLE)) && vc.shownFull());
        check("auto: MENU no cambia la vista",
                vc.onEmulatorState(ViewModeContract.STATE_MENU) == null
                        && vc.shownFull());
        check("auto: PAUSE no cambia la vista",
                vc.onEmulatorState(ViewModeContract.STATE_PAUSE) == null
                        && vc.shownFull());
        check("auto: al terminar la batalla (MAP) vuelve al mapa solo",
                Boolean.FALSE.equals(vc.onEmulatorState(
                        ViewModeContract.STATE_MAP)) && !vc.shownFull());
        check("auto: encuentro salvaje abre el emulador",
                Boolean.TRUE.equals(vc.onWildEncounter()) && vc.shownFull());
        check("auto: y MAP vuelve al mapa",
                Boolean.FALSE.equals(vc.onEmulatorState(
                        ViewModeContract.STATE_MAP)));
        check("auto: estado desconocido no cambia la vista",
                vc.onEmulatorState(99) == null && !vc.shownFull());
    }

    // ------------------------------------------------------------------
    // 3. Restauración de la elección (persistencia del ajuste)
    // ------------------------------------------------------------------

    private static void restoredChoice() {
        ViewModeContract manual = ViewModeContract.restored(true, true);
        check("reabrir con manual elegido: blindado a pantalla completa",
                manual.isManual() && manual.shownFull());
        check("reabrir manual sin ROM: sigue blindado (no se revierte solo)",
                ViewModeContract.restored(true, false).isManual());
        ViewModeContract autoRom = ViewModeContract.restored(false, true);
        check("reabrir en auto con ROM: intro a pantalla completa",
                !autoRom.isManual() && autoRom.shownFull());
        check("auto con ROM: el primer MAP vuelve al mapa solo",
                Boolean.FALSE.equals(autoRom.onEmulatorState(
                        ViewModeContract.STATE_MAP)));
        ViewModeContract autoNoRom = ViewModeContract.restored(false, false);
        check("reabrir en auto sin ROM: mapa",
                !autoNoRom.isManual() && !autoNoRom.shownFull());
        check("auto: cargar la ROM abre la intro",
                Boolean.TRUE.equals(autoNoRom.onRomLoaded()));
    }

    // ------------------------------------------------------------------
    // 4. Checkpoints (M1/M2): matar y reabrir restaura idéntico
    // ------------------------------------------------------------------

    private static Route lineRoute(int n) {
        List<RouteNode> nodes = new ArrayList<RouteNode>();
        for (int i = 0; i < n; i++) {
            nodes.add(RouteNode.at(i, RouteNode.Action.WALK, "synthetic",
                    19.5275 + (i * 8.0) / 111195.0, -96.9242, 15.0));
        }
        return new Route("TEST-v0", 19.5275, -96.9242, 5.0, 0L, nodes);
    }

    private static void checkpointsSurviveReopen() throws Exception {
        Route route = lineRoute(5);
        RouteProgress p = new RouteProgress(route);
        p.evaluate(null, new RomSnapshot(1, 1, 50, 0, true),
                new GpsFix(route.nodes.get(0).lat, route.nodes.get(0).lon, 5.0f));
        p.evaluate(new RomSnapshot(1, 1, 50, 0, true),
                new RomSnapshot(1, 1, 51, 0, true),
                new GpsFix(route.nodes.get(0).lat, route.nodes.get(0).lon, 5.0f));
        p.evaluate(new RomSnapshot(1, 1, 51, 0, true),
                new RomSnapshot(1, 1, 52, 0, true),
                new GpsFix(route.nodes.get(1).lat, route.nodes.get(1).lon, 5.0f));
        check("preparación: pos 2, checkpoints 0 y 1",
                p.getPosition() == 2 && p.resolvedCount() == 2);

        File dir = Files.createTempDirectory("mode-contract").toFile();
        File dest = RouteProgress.fileFor(dir, route.romKey);
        p.save(dest);

        // Matar y reabrir: carga nueva desde disco, idéntica.
        RouteProgress reopened = RouteProgress.load(dest, route);
        check("matar y reabrir restaura posicion y checkpoints idénticos",
                reopened != null && reopened.getPosition() == 2
                        && reopened.isResolved(0) && reopened.isResolved(1)
                        && !reopened.isResolved(2)
                        && reopened.skippedCount() == 0);

        // Un salto también es progreso durable (saltados[] aparte).
        reopened.skip(2);
        reopened.save(dest);
        RouteProgress afterSkip = RouteProgress.load(dest, route);
        check("saltados[] también sobrevive a reabrir (y no es checkpoint)",
                afterSkip != null && afterSkip.getPosition() == 3
                        && afterSkip.isSkipped(2) && !afterSkip.isResolved(2)
                        && afterSkip.resolvedCount() == 2);

        // updated_at es la hora de la escritura, no la de la carga.
        String onDisk = new String(Files.readAllBytes(dest.toPath()),
                StandardCharsets.UTF_8);
        check("updated_at presente y reciente en disco",
                onDisk.contains("\"updated_at\":")
                        && !onDisk.contains("\"updated_at\":0"));

        // Principal corrupto + respaldo válido: se restaura el respaldo
        // (checkpoint anterior: pos 2) en vez de empezar en 0.
        Files.write(dest.toPath(), "{corrupto".getBytes(StandardCharsets.UTF_8));
        RouteProgress fromBak = RouteProgress.load(dest, route);
        check("principal corrupto con .bak válido: restaura el respaldo",
                fromBak != null && fromBak.getPosition() == 2
                        && fromBak.resolvedCount() == 2);

        // Principal ausente (muerte entre renames) + respaldo válido.
        dest.delete();
        RouteProgress fromBakOnly = RouteProgress.load(dest, route);
        check("principal ausente con .bak válido: restaura el respaldo",
                fromBakOnly != null && fromBakOnly.getPosition() == 2);

        // Corrupto sin respaldo válido: rechazo con motivo, nunca a medias.
        File bak = new File(dest.getAbsolutePath() + ".bak");
        Files.write(dest.toPath(), "{corrupto".getBytes(StandardCharsets.UTF_8));
        Files.write(bak.toPath(), "{tambien".getBytes(StandardCharsets.UTF_8));
        boolean rejected = false;
        try {
            RouteProgress.load(dest, route);
        } catch (RouteFormatException e) {
            rejected = e.getMessage() != null && !e.getMessage().isEmpty();
        }
        check("corrupto sin respaldo válido se rechaza con motivo", rejected);

        // Sin archivo ni respaldo: primera vez, null (empieza en 0).
        dest.delete();
        bak.delete();
        check("sin progreso en disco: null, primera vez",
                RouteProgress.load(dest, route) == null);

        for (File f : dir.listFiles()) f.delete();
        dir.delete();
    }

    private static void check(String name, boolean ok) {
        checks++;
        System.out.println((ok ? "  OK   " : "  FALLO") + "  " + name);
        if (!ok) throw new AssertionError("Fallo: " + name);
    }
}
