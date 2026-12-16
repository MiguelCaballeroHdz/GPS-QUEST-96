package com.gpsquest96.route;

/**
 * Doble validación de la spec 004 (§4 R3, slice 3): compara las tres señales
 * —llegada, consumo y destino— y marca lecturas dudosas.
 * <p>
 * Solo lectura: no avanza {@code posicion}, no escribe {@code resueltos[]} ni
 * toca la ruta. El estado de progreso real llega en el slice 4.
 */
public final class RouteProgressTracker {

    /** Muestra de un instante. Inmutable. */
    public static final class Sample {
        public final int nodeIndex;
        public final RomPositionReader.Position position;
        public final boolean arrival;
        public final boolean consumption;
        public final boolean destination;
        public final boolean doubtful;

        Sample(int nodeIndex, RomPositionReader.Position position,
                boolean arrival, boolean consumption, boolean destination,
                boolean doubtful) {
            this.nodeIndex = nodeIndex;
            this.position = position;
            this.arrival = arrival;
            this.consumption = consumption;
            this.destination = destination;
            this.doubtful = doubtful;
        }

        public String logLine() {
            return "004 estado: nodo=" + nodeIndex
                    + " pos=" + (position != null ? position.describe() : "sin lectura")
                    + " llegada=" + yn(arrival)
                    + " consumo=" + yn(consumption)
                    + " destino=" + yn(destination)
                    + " dudoso=" + yn(doubtful);
        }

        private static String yn(boolean value) {
            return value ? "sí" : "no";
        }
    }

    private RomPositionReader.Position previous;
    private boolean hasPrevious;

    /**
     * Evalúa un nodo de la ruta contra el fix actual.
     *
     * @param route     ruta activa (puede ser null)
     * @param posicion  nodo pendiente según el progreso persistido (solo lectura)
     * @param position  snapshot de la posición del jugador en los datos del usuario
     * @param lat       latitud del fix GPS real
     * @param lon       longitud del fix GPS real
     * @param mapState  true si el emulador está en estado MAP (no menú/batalla)
     */
    public Sample sample(Route route, int posicion,
            RomPositionReader.Position position, double lat, double lon,
            boolean mapState) {

        RouteNode node = null;
        if (route != null && posicion >= 0 && posicion < route.nodes.size()) {
            node = route.nodes.get(posicion);
        }

        boolean positionValid = position != null && position.valid;

        boolean arrival = node != null
                && RouteGenerator.haversineM(lat, lon, node.lat, node.lon)
                        <= node.radiusM;

        // Consumo = el avatar se movió entre dos snapshots mientras el emulador
        // está en el mapa. En menú/batalla la posición ROM puede cambiar sin que
        // el jugador camine, así que no cuenta.
        boolean consumption = mapState && positionValid && hasPrevious
                && previous != null && previous.valid
                && (position.x != previous.x || position.y != previous.y);

        boolean destination = node != null && positionValid
                && node.destMapId != RouteNode.NO_DEST
                && position.mapId == node.destMapId
                && (node.destX == RouteNode.NO_DEST || position.x == node.destX)
                && (node.destY == RouteNode.NO_DEST || position.y == node.destY);

        // Dudosas: lectura ROM inválida, llegada sin avance del avatar (drift) o
        // destino alcanzado sin estar físicamente en el radio.
        boolean doubtful = node == null
                || !positionValid
                || (arrival && !consumption && !destination)
                || (destination && !arrival);

        previous = position;
        hasPrevious = positionValid;

        return new Sample(posicion, position, arrival, consumption, destination,
                doubtful);
    }
}
