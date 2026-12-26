import struct, sys
path = sys.argv[1]
data = bytearray(open(path,'rb').read())
# string pool
def u32(o): return struct.unpack_from('<I', data, o)[0]
def u16(o): return struct.unpack_from('<H', data, o)[0]
# header 8 bytes, then chunks
off = 8
strings = []
exported_done = False
while off < len(data):
    ctype, hsize, size = u16(off), u16(off+2), u32(off+4)
    if ctype == 0x0001:  # string pool
        count, flags, start = u32(off+8), u32(off+16), u32(off+20)
        utf8 = bool(flags & 0x100)
        for i in range(count):
            so = off + start + u32(off + hsize + i*4)
            if utf8:
                # u8len varint x2
                p = so
                for _ in range(2):
                    if data[p] & 0x80: p += 2
                    else: p += 1
                end = data.index(b'\x00', p)
                strings.append(data[p:end].decode('utf-8','replace'))
            else:
                ln = u16(so); p = so + 2
                if ln & 0x8000:
                    ln = ((ln & 0x7fff) << 16) | u16(p); p += 2
                strings.append(data[p:p+ln*2].decode('utf-16le','replace'))
        pool_off = off
    if ctype == 0x0102:  # start element
        name_idx = u32(off+20)
        attr_start, attr_size, attr_count = u16(off+24), u16(off+26), u16(off+28)
        el = strings[name_idx] if name_idx < len(strings) else '?'
        el_name = ''
        for a in range(attr_count):
            ao = off + 16 + attr_start + a*attr_size
            aname, araw = u32(ao+4), u32(ao+8)
            an = strings[aname] if aname < len(strings) else '?'
            if an == 'name' and araw < len(strings):
                el_name = strings[araw]
        for a in range(attr_count):
            ao = off + 16 + attr_start + a*attr_size
            ans, aname, araw = u32(ao), u32(ao+4), u32(ao+8)
            tsize, tdata = u16(ao+12), u32(ao+16)
            ttype = data[ao+15]
            an = strings[aname] if aname < len(strings) else '?'
            if an == 'allowBackup' and ttype == 0x12:
                struct.pack_into('<I', data, ao+16, 0)
                print('allowBackup -> false')
            if el == 'activity' and an == 'exported' and ttype == 0x12:
                if el_name.endswith('MainActivity'):
                    struct.pack_into('<I', data, ao+16, 0)
                    print('MainActivity exported -> false')
                elif el_name.endswith('BeeHomeActivity'):
                    struct.pack_into('<I', data, ao+16, 0xFFFFFFFF)
                    print('BeeHomeActivity exported -> true (launcher)')
    if size <= 0: break
    off += size
open(path,'wb').write(data)
