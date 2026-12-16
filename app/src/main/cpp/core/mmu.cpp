#include "core/mmu.h"
#include "core/save_state.h"
#include "core/rom_loader.h"

#include <android/log.h>
#include <cstring>

#define LOG_TAG "GPSQuest96"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace gpsquest96 {

// Hook de escritura SOLO para el arnés nativo de diagnóstico (compilado con
// GPS96_DIAG_WRITE_HOOK). En el APK no existe: el #ifdef lo elimina.
#ifdef GPS96_DIAG_WRITE_HOOK
void (*g_diagWriteHook)(uint16_t, uint8_t) = nullptr;
#endif

Mmu::Mmu()
    : interruptEnable_(0), interruptFlags_(0), romLoader_(nullptr),
      sysCounter_(0) {
    memset(vram_, 0, sizeof(vram_));
    memset(ram_, 0, sizeof(ram_));
    memset(ioRegisters_, 0, sizeof(ioRegisters_));
    memset(hram_, 0, sizeof(hram_));
    memset(oam_, 0, sizeof(oam_));
    memset(bgPaletteRam_, 0, sizeof(bgPaletteRam_));
    memset(objPaletteRam_, 0, sizeof(objPaletteRam_));
}

Mmu::~Mmu() {
}

void Mmu::initialize() {
    memset(vram_, 0, sizeof(vram_));
    memset(ram_, 0, sizeof(ram_));
    memset(ioRegisters_, 0, sizeof(ioRegisters_));
    memset(hram_, 0, sizeof(hram_));
    memset(oam_, 0, sizeof(oam_));
    memset(bgPaletteRam_, 0, sizeof(bgPaletteRam_));
    memset(objPaletteRam_, 0, sizeof(objPaletteRam_));
    interruptEnable_ = 0;
    interruptFlags_ = 0;
    sysCounter_ = 0;

    // CGB arranca en DMG hasta que nativeOpenRom lea la cabecera 0x143.
    cgbMode_ = false;
    doubleSpeed_ = false;
    speedSwitchArmed_ = false;
    vbk_ = 0;
    svbk_ = 1;          // DMG: 0xC000 banco 0, 0xD000 banco 1 (mapa clásico)
    bcps_ = 0;
    ocps_ = 0;
    hdmaSrcHi_ = hdmaSrcLo_ = hdmaDstHi_ = hdmaDstLo_ = 0;
    hdmaRemaining_ = 0;
    opri_ = 0;

    apu_.initialize();

    mbc_.resetRegisters();

    LOGI("MMU inicializada");
}

void Mmu::setCgbMode(bool on) {
    cgbMode_ = on;
    if (!on) {
        // Volver a DMG no debe dejar bancos CGB seleccionados.
        doubleSpeed_ = false;
        speedSwitchArmed_ = false;
        vbk_ = 0;
        svbk_ = 1;
        LOGI("MMU modo %s", on ? "CGB" : "DMG");
        return;
    }
    // Paridad con el boot del hardware (spec 013 RF-01): la BIOS del CGB
    // entrega el control en 0x0100 con la CPU YA a doble velocidad (KEY1
    // bit 7 = 1) para juegos CGB. Este core no corre esa BIOS, así que la
    // activación de CGB ES el post-boot y debe quedar a 2×. Queda como
    // atestiguado en dump PPOCO: sin esto KEY1=0x7E (1×) y el juego recibe
    // la mitad del presupuesto de CPU por VBlank (mundo sub-real + LCD
    // desfasado). El KEY1+STOP del juego sigue operando encima (toggle).
    doubleSpeed_ = true;
    LOGI("MMU modo CGB (post-boot 2x, paridad BIOS)");
}

bool Mmu::trySpeedSwitch() {
    if (!cgbMode_ || !speedSwitchArmed_) {
        return false;
    }
    doubleSpeed_ = !doubleSpeed_;
    speedSwitchArmed_ = false;
    LOGI("CGB doble velocidad %s", doubleSpeed_ ? "ON" : "OFF");
    return true;
}

/**
 * GDMA/HDMA (0xFF51-0xFF55). Spec 011 slice 2 (fidelidad CGB):
 * - GDMA (bit7 de FF55 = 0): copia síncrona completa (como el slice 1).
 * - HDMA (bit7 = 1): queda EN VUELO; la PPU llama runHdmaChunk() en cada
 *   HBlank y copia un bloque de 16 B por línea. Mientras hay bloques
 *   pendientes, FF55 lee bit7=0 con (restantes-1); al terminar, 0xFF.
 *   Escribir en FF55 durante el vuelo cancela (hardware).
 * - Con el LCD apagado no hay HBlanks: se copia síncrona, como el hardware.
 */
