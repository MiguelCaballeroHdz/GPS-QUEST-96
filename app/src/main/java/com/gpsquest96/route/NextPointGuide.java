package com.gpsquest96.route;

import java.util.Locale;

/**
 * Guía del punto siguiente (spec 022): qué nodo de la Ruta Maestra se
 * resalta en el mapa, a qué distancia está y cuándo se avanza al
 * siguiente por geovalla.
 * <p>
 * Java puro, sin Android, para verificarse con host tests. No dibuja ni
 * persiste: el dibujo vive en el renderer del mapa y el índice se guarda
 * en el progreso de la ruta ({@link RouteProgress}, campo {@code guia}).
 * <p>
 * <b>Relación con {@code posicion} (spec 004):</b> la guía lleva su
 * propio índice porque la decisión de la spec 022 es «entrar al radio
 * del punto cuenta», mientras que el avance de {@code posicion} exige
 * además consumo (el avatar se movió, R5 anti-skip) y la resolución del
 * evento exige destino (R8). La guía nunca resuelve nodos ni toca
 * {@code resueltos[]}: solo dice hacia dónde caminar. Se sincroniza con
 * {@code posicion} en cada paso del progreso:
 * <ul>
 *   <li>Si {@code posicion} va por delante de la guía (el progreso
 *       avanzó con consumo), la guía sube hasta {@code posicion}: el
 *       resaltado nunca apunta a un nodo ya superado por la secuencia.</li>
 *   <li>Si hubo re-enganche (R6, {@code posicion} bajó a un pendiente),
 *       la guía baja con ella: el resaltado vuelve al nodo que el
 *       re-enganche devolvió al jugador.</li>
 *   <li>Fuera de esos casos, la guía avanza sola por geovalla: entrar
 *       al radio efectivo del nodo resaltado salta al siguiente, aunque
 *       el avatar esté atascado y {@code posicion} no se mueva. Ese es
 *       el punto de la spec 022: la meta visible no depende del atasco
 *       del avatar.</li>
 * </ul>
 * <p>
 * <b>Radio de geovalla:</b> el radio del nodo ({@code radius_m}, hoy
 * 15 m en los generados) con un mínimo de {@link #MIN_GUIDE_RADIUS_M}
 * (30 m, dentro del 25–40 m sugerido por la spec para precisión GPS
 * urbana). Un nodo importado con radio mayor conserva el suyo.
 * <p>
 * <b>Distancia honesta:</b> sin fix fresco la distancia es
 * {@code NaN} y la etiqueta muestra «—», nunca un número congelado
 * (spec 022 §3). Un fix es fresco si su edad no supera
 * {@link #FIX_STALE_MS}; el avance por geovalla además exige un fix
 * fiable (precisión conocida y no mayor que el radio efectivo), para
 * que un fix impreciso no regale llegadas.
 * <p>
 * Todos los métodos son {@code synchronized}: la guía la tocan el hilo
 * del motor (fixes GPS) y el hilo UI (joystick de Sofá).
 */
public final class NextPointGuide {

    /** Radio mínimo de la geovalla de la guía (spec 022: 25–40 m). */
    public static final double MIN_GUIDE_RADIUS_M = 30.0;

    /** Edad máxima de un fix para mostrar distancia (2 ciclos de 5 s). */
    public static final long FIX_STALE_MS = 10000L;

    /** La ruta que se recorre (solo lectura). */
    public final Route route;

    private int guideIndex;

    /**
     * Guía para {@code route} empezando en {@code initialIndex} (el
     * guardado en el progreso; se recorta a 0..N, N = ruta terminada).
     */
    public NextPointGuide(Route route, int initialIndex) {
        if (route == null) throw new IllegalArgumentException("ruta nula");
        if (route.nodes.isEmpty()) throw new IllegalArgumentException("ruta sin nodos");
        this.route = route;
        this.guideIndex = clamp(initialIndex);
    }

    private int clamp(int index) {
        if (index < 0) return 0;
        return Math.min(index, route.nodes.size());
    }

    /** Índice del nodo resaltado (0..N; N = ruta terminada). */
    public synchronized int guideIndex() {
        return guideIndex;
    }

