// Host test de cadencia de frame (diagnóstico del núcleo, spec 020).
// Mide la PPU real (`core/ppu.cpp`) con una MMU real: duraciones de modo,
// ciclos por frame y entrada en VBlank. Sin Android ni POCO.
//
// Hardware de referencia (Pan Docs):
//  - Línea visible: modo 2 (OAM, 80) + modo 3 (transfer, 172) + modo 0
//    (HBlank, 204) = 456 ciclos; 144 líneas = 65664 ciclos.
//  - VBlank: 10 líneas x 456 = 4560 ciclos; frame completo = 70224
//    ciclos (59,73 fps). IRQ de VBlank (bit 0) al entrar en LY 144.
#include "core/mmu.h"
#include "core/ppu.h"

#include <cstdint>
#include <cstdio>

using gpsquest96::Mmu;
using gpsquest96::Ppu;

static int failures = 0;
static int checks = 0;

#define CHECK(cond) do { \
    ++checks; \
    if (!(cond)) { \
        std::printf("FAIL line %d: %s\n", __LINE__, #cond); \
        ++failures; \
    } \
} while (0)

// Avanza 1 ciclo cada vez hasta que el modo cambie; devuelve los ciclos
// que duró el modo actual. Guarda en 100000 para no colgar el test.
static int measureMode(Ppu& ppu, uint8_t mode) {
    int cycles = 0;
    while (cycles < 100000 && ppu.getMode() == mode) {
        ppu.step(1);
        ++cycles;
    }
    return cycles;
}

// Escribe una entrada OAM (y, x) en la MMU; tile y flags a 0.
static void oamEntry(Mmu& m, int index, uint8_t y, uint8_t x) {
    m.write(static_cast<uint16_t>(0xFE00 + index * 4), y);
    m.write(static_cast<uint16_t>(0xFE00 + index * 4 + 1), x);
    m.write(static_cast<uint16_t>(0xFE00 + index * 4 + 2), 0);
    m.write(static_cast<uint16_t>(0xFE00 + index * 4 + 3), 0);
}

// Esconde los 40 sprites (y=0 no solapa ninguna línea visible).
static void clearOam(Mmu& m) {
    for (int i = 0; i < 40; i++) oamEntry(m, i, 0, 0);
}

// Mide los tres modos de la línea 0 desde un arranque limpio.
static void measureLine0(Mmu& m, Ppu& ppu, int& d2, int& d3, int& d0) {
    ppu.initialize();
    d2 = measureMode(ppu, 2);
    d3 = measureMode(ppu, 3);
    d0 = measureMode(ppu, 0);
}

