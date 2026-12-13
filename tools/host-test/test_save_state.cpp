// Host test del save state (encargo calle 12 dic, ítem 5).
// Serializa CPU+MMU+PPU tras ensuciar memoria/registros/SRAM, carga en
// una máquina fresca y comprueba: (1) re-serializar da los mismos bytes,
// (2) los valores puntuales sobreviven, (3) ejecutar los mismos pasos en
// ambas máquinas produce el mismo framebuffer (determinismo), y
// (4) un estado truncado se rechaza sin aplicar.
#include "core/cpu.h"
#include "core/mmu.h"
#include "core/ppu.h"
#include "core/rom_loader.h"
#include "core/save_state.h"

#include <cstdint>
#include <cstdio>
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

static bool makeRom(const std::string& path) {
    std::vector<uint8_t> rom(0x8000, 0x00);
    // Programa en 0x0100: LD A,0x42 / LD (0xC000),A / INC A / JR -3 (loop)
    rom[0x100] = 0x3E; rom[0x101] = 0x42;          // LD A,0x42
    rom[0x102] = 0xEA; rom[0x103] = 0x00; rom[0x104] = 0xC0; // LD (C000),A
    rom[0x105] = 0x3C;                              // INC A
    rom[0x106] = 0x18; rom[0x107] = 0xFD;           // JR -3 -> 0x105
    const char* title = "TESTSTATE";
    std::memcpy(&rom[0x134], title, std::strlen(title));
    std::memcpy(&rom[0x13F], "TST1", 4);            // game code
    rom[0x143] = 0xC0;                              // CGB-only
    rom[0x147] = 0x10;                              // MBC3+TIMER+RAM+BATTERY
    rom[0x148] = 0x00;                              // 2 bancos
    rom[0x149] = 0x02;                              // 8 KB RAM
    uint8_t chk = 0;
    for (int i = 0x134; i <= 0x14C; i++) {
        chk = static_cast<uint8_t>(chk - rom[i] - 1);
    }
    rom[0x14D] = chk;
    FILE* f = std::fopen(path.c_str(), "wb");
    if (f == nullptr) return false;
    const size_t n = std::fwrite(rom.data(), 1, rom.size(), f);
    std::fclose(f);
    return n == rom.size();
}

struct Machine {
    gpsquest96::RomLoader loader;
    gpsquest96::Mmu mmu;
    gpsquest96::Ppu ppu;
    gpsquest96::Cpu cpu;

    bool boot(const std::string& rom) {
        if (!loader.open(rom.c_str())) return false;
        mmu.initialize();
        mmu.setRomLoader(&loader);
        mmu.setCgbMode(true);
        cpu.setMmu(&mmu);
        cpu.setPpu(&ppu);
        ppu.setMmu(&mmu);
        cpu.initialize();
        ppu.initialize();
        return true;
    }

    void runSteps(int steps) {
        for (int i = 0; i < steps; i++) {
            int cycles = cpu.step();
            mmu.updateTimers(cycles);
            ppu.step(cycles);
        }
    }

    std::vector<uint8_t> serialize() const {
        std::vector<uint8_t> out;
        cpu.saveState(out);
        mmu.saveState(out);
        ppu.saveState(out);
        return out;
    }

    bool deserialize(const std::vector<uint8_t>& data) {
        size_t off = 0;
        return cpu.loadState(data.data(), data.size(), off)
            && mmu.loadState(data.data(), data.size(), off)
            && ppu.loadState(data.data(), data.size(), off)
            && off == data.size();
    }

    uint32_t frameHash() const {
        const uint32_t* fb = ppu.getFrameBuffer();
        uint32_t h = 2166136261u;
        for (int i = 0; i < 160 * 144; i++) {
            h = (h ^ fb[i]) * 16777619u;
        }
        return h;
    }
};

int main(int argc, char** argv) {
    const std::string dir = (argc > 1) ? argv[1] : ".";
    const std::string rom = dir + "/teststate.gbc";
    std::remove((dir + "/teststate.sav").c_str());
    CHECK(makeRom(rom));

    Machine a;
    CHECK(a.boot(rom));
    a.runSteps(50);
    // Ensuciar estado por caminos reales de escritura.
    a.mmu.write(0xC123, 0xAB);
    a.mmu.writeVram(0x0123, 0xCD);
    a.mmu.write(0x0000, 0x0A);       // habilitar SRAM
    a.mmu.write(0xA010, 0x77);       // SRAM
    a.mmu.write(0xFF47, 0xE4);       // BGP (vía MMU/PPU)
    a.ppu.setScx(13);
    a.ppu.setScy(7);
    a.runSteps(200);

    const std::vector<uint8_t> state = a.serialize();
    CHECK(state.size() > 0x6000);

    Machine b;
    CHECK(b.boot(rom));
    CHECK(b.deserialize(state));

    // (1) Round-trip byte a byte.
    CHECK(b.serialize() == state);
    // (2) Valores puntuales.
    CHECK(b.mmu.read(0xC123) == 0xAB);
    CHECK(b.mmu.readVram(0x0123) == 0xCD);
    CHECK(b.mmu.read(0xA010) == 0x77);
    CHECK(b.ppu.getScx() == 13);
    CHECK(b.ppu.getScy() == 7);
    CHECK(b.cpu.getPC() == a.cpu.getPC());
    CHECK(b.cpu.getA() == a.cpu.getA());

    // (3) Determinismo: mismos pasos, mismo framebuffer y mismo estado.
    a.runSteps(5000);
    b.runSteps(5000);
    CHECK(a.frameHash() == b.frameHash());
    CHECK(a.serialize() == b.serialize());

    // (4) Truncado se rechaza.
    std::vector<uint8_t> truncated(state.begin(), state.begin() + 100);
    Machine c;
    CHECK(c.boot(rom));
    CHECK(!c.deserialize(truncated));

    std::printf("SAVE STATE: %d checks, %d failures\n", checks, failures);
    return failures == 0 ? 0 : 1;
}
