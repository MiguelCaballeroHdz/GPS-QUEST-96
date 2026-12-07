#include "core/collision.h"

#include "core/rom_loader.h"

namespace gpsquest96 {

namespace {

// Mismos límites que nativeGetWildTable / nativeGetCurrentMap.
bool validMap(uint8_t group, uint8_t map) {
    return group >= 1 && group <= 26 && map >= 1;
}

// Dimensiones sanas de una rejilla de mapa (casillas). Los mapas son
// pequeños (decenas de casillas por lado); 256 es el tope defensivo.
bool validDimensions(uint16_t width, uint16_t height) {
    return width >= 1 && width <= 256 && height >= 1 && height <= 256;
}

} // namespace

bool CollisionReader::load(const RomLoader& loader) {
    source_ = &loader;
    data_ = loader.data();
    size_ = loader.size();
    loaded_ = (data_ != nullptr && size_ > 0);
    return loaded_;
}

CollisionStatus CollisionReader::lookup(uint8_t group, uint8_t map,
                                        CollisionGridData& out) const {
    if (!loaded_ || data_ == nullptr || size_ == 0) {
        return CollisionStatus::NO_ROM;
    }
    if (!validMap(group, map)) {
        return CollisionStatus::NOT_FOUND;
    }
    if (findGrid(group, map, out)) {
        if (!validDimensions(out.width, out.height)) {
            return CollisionStatus::NOT_FOUND;
        }
        if (out.cells.size() !=
            static_cast<size_t>(out.width) * out.height) {
            return CollisionStatus::NOT_FOUND;
        }
        out.group = group;
        out.map = map;
        return CollisionStatus::OK;
    }
    return CollisionStatus::NOT_FOUND;
}

bool CollisionReader::findGrid(uint8_t /* group */, uint8_t /* map */,
                               CollisionGridData& /* out */) const {
    // PENDIENTE del volcado POCO de la 005 (spec 019, slice 1).
    //
    // El camino correcto, ya probado por la 009 con RandomEncounter, es
    // que el propio juego resuelva su colisión: localizar
    // `GetCoordTileCollision` (home/map.asm, ROM0) por firma de
    // instrucciones (patrón WildRoutineLocator: la firma aparece
    // EXACTAMENTE una vez o no se llama a nada) y llamarla de forma
    // controlada por casilla, con su convención de llamada, leyendo el
    // byte que devuelve. La rutina lee wMapWidth/wMapHeight,
    // wOverworldMapBlocks y la tabla de colisión del tileset desde la
    // WRAM que el propio juego mantiene: no hace falta ningún offset
    // nuestro, y el byte que devuelve es la autoridad.
    //
    // La firma no se escribe aquí sin haberla leído en el desensamblado
    // (pret/pokecrystal, home/map.asm ~1711) y cruzado contra la ROM
    // real: una firma inventada es peor que ninguna, porque localizaría
    // basura y la validación posterior no la vería. El volcado 005 es
    // quien confirma la estructura real de mapas de la ROM del usuario.
    //
    // Hasta entonces: M4. Sin rejilla validada no hay camino, y el
    // conductor por rumbo sigue activo en el dispositivo (GameEngine).
    return false;
}

void CollisionReader::clear() {
    source_ = nullptr;
    data_ = nullptr;
    size_ = 0;
    loaded_ = false;
}

} // namespace gpsquest96
