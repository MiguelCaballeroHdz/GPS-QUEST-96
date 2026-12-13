package com.gpsquest96.gps;

/**
 * Host test de la clave de caché del corredor OSM (perf, dic 2026).
 * <p>
 * Compila la clase REAL `OsmDataFetcher` contra stubs de Android. Sin
 * emulador, sin red y sin POCO.
 * <p>
 * Contexto: la clave `corr9_%.5f_%.5f` cuantizaba a ~1 m, así que caminar unos
 * pasos generaba una clave nueva y golpeaba Overpass (hoy con ambos endpoints
 * caídos). La clave nueva usa 3 decimales (~111 m de latitud) para reutilizar
 * el JSON ya descargado; esto solo es correcto si dos centros cercanos caen en
 * la misma celda y dos lejanos no. Estas comprobaciones fijan:
 * <ol>
 *   <li>Dentro de una celda (centro ± ~50 m) la clave no cambia.</li>
 *   <li>El borde existe: dos puntos a ~2 m pueden caer en celdas distintas.
 *       Es esperado y seguro: el corredor cubre 150 m de radio, así que aun
 *       con el vecino la data cacheada sigue conteniendo al centro pedido.</li>
 *   <li>Centros a más de una celda NO comparten clave (no sirven datos ajenos).</li>
 *   <li>Radio y span forman parte de la clave (no se mezclan corredores).</li>
 *   <li>La clave es determinista y conserva el prefijo `corr9_`.</li>
 *   <li>La clave exacta anterior (5 decimales) sigue disponible para migrar.</li>
 * </ol>
 */
public class OsmCacheKeyHostTest {

    private static int checks = 0;

    /** Centro de celda: 19.563 / -96.918 (3 decimales). */
    private static final double LAT = 19.56300;
    private static final double LON = -96.91800;
    private static final double RADIUS = 150.0;
    private static final double SPAN = 120.0;

    public static void main(String[] args) {
        nearbyPointsShareCell();
        cellBoundaryIsExpected();
        farPointsDoNotShareCell();
        radiusAndSpanMatter();
        keyIsDeterministicAndPrefixed();
        legacyKeyStillAvailable();
        System.out.println("OSM CACHE KEY HOST TEST OK (" + checks + " comprobaciones)");
        staleExpiry();
        neighborKeys();
    }

    /** Caminar unos metros dentro de la celda debe reutilizar el mismo fichero. */
    private static void nearbyPointsShareCell() {
        String base = OsmDataFetcher.corridorCacheKey(LAT, LON, RADIUS, SPAN);
        // ~33 m al sur y ~31 m al oeste (sigue en 19.563 / -96.918).
        String southWest = OsmDataFetcher.corridorCacheKey(LAT - 0.0003, LON - 0.0003,
                RADIUS, SPAN);
        // ~33 m al norte y ~21 m al este.
        String northEast = OsmDataFetcher.corridorCacheKey(LAT + 0.0003, LON + 0.0002,
                RADIUS, SPAN);
        // Casi en el borde de la celda (~54 m al sur, ~51 m al oeste).
        String edge = OsmDataFetcher.corridorCacheKey(LAT - 0.00049, LON - 0.00049,
                RADIUS, SPAN);
        check("centro y -33/-31 m comparten clave", base.equals(southWest));
        check("centro y +33/+21 m comparten clave", base.equals(northEast));
        check("centro y casi-borde comparten clave", base.equals(edge));
    }

    /**
     * El borde de la cuantización existe y se documenta: 19.56249 y 19.56251
     * caen en celdas distintas. No es un fallo: el error máximo es ~55 m y el
     * corredor cubre 150 m, por lo que la data del vecino aún sirve.
     */
    private static void cellBoundaryIsExpected() {
        String below = OsmDataFetcher.corridorCacheKey(19.56249, LON, RADIUS, SPAN);
        String above = OsmDataFetcher.corridorCacheKey(19.56251, LON, RADIUS, SPAN);
        check("borde 19.5625: arriba y abajo difieren", !below.equals(above));
        check("abajo normaliza a 19.562", below.contains("19.562"));
        check("arriba normaliza a 19.563", above.contains("19.563"));
    }