void Mmu::startHdma(uint8_t value) {
    // Cualquier escritura con una transferencia en vuelo la cancela.
    hdmaRemaining_ = 0;

    if (value == 0xFF) { // dejar de transferir
        ioRegisters_[0x55] = 0xFF;
        return;
    }

    const uint16_t src = static_cast<uint16_t>(
            (static_cast<uint16_t>(hdmaSrcHi_) << 8) | hdmaSrcLo_) & 0xFFF0;
    const uint16_t dst = static_cast<uint16_t>(
            0x8000 | (((static_cast<uint16_t>(hdmaDstHi_) << 8) | hdmaDstLo_) & 0x1FF0));
    const int bytes = ((value & 0x7F) + 1) * 16;

    // Sin LCD no hay HBlanks que troceen: copia instantánea (hardware).
    if ((value & 0x80) == 0 || (ioRegisters_[0x40] & 0x80) == 0) {
        // La fuente puede ser ROM, WRAM o SRAM.
        for (int i = 0; i < bytes; i++) {
            const uint8_t b = read(static_cast<uint16_t>(src + i));
            write(static_cast<uint16_t>(dst + i), b);
        }
        ioRegisters_[0x55] = 0xFF;
        return;
    }

    // HDMA en vuelo: la PPU copiará un bloque de 16 B por HBlank.
    hdmaSrc_ = src;
    hdmaDst_ = dst;
    hdmaRemaining_ = static_cast<uint8_t>((value & 0x7F) + 1);
}

/**
 * HBlank chunk (spec 011 slice 2): copia 16 B al VRAM y avanza los
 * punteros. El destino se enmascara con 0x1FF0 para que nunca salga de
 * los dos bancos de VRAM (hardware: el alto del destino queda fijo a
 * 0x80xx/0x9xx0 con envoltura). Al agotar los bloques, FF55 queda 0xFF.
 */
void Mmu::runHdmaChunk() {
    if (hdmaRemaining_ == 0) return;

    const uint16_t dst = static_cast<uint16_t>(0x8000 | (hdmaDst_ & 0x1FF0));
    for (int i = 0; i < 16; i++) {
        const uint8_t b = read(static_cast<uint16_t>(hdmaSrc_ + i));
        write(static_cast<uint16_t>(dst + i), b);
    }

    hdmaSrc_ = static_cast<uint16_t>(hdmaSrc_ + 16);
    hdmaDst_ = static_cast<uint16_t>((hdmaDst_ + 16) & 0x1FF0);
    if (--hdmaRemaining_ == 0) {
        ioRegisters_[0x55] = 0xFF;
    }
}

void Mmu::setRomLoader(RomLoader* romLoader) {
    romLoader_ = romLoader;
    mbc_.attach(romLoader_);
}

void Mmu::flushCartridge() {
    mbc_.flush();
}

uint8_t Mmu::read(uint16_t address) {
    if (address <= 0x7FFF) {
        return mbc_.readRom(address);
    } else if (address <= 0x9FFF) {
        // VRAM (banco seleccionado por VBK en CGB)
        return readVram(address - 0x8000);
    } else if (address <= 0xBFFF) {
        return mbc_.readRam(address);
    } else if (address <= 0xCFFF) {
        // RAM interna banco 0 (fijo)
        return readWram(0, address - 0xC000);
    } else if (address <= 0xDFFF) {
        // RAM interna banco 1-7 (SVBK). En DMG SVBK=1: mismo mapa de siempre.
        return readWram(effectiveWramBank(), address - 0xD000);
    } else if (address <= 0xFDFF) {
        // Espejo de 0xC000-0xDDFF (E000-EFFF banco 0, F000-FDFF banco SVBK)
        const uint16_t mirror = address - 0xE000;
        if (mirror < 0x1000) {
            return readWram(0, mirror);
        }
        return readWram(effectiveWramBank(), mirror - 0x1000);
    } else if (address <= 0xFE9F) {
        // OAM (40 sprites x 4 B: y, x, tile, flags)
        return oam_[address - 0xFE00];
    } else if (address == 0xFF0F) {
        // IF: vive en interruptFlags_, no en ioRegisters_
        return interruptFlags_;
    } else if (address <= 0xFF7F) {
        // Registros de E/S
        return readIo(address - 0xFF00);
    } else if (address <= 0xFFFE) {
        // HRAM
        return hram_[address - 0xFF80];
    } else if (address == 0xFFFF) {
        // Registro IE
        return interruptEnable_;
    }
    return 0;
}

