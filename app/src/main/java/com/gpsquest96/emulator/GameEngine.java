package com.gpsquest96.emulator;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.gpsquest96.bluetooth.AccessoryGattService;
import com.gpsquest96.gps.GeofenceManager;
import com.gpsquest96.gps.OsmDataFetcher;
import com.gpsquest96.gps.WeatherData;
import com.gpsquest96.gps.WeatherService;
import com.gpsquest96.route.CollisionGrid;
import com.gpsquest96.route.HiddenRoutePlanner;
import com.gpsquest96.route.PathFollower;
import com.gpsquest96.route.Pathfinder;
import com.gpsquest96.route.Route;
import com.gpsquest96.route.RouteAutoAction;
import com.gpsquest96.route.RouteFormatException;
import com.gpsquest96.route.RouteNode;
import com.gpsquest96.route.NextPointGuide;
import com.gpsquest96.route.RouteProgress;
import com.gpsquest96.route.RouteValidator;
import com.gpsquest96.route.SafeModeGuard;
import com.gpsquest96.route.UnstuckHandler;
import com.gpsquest96.emulator.core.EmulationPipeline;

/**
 * Motor principal de GPS Quest '96.
 * <p>
 * Integra todos los mÃƒÂ³dulos:
 * - CPU LR35902 + MMU + PPU (emulaciÃƒÂ³n)
 * - Renderer OpenGL ES 2.0 (visualizaciÃƒÂ³n)
 * - GPS + Geovallas (ubicaciÃƒÂ³n y seguridad)
 * - Weather Service (clima y modificadores)
 * - Accessory GATT Service (Bluetooth LE)
 * - SaveManager (auto-guardado)
 * <p>
 * RULES.md Ã‚Â§5: Auto-guardado obligatorio antes de inicializar cualquier flujo de batalla.
 */
public class GameEngine {

    static {
        System.loadLibrary("gpsquest96");
    }

    private static final String TAG = "GameEngine";

    // RULES.md Ã‚Â§8 Post-Game
    public static final int LEAGUE_COMPLETE_FLAG = 200;
    public static final int BOSS_MIN_LEVEL = 90;
    private static final int SHINY_BIT = 0x01;

    private Context context;
    private Handler mainHandler;

    // MÃƒÂ³dulos de emulaciÃƒÂ³n
    private EmulatorBridge emulatorBridge;
    private ControlModeManager controlModeManager;
    private EmulationPipeline emulationPipeline;

    // MÃƒÂ³dulos de ubicaciÃƒÂ³n y clima
    private WeatherService weatherService;
    private GeofenceManager geofenceManager;

    // MÃƒÂ³dulos de Bluetooth
    private AccessoryGattService accessoryService;

    // MÃƒÂ³dulos de persistencia
    private SaveManager saveManager;

    // ÃƒÅ¡ltima cabecera leÃƒÂ­da; identidad para el perfil .pueblo.
    private EmulatorBridge.RomInfo currentRomInfo;

    // Estado del juego (volatile: UI escribe, EmuLoop lee).
    private volatile boolean isRunning = false;
    private volatile boolean isPaused = false;

    // Estado actual del emulador (spec 016, slice 3). Volatile: lo escribe
    // el hilo de emulacion y lo lee la UI.
    private volatile EmulatorState currentState = EmulatorState.BOOT;

    // Spec 009, slice 3: peticion de encuentro encolada por onRealStep
    // (hilo del sensor) y consumida en update() (hilo de emulacion), el
    // unico que puede avanzar la CPU del juego. Un booleano basta: los
    // pasos que llegan antes del siguiente frame colapsan en un intento.
    private volatile boolean pendingWildEncounter = false;

    // Encargo calle 12 dic, ítem 5: save state. Las peticiones del menú
    // (hilo UI) se encolan y se consumen en update() tras stepFrame,
    // en frontera de frame y en el hilo de emulación: capturar a mitad
    // de instrucción dejaría la máquina a medias. El guardado periódico
    // (~30 s) + al pausar hace que reabrir la app reanude sin intro.
    private volatile boolean pendingSaveState = false;
    private volatile boolean pendingLoadState = false;
    private volatile boolean pendingRestartGame = false;
    private volatile boolean saveStateDone = false;
    private int framesSinceAutoSave = 0;
    private static final int AUTO_SAVE_FRAMES = 1800; // ~30 s a 60 fps
    private QuickStateStore quickStateStore;

    // Spec 019, slice 1: camino activo (Pathfinder + PathFollower). Lo
    // escribe el hilo principal (setPathDestination/clearPath) y lo consume
    // el hilo del sensor (onRealStep): el candado evita que un cambio de
    // destino a mitad de paso deje el índice a medias. Volatile: la UI lee
    // hasActivePath() para no pisar la cruceta con el rumbo.
    private volatile PathFollower pathFollower;
    private final Object pathLock = new Object();

    // Spec 019, slice 2: auto-desatorar + botón Desatorar (M6/M7). El
    // handler lleva el enfriamiento del botón; el auto-desatorar se
    // decide en consumePathStep con la señal del PathFollower.
    private final UnstuckHandler unstuckHandler = new UnstuckHandler();

    // Ruta oculta (opcion 1 de Miguel, 2026-12-23): destino de
    // borde/salida por rumbo+Meta calculado por HiddenRoutePlanner,
    // sin dibujar camino. hiddenActive distingue este camino del
    // destino elegido por el jugador (M5): el atasco de la ruta
    // oculta recalcula excluyendo la casilla bloqueada, no prueba
    // perpendiculares (ping-pong descartado por Miguel).
    private final HiddenRoutePlanner.Policy hiddenPolicy =
            new HiddenRoutePlanner.Policy();
    private volatile boolean hiddenActive = false;
    private volatile String hiddenStatus = "";
    private volatile float hiddenPolicyBearingDeg = Float.NaN;
    private String lastHiddenLogKey = "";

    // Spec 019, slice 3: Modo Seguro en runtime (M9). La guarda lleva el
    // estado (pausado o no, con histéresis); la evalúa MainActivity en
    // cada fix con los datos OSM ya en memoria y avisa aquí. El flag
    // volatile lo lee el hilo del sensor: pausado, el camino no consume
    // pasos (el sprite espera, el camino se conserva).
    private final SafeModeGuard safeModeGuard = new SafeModeGuard();
    private volatile boolean safeModePaused = false;
    private int[] eventFlags = new int[256]; // Variables de progreso (RULES.md Ã‚Â§4)

    // Spec 004, slice 4: avance monotónico (R5, R6, R8). El progreso
    // (posicion + resueltos[]) lo lleva RouteProgress y vive en
    // filesDir/routes/progress_<rom_key>.json, aparte de la ruta (que es
    // de solo lectura). La ruta y el archivo los pone MainActivity con
    // setRoute(); por defecto no hay ruta activa y no se evalúa nada.
    private volatile RouteProgress routeProgress;
    // Spec 022: guía del punto siguiente (resaltado + geovalla). Vive
    // junto al progreso; su índice se persiste en el campo `guia`.
    private volatile NextPointGuide nextPointGuide;
    private java.io.File routeProgressFile;
    private RouteValidator.RomSnapshot lastRomSnapshot;
    private int lastEvaluatedFixCount = -1;
    private RouteValidator.Validation lastValidation;

    // Spec 019, slice 4 (M1/M2, auditoria de checkpoints): un nodo no
    // se considera resuelto hasta que su checkpoint esta en disco. Si
    // guardar falla, el progreso queda "pendiente de disco": no se
    // anuncia la resolucion, no se evalua ningun fix nuevo encima y se
    // reintenta en el siguiente fix (o al saltar/cambiar de ruta)
    // hasta que el checkpoint quede escrito.
    private boolean routeSavePending = false;
    private final java.util.List<Integer> pendingResolvedNotify =
            new java.util.ArrayList<Integer>();
    private final java.util.List<Integer> pendingSkippedNotify =
            new java.util.ArrayList<Integer>();

    // RULES.md Ã‚Â§6: throttle de clima (la bomba de frames corre a 4fps;
    // Open-Meteo no debe consultarse mÃƒÂ¡s de 1 vez por minuto).
    private static final long WEATHER_INTERVAL_MS = 60000;
    private long lastWeatherFetchMs = 0;

    // Callback para eventos del juego
    private GameEngineListener listener;

    public interface GameEngineListener {
        void onFrameRendered();
        void onWeatherChanged(WeatherData data);
        void onNearWater(boolean nearWater);
        void onEnterBlockedZone(GeofenceManager.StoryZone zone);
        void onCaptureSuccess();
        void onStatusAlert();
        void onSaveCompleted();
        void onWildEncounter(int species, int level, int mapGroup, int mapNumber);

        /**
         * Spec 016, slice 3: el estado del emulador cambio. Metodo default
         * para que los implementadores existentes sigan compilando; el
         * slice 4 lo implementa en MainActivity con la reaccion de UI.
         */
        default void onEmulatorStateChanged(EmulatorState newState) {
        }

