package com.gpsquest96.emulator;

/**
 * Gestor del Sistema de Control Dual (RULES.md Â§2, Â§3).
 * <p>
 * Administra la alternancia entre:
 * - Modo GPS Real: Usa coordenadas del sensor fÃ­sico
 * - Modo SofÃ¡: Usa coordenadas simuladas del joystick virtual
 * <p>
 * Reglas de seguridad (RULES.md Â§2):
 * - Si el GPS detecta proximidad a agua (<20m), se fuerza Modo SofÃ¡
 * - El podÃ³metro solo acumula pasos en Modo GPS Real (RULES.md Â§3)
 */
public class ControlModeManager {

    public enum ControlMode {
        GPS_REAL,
        SOFA
    }

    private ControlMode currentMode = ControlMode.GPS_REAL;
    private boolean gpsNearWater = false;
    // Encargo calle 12 dic: gpsEnabled = proveedor GPS activo + permiso.
    // Antes significaba "ultimo fix a < 7 km/h" y vetaba el modo por
    // velocidad; el filtro de velocidad vive ahora en walkingSpeed y
    // solo manda sobre el podometro (RULES §3).
    private boolean gpsEnabled = false;
    private boolean walkingSpeed = false;
    // Sofa puesto por el sistema (arranque sin fix, agua, acciones de
    // ruta) vs elegido por el jugador: el automatico se promueve solo
    // a GPS Real al llegar el primer fix o al salir del agua.
    private boolean sofaChosenByUser = false;
    // El jugador forzo GPS Real junto al agua: su eleccion manda hasta
    // salir y reentrar en la zona.
    private boolean userForcedGpsOverWater = false;

    /** Resultado de alternar el modo con el boton CAMBIAR MODO. */
    public enum ToggleOutcome {
        TO_GPS,
        TO_SOFA,
        /** Sin proveedor GPS activo o sin permiso: no se cambio nada. */
        BLOCKED_NO_PROVIDER
    }

    // Coordenadas simuladas (Modo SofÃ¡) - Xalapa Centro por defecto
    private double simLatitude = 19.5275;
    private double simLongitude = -96.9242;

    // Coordenadas reales del GPS (Modo GPS Real)
    private double realLatitude = simLatitude;
    private double realLongitude = simLongitude;

    // Spec 004, slice 3: precisión del último fix real (NaN si se
    // desconoce) y contador de fixes reales recibidos. GameEngine lo usa
    // para detectar un fix nuevo sin comparar coordenadas (las iniciales
    // son el fallback de Xalapa, indistinguibles de un fix real).
    private float realAccuracyM = Float.NaN;
    private int realFixCount = 0;

    // Callback para notificar cambios de modo
    private ModeChangeListener listener;

    public interface ModeChangeListener {
        void onModeChanged(ControlMode newMode);
    }

    public void setModeChangeListener(ModeChangeListener listener) {
        this.listener = listener;
    }

    /**
     * Cambia el modo de control (programatico: arranque, acciones de
     * ruta). GPS Real solo se bloquea sin proveedor/permiso o junto al
     * agua sin forzado del jugador. El Sofa programatico es automatico:
     * se promueve solo cuando llegue el primer fix o se salga del agua.
     */
    public boolean setMode(ControlMode mode) {
        if (mode == ControlMode.GPS_REAL && !gpsEnabled) {
            return false;
        }
        if (mode == ControlMode.GPS_REAL && gpsNearWater
                && !userForcedGpsOverWater) {
            // RULES.md §2: Forzar Modo Sofa en zonas de riesgo
            return false;
        }
        if (mode == ControlMode.SOFA) {
            sofaChosenByUser = false;
        }
        applyMode(mode);
        return true;
    }

    /**
     * Cambio manual del jugador (boton CAMBIAR MODO): inmediato y
     * forzable. Entra en GPS Real aunque aun no haya fix (la UI muestra
     * "buscando senal") y aunque haya agua cerca (su eleccion manda
     * hasta salir y reentrar en la zona). El unico bloqueo duro es sin
     * proveedor GPS activo o sin permiso.
     */
    public boolean setModeManual(ControlMode mode) {
        if (mode == ControlMode.GPS_REAL && !gpsEnabled) {
            return false;
        }
        if (mode == ControlMode.SOFA) {
            sofaChosenByUser = true;
            userForcedGpsOverWater = false;
        } else {
            sofaChosenByUser = false;
            userForcedGpsOverWater = gpsNearWater;
        }
        applyMode(mode);
        return true;
    }

    private void applyMode(ControlMode mode) {
        currentMode = mode;
        if (listener != null) {
            listener.onModeChanged(mode);
        }
    }

    /**
     * Alterna entre modos con resultado explicito: el boton nunca
     * falla en silencio (encargo calle 12 dic).
     */
    public ToggleOutcome toggleModeDetailed() {
        if (currentMode == ControlMode.GPS_REAL) {
            setModeManual(ControlMode.SOFA);
            return ToggleOutcome.TO_SOFA;
        }
        return setModeManual(ControlMode.GPS_REAL)
                ? ToggleOutcome.TO_GPS
                : ToggleOutcome.BLOCKED_NO_PROVIDER;
    }