void Mmu::write(uint16_t address, uint8_t value) {
#ifdef GPS96_DIAG_WRITE_HOOK
    if (g_diagWriteHook) g_diagWriteHook(address, value);
#endif
    if (address <= 0x7FFF) {
        mbc_.writeControl(address, value);
    } else if (address <= 0x9FFF) {
        // VRAM
        writeVram(address - 0x8000, value);
    } else if (address <= 0xBFFF) {
        mbc_.writeRam(address, value);
    } else if (address <= 0xCFFF) {
        // RAM interna banco 0
        writeWram(0, address - 0xC000, value);
    } else if (address <= 0xDFFF) {
        // RAM interna banco 1-7 (SVBK). En DMG SVBK=1: 0xD0xx sigue siendo
        // el segundo banco de 4 KB, nunca un alias de 0xC0xx.
        writeWram(effectiveWramBank(), address - 0xD000, value);
    } else if (address <= 0xFDFF) {
        // Espejo de RAM interna
        const uint16_t mirror = address - 0xE000;
        if (mirror < 0x1000) {
            writeWram(0, mirror, value);
        } else {
            writeWram(effectiveWramBank(), mirror - 0x1000, value);
        }
    } else if (address <= 0xFE9F) {
        // OAM
        oam_[address - 0xFE00] = value;
    } else if (address == 0xFF04) {
        // DIV: escribir resetea el contador libre de 16 bits (D-TIM-3).
        // Si la señal del timer estaba a 1, el reseteo es un flanco de
        // bajada y TIMA incrementa, como en el hardware.
        const bool prev = timerSignal();
        sysCounter_ = 0;
        ioRegisters_[0x04] = 0;
        if (prev) incrementTima(); // tras el reset la señal vale 0
    } else if (address == 0xFF0F) {
        // IF coherente con la CPU
        interruptFlags_ = value;
    } else if (address == 0xFF46) {
        // DMA de OAM: los juegos (Gen 1/2 incluidos) copian su shadow OAM
        // de la WRAM a 0xFE00 por aquí. Sin esto la OAM queda a cero y no
        // hay sprites ni en pantalla ni para el extractor B4.
        writeIo(0x46, value);
        dmaOam(value);
    } else if (address <= 0xFF7F) {
        // Registros de E/S
        writeIo(address - 0xFF00, value);
    } else if (address <= 0xFFFE) {
        // HRAM
        hram_[address - 0xFF80] = value;
    } else if (address == 0xFFFF) {
        // Registro IE
        interruptEnable_ = value;
    }
}

uint16_t Mmu::readWord(uint16_t address) {
    uint8_t lo = read(address);
    uint8_t hi = read(address + 1);
    return (static_cast<uint16_t>(hi) << 8) | lo;
}

void Mmu::writeWord(uint16_t address, uint16_t value) {
    write(address, value & 0xFF);
    write(address + 1, (value >> 8) & 0xFF);
}

uint8_t Mmu::readVramBank(uint8_t bank, uint16_t address) const {
    if (address < 0x8000 || address > 0x9FFF) {
        return 0xFF;
    }
    const uint32_t off = static_cast<uint32_t>(bank & 0x01) * 0x2000
                       + static_cast<uint32_t>(address - 0x8000);
    return vram_[off];
}

void Mmu::writeVramBank(uint8_t bank, uint16_t address, uint8_t value) {
    if (address < 0x8000 || address > 0x9FFF) {
        return;
    }
    const uint32_t off = static_cast<uint32_t>(bank & 0x01) * 0x2000
                       + static_cast<uint32_t>(address - 0x8000);
    vram_[off] = value;
}

uint8_t Mmu::readVram(uint16_t address) const {
    return readVramBank(vbk_, static_cast<uint16_t>(0x8000 + address));
}

void Mmu::writeVram(uint16_t address, uint8_t value) {
    writeVramBank(vbk_, static_cast<uint16_t>(0x8000 + address), value);
}