        /**
         * Spec 004, slice 4: un nodo de la ruta quedó resuelto. Método
         * default para que los implementadores existentes sigan compilando;
         * MainActivity lo usa para marcar `route_nodo0_resuelto` (el ancla
         * se vuelve inmutable, R1) y actualizar la línea de ruta.
         */
        default void onRouteNodeResolved(int nodeIndex) {
        }

        /**
         * Spec 004, slice 5: el nodo evaluado está dentro de su radio y su
         * acción pide interacción (R9). ENTER/TALK → auto-A sin cambiar de
         * modo; USE/BATTLE/WAIT → Modo Sofá. El rumbo es del fix real al
         * nodo (cardinal del intento). Método default; MainActivity lo
         * implementa con la secuencia anti-atasco (R7) y el cambio a Sofá.
         * Se avisa en cada fix con llegada; el receptor desduplica por
         * nodo. Se avisa también cuando el nodo acaba de resolverse: la
         * resolución de ruta no abre la puerta en el juego, el A sí.
         */
        default void onRouteNodeAction(int nodeIndex, RouteNode.Action action,
                float bearingDeg) {
        }

        /**
         * Spec 004, slice 6b: un nodo pendiente se saltó a mano con la
         * válvula de escape (R10). El nodo queda en `saltados[]`, no en
         * `resueltos[]`. Método default; MainActivity lo implementa para
         * actualizar la línea de ruta.
         */
        default void onRouteNodeSkipped(int nodeIndex) {
        }

        /**
         * Spec 019, slice 1: un paso real consumió una dirección del
         * camino (M3). Método default para que los implementadores
         * existentes sigan compilando; MainActivity lo implementa
         * pulsando esa dirección en el D-Pad (un paso = una casilla).
         * El camino es un productor más de dirección, no un segundo
         * escritor: sigue habiendo un solo updateJoypad().
         */
        default void onPathDirection(Pathfinder.Direction direction) {
        }

        /**
         * Spec 019, slice 2: el sprite se atascó y no hay salida (sin
         * paso lateral libre o sin camino tras recalcular, M6). El
         * camino ya se limpió: el sprite está en pausa hasta que el
         * jugador pulse Desatorar o fije otro destino. Método default;
         * MainActivity lo implementa avisando en pantalla.
         */
        default void onPathPaused() {
        }

        /**
         * Spec 019, slice 3: Modo Seguro (M9) pausó o reanudó al sprite
         * por cercanía a una vía mayor. Solo se avisa en la transición.
         * Método default; MainActivity lo implementa con el aviso
         * "Espera, camina tranquilo".
         */
        default void onSafeModeChanged(boolean paused) {
        }
    }

    /**
     * Estado generico del emulador (spec 016, slice 3). Los valores coinciden
     * con el enum nativo de la PPU (BOOT=0, INTRO=1, MAP=2, BATTLE=3,
     * MENU=4, PAUSE=5); -1 o desconocido se mapea a BOOT (aun no arrancado).
     */
    public enum EmulatorState {
        BOOT, INTRO, MAP, BATTLE, MENU, PAUSE;

        public static EmulatorState fromInt(int value) {
            switch (value) {
                case 1: return INTRO;
                case 2: return MAP;
                case 3: return BATTLE;
                case 4: return MENU;
                case 5: return PAUSE;
                default: return BOOT;
            }
        }
    }

    public GameEngine(Context context) {
        this.context = context;
        this.mainHandler = new Handler(Looper.getMainLooper());

        // Inicializar mÃƒÂ³dulos
        this.emulatorBridge = new EmulatorBridge();
        this.controlModeManager = new ControlModeManager();
        this.weatherService = new WeatherService();
        this.geofenceManager = new GeofenceManager();
        this.accessoryService = new AccessoryGattService(context);
        this.saveManager = new SaveManager(context);
        this.emulationPipeline = new EmulationPipeline();

        setupGeofenceListener();
        setupAccessoryListener();
    }

    public void setGameEngineListener(GameEngineListener listener) {
        this.listener = listener;
    }

    /**
     * Inicializa el motor del juego.
     */
    public void initialize() {
        Log.i(TAG, "Inicializando GameEngine...");

        // Inicializar pipeline de emulaciÃƒÂ³n
        emulationPipeline.initialize();

        // Cargar ROM si existe (puerta dual-core: la GBA guardada de una
        // version anterior se limpia para no esconder el panel sin ROM).
        // Misma purga para rutas rancias: si el archivo ya no estÃƒÂ¡ en el
        // dispositivo o la carga falla, se limpia el pref para que vuelva
        // el prompt obligatorio en vez de girar sobre la ROM anterior.
        String romPath = saveManager.getRomPath();
        if (romPath != null
                && EmulatorBridge.detectKind(romPath) == EmulatorBridge.Kind.GBA) {
            Log.w(TAG, "Ruta GBA obsoleta limpiada (epico ARM pendiente): " + romPath);
            saveManager.setRomPath(null);
            romPath = null;
        }
        if (romPath != null && !(new java.io.File(romPath).exists())) {
            Log.w(TAG, "Ruta ROM rancia limpiada (archivo ausente): " + romPath);
            saveManager.setRomPath(null);
            romPath = null;
        }
        quickStateStore = new QuickStateStore(context.getFilesDir());
        if (romPath != null) {
            EmulatorBridge.RomInfo romInfo = emulatorBridge.loadRom(romPath);
            if (romInfo != null) {
                currentRomInfo = romInfo;
                Log.i(TAG, "ROM cargada: " + romInfo.title);
                // Reanudación automática (ítem 5): si hay save state de
                // esta ROM se aplica antes de arrancar la bomba de
                // frames, así abrir el juego no pasa por la intro. Si el
                // estado no valida, arranque normal desde SRAM.
                resumeFromQuickState();
            } else {
                Log.w(TAG, "Carga ROM fallida, pref limpiado (reimportar): " + romPath);
                saveManager.setRomPath(null);
            }
        }

        // Cargar estado guardado
        saveManager.loadState(eventFlags);

        isRunning = true;
        startAudioThread();
        Log.i(TAG, "GameEngine inicializado");
    }

    private android.media.AudioTrack audioTrack = null;
    private Thread audioThread = null;
    private volatile boolean audioRunning = false;
    // Contadores del camino de audio (spec 020 slice 2, D-AUD-1/2/3).
    private final AudioStats audioStats = new AudioStats();

    /**
     * Línea de audio para el log PUMP012 de MainActivity: FPS real de la
     * emu y underruns juntos en una sola línea de diagnóstico.
     */
    public String getAudioStatsLine() {
        return audioStats.format();
    }

