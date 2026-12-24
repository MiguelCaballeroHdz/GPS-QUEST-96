#ifndef GPSQUEST96_SAVE_STATE_H
#define GPSQUEST96_SAVE_STATE_H

#include <cstddef>
#include <cstdint>
#include <cstring>
#include <vector>

namespace gpsquest96 {

// Serialización binaria mínima para el save state (encargo calle
// 12 dic): escritura append-only y lectura con bounds-check. Todo
// entero va little-endian explícito para que el formato no dependa
// del padding de structs.

inline void ssWriteU8(std::vector<uint8_t>& out, uint8_t v) {
    out.push_back(v);
}

inline void ssWriteBool(std::vector<uint8_t>& out, bool v) {
    out.push_back(v ? 1 : 0);
}

inline void ssWriteU16(std::vector<uint8_t>& out, uint16_t v) {
    out.push_back(static_cast<uint8_t>(v & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFF));
}

inline void ssWriteU32(std::vector<uint8_t>& out, uint32_t v) {
    out.push_back(static_cast<uint8_t>(v & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 16) & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 24) & 0xFF));
}

inline void ssWriteI32(std::vector<uint8_t>& out, int32_t v) {
    ssWriteU32(out, static_cast<uint32_t>(v));
}

inline void ssWriteBytes(std::vector<uint8_t>& out, const uint8_t* data,
                         size_t n) {
    out.insert(out.end(), data, data + n);
}

inline void ssWriteDoubleBits(std::vector<uint8_t>& out, double v) {
    uint64_t bits;
    std::memcpy(&bits, &v, sizeof(bits));
    for (int i = 0; i < 8; i++) {
        out.push_back(static_cast<uint8_t>((bits >> (8 * i)) & 0xFF));
    }
}

inline bool ssReadU8(const uint8_t* data, size_t size, size_t& off,
                     uint8_t& v) {
    if (off + 1 > size) return false;
    v = data[off++];
    return true;
}

inline bool ssReadBool(const uint8_t* data, size_t size, size_t& off,
                       bool& v) {
    uint8_t b;
    if (!ssReadU8(data, size, off, b)) return false;
    v = b != 0;
    return true;
}

inline bool ssReadU16(const uint8_t* data, size_t size, size_t& off,
                      uint16_t& v) {
    if (off + 2 > size) return false;
    v = static_cast<uint16_t>(data[off] |
                              (static_cast<uint16_t>(data[off + 1]) << 8));
    off += 2;
    return true;
}

inline bool ssReadU32(const uint8_t* data, size_t size, size_t& off,
                      uint32_t& v) {
    if (off + 4 > size) return false;
    v = static_cast<uint32_t>(data[off]) |
        (static_cast<uint32_t>(data[off + 1]) << 8) |
        (static_cast<uint32_t>(data[off + 2]) << 16) |
        (static_cast<uint32_t>(data[off + 3]) << 24);
    off += 4;
    return true;
}

inline bool ssReadI32(const uint8_t* data, size_t size, size_t& off,
                      int32_t& v) {
    uint32_t u;
    if (!ssReadU32(data, size, off, u)) return false;
    v = static_cast<int32_t>(u);
    return true;
}

inline bool ssReadBytes(const uint8_t* data, size_t size, size_t& off,
                        uint8_t* dst, size_t n) {
    if (off + n > size) return false;
    std::memcpy(dst, data + off, n);
    off += n;
    return true;
}

inline bool ssReadDoubleBits(const uint8_t* data, size_t size, size_t& off,
                             double& v) {
    if (off + 8 > size) return false;
    uint64_t bits = 0;
    for (int i = 0; i < 8; i++) {
        bits |= static_cast<uint64_t>(data[off + i]) << (8 * i);
    }
    off += 8;
    std::memcpy(&v, &bits, sizeof(v));
    return true;
}

}  // namespace gpsquest96

#endif  // GPSQUEST96_SAVE_STATE_H