uint8_t Mmu::readWram(uint8_t bank, uint16_t offset) const {
    if (bank > 7) {
        bank = 7;
    }
    const uint32_t off = static_cast<uint32_t>(bank) * 0x1000 + offset;
    if (off < sizeof(ram_)) {
        return ram_[off];
    }
    return 0;
}

void Mmu::writeWram(uint8_t bank, uint16_t offset, uint8_t value) {
    if (bank > 7) {
        bank = 7;
    }
    const uint32_t off = static_cast<uint32_t>(bank) * 0x1000 + offset;
    if (off < sizeof(ram_)) {
        ram_[off] = value;
    }
}

uint8_t Mmu::readIo(uint16_t address) {
    // 0xFF00 (P1/JOYP): protocolo de selección de la hardware de 8 bits.
    if (address == 0) {
        uint8_t sel = ioRegisters_[0] & 0x30;
        uint8_t result = 0xC0 | sel;
        if ((sel & 0x10) == 0) { // P14=0 → direcciones (bits 4-7 de joypad_)
            result |= (joypad_ >> 4) & 0x0F;
        }
        if ((sel & 0x20) == 0) { // P15=0 → acciones (bits 0-3 de joypad_)
            result |= joypad_ & 0x0F;
        }
        return result;
    }
    // Registros de Audio APU (0xFF10..0xFF3F)
    if (address >= 0x10 && address <= 0x3F) {
        return apu_.read(static_cast<uint16_t>(0xFF00 + address));
    }
    // Registros CGB. En DMG no existen: se leen como 0xFF.
    switch (address) {
        case 0x4D: // KEY1: bit7 velocidad actual, bit0 cambio armado
            if (!cgbMode_) return 0xFF;
            return static_cast<uint8_t>(0x7E | (doubleSpeed_ ? 0x80 : 0x00)
                                             | (speedSwitchArmed_ ? 0x01 : 0x00));
        case 0x4F: // VBK: banco VRAM activo
            return cgbMode_ ? static_cast<uint8_t>(0xFE | (vbk_ & 0x01)) : 0xFF;
        case 0x55: // HDMA5: bit7=1 terminado, bits 0-6 = bloques-1
            if (!cgbMode_) return 0xFF;
            return hdmaRemaining_
                   ? static_cast<uint8_t>((hdmaRemaining_ - 1) & 0x7F)
                   : 0xFF;
        case 0x68: // BCPS
            return cgbMode_ ? bcps_ : 0xFF;
        case 0x69: // BCPD
            return cgbMode_ ? bgPaletteRam_[bcps_ & 0x3F] : 0xFF;
        case 0x6A: // OCPS
            return cgbMode_ ? ocps_ : 0xFF;
        case 0x6B: // OCPD
            return cgbMode_ ? objPaletteRam_[ocps_ & 0x3F] : 0xFF;
        case 0x6C: // OPRI
            return cgbMode_ ? opri_ : 0xFF;
        case 0x70: // SVBK
            return cgbMode_ ? static_cast<uint8_t>(0xF8 | (svbk_ & 0x07)) : 0xFF;
        default:
            break;
    }
    if (address < sizeof(ioRegisters_)) {
        return ioRegisters_[address];
    }
    return 0;
}