    /** Cruzar de celda sí debe cambiar la clave. */
    private static void farPointsDoNotShareCell() {
        String base = OsmDataFetcher.corridorCacheKey(LAT, LON, RADIUS, SPAN);
        // ~222 m al norte: celda distinta.
        String north = OsmDataFetcher.corridorCacheKey(LAT + 0.002, LON, RADIUS, SPAN);
        // ~210 m al oeste: celda distinta.
        String west = OsmDataFetcher.corridorCacheKey(LAT, LON - 0.002, RADIUS, SPAN);
        check("+222 m NO comparte clave", !base.equals(north));
        check("-210 m NO comparte clave", !base.equals(west));
        check("norte y oeste tampoco coinciden", !north.equals(west));
    }

    /** Radio y span son parte de la identidad del corredor. */
    private static void radiusAndSpanMatter() {
        String base = OsmDataFetcher.corridorCacheKey(LAT, LON, RADIUS, SPAN);
        String otherRadius = OsmDataFetcher.corridorCacheKey(LAT, LON, 200.0, SPAN);
        String otherSpan = OsmDataFetcher.corridorCacheKey(LAT, LON, RADIUS, 200.0);
        check("otro radio cambia la clave", !base.equals(otherRadius));
        check("otro span cambia la clave", !base.equals(otherSpan));
    }

    /** Formato estable y sin estado. */
    private static void keyIsDeterministicAndPrefixed() {
        String a = OsmDataFetcher.corridorCacheKey(LAT, LON, RADIUS, SPAN);
        String b = OsmDataFetcher.corridorCacheKey(LAT, LON, RADIUS, SPAN);
        check("misma entrada produce la misma clave", a.equals(b));
        check("prefijo corr9_", a.startsWith("corr9_"));
        check("clave de 3 decimales", a.contains("19.563"));
        check("radio y span presentes", a.endsWith("_150_120"));
        check("longitud negativa válida", a.contains("-96.918"));
    }

    /** La clave vieja debe seguir existiendo para migrar caché ya descargada. */
    private static void legacyKeyStillAvailable() {
        String legacy = OsmDataFetcher.legacyCorridorKey(19.56280, -96.91847, RADIUS, SPAN);
        String key = OsmDataFetcher.corridorCacheKey(19.56280, -96.91847, RADIUS, SPAN);
        check("clave legacy conserva 5 decimales", legacy.contains("19.56280"));
        check("clave legacy conserva longitud exacta", legacy.contains("-96.91847"));
        check("clave legacy prefijo corr9_", legacy.startsWith("corr9_"));
        check("legacy y nueva no son iguales", !legacy.equals(key));
        check("legacy de un punto con 3 decimales",
                OsmDataFetcher.legacyCorridorKey(19.563, -96.918, RADIUS, SPAN)
                        .contains("19.56300"));
    }

    /** Encargo calle 12 dic: la caducada no se borra; es el respaldo sin red. */
    private static void staleExpiry() {
        long now = 1000000000000L;
        long ttl = 7L * 24 * 60 * 60 * 1000;
        check("mtime desconocido no caduca", !OsmDataFetcher.isExpired(0, now));
        check("recien escrita no caduca", !OsmDataFetcher.isExpired(now - 1000, now));
        check("justo en el TTL no caduca", !OsmDataFetcher.isExpired(now - ttl, now));
        check("pasado el TTL caduca (respaldo, no borrado)",
                OsmDataFetcher.isExpired(now - ttl - 1, now));
    }

    /** Encargo calle 12 dic: las 8 celdas vecinas, sin la propia. */
    private static void neighborKeys() {
        String[] neighbors = OsmDataFetcher.neighborCorridorKeys(
                LAT, LON, RADIUS, SPAN);
        check("ocho vecinas", neighbors.length == 8);
        String own = OsmDataFetcher.corridorCacheKey(LAT, LON, RADIUS, SPAN);
        boolean ownIncluded = false;
        boolean northIncluded = false;
        String north = OsmDataFetcher.corridorCacheKey(
                LAT + 0.001, LON, RADIUS, SPAN);
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (String k : neighbors) {
            if (k.equals(own)) ownIncluded = true;
            if (k.equals(north)) northIncluded = true;
            seen.add(k);
        }
        check("la propia no es vecina", !ownIncluded);
        check("incluye la celda norte", northIncluded);
        check("sin vecinas repetidas", seen.size() == 8);
    }

    private static void check(String name, boolean ok) {
        checks++;
        System.out.println((ok ? "  OK   " : "  FALLO") + "  " + name);
        if (!ok) throw new AssertionError("Fallo: " + name);
    }
}