int main() {
    Mmu m;
    Ppu ppu;
    m.initialize();
    ppu.setMmu(&m);
    m.write(0xFF40, 0x91); // LCD on, BG + sprites 8x8
    m.write(0xFF42, 0);
    m.write(0xFF43, 0);
    m.write(0xFF47, 0xE4);
    ppu.initialize();

    // ── Estado inicial ─────────────────────────────────────────────────
    CHECK(ppu.getMode() == 2); // OAM Search
    CHECK(ppu.getScanline() == 0);
    CHECK(ppu.getLy() == 0);

    // ── Duraciones de modo en la línea 0 ──────────────────────────────
    int d2 = measureMode(ppu, 2);
    CHECK(d2 == 80);
    int d3 = measureMode(ppu, 3);
    CHECK(d3 == 172);
    int d0 = measureMode(ppu, 0);
    CHECK(d0 == 204);
    CHECK(ppu.getScanline() == 1);
    CHECK(ppu.getMode() == 2);
    std::printf("linea 0: modo2=%d, modo3=%d, modo0=%d (esperado 80/172/204)\n",
                d2, d3, d0);

    // ── Entrada en VBlank: 144 líneas x 456 = 65664 ciclos ────────────
    // Ya van 456 ciclos de la línea 0; faltan 143 líneas hasta LY 144.
    int cycles = 456;
    bool frameDone = false;
    while (cycles < 200000 && !frameDone) {
        frameDone = ppu.step(4);
        cycles += 4;
    }
    CHECK(frameDone); // step() devuelve true al entrar en VBlank
    CHECK(cycles == 65664);
    CHECK(ppu.getLy() == 144);
    CHECK(ppu.getMode() == 1);
    CHECK((m.getInterruptFlags() & 0x01) != 0); // IRQ de VBlank pedida
    CHECK((m.read(0xFF41) & 0x03) == 1); // STAT refleja modo 1
    std::printf("VBlank: %d ciclos hasta LY 144 (esperado 65664)\n", cycles);

    // ── Frame completo: 70224 ciclos hasta LY 0 / modo 2 ──────────────
    while (cycles < 200000 && (ppu.getLy() != 0 || ppu.getMode() != 2)) {
        ppu.step(4);
        cycles += 4;
    }
    CHECK(cycles == 70224);
    CHECK(ppu.getLy() == 0);
    CHECK(ppu.getMode() == 2);
    std::printf("frame: %d ciclos (esperado 70224 = 59,73 fps)\n", cycles);

    // ── Segundo frame: la cadencia se repite sin deriva ───────────────
    int c2 = 0;
    bool done2 = false;
    while (c2 < 200000 && !done2) {
        done2 = ppu.step(4);
        c2 += 4;
    }
    CHECK(done2 && c2 == 65664);
    while (c2 < 200000 && (ppu.getLy() != 0 || ppu.getMode() != 2)) {
        ppu.step(4);
        c2 += 4;
    }
    CHECK(c2 == 70224);

    // ── D-TIM-2: modo 3 variable (020 slice 4) ────────────────────────
    // Pan Docs ("Mode 3 length"): 172 + (SCX % 8) + 6 (ventana visible)
    // + 6..11 por sprite (11 - min(5, (x + SCX) % 8)); máximo 289.
    // El modo 0 compensa (376 - modo 3): la línea sigue en 456 ciclos.

    // SCX=5, sin sprites, sin ventana: 172+5 = 177; modo 0 = 199.
    clearOam(m);
    m.write(0xFF40, 0x91);
    m.write(0xFF43, 5);
    m.write(0xFF4A, 0);
    m.write(0xFF4B, 7);
    measureLine0(m, ppu, d2, d3, d0);
    CHECK(d2 == 80);
    CHECK(d3 == 177);
    CHECK(d0 == 199);
    std::printf("modo3 SCX=5: %d (esperado 177), modo0=%d (199)\n", d3, d0);

    // 1 sprite en px 0 (sx=0), SCX=0: 172+11 = 183; modo 0 = 193.
    clearOam(m);
    m.write(0xFF40, 0x93); // LCDC con sprites 8x8 + BG
    m.write(0xFF43, 0);
    oamEntry(m, 0, 16, 8);
    measureLine0(m, ppu, d2, d3, d0);
    CHECK(d3 == 183);
    CHECK(d0 == 193);

    // 1 sprite en px 5 (sx=5), SCX=0: 172 + (11-5) = 178.
    clearOam(m);
    oamEntry(m, 0, 16, 13);
    measureLine0(m, ppu, d2, d3, d0);
    CHECK(d3 == 178);

    // 10 sprites alineados a tile (sx=0,8,...,72): 172+110 = 282.
    clearOam(m);
    for (int i = 0; i < 10; i++) {
        oamEntry(m, i, 16, static_cast<uint8_t>(8 + i * 8));
    }
    measureLine0(m, ppu, d2, d3, d0);
    CHECK(d3 == 282);
    CHECK(d0 == 94);

    // Ventana visible (LCDC 0xB1, WY=0, WX=7), sin sprites: 172+6 = 178.
    clearOam(m);
    m.write(0xFF40, 0xB1);
    m.write(0xFF4A, 0);
    m.write(0xFF4B, 7);
    measureLine0(m, ppu, d2, d3, d0);
    CHECK(d3 == 178);
    CHECK(d0 == 198);

    // Máximo: SCX=7 + ventana + 10 sprites -> 295 limitado a 289.
    m.write(0xFF40, 0xB3); // ventana + sprites + BG
    m.write(0xFF43, 7);
    for (int i = 0; i < 10; i++) {
        oamEntry(m, i, 16, static_cast<uint8_t>(8 + i * 8));
    }
    measureLine0(m, ppu, d2, d3, d0);
    CHECK(d3 == 289);
    CHECK(d0 == 87);
    std::printf("modo3 max: %d (esperado 289, limitado), modo0=%d (87)\n", d3, d0);

    // El frame sigue siendo 70224 con penalizaciones (SCX=5 + sprite).
    {
        Mmu m2;
        Ppu ppu2;
        m2.initialize();
        ppu2.setMmu(&m2);
        m2.write(0xFF40, 0x91);
        m2.write(0xFF42, 0);
        m2.write(0xFF43, 5);
        m2.write(0xFF47, 0xE4);
        oamEntry(m2, 0, 16, 8);
        ppu2.initialize();
        int fc = 0;
        bool fd = false;
        while (fc < 200000 && !fd) {
            fd = ppu2.step(4);
            fc += 4;
        }
        CHECK(fd && fc == 65664);
        while (fc < 200000 && (ppu2.getLy() != 0 || ppu2.getMode() != 2)) {
            ppu2.step(4);
            fc += 4;
        }
        CHECK(fc == 70224);
        std::printf("frame con penalizaciones: %d ciclos (esperado 70224)\n", fc);
    }

    std::printf("test_timing: %d checks, %d failures\n", checks, failures);
    return failures == 0 ? 0 : 1;
}