    /**
     * Alterna entre modos.
     */
    public ControlMode toggleMode() {
        toggleModeDetailed();
        return currentMode;
    }

    /**
     * Actualiza el estado de proximidad a agua.
     * Si se detecta agua cerca, se fuerza Modo SofÃ¡ automÃ¡ticamente.
     */
    public void setGpsNearWater(boolean nearWater) {
        this.gpsNearWater = nearWater;
        if (nearWater && currentMode == ControlMode.GPS_REAL
                && !userForcedGpsOverWater) {
            // RULES.md §2: Forzar cambio a Modo Sofa (automatico: se
            // promueve solo al salir del agua si el jugador no eligio
            // Sofa a mano).
            sofaChosenByUser = false;
            applyMode(ControlMode.SOFA);
        }
        if (!nearWater) {
            // Salir del agua caduca el forzado manual: reentrar vuelve
            // a forzar Sofa por defecto.
            userForcedGpsOverWater = false;
            promoteAutoSofaIfReady();
        }
    }

    /**
     * Promueve un Sofa automatico a GPS Real cuando ya hay con que:
     * proveedor activo, al menos un fix y sin agua cerca. El Sofa
     * elegido por el jugador nunca se promueve solo.
     */
    private void promoteAutoSofaIfReady() {
        if (currentMode != ControlMode.SOFA || sofaChosenByUser) return;
        if (!gpsEnabled || gpsNearWater || realFixCount == 0) return;
        applyMode(ControlMode.GPS_REAL);
    }

    /**
     * Actualiza las coordenadas simuladas (Modo SofÃ¡).
     */
    public void updateSimulatedPosition(double lat, double lon) {
        this.simLatitude = lat;
        this.simLongitude = lon;
    }

    /**
     * Establece las coordenadas reales del GPS (Modo GPS Real).
     * Llamado desde LocationService.onLocationChanged().
     */
    public void setRealLocation(double lat, double lon) {
        this.realLatitude = lat;
        this.realLongitude = lon;
        realFixCount++;
        promoteAutoSofaIfReady();
    }

    /**
     * Establece las coordenadas reales del GPS con su precisión estimada
     * en metros (spec 004, slice 3: marca lecturas con fix impreciso).
     * Una precisión &lt;= 0 significa "sin precisión" y se guarda como NaN.
     */
    public void setRealLocation(double lat, double lon, float accuracyM) {
        this.realLatitude = lat;
        this.realLongitude = lon;
        this.realAccuracyM = (accuracyM > 0) ? accuracyM : Float.NaN;
        realFixCount++;
        promoteAutoSofaIfReady();
    }

    /**
     * Obtiene las coordenadas reales del GPS (Modo GPS Real).
     */
    public double[] getRealLocation() {
        return new double[]{realLatitude, realLongitude};
    }

    /** Precisión estimada del último fix real, en metros (NaN si se desconoce). */
    public float getRealAccuracyM() {
        return realAccuracyM;
    }

    /** Número de fixes reales recibidos desde el arranque. */
    public int getRealFixCount() {
        return realFixCount;
    }

    /**
     * Obtiene las coordenadas actuales segÃºn el modo activo.
     * En GPS_REAL devuelve la ubicación real del GPS; en SOFA, las simuladas.
     */
    public double[] getCurrentCoordinates() {
        if (currentMode == ControlMode.SOFA) {
            return new double[]{simLatitude, simLongitude};
        }
        // GPS_REAL: devolver ubicación real del LocationService
        return new double[]{realLatitude, realLongitude};
    }

    public ControlMode getCurrentMode() {
        return currentMode;
    }

    public boolean isGpsNearWater() {
        return gpsNearWater;
    }

    public void setGpsEnabled(boolean enabled) {
        this.gpsEnabled = enabled;
    }

    public boolean isGpsEnabled() {
        return gpsEnabled;
    }

    /**
     * Verifica si el podÃ³metro debe acumular pasos.
     * RULES.md Â§3: Solo en Modo GPS Real con velocidad de caminata.
     */
    public boolean shouldCountSteps() {
        return currentMode == ControlMode.GPS_REAL && gpsEnabled
                && walkingSpeed;
    }

    /** Velocidad de caminata (< 7 km/h) del ultimo fix, derivada si el proveedor no la trae. */
    public void setWalkingSpeed(boolean walking) {
        this.walkingSpeed = walking;
    }

    public boolean isWalkingSpeed() {
        return walkingSpeed;
    }

    /** True si ya llego al menos un fix real desde el arranque. */
    public boolean hasFix() {
        return realFixCount > 0;
    }

    /** True si el jugador forzo GPS Real junto al agua (su eleccion manda). */
    public boolean isUserForcedGpsOverWater() {
        return userForcedGpsOverWater;
    }
}