void Mmu::writeIo(uint16_t address, uint8_t value) {
    // 0xFF00: solo importan los bits 4/5 (selección de mitad).
    if (address == 0) {
        ioRegisters_[0] = value & 0x30;
        return;
    }
    // Registros de Audio APU (0xFF10..0xFF3F)
    if (address >= 0x10 && address <= 0x3F) {
        apu_.write(static_cast<uint16_t>(0xFF00 + address), value);
        return;
    }
    // Registros CGB. En DMG se ignoran (no existen en el hardware).
    switch (address) {
        case 0x4D: // KEY1: solo se puede armar el cambio de velocidad
            if (cgbMode_ && (value & 0x01)) {
                speedSwitchArmed_ = true;
            }
            return;
        case 0x4F: // VBK
            if (cgbMode_) vbk_ = value & 0x01;
            return;
        case 0x51: hdmaSrcHi_ = value; ioRegisters_[0x51] = value; return;
        case 0x52: hdmaSrcLo_ = value; ioRegisters_[0x52] = value; return;
        case 0x53: hdmaDstHi_ = value; ioRegisters_[0x53] = value; return;
        case 0x54: hdmaDstLo_ = value; ioRegisters_[0x54] = value; return;
        case 0x55: // HDMA5: arranca GDMA (bit7=0) o HDMA (bit7=1)
            if (cgbMode_) startHdma(value);
            return;
        case 0x68: // BCPS: índice + auto-incremento (bit7)
            if (cgbMode_) bcps_ = value & 0xBF;
            return;
        case 0x69: // BCPD
            if (cgbMode_) {
                bgPaletteRam_[bcps_ & 0x3F] = value;
                if (bcps_ & 0x80) {
                    bcps_ = static_cast<uint8_t>(0x80 | ((bcps_ + 1) & 0x3F));
                }
            }
            return;
        case 0x6A: // OCPS
            if (cgbMode_) ocps_ = value & 0xBF;
            return;
        case 0x6B: // OCPD
            if (cgbMode_) {
                objPaletteRam_[ocps_ & 0x3F] = value;
                if (ocps_ & 0x80) {
                    ocps_ = static_cast<uint8_t>(0x80 | ((ocps_ + 1) & 0x3F));
                }
            }
            return;
        case 0x6C: // OPRI
            if (cgbMode_) opri_ = value;
            return;
        case 0x70: // SVBK: 0 se comporta como 1
            if (cgbMode_) svbk_ = value & 0x07;
            return;
        default:
            break;
    }
    // 0xFF07 (TAC): cambiar el enable o la frecuencia puede hacer caer
    // la señal del timer (D-TIM-3): flanco de bajada -> TIMA +1.
    if (address == 0x07) {
        const bool prev = timerSignal();
        ioRegisters_[0x07] = value;
        if (prev && !timerSignal()) incrementTima();
        return;
    }
    // 0xFF02 (SC): arrancar transferencia serie. Sin cable, el reloj interno
    // completa el byte solo (SB = 0xFF) y levanta la IRQ de serie, igual que
    // una hardware de 8 bits sin socio: la ROM deja de esperar y sigue.
    if (address == 0x02) {
        ioRegisters_[2] = value;
        if ((value & 0x80) != 0 && (value & 0x01) != 0) {
            serialActive_ = true;
            serialCycles_ = 4096; // 1 byte a 8192 Hz
        } else {
            serialActive_ = false; // reloj externo: sin socio no hay byte
        }
        return;
    }
    if (address < sizeof(ioRegisters_)) {
        ioRegisters_[address] = value;
    }
}

void Mmu::dmaOam(uint8_t sourceHigh) {
    const uint16_t src = static_cast<uint16_t>(sourceHigh) << 8;
    // Copia síncrona de 160 B. En hardware tarda ~160 µs, pero el efecto
    // neto (OAM lista al volver del write) es el mismo para los juegos.
    for (int i = 0; i < 160; i++) {
        oam_[i] = read(static_cast<uint16_t>(src + i));
    }
}

bool Mmu::timerSignal() const {
    const uint8_t tac = ioRegisters_[0x07];
    if ((tac & 0x04) == 0) return false;
    // Bit de DIV según TAC (Pan Docs): 00->9 (4096 Hz), 01->3
    // (262144 Hz), 10->5 (65536 Hz), 11->7 (16384 Hz).
    static const int kTimerBits[4] = {9, 3, 5, 7};
    return ((sysCounter_ >> kTimerBits[tac & 0x03]) & 1) != 0;
}

void Mmu::incrementTima() {
    uint8_t tima = static_cast<uint8_t>(ioRegisters_[0x05] + 1);
    if (tima == 0) { // Overflow: recarga con TMA + IRQ de timer
        tima = ioRegisters_[0x06];
        requestInterrupt(2);
    }
    ioRegisters_[0x05] = tima;
}

