#!/usr/bin/env python3
"""Minimal Android binary-XML (AXML) decoder: prints the element tree with attributes.
Read-only. Usage: axml.py <apk> <entry1> [entry2 ...]  |  axml.py --file <path>
"""
import sys, zipfile, struct

RES_STRING_POOL_TYPE = 0x0001
RES_XML_TYPE = 0x0003
RES_XML_START_NAMESPACE_TYPE = 0x0100
RES_XML_END_NAMESPACE_TYPE = 0x0101
RES_XML_START_ELEMENT_TYPE = 0x0102
RES_XML_END_ELEMENT_TYPE = 0x0103
RES_XML_TEXT_TYPE = 0x0104

TYPE_REFERENCE = 0x01
TYPE_ATTRIBUTE = 0x02
TYPE_STRING = 0x03
TYPE_FLOAT = 0x04
TYPE_DIMENSION = 0x05
TYPE_FRACTION = 0x06
TYPE_INT_DEC = 0x10
TYPE_INT_HEX = 0x11
TYPE_INT_BOOLEAN = 0x12
TYPE_INT_COLOR_ARGB8 = 0x1C
TYPE_INT_COLOR_RGB8 = 0x1D
TYPE_INT_COLOR_ARGB4 = 0x1E
TYPE_INT_COLOR_RGB4 = 0x1F

DIM_UNITS = ["px", "dp", "sp", "pt", "in", "mm"]


def fmt_value(vtype, sdata, raw):
    if vtype == TYPE_STRING:
        return sdata
    if vtype == TYPE_REFERENCE:
        return "@0x%08X" % raw
    if vtype == TYPE_ATTRIBUTE:
        return "?0x%08X" % raw
    if vtype == TYPE_INT_BOOLEAN:
        return "true" if raw != 0 else "false"
    if vtype in (TYPE_INT_DEC, TYPE_INT_HEX):
        return str(raw)
    if vtype in (TYPE_INT_COLOR_ARGB8, TYPE_INT_COLOR_RGB8, TYPE_INT_COLOR_ARGB4, TYPE_INT_COLOR_RGB4):
        return "#%08X" % (raw & 0xFFFFFFFF)
    if vtype == TYPE_DIMENSION:
        unit_bits = raw & 0xf
        if unit_bits == 0:
            return str(raw)
        unit = unit_bits - 1
        radix = (raw >> 4) & 0x3
        mantissa = raw >> 8
        if mantissa & 0x800000:
            mantissa -= 1 << 24
        scale = [1.0, 1.0 / 3, 1.0 / 9, 1.0 / 27][radix]
        u = DIM_UNITS[unit] if unit < len(DIM_UNITS) else ""
        val = mantissa * scale
        return ("%g" % val) + u
    if vtype == TYPE_FLOAT:
        return struct.unpack('<f', struct.pack('<I', raw))[0]
    if vtype == TYPE_FRACTION:
        return "%s%%" % ((raw >> 8) * 100)
    return "0x%08X" % raw


class StringPool:
    def __init__(self, data, off):
        (self.string_count, self.style_count, self.flags, self.strings_start, self.styles_start) = \
            struct.unpack_from('<IIIII', data, off + 8)
        self.is_utf8 = bool(self.flags & (1 << 8))
        self.offsets = []
        base = off + 28
        for i in range(self.string_count):
            self.offsets.append(struct.unpack_from('<I', data, base + 4 * i)[0])
        self._data = data
        self._base = off + self.strings_start
        self.cache = {}

    def get(self, idx):
        if idx in self.cache:
            return self.cache[idx]
        if idx < 0 or idx >= self.string_count:
            return ""
        o = self._base + self.offsets[idx]
        d = self._data
        try:
            if self.is_utf8:
                n = d[o]; o += 1
                if n & 0x80:
                    n = ((n & 0x7F) << 8) | d[o]; o += 1
                m = d[o]; o += 1
                if m & 0x80:
                    m = ((m & 0x7F) << 8) | d[o]; o += 1
                s = d[o:o + m].decode('utf-8', 'replace')
            else:
                n = struct.unpack_from('<H', d, o)[0]; o += 2
                if n & 0x8000:
                    n = ((n & 0x7FFF) << 16) | struct.unpack_from('<H', d, o)[0]; o += 2
                s = d[o:o + n * 2].decode('utf-16-le', 'replace')
        except Exception:
            s = ""
        self.cache[idx] = s
        return s


def decode(data):
    out = []
    if len(data) < 8:
        return out
    magic = struct.unpack_from('<H', data, 0)[0]
    if magic != RES_XML_TYPE:
        return ["<not axml: magic=0x%04X>" % magic]
    off = 8  # 8-byte file header; the file-header chunk size covers the whole file
    sp = None
    depth = 0
    while off + 8 <= len(data):
        ctype, hsize, csize = struct.unpack_from('<HHI', data, off)
        if csize == 0:
            break
        if ctype == RES_STRING_POOL_TYPE:
            sp = StringPool(data, off)
        elif ctype == RES_XML_START_ELEMENT_TYPE:
            ns, name = struct.unpack_from('<ii', data, off + 16)
            attrStart, attrSize, attrCount, idIndex, classIndex, styleIndex = \
                struct.unpack_from('<HHHHHH', data, off + 24)
            attrs = []
            abase = off + 16 + attrStart
            for i in range(attrCount):
                a = abase + 20 * i
                a_ns, a_name, a_raw, a_size, a_res0, a_type, a_data = struct.unpack_from('<iiiHBBI', data, a)
                aname = sp.get(a_name) if sp else ''
                ans = sp.get(a_ns) if (sp and a_ns >= 0) else ''
                sval = sp.get(a_data) if (sp and a_type == TYPE_STRING) else ''
                attrs.append("%s%s=\"%s\"" % (ans, aname, fmt_value(a_type, sval, a_data)))
            out.append("%s<%s %s>" % ('  ' * depth, sp.get(name) if sp else '?', ' '.join(attrs)))
            depth += 1
        elif ctype == RES_XML_END_ELEMENT_TYPE:
            depth = max(0, depth - 1)
        off += csize
    return out


def main():
    if sys.argv[1] == '--file':
        data = open(sys.argv[2], 'rb').read()
        for l in decode(data):
            print(l)
        return
    apk, entries = sys.argv[1], sys.argv[2:]
    z = zipfile.ZipFile(apk)
    for e in entries:
        print('=== %s ===' % e)
        try:
            data = z.read(e)
        except KeyError:
            print('  <missing>')
            continue
        for l in decode(data):
            print(l)


if __name__ == '__main__':
    main()