    private synchronized void startAudioThread() {
        if (audioRunning) return;
        audioRunning = true;
        audioThread = new Thread(new Runnable() {
            @Override
            public void run() {
                // D-AUD-1: prioridad de audio para que el hilo no lo
                // desplace el trabajo de UI ni el de la bomba de frames.
                android.os.Process.setThreadPriority(
                        android.os.Process.THREAD_PRIORITY_AUDIO);
                try {
                    int sampleRate = 44100;
                    int minBufSize = android.media.AudioTrack.getMinBufferSize(
                            sampleRate,
                            android.media.AudioFormat.CHANNEL_OUT_STEREO,
                            android.media.AudioFormat.ENCODING_PCM_16BIT);
                    // D-AUD-1: 4x el mínimo, suelo 32 KB (8192 frames
                    // estéreo ≈ 186 ms). Antes: max(mínimo, 8192 B) ≈
                    // 46 ms; un stall de la emu de ~140 ms (anillo APU
                    // 93 ms + AudioTrack 46 ms) vaciaba todo y sonaba
                    // un corte. Ahora el colchón aguanta ~370 ms.
                    int bufSize = Math.max(minBufSize * 4, 32768);
                    audioTrack = new android.media.AudioTrack(
                            android.media.AudioManager.STREAM_MUSIC,
                            sampleRate,
                            android.media.AudioFormat.CHANNEL_OUT_STEREO,
                            android.media.AudioFormat.ENCODING_PCM_16BIT,
                            bufSize,
                            android.media.AudioTrack.MODE_STREAM);
                    audioTrack.play();
                    short[] sampleBuffer = new short[1024];
                    while (audioRunning && isRunning) {
                        if (isPaused) {
                            try { Thread.sleep(20); } catch (InterruptedException ignored) {}
                            continue;
                        }
                        int count = emulatorBridge.readAudioSamples(sampleBuffer);
                        if (count > 0 && audioTrack != null) {
                            // D-AUD-3: el retorno de write() ya no se
                            // ignora; un error negativo se cuenta y se
                            // loguea en vez de pasar desapercibido.
                            int written = audioTrack.write(sampleBuffer, 0, count);
                            if (written < 0) {
                                audioStats.noteWriteError();
                                Log.w(TAG, "AUD012 write() error=" + written);
                            } else {
                                audioStats.noteWritten(written);
                            }
                            audioStats.noteUnderrunTotal(audioTrack.getUnderrunCount());
                            audioStats.noteDroppedTotal(
                                    emulatorBridge.getAudioDroppedSamples());
                        } else {
                            // Sin muestras: el anillo de la APU está
                            // vacío (la emu va corta). Dormir 2 ms, no
                            // 5 ms a ciegas: con el colchón nuevo el
                            // reintento llega antes de que se note.
                            try { Thread.sleep(2); } catch (InterruptedException ignored) {}
                        }
                        if (audioStats.shouldLog(
                                android.os.SystemClock.elapsedRealtime())) {
                            Log.i(TAG, "AUD012 " + audioStats.format());
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "AudioTrack deshabilitado o no disponible", t);
                } finally {
                    if (audioTrack != null) {
                        try {
                            audioTrack.stop();
                            audioTrack.release();
                        } catch (Throwable ignored) {}
                        audioTrack = null;
                    }
                }
            }
        }, "GPSQuest96Audio");
        audioThread.start();
    }

    private synchronized void stopAudioThread() {
        audioRunning = false;
        if (audioThread != null) {
            Thread t = audioThread;
            audioThread = null;
            t.interrupt();
            // D-AUD-3: esperar a que el hilo suelte el AudioTrack antes
            // de darlo por parado. Antes se ponía a null sin join y
            // resume() podía arrancar un segundo hilo (y un segundo
            // AudioTrack) mientras el viejo aún se usaba.
            try {
                t.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (t.isAlive()) {
                Log.w(TAG, "AUD012 el hilo de audio no terminó en 2 s");
            }
        }
    }

    /**
     * Inicia el loop principal del juego.
     */
    public void start() {
        if (isRunning) return;
        isRunning = true;
        startAudioThread();
        Log.i(TAG, "GameEngine iniciado");
    }

    /**
     * Pausa el juego. VacÃƒÂ­a la SRAM al .sav para que un kill del
     * sistema en pausa no pierda el progreso dentro del juego.
     */
    public void pause() {
        // Capturar el save state en el hilo de emulación antes de
        // pausar (espera acotada: si la bomba ya paró, el guardado
        // periódico de ~30 s cubre la reanudación).
        if (isRunning && currentRomInfo != null) {
            saveStateDone = false;
            pendingSaveState = true;
            long deadline = System.currentTimeMillis() + 500;
            while (!saveStateDone && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (!saveStateDone) {
                Log.w(TAG, "Save state de pausa no confirmado en 500 ms");
            }
        }
        isPaused = true;
        if (emulatorBridge != null) {
            emulatorBridge.flushSram();
        }
        Log.i(TAG, "GameEngine pausado");
    }

    /**
     * Reanuda el juego.
     */
    public void resume() {
        isPaused = false;
        startAudioThread();
        Log.i(TAG, "GameEngine reanudado");
    }

    /**
     * Detiene el juego y guarda el estado.
     */
    public void stop() {
        isRunning = false;
        stopAudioThread();
        if (emulatorBridge != null) {
            emulatorBridge.flushSram();
        }
        saveManager.saveState(eventFlags);
        Log.i(TAG, "GameEngine detenido");
    }

    /**
     * Actualiza el estado del juego (llamado cada frame).
     */
    public void update() {
        if (!isRunning) return;
        // Peticiones de save state: se atienden también en pausa para
        // que la captura de pause() no quede esperando a un frame que
        // no va a correr; la máquina está quieta, la frontera es segura.
        consumePendingStateRequests();
        if (isPaused) return;

        // Ejecutar pipeline de emulaciÃƒÂ³n (CPU -> MMU -> PPU -> Renderer).
        // Un frame completo en un solo JNI (stepFrame): sin el loop Java
        // de ~17.5k llamadas por frame la bomba corrÃƒÂ­a a 4 fps y la
        // textura PPU pulsaba contra el refresco GL (titileo azul).
        emulationPipeline.getCpu().stepFrame();

        // Guardado periódico del save state (~30 s): un kill del sistema
        // reanuda cerca de donde iba el jugador, sin depender de onPause.
        if (++framesSinceAutoSave >= AUTO_SAVE_FRAMES) {
            framesSinceAutoSave = 0;
            captureQuickState();
        }

        // Spec 016, slice 3: sondear el estado del emulador una vez por frame.
        checkEmulatorState();

        // Spec 009, slice 3: intento de encuentro por paso real (solo en
        // el hilo de emulacion).
        maybeTryWildEncounter();

        // Spec 004, slice 4: avance monotónico (R5, R6, R8) sobre la
        // doble validación del slice 3.
        maybeAdvanceRoute();

        // Actualizar clima periÃƒÂ³dicamente
        updateWeather();

        // Verificar geovallas (RULES.md §2, §4) SOLO con fix real:
        // evaluar el agua con coordenadas simuladas de Sofá dejaba
        // nearWater pegado al punto simulado y CAMBIAR MODO nunca
        // podía tener éxito (diagnóstico calle 12 dic).
        if (controlModeManager.getRealFixCount() > 0) {
            double[] coords = controlModeManager.getRealLocation();
            android.location.Location playerLoc =
                    new android.location.Location("gps");
            playerLoc.setLatitude(coords[0]);
            playerLoc.setLongitude(coords[1]);
            geofenceManager.updatePlayerLocation(playerLoc, eventFlags);
        }
    }

    /**
     * Spec 016, slice 3: sondea el estado del emulador una vez por frame y
     * avisa al listener solo cuando cambia. Corre en el hilo de emulacion;
     * la notificacion se publica en el hilo principal porque la UI
     * (applyViewMode) no es segura fuera de el.
     */
    private void checkEmulatorState() {
        if (emulatorBridge == null) return;
        final EmulatorState next = EmulatorState.fromInt(emulatorBridge.getEmulatorState());
        if (next == currentState) return;
        currentState = next;
        if (listener != null) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (listener != null) {
                        listener.onEmulatorStateChanged(next);
                    }
                }
            });
        }
    }

    /**
     * Spec 004, slice 4: avance monotónico (R5, R6, R8) sobre la doble
     * validación del slice 3 (R3).
     * <p>
     * En cada fix GPS nuevo (LocationService, 5 s / 5 m) toma un snapshot
     * de la posición ROM en el frame en curso (tras stepFrame, es decir,
     * en VBlank) y deja que {@link RouteProgress#evaluate} mueva
     * {@code posicion} y {@code resueltos[]} según las tres señales. No
     * escribe en el juego ni toca eventFlags ni SaveManager: solo el
     * progreso de la ruta, que se persiste en su archivo cuando cambia.
     * <p>
     * El snapshot NO se toma cada frame: `getCurrentMap()` loguea en
     * nativo en cada llamada (009-B2) y a 60 fps saturaría el log. La
     * comparación es por fix, así que el snapshot se toma en el frame en
     * que se procesa cada fix; la posición ROM entre fixes no se necesita.
     * El fix es el REAL (`getRealLocation()`), nunca el simulado de Modo
     * Sofá (`getCurrentCoordinates()`). No corre en pausa: `update()`
     * retorna antes si el motor está pausado (p. ej. más de 7 km/h), así
     * que cruzar un nodo en vehículo no avanza `posicion` (criterio 6).
     */
    private void maybeAdvanceRoute() {
        if (routeProgress == null) return;
        if (controlModeManager == null || emulatorBridge == null) return;
        int fixCount = controlModeManager.getRealFixCount();
        if (fixCount == lastEvaluatedFixCount) return; // sin fix nuevo
        lastEvaluatedFixCount = fixCount;
        // 019 slice 4 (M1): checkpoint pendiente de disco manda sobre
        // todo lo demas, incluso con la ruta terminada (el ultimo
        // checkpoint tambien tiene que llegar a disco). Si el
        // reintento falla, este fix no se evalua encima de un avance
        // sin guardar; el siguiente fix lo reintenta y evalua fresco.
        if (routeSavePending && !persistRouteProgress("reintento")) return;
        if (routeProgress.isFinished()) return;
        // Encargo calle 12 dic: en pausa segura se pausa la RUTA (no se
        // evalua ningun fix ni se resuelven nodos); el avatar sigue
        // moviendose con el conductor por rumbo en MainActivity. Al
        // reanudar, el siguiente fix evalua fresco.
        if (safeModePaused) return;

        double[] real = controlModeManager.getRealLocation();
        RouteValidator.RomSnapshot cur =
                RouteValidator.RomSnapshot.fromCurrentMap(emulatorBridge.getCurrentMap());
        RouteProgress.Outcome outcome = routeProgress.evaluate(
                lastRomSnapshot, cur,
                new RouteValidator.GpsFix(real[0], real[1],
                        controlModeManager.getRealAccuracyM()));
        lastRomSnapshot = cur;
        lastValidation = outcome.validation;
        if (outcome.validation != null) {
            Log.i(TAG, outcome.validation.formatLog(outcome.evaluatedNodeIndex));
        }

        // Spec 004, slice 5: acción automática de ruta (R9). Si el nodo
        // evaluado está dentro de su radio, enter/talk se disparan solos
        // (auto-A) y use/battle/wait pasan a Modo Sofá. Se avisa en cada
        // fix con llegada; MainActivity desduplica (una secuencia / un
        // aviso por nodo y ruta). También se avisa cuando el nodo acaba
        // de resolverse: la resolución no abre la puerta en el juego.
        if (outcome.validation != null && outcome.validation.arrival
                && !routeProgress.isFinished() && outcome.evaluatedNodeIndex >= 0) {
            RouteNode node = routeProgress.route.nodes.get(outcome.evaluatedNodeIndex);
            if (RouteAutoAction.kindFor(node.action) != RouteAutoAction.Kind.NONE
                    && listener != null) {
                final int nodeIndex = node.index;
                final RouteNode.Action action = node.action;
                final float bearing = (float) RouteAutoAction.bearingDeg(
                        real[0], real[1], node.lat, node.lon);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (listener != null) {
                            listener.onRouteNodeAction(nodeIndex, action, bearing);
                        }
                    }
                });
            }
        }

        // Spec 022: la guía se sincroniza con `posicion` (re-enganche
        // la baja, el avance la sube) y avanza por geovalla con este
        // fix si es fiable. Corre aunque `posicion` no cambie: con el
        // avatar atascado el resaltado igual salta al entrar al radio.
        boolean guideChanged = advanceGuideOnRealFix(outcome, real);

        if (!outcome.changed && !guideChanged) return;
        if (outcome.changed) Log.i(TAG, outcome.formatLog());
        // 019 slice 4 (M1): primero a disco, despues se anuncia. Si
        // guardar falla, la resolucion queda en cola sin anunciar y
        // persistRouteProgress reintentara en el siguiente fix.
        if (outcome.resolvedIndex >= 0) {
            pendingResolvedNotify.add(outcome.resolvedIndex);
        }
        persistRouteProgress(outcome.resolvedIndex >= 0
                ? "checkpoint nodo " + outcome.resolvedIndex
                : (guideChanged && !outcome.changed
                        ? "guia punto siguiente" : "cambio de posicion"));
    }

    /**
     * Spec 022: sincroniza la guía con el paso del progreso y la
     * evalúa contra la geovalla con el fix real recién procesado.
     * La llegada exige fix fiable (precisión conocida y ≤ radio
     * efectivo); un fix impreciso no mueve la meta. Deja el índice
     * nuevo en el progreso para que el guardado atómico de siempre
     * lo lleve a disco.
     *
     * @return true si el índice de la guía cambió
     */
    private boolean advanceGuideOnRealFix(RouteProgress.Outcome outcome,
            double[] real) {
        NextPointGuide guide = nextPointGuide;
        if (guide == null || routeProgress == null) return false;
        boolean changed = guide.syncWithProgress(
                routeProgress.getPosition(), outcome.reengagedFrom >= 0);
        com.gpsquest96.route.RouteNode node = guide.nextNode();
        float accuracyM = controlModeManager.getRealAccuracyM();
        boolean reliable = node != null && NextPointGuide
                .isReliableForArrival(accuracyM, node);
        if (node != null && !reliable) {
            // Diagnóstico de gate: dentro del radio pero sin llegada
            // por precisión. Queda en el log para la hoja de veredicto;
            // la semántica de llegada no cambia.
            double distM = guide.distanceToNextM(real[0], real[1]);
            if (NextPointGuide.arrivalBlockedByAccuracy(distM, accuracyM, node)) {
                Log.i(TAG, "022 llegada bloqueada por precision nodo="
                        + guide.guideIndex() + " dist=" + Math.round(distM)
                        + " m precision=" + (Float.isNaN(accuracyM)
                                ? "desconocida" : Math.round(accuracyM) + " m"));
            }
        }
        NextPointGuide.Result result =
                guide.onPlayerPosition(real[0], real[1], reliable);
        if (result.advanced) Log.i(TAG, result.formatLog());
        changed = changed || result.advanced;
        if (changed) routeProgress.setGuideIndex(guide.guideIndex());
        return changed;
    }

    /**
     * Spec 022: evalúa la guía contra la posición simulada de Modo
     * Sofá (la del mapa, que el jugador mueve con el joystick). En
     * Sofá no hay sensor que pueda mentir: la posición es la del
     * mapa y la geovalla avanza igual, para que el gate de Sofá
     * pruebe el resaltado sin salir a la calle. Persiste si avanzó.
     * La pausa segura no aplica: es una pausa de la ruta en GPS
     * Real por avenidas, no del mapa de Sofá.
     */
    public void guideOnSimulatedPosition(double lat, double lon) {
        NextPointGuide guide = nextPointGuide;
        if (guide == null || routeProgress == null) return;
        boolean changed = guide.syncWithProgress(
                routeProgress.getPosition(), false);
        NextPointGuide.Result result = guide.onPlayerPosition(lat, lon, true);
        if (result.advanced) Log.i(TAG, result.formatLog());
        changed = changed || result.advanced;
        if (!changed) return;
        routeProgress.setGuideIndex(guide.guideIndex());
        persistRouteProgress("guia punto siguiente (sofa)");
    }

    /** Spec 022: guía del punto siguiente de la ruta activa, o null. */
    public NextPointGuide getNextPointGuide() {
        return nextPointGuide;
    }

    /**
     * Spec 019, slice 4 (M1): escribe el progreso (checkpoints) a
     * disco de forma atomica y, solo si queda escrito, anuncia las
     * resoluciones/saltos en cola. Sin archivo (ruta sin destino) el
     * progreso es solo de sesion y se anuncia igual, como antes.
     *
     * @return true si el progreso quedo en disco (o no hay archivo)
     */
    private synchronized boolean persistRouteProgress(String why) {
        if (routeProgress == null) return true;
        if (routeProgressFile != null) {
            try {
                routeProgress.save(routeProgressFile);
            } catch (java.io.IOException e) {
                routeSavePending = true;
                Log.w(TAG, "019 checkpoint NO en disco (" + why
                        + "); se reintenta en el siguiente fix", e);
                return false;
            }
            Log.i(TAG, "019 checkpoint en disco (" + why + "): pos="
                    + routeProgress.getPosition() + " resueltos="
                    + routeProgress.resolvedCount() + " saltados="
                    + routeProgress.skippedCount());
        }
        routeSavePending = false;
        flushRouteNotifications();
        return true;
    }

    /** Anuncia en el hilo principal lo que ya quedo en disco (M1). */
    private void flushRouteNotifications() {
        if (listener == null) {
            pendingResolvedNotify.clear();
            pendingSkippedNotify.clear();
            return;
        }
        for (final Integer index : pendingResolvedNotify) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (listener != null) listener.onRouteNodeResolved(index);
                }
            });
        }
        pendingResolvedNotify.clear();
        for (final Integer index : pendingSkippedNotify) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (listener != null) listener.onRouteNodeSkipped(index);
                }
            });
        }
        pendingSkippedNotify.clear();
    }

    /**
     * Spec 004, slice 4: ruta activa + progreso (posicion/resueltos[]).
     * La pone MainActivity al generar/importar la ruta y al cargar la ROM
     * con ruta guardada; null desactiva el avance. Carga el progreso
     * guardado de {@code filesDir/routes/progress_<rom_key>.json} si
     * existe y es válido; si no existe, o es inválido, empieza en 0 (el
     * archivo corrupto se avisa en log y se sobrescribe al primer cambio,
     * nunca se aplica a medias).
     */
    public void setRoute(Route route) {
        // 019 slice 4 (M1): antes de soltar o cambiar la ruta, un
        // checkpoint pendiente de disco se intenta escribir una vez
        // mas; si ni asi entra, queda en el log y no se finge guardado.
        if (routeSavePending) persistRouteProgress("cambio de ruta");
        pendingResolvedNotify.clear();
        pendingSkippedNotify.clear();
        routeSavePending = false;
        if (route == null) {
            routeProgress = null;
            nextPointGuide = null;
            routeProgressFile = null;
            lastRomSnapshot = null;
            lastEvaluatedFixCount = -1;
            lastValidation = null;
            return;
        }
        java.io.File dir = new java.io.File(context.getFilesDir(), "routes");
        routeProgressFile = RouteProgress.fileFor(dir, route.romKey);
        RouteProgress loaded = null;
        try {
            loaded = RouteProgress.load(routeProgressFile, route);
        } catch (RouteFormatException | java.io.IOException e) {
            Log.w(TAG, "Progreso guardado inválido, se empieza en 0: " + e.getMessage());
        }
        routeProgress = (loaded != null) ? loaded : new RouteProgress(route);
        // Spec 022: la guía nace del índice guardado (o de `posicion`
        // en progresos viejos sin campo `guia`).
        nextPointGuide = new NextPointGuide(route, routeProgress.getGuideIndex());
        lastRomSnapshot = null;
        // 019 slice 4 (M1/M2): la restauracion es total y anterior a
        // evaluar ningun fix. Los fixes que ya existian antes de
        // restaurar no se evaluan contra el progreso recien cargado;
        // la evaluacion se reanuda en el siguiente fix nuevo.
        lastEvaluatedFixCount = (controlModeManager != null)
                ? controlModeManager.getRealFixCount() : -1;
        lastValidation = null;
        Log.i(TAG, "Ruta activa: " + route.romKey + " · " + route.nodes.size()
                + " nodos · " + routeProgress.toString()
                + (loaded != null ? " · checkpoints restaurados de disco" : ""));
    }

    /** Spec 004, slice 4: progreso de la ruta activa, o null si no hay. */
    public RouteProgress getRouteProgress() {
        return routeProgress;
    }

    /**
     * Spec 004, slice 6b: válvula de escape (R10). Salta a mano un nodo
     * pendiente de la ruta activa y persiste el progreso
     * ({@code progress_<rom_key>.json}) si el salto se aplicó; el
     * listener recibe {@code onRouteNodeSkipped} en el hilo principal.
     * La confirmación la pone el llamador (MainActivity): aquí solo se
     * decide, se registra y se guarda.
     */
    public RouteProgress.SkipOutcome skipRouteNode(int index) {
        if (routeProgress == null) {
            return RouteProgress.SkipOutcome.rejected("sin ruta activa");
        }
        RouteProgress.SkipOutcome outcome = routeProgress.skip(index);
        if (!outcome.isOk()) return outcome;
        Log.i(TAG, outcome.formatLog());
        // Spec 022: saltar el nodo actual avanza `posicion`; la guía
        // sube con ella para no resaltar un nodo ya saltado.
        if (nextPointGuide != null
                && nextPointGuide.syncWithProgress(routeProgress.getPosition(), false)) {
            routeProgress.setGuideIndex(nextPointGuide.guideIndex());
        }
        // 019 slice 4 (M1): el salto tambien se escribe antes de
        // anunciarse; si guardar falla queda pendiente de disco y se
        // reintenta en el siguiente fix, sin fingir que ya esta.
        pendingSkippedNotify.add(outcome.skippedIndex);
        persistRouteProgress("salto nodo " + outcome.skippedIndex);
        return outcome;
    }

    /** Spec 004, slice 3: última validación R3, o null si aún no hay. */
    public RouteValidator.Validation getLastRouteValidation() {
        return lastValidation;
    }

    /** Estado actual del emulador (spec 016, slice 3). */
    public EmulatorState getCurrentEmulatorState() {
        return currentState;
    }

    private final java.util.Random random = new java.util.Random();
    private int lastEvaluatedStep = 0;

    /**
     * Spec 019, slice 1: fija el destino del camino (casilla del mapa
     * actual) y calcula el camino con el Pathfinder. El destino lo elige
     * el jugador (M5); por defecto, el siguiente nodo cuando la 005
     * declare destinos reales. Sin rejilla validada no hay camino (M4).
     * La casilla del jugador es la que devuelve getCurrentMap() (y,x).
     * PROVISIONAL: si el volcado 005 muestra que 0xDCB7/0xDCB8 son
     * bloques (4x4 casillas) y no casillas, el origen se convierte aquí
     * (bloque*4+2) en una sola línea.
     *
     * @return true si hay camino activo al destino.
     */
    public boolean setPathDestination(int tileX, int tileY) {
        if (emulatorBridge == null) return false;
        int[] map = emulatorBridge.getCurrentMap();
        if (map == null || map.length < 4) return false;
        CollisionGrid grid = emulatorBridge.getCollisionGrid(map[0], map[1]);
        if (grid == null) {
            Log.i(TAG, "019 sin rejilla de colisión para " + map[0] + "/" + map[1]
                    + " (M4: sin camino)");
            return false;
        }
        java.util.List<Pathfinder.Direction> path = Pathfinder.findPath(
                grid, map[3], map[2], tileX, tileY);
        if (path.isEmpty()) {
            Log.i(TAG, "019 sin camino de (" + map[3] + "," + map[2]
                    + ") a (" + tileX + "," + tileY + ") (M4)");
            return false;
        }
        synchronized (pathLock) {
            pathFollower = new PathFollower(grid, path, map[3], map[2], tileX, tileY);
            hiddenActive = false;
            hiddenPolicy.clear();
        }
        Log.i(TAG, "019 camino activo: " + path.size() + " pasos a ("
                + tileX + "," + tileY + ") en " + map[0] + "/" + map[1]);
        return true;
    }

    /** Spec 019, slice 1: limpia el camino activo, si lo hay. */
    public void clearPath() {
        synchronized (pathLock) {
            pathFollower = null;
            hiddenActive = false;
            hiddenPolicy.clear();
        }
    }

    /** Estado declarado de la ruta oculta para HUD/log (M4). */
    public String hiddenRouteStatus() {
        return hiddenStatus;
    }

    private void noteHiddenStatus(String status, String logKey) {
        hiddenStatus = status;
        if (!logKey.equals(lastHiddenLogKey)) {
            lastHiddenLogKey = logKey;
            Log.i(TAG, "ruta oculta: " + status);
        }
    }

    /**
     * Ruta oculta (opcion 1): asegura camino activo en caminata
     * libre GPS Real. Recalcula solo por eventos (sin ruta, mapa
     * nuevo, giro sostenido >=45, fin de ruta); el atasco recalcula
     * en consumePathStep excluyendo la casilla bloqueada. Sin
     * rejilla o sin salida en la direccion deseada devuelve false y
     * declara el fallback en log/HUD: nunca ruta inventada (M4).
     * Un destino fijado por el jugador (M5) no se pisa.
     *
     * @return true si la ruta oculta manda la cruceta por pasos.
     */
    public boolean ensureHiddenRoute(float desiredBearingDeg) {
        if (emulatorBridge == null || safeModePaused) return false;
        if (Float.isNaN(desiredBearingDeg)) {
            noteHiddenStatus("sin rumbo (fallback por rumbo)",
                    "sin-rumbo");
            return hasActivePath() && hiddenActive;
        }
        int[] map = emulatorBridge.getCurrentMap();
        if (map == null || map.length < 4) return false;
        int mapKey = map[0] * 100000 + map[1];
        synchronized (pathLock) {
            boolean active = pathFollower != null
                    && !pathFollower.isFinished();
            if (active && !hiddenActive) return false; // destino M5
            HiddenRoutePlanner.Reason reason = hiddenPolicy.decide(
                    active, mapKey, desiredBearingDeg);
            if (active && reason == HiddenRoutePlanner.Reason.NONE) {
                return true;
            }
            CollisionGrid grid = emulatorBridge.getCollisionGrid(
                    map[0], map[1]);
            if (grid == null) {
                pathFollower = null;
                hiddenActive = false;
                noteHiddenStatus("sin rejilla " + map[0] + "/" + map[1]
                        + " (fallback por rumbo)",
                        "sin-rejilla-" + mapKey);
                return false;
            }
            HiddenRoutePlanner.Plan plan = HiddenRoutePlanner.plan(
                    grid, map[3], map[2], desiredBearingDeg, -1, -1);
            if (plan == null) {
                pathFollower = null;
                hiddenActive = false;
                noteHiddenStatus("sin salida en direccion "
                        + Math.round(desiredBearingDeg)
                        + " (fallback por rumbo)",
                        "sin-salida-" + mapKey + "-"
                                + Math.round(desiredBearingDeg / 45f));
                return false;
            }
            pathFollower = new PathFollower(grid, plan.path,
                    map[3], map[2], plan.destX, plan.destY);
            hiddenActive = true;
            hiddenPolicy.noteRoute(mapKey, desiredBearingDeg);
            hiddenPolicyBearingDeg = desiredBearingDeg;
            noteHiddenStatus("activa " + reason + ": " + plan.path.size()
                    + " pasos a (" + plan.destX + "," + plan.destY
                    + ") rumbo " + Math.round(desiredBearingDeg),
                    "activa-" + mapKey + "-" + plan.destX + ","
                            + plan.destY + "-" + reason);
            return true;
        }
    }

    /** Spec 019, slice 1: true si hay un camino activo sin terminar. */
    public boolean hasActivePath() {
        PathFollower follower = pathFollower;
        return follower != null && !follower.isFinished();
    }

    /**
     * Disparo fiel por paso real (spec 009, slice 3).
     *
     * Se llama desde el podometro (MainActivity, solo GPS_REAL y
     * velocidad humana < 7 km/h). Aqui solo se decide y se encola: la
     * llamada controlada a la CPU del juego corre en el hilo de
     * emulacion (update -> maybeTryWildEncounter), nunca en el hilo
     * del sensor. La puerta (WildEncounterGate) exige estado MAP de la
     * spec 016, tabla en el mapa actual y fuera de tregua; la tirada,
     * la especie y el nivel los decide la rutina del propio juego.
     *
     * @return true si se encolo un intento de encuentro.
     */
    public boolean onRealStep(int stepCount) {
        if (stepCount == lastEvaluatedStep) return false; // sin paso nuevo
        // El sensor puede entregar pasos en lote (tras pausa): cada
        // paso nuevo consume su dirección de camino, no solo una.
        int newSteps = (stepCount > lastEvaluatedStep)
                ? Math.min(stepCount - lastEvaluatedStep, 20) : 1;
        if (stepCount < lastEvaluatedStep) {
            // El podometro se reinicio (reboot del sensor): no perder pasos.
            Log.i(TAG, "Podometro reiniciado: " + lastEvaluatedStep
                    + " -> " + stepCount);
        }
        lastEvaluatedStep = stepCount;
        if (!isRunning || isPaused) return false;
        if (emulatorBridge == null) return false;
        if (controlModeManager != null
                && controlModeManager.getCurrentMode()
                        != ControlModeManager.ControlMode.GPS_REAL) {
            return false; // RF-04: solo en GPS_REAL, nunca en SOFA.
        }
        int[] map = emulatorBridge.getCurrentMap();
        if (map == null || map.length < 4) return false;
        WildEncounterGate.Decision decision = WildEncounterGate.decide(
                currentState == EmulatorState.MAP,
                emulatorBridge.getWildTable(map[0], map[1]) != null,
                saveManager != null && saveManager.isInTruce());
        if (decision == WildEncounterGate.Decision.ALLOW) {
            pendingWildEncounter = true;
        }
        // Spec 019, slice 1: un paso real = una dirección del camino (M3).
        // El camino avanza aunque la puerta de encuentro diga que no: el
        // sprite camina igual; solo el encuentro se encola o no.
        for (int i = 0; i < newSteps; i++) {
            consumePathStep(map);
        }
        return decision == WildEncounterGate.Decision.ALLOW;
    }

    /**
     * Spec 019, slice 1: consume una dirección del camino por paso real
     * (M3) y la entrega al listener en el hilo principal, que la inyecta
     * en el D-Pad (MainActivity.onPathDirection). Sin camino no hay avance
     * por GPS: el sprite espera. Si el mapa cambió, el camino muere
     * (recálculo al cambiar de mapa, §3.4).
     * <p>
     * Spec 019, slice 2 (M6): si el sprite lleva más de 3 s sin cambiar
     * de posición ROM aunque lleguen pasos, se desatora solo, una vez por
     * atasco: un paso lateral + recalcular el camino desde la casilla
     * esperada tras ese paso. El paso real que dispara el desatorar se
     * gasta en el paso lateral, no en el camino. Si no hay paso lateral
     * libre o el recálculo no da camino, el camino se limpia (el sprite
     * se pausa, M3) y se avisa a la UI (onPathPaused). Si el pulso
     * lateral no mueve al sprite (la rejilla decía transitable pero el
     * juego no), el siguiente atasco (3 s después) recalcula desde la
     * posición ROM real: el intento se rearma con cada recálculo.
     */
    private void consumePathStep(int[] map) {
        Pathfinder.Direction direction = null;
        boolean pathPaused = false;
        synchronized (pathLock) {
            // Encargo calle 12 dic: en pausa segura el camino no
            // consume pasos (la ruta se pausa); el avatar se mueve con
            // el conductor por rumbo y al reanudar el camino se
            // recalcula desde la casilla ROM actual.
            if (safeModePaused) return;
            if (pathFollower == null) return;
            if (pathFollower.isStaleForMap(map[0], map[1])) {
                Log.i(TAG, "019 camino obsoleto por cambio de mapa "
                        + map[0] + "/" + map[1] + ", se limpia");
                pathFollower = null;
                return;
            }
            long nowMs = System.currentTimeMillis();
            pathFollower.noteRomPosition(map[3], map[2], nowMs);
            if (pathFollower.isStuck(nowMs) && hiddenActive
                    && !pathFollower.hasUnstickAttempt()) {
                // Ruta oculta atascada 3 s: recalcular el BFS desde la
                // casilla ROM excluyendo la casilla que no se pudo
                // pisar (NPC/puerta que la rejilla no ve). Nada de
                // perpendicular ciega: el BFS conoce la colision y
                // sale por la entrada/salida real o declara pausa.
                pathFollower.markUnstickAttempted();
                Pathfinder.Direction blockedDir =
                        pathFollower.nextDirection();
                int bx = blockedDir != null ? map[3] + blockedDir.dx : -1;
                int by = blockedDir != null ? map[2] + blockedDir.dy : -1;
                float desired = hiddenPolicyBearingDeg;
                HiddenRoutePlanner.Plan plan = Float.isNaN(desired)
                        ? null : HiddenRoutePlanner.plan(
                                pathFollower.grid(), map[3], map[2],
                                desired, bx, by);
                if (plan != null) {
                    pathFollower = new PathFollower(pathFollower.grid(),
                            plan.path, map[3], map[2],
                            plan.destX, plan.destY);
                    noteHiddenStatus("atasco: recalculo sin (" + bx + ","
                            + by + "), " + plan.path.size()
                            + " pasos a (" + plan.destX + ","
                            + plan.destY + ")",
                            "atasco-" + bx + "," + by + "-" + nowMs);
                    direction = pathFollower.consumeStep();
                } else {
                    noteHiddenStatus("atasco sin ruta alterna en ("
                            + map[3] + "," + map[2] + ") (pausa)",
                            "atasco-pausa-" + map[3] + "," + map[2]);
                    pathFollower = null;
                    hiddenActive = false;
                    pathPaused = true;
                }
            } else if (pathFollower.isStuck(nowMs) && !pathFollower.hasUnstickAttempt()) {
                pathFollower.markUnstickAttempted();
                Pathfinder.Direction lateral = UnstuckHandler.lateralStep(
                        pathFollower.grid(), map[3], map[2],
                        pathFollower.nextDirection());
                if (lateral != null) {
                    int destX = pathFollower.destX();
                    int destY = pathFollower.destY();
                    int nx = map[3] + lateral.dx;
                    int ny = map[2] + lateral.dy;
                    java.util.List<Pathfinder.Direction> newPath =
                            Pathfinder.findPath(pathFollower.grid(), nx, ny, destX, destY);
                    if (!newPath.isEmpty()) {
                        pathFollower = new PathFollower(pathFollower.grid(),
                                newPath, nx, ny, destX, destY);
                        Log.i(TAG, "019 auto-desatorar: paso " + lateral + " a ("
                                + nx + "," + ny + "), camino recalculado: "
                                + newPath.size() + " pasos");
                        direction = lateral;
                    } else {
                        Log.i(TAG, "019 atascado: sin camino desde (" + nx + "," + ny
                                + ") tras el paso lateral, pausa (M6)");
                        pathFollower = null;
                        pathPaused = true;
                    }
                } else {
                    Log.i(TAG, "019 atascado sin paso lateral en (" + map[3] + "," + map[2]
                            + "), pausa (M6)");
                    pathFollower = null;
                    pathPaused = true;
                }
            } else {
                direction = pathFollower.consumeStep();
                if (direction == null && pathFollower.isFinished()) {
                    Log.i(TAG, "019 destino alcanzado ("
                            + pathFollower.destX() + "," + pathFollower.destY() + ")");
                    pathFollower = null;
                }
            }
        }
        if (pathPaused) {
            notifyPathPaused();
            return;
        }
        if (direction != null && listener != null) {
            final Pathfinder.Direction dir = direction;
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (listener != null) {
                        listener.onPathDirection(dir);
                    }
                }
            });
        }
    }

    /** Spec 019, slice 2: avisa a la UI (hilo principal) de que el camino se pausó por atasco sin salida (M6). */
    private void notifyPathPaused() {
        if (listener == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (listener != null) {
                    listener.onPathPaused();
                }
            }
        });
    }

    /**
     * Spec 019, slice 2 (M7): botón Desatorar. Un paso atrás por el
     * camino, con enfriamiento (UnstuckHandler.BUTTON_COOLDOWN_MS). Se
     * llama desde el hilo principal (MainActivity). El resultado dice
     * qué pasó; si es STEPPED_BACK, MainActivity pulsa la dirección con
     * el mismo pulso de 350 ms del camino.
     */
    public UnstuckHandler.ButtonPress pressUnstuckButton() {
        // Encargo calle 12 dic: Desatorar es movimiento iniciado por el
        // jugador (tipicamente para alejarse de la via): se permite
        // tambien en pausa segura; lo que se pausa es la ruta.
        synchronized (pathLock) {
            return unstuckHandler.pressButton(pathFollower,
                    System.currentTimeMillis());
        }
    }

    /**
     * Spec 019, slice 3 (M9) + encargo calle 12 dic: evalúa el Modo
     * Seguro con rumbo, precisión y frescura del fix. La pausa detiene
     * la ruta (sin evaluar fixes ni consumir el camino), nunca congela
     * al avatar: MainActivity lo mueve con el conductor por rumbo y
     * al reanudar el camino se recalcula desde la casilla ROM actual.
     * Solo se avisa al listener en la transición.
     *
     * @return la transición de esta evaluación (NONE si no cambió nada)
     */
    public SafeModeGuard.Transition updateSafeMode(double lat, double lon,
            double headingDeg, double accuracyM, long fixTimeMs,
            java.util.List<OsmDataFetcher.OsmElement> elements) {
        SafeModeGuard.Transition transition = safeModeGuard.update(
                lat, lon, headingDeg, accuracyM, fixTimeMs,
                System.currentTimeMillis(), elements);
        return applySafeModeTransition(transition);
    }

    /** Compatibilidad: evaluación por proximidad sin rumbo ni precisión. */
    public SafeModeGuard.Transition updateSafeMode(double lat, double lon,
            java.util.List<OsmDataFetcher.OsmElement> elements) {
        return applySafeModeTransition(safeModeGuard.update(lat, lon, elements));
    }

    private SafeModeGuard.Transition applySafeModeTransition(
            SafeModeGuard.Transition transition) {
        if (transition == SafeModeGuard.Transition.NONE) {
            return transition;
        }
        safeModePaused = safeModeGuard.isPaused();
        Log.i(TAG, "019 Modo Seguro: " + (safeModePaused
                ? "ruta en pausa (cruce de vía mayor)" : "ruta reanudada"));
        if (!safeModePaused) {
            recalcPathFromCurrentTile();
        }
        if (listener != null) {
            final boolean pausedNow = safeModePaused;
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (listener != null) {
                        listener.onSafeModeChanged(pausedNow);
                    }
                }
            });
        }
        return transition;
    }

    /**
     * Encargo calle 12 dic: al reanudar, el sprite se movió con el
     * conductor por rumbo durante la pausa, así que el camino se
     * recalcula desde la casilla ROM actual al mismo destino. Sin
     * camino nuevo el camino se limpia (el sprite espera, M3/M4).
     */
    private void recalcPathFromCurrentTile() {
        synchronized (pathLock) {
            if (pathFollower == null || emulatorBridge == null) return;
            int[] map = emulatorBridge.getCurrentMap();
            if (map == null || map.length < 4) return;
            if (pathFollower.isStaleForMap(map[0], map[1])) {
                pathFollower = null;
                return;
            }
            int destX = pathFollower.destX();
            int destY = pathFollower.destY();
            java.util.List<Pathfinder.Direction> newPath = Pathfinder.findPath(
                    pathFollower.grid(), map[3], map[2], destX, destY);
            if (newPath.isEmpty()) {
                Log.i(TAG, "019 reanudado sin camino desde (" + map[3] + ","
                        + map[2] + "), camino limpio (M4)");
                pathFollower = null;
                return;
            }
            pathFollower = new PathFollower(pathFollower.grid(), newPath,
                    map[3], map[2], destX, destY);
            Log.i(TAG, "019 camino recalculado al reanudar: "
                    + newPath.size() + " pasos");
        }
    }

    /** Limpia la pausa segura (Sofá, ruta cancelada): avisa si estaba pausado. */
    public void clearSafeModePause() {
        applySafeModeTransition(safeModeGuard.clearPause());
    }

    /** ¿La ruta está en pausa por Modo Seguro ahora mismo (M9)? */
    public boolean isSafeModePaused() {
        return safeModePaused;
    }

    /**
     * Spec 009, slice 3: consume la peticion de encuentro encolada por
     * onRealStep en el hilo de emulacion, el unico que puede avanzar la
     * CPU del juego. La llamada controlada corre aqui; si el juego
     * prepara un encuentro, se inicia la tregua de 180 s y se avisa al
     * listener en el hilo principal.
     */
    private void maybeTryWildEncounter() {
        if (!pendingWildEncounter) return;
        pendingWildEncounter = false;
        if (emulatorBridge == null) return;
        // La puerta se revalida aqui: el estado pudo cambiar entre el
        // paso y este frame (p. ej. entro en batalla por otro camino).
        if (currentState != EmulatorState.MAP) return;
        if (saveManager != null && saveManager.isInTruce()) return;
        int[] result = emulatorBridge.tryWildEncounter();
        if (result == null || result.length < 5) return;
        int status = result[0];
        if (status == EmulatorBridge.WILD_STATUS_BATTLE_NOT_STARTED) {
            Log.i(TAG, "B2 encuentro preparado pero la batalla no arranco "
                    + "(rutina de arranque pendiente)");
            return;
        }
        if (status != EmulatorBridge.WILD_STATUS_ENCOUNTER) {
            if (status < 0) {
                Log.i(TAG, "B2 intento de encuentro fallido: status " + status);
            }
            return;
        }
        // Encuentro real del juego: tregua de 180 s + aviso a la UI.
        if (saveManager != null) {
            saveManager.startTruce();
        }
        final int species = result[3];
        final int level = result[4];
        final int mapGroup = result[1];
        final int mapNumber = result[2];
        Log.i(TAG, "B2 encuentro por paso real: #" + species + " Nv " + level
                + " mapa " + mapGroup + "/" + mapNumber);
        if (listener != null) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (listener != null) {
                        listener.onWildEncounter(species, level, mapGroup, mapNumber);
                    }
                }
            });
        }
    }

    /**
     * Actualiza el clima usando Open-Meteo.
     * Throttle 60s + respeta el toggle de ajustes (RULES.md Ã‚Â§6).
     */
    private void updateWeather() {
        long now = System.currentTimeMillis();
        if (now - lastWeatherFetchMs < WEATHER_INTERVAL_MS) return;
        boolean enabled = context.getSharedPreferences("gpsquest96_prefs", Context.MODE_PRIVATE)
                .getBoolean("weather_enabled", true);
        if (!enabled) return;
        lastWeatherFetchMs = now;

        double[] coords = controlModeManager.getCurrentCoordinates();
        weatherService.fetchWeather(coords[0], coords[1], new WeatherService.WeatherCallback() {
            @Override
            public void onSuccess(WeatherData data) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (listener != null) {
                            listener.onWeatherChanged(data);
                        }
                        // Actualizar LED del accesorio BLE segÃƒÂºn clima
                        accessoryService.setWeatherLed(data.getCondition());
                    }
                });
            }

            @Override
            public void onError(String message) {
                Log.e(TAG, "Error obteniendo clima: " + message);
                // Encargo calle 12 dic: un fallo de red no silencia el
                // clima un minuto entero; se reintenta a los 15 s.
                lastWeatherFetchMs = System.currentTimeMillis()
                        - WEATHER_INTERVAL_MS + 15000L;
            }
        });
    }

    /**
     * Configura el listener de geovallas.
     */
    private void setupGeofenceListener() {
        geofenceManager.addGeofenceListener(new GeofenceManager.GeofenceListener() {
            @Override
            public void onNearWater(boolean nearWater) {
                // RULES.md Ã‚Â§2: Forzar Modo SofÃƒÂ¡
                controlModeManager.setGpsNearWater(nearWater);
                if (listener != null) {
                    listener.onNearWater(nearWater);
                }
            }

            @Override
            public void onEnterBlockedZone(GeofenceManager.StoryZone zone) {
                // RULES.md Ã‚Â§4: Mostrar barrera visual
                if (listener != null) {
                    listener.onEnterBlockedZone(zone);
                }
            }

            @Override
            public void onExitBlockedZone() {
                // Salir de zona bloqueada
            }
        });
    }

    /**
     * Configura el listener del accesorio BLE.
     */
    private void setupAccessoryListener() {
        accessoryService.setListener(new AccessoryGattService.AccessoryListener() {
            @Override
            public void onConnected() {
                Log.i(TAG, "Accesorio BLE conectado");
            }

            @Override
            public void onDisconnected() {
                Log.i(TAG, "Accesorio BLE desconectado");
            }

            @Override
            public void onButtonAPressed() {
                // RULES.md Ã‚Â§7: BotÃƒÂ³n fÃƒÂ­sico Ã¢â€ â€™ BotÃƒÂ³n "A" del emulador
                Log.i(TAG, "Botón A presionado (accesorio BLE)");
            }

            @Override
            public void onError(String message) {
                Log.e(TAG, "Error accesorio BLE: " + message);
            }
        });
    }

    // Ã¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢Â
    // MÃƒâ€°TODOS PÃƒÅ¡BLICOS
    // Ã¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢Â

    /**
     * Carga una ROM desde el almacenamiento.
     */
    public boolean loadRom(String romPath) {
        EmulatorBridge.RomInfo romInfo = emulatorBridge.loadRom(romPath);
        if (romInfo != null) {
            currentRomInfo = romInfo;
            saveManager.setRomPath(romPath);
            // Reanudar el save state de esta ROM en el próximo frame
            // (hilo de emulación), igual que en initialize().
            pendingLoadState = true;
            return true;
        }
        return false;
    }

    /** ÃƒÅ¡ltima cabecera de ROM leÃƒÂ­da (tÃƒÂ­tulo, game code, tamaÃƒÂ±o). */
    public EmulatorBridge.RomInfo getRomInfo() {
        return currentRomInfo;
    }

    /** VacÃƒÂ­a la SRAM al `.sav` sin cerrar la ROM (exportar perfil, pausa). */
    public void flushSram() {
        if (emulatorBridge != null) {
            emulatorBridge.flushSram();
        }
    }

    /**
     * Cierra y reabre la ROM actual para que el core vuelva a cargar el `.sav`
     * desde disco. Necesario tras importar un `.pueblo`.
     */
    public boolean reloadRom() {
        return reloadRom(true);
    }

    /**
     * @param flushBefore false tras importar un `.pueblo`: el `.sav` en disco es
     *                    la fuente y no debe pisarse con la SRAM vieja en memoria.
     */
    public boolean reloadRom(boolean flushBefore) {
        String romPath = saveManager.getRomPath();
        if (romPath == null) return false;
        try {
            if (flushBefore) {
                emulatorBridge.flushSram();
            }
            emulatorBridge.nativeCloseRom();
            currentRomInfo = null;
            return loadRom(romPath);
        } catch (Throwable t) {
            Log.e(TAG, "No se pudo recargar la ROM", t);
            return false;
        }
    }

    // ═══ Save state (encargo calle 12 dic, ítem 5) ═══

    /** Pide guardar el estado (menú). Se aplica en el próximo frame. */
    public void requestSaveState() {
        pendingSaveState = true;
    }

    /** Pide cargar el estado guardado (menú). Próximo frame. */
    public void requestLoadState() {
        pendingLoadState = true;
    }

    /**
     * Pide reiniciar el juego desde cero: borra el save state y recarga
     * la ROM (el .sav de batería no se toca). Sin borrar el estado, la
     * reanudación automática lo resucitaría en la siguiente apertura.
     */
    public void requestRestartGame() {
        pendingRestartGame = true;
    }

    public boolean hasQuickState() {
        return quickStateStore != null && currentRomInfo != null
                && quickStateStore.has(currentRomInfo.gameCode);
    }

    private void consumePendingStateRequests() {
        if (pendingRestartGame) {
            pendingRestartGame = false;
            if (quickStateStore != null && currentRomInfo != null) {
                quickStateStore.delete(currentRomInfo.gameCode);
            }
            reloadRom(true);
            Log.i(TAG, "Juego reiniciado (save state borrado)");
            return;
        }
        if (pendingSaveState) {
            pendingSaveState = false;
            captureQuickState();
            saveStateDone = true;
        }
        if (pendingLoadState) {
            pendingLoadState = false;
            resumeFromQuickState();
        }
    }

    /** Solo hilo de emulación (o initialize, antes de la bomba). */
    private void captureQuickState() {
        if (quickStateStore == null || currentRomInfo == null
                || emulatorBridge == null) {
            return;
        }
        byte[] state = emulatorBridge.saveStateBytes();
        if (state != null
                && quickStateStore.write(currentRomInfo.gameCode, state)) {
            Log.i(TAG, "Save state guardado (" + state.length + " B)");
        } else {
            Log.w(TAG, "No se pudo guardar el save state");
        }
    }

    /** Solo hilo de emulación (o initialize, antes de la bomba). */
    private void resumeFromQuickState() {
        if (quickStateStore == null || currentRomInfo == null
                || emulatorBridge == null) {
            return;
        }
        byte[] state = quickStateStore.read(currentRomInfo.gameCode);
        if (state == null) {
            return;
        }
        if (emulatorBridge.loadStateBytes(state)) {
            Log.i(TAG, "Save state reanudado sin pasar por la intro");
        } else {
            Log.w(TAG, "Save state rechazado por el core; arranque normal");
        }
    }

    /**
     * Reemplaza los flags en memoria por los persistidos. A diferencia de
     * {@link #loadState()}, no mezcla flags de la sesiÃƒÂ³n anterior.
     */
    public void reloadState() {
        java.util.Arrays.fill(eventFlags, 0);
        saveManager.loadState(eventFlags);
    }

    /**
     * Guarda el estado actual (RULES.md Ã‚Â§5: Auto-guardado).
     */
    public void saveState() {
        saveManager.saveState(eventFlags);
        if (listener != null) {
            listener.onSaveCompleted();
        }
    }

    /**
     * Carga el estado guardado.
     */
    public void loadState() {
        saveManager.loadState(eventFlags);
    }

    /**
     * Establece un flag de evento (RULES.md Ã‚Â§4).
     */
    public void setEventFlag(int flag) {
        if (flag >= 0 && flag < eventFlags.length) {
            eventFlags[flag] = 1;
        }
    }

    /**
     * Verifica si un flag de evento estÃƒÂ¡ activo.
     */
    public boolean getEventFlag(int flag) {
        if (flag >= 0 && flag < eventFlags.length) {
            return eventFlags[flag] == 1;
        }
        return false;
    }

    // Ã¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢Â
    // VISION.md B3: flags reales de SRAM (mecanismo listo, sin mapa).
    // Cada entrada es {offset en el .sav, bit}. Tabla VACÃƒÂA a propÃƒÂ³sito:
    // las direcciones se llenan con el volcado POCO (sram_dump.txt),
    // nunca adivinadas. Mientras tanto todo sigue por eventFlags[].
    // Ã¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢Â
    private static final int[][] SRAM_FLAG_MAP = {
    };

    /**
     * Lee un bit de la SRAM cruda del cartucho. -1 = sin SRAM o sin mapa.
     */
    public int readSramFlagBit(int mapIndex) {
        try {
            if (emulatorBridge == null) return -1;
            if (mapIndex < 0 || mapIndex >= SRAM_FLAG_MAP.length) return -1;
            int off = SRAM_FLAG_MAP[mapIndex][0];
            int bit = SRAM_FLAG_MAP[mapIndex][1] & 0x07;
            int size = emulatorBridge.nativeSramSize();
            if (off < 0 || off >= size) return -1;
            return (emulatorBridge.readSramRaw(off) >> bit) & 0x01;
        } catch (Throwable t) {
            return -1;
        }
    }

    // Ã¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢Â
    // RULES.md Ã‚Â§8: Post-Game (BOSS + Varicolor)
    // Ã¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢ÂÃ¢â€¢Â

    public boolean isLeagueComplete() { return getEventFlag(LEAGUE_COMPLETE_FLAG); }

    public static boolean isShinyVariant(int speciesFlags) { return (speciesFlags & SHINY_BIT) != 0; }

    /**
     * Ã‚Â§8.1 BOSS bloqueado sin Liga.
     */
    public boolean canEncounterBoss(int level, boolean isLegendary) {
        if (isLegendary && level > BOSS_MIN_LEVEL && !isLeagueComplete()) return false;
        return true;
    }

    /**
     * Ã‚Â§5 + Ã‚Â§8.2 entrada ÃƒÂºnica de batalla con auto-guardado.
     * Ã‚Â§8 congelado (RULES.md regla 5): no se inyecta nada en RAM.
     */
    public boolean startBossEncounter(int level, boolean isLegendary, int speciesFlags) {
        saveState();
        // Post-game Ã‚Â§8 congelado: nunca se inicia un BOSS.
        return false;
    }

    /**
     * Ã‚Â§8.3 captura 100% shiny (ignora ballRate/hp).
     */
    public boolean tryCalculateCapture(boolean isShiny, float ballRate, float hpFraction) {
        if (isShiny) { notifyCaptureSuccess(); return true; }
        return ballRate > hpFraction;
    }

    /**
     * Notifica una captura exitosa (RULES.md Ã‚Â§7).
     */
    public void notifyCaptureSuccess() {
        accessoryService.triggerCaptureSuccess();
        if (listener != null) {
            listener.onCaptureSuccess();
        }
    }

    /**
     * Notifica un efecto de estado (veneno/quemadura) (RULES.md Ã‚Â§7).
     */
    public void notifyStatusAlert() {
        accessoryService.triggerStatusAlert();
        if (listener != null) {
            listener.onStatusAlert();
        }
    }

    /**
     * Conecta con el accesorio BLE.
     */
    public void connectAccessory(android.bluetooth.BluetoothDevice device) {
        accessoryService.connect(device);
    }

    /**
     * Desconecta el accesorio BLE.
     */
    public void disconnectAccessory() {
        accessoryService.disconnect();
    }

    /**
     * Obtiene el gestor de modos de control.
     */
    public ControlModeManager getControlModeManager() {
        return controlModeManager;
    }

    /**
     * Obtiene el servicio de clima.
     */
    public WeatherService getWeatherService() {
        return weatherService;
    }

    /**
     * Obtiene el gestor de geovallas.
     */
    public GeofenceManager getGeofenceManager() {
        return geofenceManager;
    }

    /**
     * Obtiene el servicio de guardado.
     */
    public SaveManager getSaveManager() {
        return saveManager;
    }

    /**
     * Obtiene el pipeline de emulaciÃƒÂ³n (para el renderer Java).
     */
    public EmulationPipeline getEmulationPipeline() {
        return emulationPipeline;
    }

    /**
     * Tabla de encuentro de Gen 2 para diagnÃƒÂ³stico (spec 009, solo lectura).
     * No modifica la ROM ni el estado del juego.
     */
    public int[] getWildTable(int group, int map, int kind) {
        if (emulatorBridge == null) {
            return null;
        }
        return emulatorBridge.getWildTable(group, map, kind);
    }

    /**
     * Mapa actual del jugador (spec 009, slice 2: solo lectura).
     * No modifica la ROM ni el estado del juego.
     */
    public int[] getCurrentMap() {
        if (emulatorBridge == null) {
            return null;
        }
        return emulatorBridge.getCurrentMap();
    }

    /**
     * Verifica si el juego estÃƒÂ¡ en ejecuciÃƒÂ³n.
     */
    public boolean isRunning() {
        return isRunning;
    }

    /**
     * Verifica si el juego estÃƒÂ¡ pausado.
     */
    public boolean isPaused() {
        return isPaused;
    }
}