void Mmu::updateTimers(int cycles) {
    apu_.step(cycles);

    // Serie (0xFF01/0xFF02): completar la transferencia interna aunque no haya
    // cable. Va antes del early-return del timer para que no dependa de TAC.
    if (serialActive_) {
        serialCycles_ -= cycles;
        if (serialCycles_ <= 0) {
            serialActive_ = false;
            ioRegisters_[0x01] = 0xFF;  // SB: sin socio entra 0xFF
            ioRegisters_[0x02] &= 0x7F; // SC bit7 = 0 → transferencia lista
            requestInterrupt(3);        // IRQ de serie
        }
    }

    // D-TIM-3: TIMA incrementa en el flanco de bajada de la señal del
    // timer (bit de DIV según TAC AND enable), no por umbral. El contador
    // libre de 16 bits avanza ciclo a ciclo: con pasos de <=24 ciclos el
    // coste es despreciable y los flancos múltiples (bit 3, periodo 16)
    // se cuentan todos. DIV es el byte alto del contador.
    for (int i = 0; i < cycles; ++i) {
        const bool prev = timerSignal();
        ++sysCounter_;
        if (prev && !timerSignal()) incrementTima();
    }
    ioRegisters_[0x04] = static_cast<uint8_t>(sysCounter_ >> 8);
}


void Mmu::saveState(std::vector<uint8_t>& out) const {
    ssWriteBytes(out, vram_, sizeof(vram_));
    ssWriteBytes(out, ram_, sizeof(ram_));
    ssWriteBytes(out, ioRegisters_, sizeof(ioRegisters_));
    ssWriteBytes(out, hram_, sizeof(hram_));
    ssWriteU8(out, interruptEnable_); ssWriteU8(out, interruptFlags_);
    ssWriteBytes(out, oam_, sizeof(oam_));
    ssWriteU8(out, joypad_);
    ssWriteBool(out, serialActive_); ssWriteI32(out, serialCycles_);
    ssWriteBool(out, cgbMode_); ssWriteBool(out, doubleSpeed_);
    ssWriteBool(out, speedSwitchArmed_);
    ssWriteU8(out, vbk_); ssWriteU8(out, svbk_);
    ssWriteBytes(out, bgPaletteRam_, 64); ssWriteBytes(out, objPaletteRam_, 64);
    ssWriteU8(out, bcps_); ssWriteU8(out, ocps_);
    ssWriteU8(out, hdmaSrcHi_); ssWriteU8(out, hdmaSrcLo_);
    ssWriteU8(out, hdmaDstHi_); ssWriteU8(out, hdmaDstLo_);
    ssWriteU8(out, hdmaRemaining_);
    ssWriteU16(out, hdmaSrc_); ssWriteU16(out, hdmaDst_);
    ssWriteU8(out, opri_); ssWriteU16(out, sysCounter_);
    mbc_.saveState(out);
    apu_.saveState(out);
}

bool Mmu::loadState(const uint8_t* data, size_t size, size_t& off) {
    if (!ssReadBytes(data, size, off, vram_, sizeof(vram_))
        || !ssReadBytes(data, size, off, ram_, sizeof(ram_))
        || !ssReadBytes(data, size, off, ioRegisters_, sizeof(ioRegisters_))
        || !ssReadBytes(data, size, off, hram_, sizeof(hram_))
        || !ssReadU8(data, size, off, interruptEnable_)
        || !ssReadU8(data, size, off, interruptFlags_)
        || !ssReadBytes(data, size, off, oam_, sizeof(oam_))
        || !ssReadU8(data, size, off, joypad_)
        || !ssReadBool(data, size, off, serialActive_)
        || !ssReadI32(data, size, off, serialCycles_)
        || !ssReadBool(data, size, off, cgbMode_)
        || !ssReadBool(data, size, off, doubleSpeed_)
        || !ssReadBool(data, size, off, speedSwitchArmed_)
        || !ssReadU8(data, size, off, vbk_)
        || !ssReadU8(data, size, off, svbk_)
        || !ssReadBytes(data, size, off, bgPaletteRam_, 64)
        || !ssReadBytes(data, size, off, objPaletteRam_, 64)
        || !ssReadU8(data, size, off, bcps_)
        || !ssReadU8(data, size, off, ocps_)
        || !ssReadU8(data, size, off, hdmaSrcHi_)
        || !ssReadU8(data, size, off, hdmaSrcLo_)
        || !ssReadU8(data, size, off, hdmaDstHi_)
        || !ssReadU8(data, size, off, hdmaDstLo_)
        || !ssReadU8(data, size, off, hdmaRemaining_)
        || !ssReadU16(data, size, off, hdmaSrc_)
        || !ssReadU16(data, size, off, hdmaDst_)
        || !ssReadU8(data, size, off, opri_)
        || !ssReadU16(data, size, off, sysCounter_)) return false;
    return mbc_.loadState(data, size, off) && apu_.loadState(data, size, off);
}

} // namespace gpsquest96
