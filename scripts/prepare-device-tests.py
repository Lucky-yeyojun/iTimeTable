"""Prepare a test-only APK to reuse the installed application's compatibility library.

The application APK is never rewritten. Run before signing the test APK.
Only an entire compatibility-only DEX is omitted; mixed application/test files
are preserved. This avoids duplicate j$ classes when checking an unminified release.
"""
import argparse
from pathlib import Path
import struct
import zipfile


def definitions(data):
    size, offset = struct.unpack_from('<II', data, 0x38)
    strings = []
    for index in range(size):
        position = struct.unpack_from('<I', data, offset + index * 4)[0]
        while data[position] & 128:
            position += 1
        position += 1
        strings.append(data[position:data.index(0, position)].decode('utf-8', errors='replace'))
    size, offset = struct.unpack_from('<II', data, 0x40)
    types = [strings[struct.unpack_from('<I', data, offset + index * 4)[0]] for index in range(size)]
    size, offset = struct.unpack_from('<II', data, 0x60)
    return [types[struct.unpack_from('<I', data, offset + index * 32)[0]] for index in range(size)]


def prepare(source, destination):
    if source.resolve() == destination.resolve():
        raise ValueError('Use a separate output path')
    with zipfile.ZipFile(source) as archive:
        omit = set()
        for item in archive.infolist():
            if item.filename.endswith('.dex'):
                classes = definitions(archive.read(item.filename))
                if classes and all(name.startswith(('Lj$/', 'Ljava/util/function/')) for name in classes):
                    omit.add(item.filename)
        if not omit:
            raise ValueError('No separate compatibility library found; inspect the test build configuration')
        with zipfile.ZipFile(destination, 'w', zipfile.ZIP_DEFLATED) as output:
            for item in archive.infolist():
                if item.filename in omit or item.filename == 'META-INF/MANIFEST.MF' or item.filename.endswith(('.RSA', '.DSA', '.SF')):
                    continue
                output.writestr(item, archive.read(item.filename))
    print('Prepared test-only APK; omitted duplicate compatibility files:', ', '.join(sorted(omit)))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('destination', type=Path)
    arguments = parser.parse_args()
    prepare(arguments.source, arguments.destination)
