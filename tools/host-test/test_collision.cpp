// Host test del lector de rejilla de colisión (spec 019, slice 1).
//
// Sin ROM real: verifica el contrato del lector sobre ROMs sintéticas:
// sin ROM no hay rejilla, con ROM sin estructura validada no hay rejilla
// (M4: nunca se fabrica), y grupo/mapa inválidos se rechazan.
// Con ROM real: define GPSQUEST_ROM_GEN2 y comprueba que el lector no
// inventa nada (el localizador aterriza con el volcado 005).
// Ejecutar con run.sh / run.ps1.
#include "core/collision.h"
#include "core/rom_loader.h"

#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

static int failures = 0;
static int checks = 0;

#define CHECK(cond) do { \
    ++checks; \
    if (!(cond)) { \
        std::printf("FAIL line %d: %s\n", __LINE__, #cond); \
        ++failures; \
    } \
} while (0)

static bool writeFile(const std::string& path, const std::vector<uint8_t>& data) {
    FILE* f = std::fopen(path.c_str(), "wb");
    if (f == nullptr) {
        return false;
    }
    const size_t n = std::fwrite(data.data(), 1, data.size(), f);
    std::fclose(f);
    return n == data.size();
}

int main(int argc, char** argv) {
    const std::string dir = (argc > 1) ? argv[1] : ".";
    const std::string romPath = dir + "/test_collision.gbc";

    // --- 1. Sin ROM: NO_ROM, nunca OK ---
    {
        gpsquest96::CollisionReader reader;
        CHECK(!reader.isLoaded());
        gpsquest96::CollisionGridData grid;
        CHECK(reader.lookup(1, 1, grid) == gpsquest96::CollisionStatus::NO_ROM);
        CHECK(reader.lookup(24, 3, grid) == gpsquest96::CollisionStatus::NO_ROM);
        CHECK(grid.empty());
    }

    // --- 2. ROM sintética sin estructura de colisión: NOT_FOUND (M4) ---
    std::vector<uint8_t> rom(0x8000, 0);
    // Cabecera mínima para que el cargador la acepte: tipo de cartucho
    // MBC3+TIMER (familia 2) y tamaño 2 MB como una ROM real.
    rom[0x147] = 0x10;
    rom[0x148] = 0x07;
    // Basura con pinta de datos: bytes de colisión sueltos sin estructura
    // que los valide no deben aceptarse como rejilla.
    for (size_t i = 0x1000; i < 0x2000; i++) {
        rom[i] = static_cast<uint8_t>(i & 0xFF);
    }
    CHECK(writeFile(romPath, rom));
    {
        gpsquest96::RomLoader loader;
        CHECK(loader.open(romPath.c_str()));
        gpsquest96::CollisionReader reader;
        CHECK(reader.load(loader));
        CHECK(reader.isLoaded());
        gpsquest96::CollisionGridData grid;
        CHECK(reader.lookup(1, 1, grid) == gpsquest96::CollisionStatus::NOT_FOUND);
        CHECK(reader.lookup(24, 3, grid) == gpsquest96::CollisionStatus::NOT_FOUND);
        CHECK(grid.empty());
        // Grupo/mapa fuera de rango: rechazados sin tocar nada.
        CHECK(reader.lookup(0, 1, grid) == gpsquest96::CollisionStatus::NOT_FOUND);
        CHECK(reader.lookup(27, 1, grid) == gpsquest96::CollisionStatus::NOT_FOUND);
        CHECK(reader.lookup(1, 0, grid) == gpsquest96::CollisionStatus::NOT_FOUND);
        CHECK(grid.empty());
        // clear() vuelve a NO_ROM.
        reader.clear();
        CHECK(!reader.isLoaded());
        CHECK(reader.lookup(1, 1, grid) == gpsquest96::CollisionStatus::NO_ROM);
    }

    // --- 3. ROM real opcional: el lector no inventa nada ---
    const char* realPath = std::getenv("GPSQUEST_ROM_GEN2");
    if (realPath != nullptr) {
        gpsquest96::RomLoader loader;
        if (loader.open(realPath)) {
            gpsquest96::CollisionReader reader;
            CHECK(reader.load(loader));
            gpsquest96::CollisionGridData grid;
            // Hoy el localizador aún no existe: NOT_FOUND es lo correcto
            // (M4). Cuando aterrice con el volcado 005, este test pedirá OK
            // para el mapa inicial (grupo 24, mapa 3).
            CHECK(reader.lookup(24, 3, grid) == gpsquest96::CollisionStatus::NOT_FOUND);
            CHECK(grid.empty());
        }
    }

    if (failures != 0) {
        std::printf("test_collision: %d fallos de %d comprobaciones\n", failures, checks);
        return 1;
    }
    std::printf("test_collision OK (%d comprobaciones)\n", checks);
    return 0;
}