    /** true si la guía llegó al final de la ruta. */
    public synchronized boolean isFinished() {
        return guideIndex >= route.nodes.size();
    }

    /** Nodo resaltado, o null si la ruta terminó. */
    public synchronized RouteNode nextNode() {
        return isFinished() ? null : route.nodes.get(guideIndex);
    }

    /**
     * Radio efectivo de geovalla de un nodo: el suyo con el mínimo de
     * la guía. Determinista y sin estado.
     */
    public static double effectiveRadiusM(RouteNode node) {
        if (node == null) return MIN_GUIDE_RADIUS_M;
        return Math.max(node.radiusM, MIN_GUIDE_RADIUS_M);
    }

    /**
     * true si un fix con esa hora sigue fresco en {@code nowMs}. Una
     * hora ligeramente futura (deriva de reloj GPS/dispositivo) cuenta
     * como fresca; una hora muy futura o muy vieja no.
     */
    public static boolean isFresh(long fixTimeMs, long nowMs) {
        long age = nowMs - fixTimeMs;
        return age <= FIX_STALE_MS && age >= -FIX_STALE_MS;
    }

    /**
     * true si el fix es fiable para decidir una llegada por geovalla:
     * precisión conocida y no mayor que el radio efectivo del nodo.
     * Es la misma idea que el bloqueo del validador (spec 004 R3),
     * aplicada al radio de la guía.
     */
    public static boolean isReliableForArrival(float accuracyM, RouteNode node) {
        // NaN, 0 o negativa = precisión desconocida (Location sin
        // hasAccuracy devuelve 0): nunca fiable, no regala llegadas.
        if (Float.isNaN(accuracyM) || accuracyM <= 0f) return false;
        return accuracyM <= effectiveRadiusM(node);
    }

    /**
     * true si el jugador ya está dentro del radio efectivo pero la
     * llegada no se puede declarar porque la precisión del fix no es
     * fiable (desconocida o mayor que el radio). Es el caso «estoy
     * encima del punto y no avanza»: sin este diagnóstico el gate de
     * calle no distingue un bug de un fix urbano impreciso. Pura.
     */
    public static boolean arrivalBlockedByAccuracy(double distanceM,
            float accuracyM, RouteNode node) {
        if (Double.isNaN(distanceM) || distanceM < 0) return false;
        if (distanceM > effectiveRadiusM(node)) return false;
        return !isReliableForArrival(accuracyM, node);
    }

    /**
     * Sincroniza la guía con {@code posicion} tras un paso del progreso
     * (avance, re-enganche o salto). Ver la relación con la spec 004 en
     * el javadoc de la clase.
     *
     * @return true si el índice de la guía cambió (hay que persistir)
     */
    public synchronized boolean syncWithProgress(int posicion, boolean reengaged) {
        int before = guideIndex;
        int pos = clamp(posicion);
        if (reengaged) {
            // El re-enganche devolvió al jugador a un pendiente: el
            // resaltado vuelve con él, nunca queda por delante.
            guideIndex = Math.min(guideIndex, pos);
        }
        if (guideIndex < pos) {
            // La secuencia ya superó este nodo: no resaltarlo.
            guideIndex = pos;
        }
        return guideIndex != before;
    }

    /** Resultado de evaluar una posición del jugador. */
    public static final class Result {
        /** true si la guía avanzó al menos un nodo en esta evaluación. */
        public final boolean advanced;
        /** Índice antes de evaluar. */
        public final int fromIndex;
        /** Índice después de evaluar. */
        public final int toIndex;
        /**
         * Distancia en metros al nodo resaltado tras la evaluación, o
         * {@code NaN} si la posición no es fiable/fresca o la ruta
         * terminó. Nunca un número viejo.
         */
        public final double distanceM;
        /** true si la ruta quedó terminada tras esta evaluación. */
        public final boolean finished;

        Result(boolean advanced, int fromIndex, int toIndex,
                double distanceM, boolean finished) {
            this.advanced = advanced;
            this.fromIndex = fromIndex;
            this.toIndex = toIndex;
            this.distanceM = distanceM;
            this.finished = finished;
        }

