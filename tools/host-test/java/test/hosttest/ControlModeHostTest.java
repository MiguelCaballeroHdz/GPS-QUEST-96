package hosttest;

import com.gpsquest96.emulator.ControlModeManager;
import com.gpsquest96.emulator.ControlModeManager.ControlMode;
import com.gpsquest96.emulator.ControlModeManager.ToggleOutcome;

/**
 * Host test del encargo calle 12 dic: CAMBIAR MODO forzable e
 * inmediato. Sin Android: ControlModeManager es Java puro.
 *
 * Cubre: la velocidad ya no veta el modo (solo el podómetro), el
 * forzado manual entra en GPS Real sin fix, el bloqueo sin proveedor
 * devuelve motivo, el agua fuerza Sofá pero el forzado manual manda
 * hasta salir/reentrar, y el primer fix promueve el Sofá automático
 * pero no el elegido por el jugador.
 */
public class ControlModeHostTest {

    private static int checks = 0;

    public static void main(String[] args) {
        speedDoesNotVetoMode();
        manualForceWithoutFix();
        blockedWithoutProvider();
        waterForceAndManualOverride();
        firstFixPromotesAutoSofaOnly();
        System.out.println("CONTROL MODE HOST TEST OK (" + checks + " comprobaciones)");
    }

    private static ControlModeManager managerInSofa() {
        ControlModeManager m = new ControlModeManager();
        m.setGpsEnabled(true);
        m.setMode(ControlMode.SOFA);
        return m;
    }

    private static void speedDoesNotVetoMode() {
        ControlModeManager m = managerInSofa();
        m.setWalkingSpeed(false); // fix a >= 7 km/h
        check("toggle con velocidad alta entra en GPS Real",
                m.toggleModeDetailed() == ToggleOutcome.TO_GPS
                        && m.getCurrentMode() == ControlMode.GPS_REAL);
        check("con velocidad alta el podometro no cuenta",
                !m.shouldCountSteps());
        m.setWalkingSpeed(true);
        check("con velocidad de caminata el podometro cuenta",
                m.shouldCountSteps());
    }

    private static void manualForceWithoutFix() {
        ControlModeManager m = managerInSofa();
        check("sin fix aun, el forzado manual entra en GPS Real",
                m.toggleModeDetailed() == ToggleOutcome.TO_GPS
                        && !m.hasFix());
    }

    private static void blockedWithoutProvider() {
        ControlModeManager m = managerInSofa();
        m.setGpsEnabled(false);
        check("sin proveedor el toggle devuelve motivo y no cambia",
                m.toggleModeDetailed() == ToggleOutcome.BLOCKED_NO_PROVIDER
                        && m.getCurrentMode() == ControlMode.SOFA);
    }

    private static void waterForceAndManualOverride() {
        ControlModeManager m = managerInSofa();
        m.setRealLocation(19.5, -96.9, 5f);
        // El primer fix promueve el Sofa automatico.
        check("primer fix promueve a GPS Real",
                m.getCurrentMode() == ControlMode.GPS_REAL);
        m.setGpsNearWater(true);
        check("el agua fuerza Sofa automaticamente",
                m.getCurrentMode() == ControlMode.SOFA);
        check("el forzado manual supera el agua",
                m.toggleModeDetailed() == ToggleOutcome.TO_GPS
                        && m.isUserForcedGpsOverWater());
        m.setGpsNearWater(true);
        check("el forzado se respeta dentro del agua",
                m.getCurrentMode() == ControlMode.GPS_REAL);
        m.setGpsNearWater(false);
        check("salir del agua caduca el forzado",
                !m.isUserForcedGpsOverWater()
                        && m.getCurrentMode() == ControlMode.GPS_REAL);
        m.setGpsNearWater(true);
        check("reentrar al agua vuelve a forzar Sofa",
                m.getCurrentMode() == ControlMode.SOFA);
        m.setGpsNearWater(false);
        check("salir del agua re-promueve el Sofa automatico",
                m.getCurrentMode() == ControlMode.GPS_REAL);
    }

    private static void firstFixPromotesAutoSofaOnly() {
        ControlModeManager auto = managerInSofa();
        auto.setRealLocation(19.5, -96.9, 5f);
        check("Sofa automatico: primer fix promueve",
                auto.getCurrentMode() == ControlMode.GPS_REAL);

        ControlModeManager manual = new ControlModeManager();
        manual.setGpsEnabled(true);
        manual.setModeManual(ControlMode.SOFA);
        manual.setRealLocation(19.5, -96.9, 5f);
        check("Sofa del jugador: el primer fix NO promueve",
                manual.getCurrentMode() == ControlMode.SOFA);
    }

    private static void check(String name, boolean ok) {
        checks++;
        if (!ok) {
            System.out.println("  FAIL " + name);
            System.exit(1);
        }
        System.out.println("  OK   " + name);
    }
}
