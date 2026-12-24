package com.gpsquest96.ui;

/**
 * Nombre visible de la ROM (encargo calle 12 dic, ítem 5): en el menú
 * se muestra el título de cabecera o el nombre de archivo, nunca la
 * ruta completa con directorios. Clase pura para host-testearla.
 */
public final class RomDisplayName {

    private RomDisplayName() {
    }

    /** Nombre de archivo sin directorios (acepta '/' y '\\'). */
    public static String fileNameOnly(String path) {
        if (path == null) {
            return "";
        }
        String p = path.trim();
        int slash = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        return slash >= 0 ? p.substring(slash + 1) : p;
    }

    /**
     * Texto para el menú: título de cabecera si existe; si no, el
     * nombre de archivo; si tampoco hay, "Sin ROM".
     */
    public static String display(String headerTitle, String romPath) {
        if (headerTitle != null && !headerTitle.trim().isEmpty()) {
            return headerTitle.trim();
        }
        String name = fileNameOnly(romPath);
        return name.isEmpty() ? "Sin ROM" : name;
    }
}