        /** Una línea de log: `022 guia nodo=A→B dist=D m [FIN]`. */
        public String formatLog() {
            StringBuilder sb = new StringBuilder();
            sb.append("022 guia nodo=").append(fromIndex)
                    .append("→").append(toIndex);
            if (!Double.isNaN(distanceM)) {
                sb.append(" dist=").append(Math.round(distanceM)).append(" m");
            }
            if (finished) sb.append(" FIN");
            return sb.toString();
        }
    }

    /**
     * Evalúa la posición actual del jugador contra la geovalla del nodo
     * resaltado. Si {@code reliable} es false no se avanza nada y la
     * distancia sale {@code NaN}: una posición dudosa no mueve la meta
     * ni pinta un número. Si la posición entra al radio efectivo, la
     * guía avanza (en cadena si el nodo siguiente también queda dentro
     * de su radio desde esta misma posición, p. ej. nodos pegados).
     *
     * @param reliable true si la posición puede decidir llegadas (fix
     *                 fresco y fiable en GPS Real; en Sofá, la posición
     *                 simulada siempre es «fiable» porque es la del
     *                 mapa, no un sensor)
     */
    public synchronized Result onPlayerPosition(double lat, double lon,
            boolean reliable) {
        int from = guideIndex;
        if (isFinished() || !reliable) {
            return new Result(false, from, guideIndex, Double.NaN, isFinished());
        }
        boolean advanced = false;
        while (!isFinished()) {
            RouteNode node = route.nodes.get(guideIndex);
            double d = RouteGenerator.haversineM(lat, lon, node.lat, node.lon);
            if (d > effectiveRadiusM(node)) break;
            guideIndex++;
            advanced = true;
        }
        double distance = isFinished() ? Double.NaN
                : distanceToNextM(lat, lon);
        return new Result(advanced, from, guideIndex, distance, isFinished());
    }

    /**
     * Distancia en metros al nodo resaltado desde una posición, o
     * {@code NaN} si la ruta terminó. No decide frescura: quien llama
     * decide si la posición merece un número (ver {@link #isFresh}).
     */
    public synchronized double distanceToNextM(double lat, double lon) {
        RouteNode node = nextNode();
        if (node == null) return Double.NaN;
        return RouteGenerator.haversineM(lat, lon, node.lat, node.lon);
    }

    /**
     * Etiqueta de distancia para el HUD: «Meta: 123 m», «Meta: 1.2 km»,
     * «Meta: —» sin distancia válida y «Meta: ruta completa» al final.
     * Pura y determinista (punto decimal fijo, como el resto del repo).
     */
    public static String distanceLabel(boolean finished, double distanceM) {
        if (finished) return "Meta: ruta completa";
        if (Double.isNaN(distanceM) || distanceM < 0) return "Meta: —";
        if (distanceM < 1000.0) {
            return "Meta: " + Math.round(distanceM) + " m";
        }
        return String.format(Locale.ROOT, "Meta: %.1f km", distanceM / 1000.0);
    }

    /**
     * Etiqueta con diagnóstico de precisión: si el jugador está
     * dentro del radio pero la llegada está bloqueada por la
     * precisión del fix, lo dice («Meta: 8 m · espera GPS ±45 m»)
     * en vez de dejar un número que no avanza sin explicación. Fuera
     * del radio, o con fix fiable, es la etiqueta simple. En Sofá se
     * llama con precisión NaN y distancia simulada: si la posición
     * simulada entra al radio la guía avanza en el mismo gesto, así
     * que el aviso no aparece; quien llama pasa NaN solo en GPS Real
     * sin precisión conocida.
     */
    public static String distanceLabel(boolean finished, double distanceM,
            float accuracyM, RouteNode node) {
        String base = distanceLabel(finished, distanceM);
        if (finished || !arrivalBlockedByAccuracy(distanceM, accuracyM, node)) {
            return base;
        }
        if (Float.isNaN(accuracyM) || accuracyM <= 0f) {
            return base + " \u00b7 espera GPS";
        }
        return base + " \u00b7 espera GPS \u00b1" + Math.round(accuracyM) + " m";
    }

    @Override
    public synchronized String toString() {
        return "NextPointGuide{guia=" + guideIndex + "/" + route.nodes.size()
                + (isFinished() ? " FIN" : " nodo=" + nextNode().poi) + "}";
    }
}
