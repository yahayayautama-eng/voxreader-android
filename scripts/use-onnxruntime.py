"""Makes a library that was built for one version of ONNX Runtime accept another.

The voice engine asks for the symbol version of the runtime it was released with (VERS_1.28.2). Its calls go through
a table that newer runtimes keep for older callers, so only that label has to change; both are equally long.
Usage: use-onnxruntime.py <library.so> <new version, such as 1.32.0>"""
import struct
import sys

path, new = sys.argv[1], f"VERS_{sys.argv[2]}".encode()
data = bytearray(open(path, "rb").read())
assert data[:5] == b"\x7fELF\x02" or data[:5] == b"\x7fELF\x01", "not a library"
wide = data[4] == 2
if wide:
    table, size, count = struct.unpack_from("<Q", data, 40)[0], *struct.unpack_from("<HH", data, 58)
else:
    table, size, count = struct.unpack_from("<I", data, 32)[0], *struct.unpack_from("<HH", data, 46)
sections = []
for i in range(count):
    at = table + i * size
    kind = struct.unpack_from("<I", data, at + 4)[0]
    offset, length, link = (*struct.unpack_from("<QQ", data, at + 24), struct.unpack_from("<I", data, at + 40)[0]) if wide \
        else (*struct.unpack_from("<II", data, at + 16), struct.unpack_from("<I", data, at + 24)[0])
    sections.append((kind, offset, length, link))


def elf_hash(name):
    h = 0
    for c in name:
        h = (h << 4) + c
        g = h & 0xF0000000
        h = (h ^ (g >> 24)) & ~g & 0xFFFFFFFF
    return h


changed = 0
for kind, offset, length, link in sections:
    if kind != 0x6FFFFFFE:  # the versions this library needs from others
        continue
    strings, need = sections[link][1], offset
    while True:
        _, entries, file, aux, following = struct.unpack_from("<HHIII", data, need)
        at = need + aux
        for _ in range(entries):
            _, _, _, name, skip = struct.unpack_from("<IHHII", data, at)
            start = strings + name
            old = bytes(data[start:data.index(0, start)])
            if old.startswith(b"VERS_1."):
                assert len(old) == len(new), f"{old} and {new} differ in length"
                data[start:start + len(new)] = new
                struct.pack_into("<I", data, at, elf_hash(new))
                changed += 1
            at += skip
        if not following:
            break
        need += following
assert changed == 1, f"{changed} labels found"
open(path, "wb").write(data)
print(f"{path} now asks for {new.decode()}")
