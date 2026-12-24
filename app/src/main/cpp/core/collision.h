#ifndef GPSQUEST96_COLLISION_H
#define GPSQUEST96_COLLISION_H

#include <cstddef>
#include <cstdint>
#include <vector>

namespace gpsquest96 {

class RomLoader;

/**
 * Rejilla de colisión del mapa actual (spec 019, slice 1).
 *
 * El juego es la autoridad de su propia colisión: cada casilla tiene un
 * byte (pokecrystal, `GetCoordTileCollision`, home/map.asm) que dice si se
 * puede pisar a pie. La rejilla es ese byte por casilla, en filas.
 *
 * Localización (mismo principio que `WildTableReader` / `WildRoutineLocator`):
 * localizar por estructura y validar, nunca un offset a ciegas. Sin datos
 * de colisión validados, NO hay rejilla (M4) y nunca se fabrica una.
 *
 * ESTADO DE ESTE SLICE: la costura existe (lector + JNI + host test), pero
 * el localizador aún no encuentra ninguna rejilla: la firma de
 * `GetCoordTileCollision` y su llamada controlada (patrón wild_routine)
 * se pinnean con el volcado POCO de la 005, que es quien confirma la
 * estructura real de mapas de la ROM del usuario. Hasta entonces,
 * `lookup()` devuelve NOT_FOUND y el camino no se activa en el
 * dispositivo (el GPS sigue con el conductor por rumbo, ver GameEngine).
 * El localizador es una sola función (`findGrid`): cuando aterrice, nada
 * de Pathfinder, PathFollower, GameEngine ni MainActivity cambia.
 */
enum class CollisionStatus : uint8_t {
    OK = 0,
    NOT_FOUND = 1,  // sin rejilla validada para ese mapa (M4: no hay camino)
    NO_ROM = 2      // sin ROM cargada o demasiado pequeña
};

struct CollisionGridData {
    uint8_t group = 0;
    uint8_t map = 0;
    uint16_t width = 0;   // casillas de ancho
    uint16_t height = 0;  // casillas de alto
    // Un byte de colisión por casilla, por filas (y * width + x).
    std::vector<uint8_t> cells;

    bool empty() const { return cells.empty() || width == 0 || height == 0; }

    int cell(int x, int y) const {
        if (x < 0 || y < 0 || x >= width || y >= height) return -1;
        return cells[static_cast<size_t>(y) * width + x];
    }
};

/**
 * Lector cacheado de la rejilla de colisión.
 *
 * `load()` solo guarda la referencia a la ROM. Es de solo lectura: no
 * escribe en la ROM ni en el estado del juego.
 */
class CollisionReader {
public:
    bool load(const RomLoader& loader);

    bool isLoaded() const { return loaded_; }

    /**
     * Busca la rejilla del mapa. Devuelve OK solo con una rejilla
     * validada; NOT_FOUND en cualquier otro caso (M4). Nunca inventa.
     */
    CollisionStatus lookup(uint8_t group, uint8_t map, CollisionGridData& out) const;

    void clear();

private:
    const RomLoader* source_ = nullptr;
    const uint8_t* data_ = nullptr;
    size_t size_ = 0;
    bool loaded_ = false;

    // Localizador (pendiente del volcado 005): hoy siempre NOT_FOUND.
    bool findGrid(uint8_t group, uint8_t map, CollisionGridData& out) const;
};

} // namespace gpsquest96

#endif // GPSQUEST96_COLLISION_H
