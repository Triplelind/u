#!/usr/bin/env python3
"""Read storage locations from an authorized Minecraft Java world backup."""

import argparse
from collections import Counter, defaultdict
import csv
from itertools import product
from pathlib import Path
import re
import struct
import sys
import zlib

SECTOR = 4096
MAX_CHUNK_BYTES = 16 * 1024 * 1024
REGION_NAME = re.compile(r"r\.(-?\d+)\.(-?\d+)\.mca")
SCALAR_BYTES = {1: 1, 2: 2, 3: 4, 4: 8, 5: 4, 6: 8}
ARRAY_ELEMENT_BYTES = {7: 1, 11: 4, 12: 8}
CONTAINERS = {"chest", "trapped_chest", "ender_chest", "barrel", "shulker_box"}
MECHANISMS = {"hopper", "dropper", "dispenser", "crafter"}
STORAGE = {f"minecraft:{kind}".encode("ascii") for kind in CONTAINERS | MECHANISMS}


class Nbt:
    """Extract storage IDs and coordinates; skip all other tag values."""

    def __init__(self, raw):
        self.raw = raw
        self.at = 0

    def take(self, n):
        if n < 0 or self.at + n > len(self.raw):
            raise ValueError("truncated NBT")
        start = self.at
        self.at += n
        return self.raw[start:self.at]

    def number(self, fmt):
        return struct.unpack(fmt, self.take(struct.calcsize(fmt)))[0]

    def string(self):
        return self.take(self.number(">H"))

    def count(self):
        count = self.number(">i")
        if not 0 <= count <= len(self.raw):
            raise ValueError("invalid NBT collection length")
        return count

    def skip(self, kind, depth=0):
        if depth > 128:
            raise ValueError("NBT nesting limit exceeded")
        if kind in SCALAR_BYTES:
            self.take(SCALAR_BYTES[kind])
        elif kind in ARRAY_ELEMENT_BYTES:
            self.take(self.count() * ARRAY_ELEMENT_BYTES[kind])
        elif kind == 8:
            self.string()
        elif kind == 9:
            element = self.number(">B")
            count = self.count()
            if element in SCALAR_BYTES:
                self.take(count * SCALAR_BYTES[element])
            else:
                for _ in range(count):
                    self.skip(element, depth + 1)
        elif kind == 10:
            while (element := self.number(">B")) != 0:
                self.string()
                self.skip(element, depth + 1)
        else:
            raise ValueError(f"unknown NBT tag {kind}")

    def storage(self):
        if self.number(">B") != 10:
            raise ValueError("missing NBT compound")
        self.string()
        sites = []
        while (kind := self.number(">B")) != 0:
            name = self.string()
            if name == b"Level" and kind == 10:
                raise ValueError("legacy chunk layout is unsupported")
            if name != b"block_entities" or kind != 9:
                self.skip(kind)
                continue
            element = self.number(">B")
            count = self.count()
            if count and element != 10:
                raise ValueError("invalid block entity list")
            for _ in range(count):
                record = {}
                while (field := self.number(">B")) != 0:
                    key = self.string()
                    if key == b"id" and field == 8:
                        record[key] = self.string()
                    elif key in (b"x", b"y", b"z") and field == 3:
                        record[key] = self.number(">i")
                    else:
                        self.skip(field)
                if record.get(b"id") in STORAGE and all(axis in record for axis in (b"x", b"y", b"z")):
                    sites.append((record[b"x"], record[b"y"], record[b"z"], record[b"id"].decode("ascii")))
        return sites


def decompress(data, codec):
    if codec == 3:
        if len(data) > MAX_CHUNK_BYTES:
            raise ValueError("chunk exceeds size limit")
        return data
    if codec not in (1, 2):
        raise ValueError(f"unsupported region compression {codec}")
    stream = zlib.decompressobj(31 if codec == 1 else 15)
    raw = stream.decompress(data, MAX_CHUNK_BYTES + 1)
    if len(raw) > MAX_CHUNK_BYTES or not stream.eof:
        raise ValueError("chunk exceeds size limit or compressed data is incomplete")
    return raw


def read_region(path):
    match = REGION_NAME.fullmatch(path.name)
    if not match:
        raise ValueError("invalid region name")
    rx, rz = map(int, match.groups())
    with path.open("rb") as region:
        header = region.read(SECTOR * 2)
        if len(header) != SECTOR * 2:
            raise ValueError("truncated region header")
        for index, (entry,) in enumerate(struct.iter_unpack(">I", header[:SECTOR])):
            if entry == 0:
                continue
            cx, cz = rx * 32 + index % 32, rz * 32 + index // 32
            offset, sectors = entry >> 8, entry & 255
            try:
                if offset < 2 or sectors == 0:
                    raise ValueError("invalid sector allocation")
                region.seek(offset * SECTOR)
                chunk_header = region.read(5)
                if len(chunk_header) != 5:
                    raise ValueError("truncated chunk header")
                length, codec = struct.unpack(">IB", chunk_header)
                if not 1 <= length <= sectors * SECTOR - 4:
                    raise ValueError("invalid chunk length")
                if codec & 128:
                    if length != 1:
                        raise ValueError("invalid external chunk header")
                    with path.with_name(f"c.{cx}.{cz}.mcc").open("rb") as external:
                        data = external.read(MAX_CHUNK_BYTES + 1)
                    if len(data) > MAX_CHUNK_BYTES:
                        raise ValueError("external chunk exceeds size limit")
                else:
                    data = region.read(length - 1)
                    if len(data) != length - 1:
                        raise ValueError("truncated chunk data")
                sites = Nbt(decompress(data, codec & 127)).storage()
                yield [(x, y, z, kind) for x, y, z, kind in sites if (x // 16, z // 16) == (cx, cz)], None
            except (OSError, ValueError, zlib.error) as exc:
                yield [], f"{path}: chunk ({cx}, {cz}): {exc}"


def regions(world):
    if world.name == "region":
        yield f"region:{world.parent.name}", world
        return
    modern = world / "dimensions"
    if modern.is_dir():
        for path in sorted(modern.rglob("region")):
            if path.is_dir():
                namespace, *dimension, _ = path.relative_to(modern).parts
                if dimension and re.fullmatch(r"[a-z0-9_.]+[a-z0-9_.-]*", namespace) and all(
                    re.fullmatch(r"[a-z0-9_.-]+", part) for part in dimension
                ):
                    yield f"{namespace}:{'/'.join(dimension)}", path
    for dimension, root in (("overworld", world), ("the_nether", world / "DIM-1"), ("the_end", world / "DIM1")):
        path = root / "region"
        # A migrated world can retain an empty or stale legacy directory.
        if path.is_dir() and not (modern / "minecraft" / dimension / "region").is_dir():
            yield f"minecraft:{dimension}", path


def group_sites(sites, radius):
    points = sorted(sites)
    parent = list(range(len(points)))
    size = [1] * len(points)
    buckets = defaultdict(list)
    neighbors = list(product((-1, 0, 1), repeat=3))

    def root(index):
        while parent[index] != index:
            parent[index] = parent[parent[index]]
            index = parent[index]
        return index

    for i, (x, y, z) in enumerate(points):
        bx, by, bz = x // radius, y // radius, z // radius
        for dx, dy, dz in neighbors:
            for j in buckets.get((bx + dx, by + dy, bz + dz), ()):
                a, b = root(i), root(j)
                if a == b:
                    continue
                px, py, pz = points[j]
                if (px - x) ** 2 + (py - y) ** 2 + (pz - z) ** 2 > radius ** 2:
                    continue
                if size[a] < size[b]:
                    a, b = b, a
                parent[b] = a
                size[a] += size[b]
        buckets[bx, by, bz].append(i)

    groups = defaultdict(list)
    for i, pos in enumerate(points):
        groups[root(i)].append(pos)
    return groups.values()


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("world", type=Path, help="path to a stopped world copy or a region directory")
    parser.add_argument("--max-y", type=int, default=-1, help="highest Y level to include (default: -1)")
    parser.add_argument("--radius", type=int, default=12, choices=range(1, 65), metavar="1..64",
                        help="distance in blocks between linked storage positions (default: 12)")
    parser.add_argument("--min-storage", type=int, default=1, help="minimum storage blocks per group (default: 1)")
    parser.add_argument("--types", help="comma-separated storage types; defaults to chest, trapped_chest, ender_chest, barrel, shulker_box")
    args = parser.parse_args(argv)
    selected_types = CONTAINERS if args.types is None else {name.strip() for name in args.types.split(",")}
    invalid_types = selected_types - (CONTAINERS | MECHANISMS)
    if invalid_types:
        parser.error("unknown storage types: " + ", ".join(sorted(invalid_types)))
    if not args.world.is_dir() or args.min_storage < 1:
        parser.error("provide an existing world directory and a positive --min-storage")

    sites = defaultdict(dict)
    file_count = skipped = 0
    for dimension, folder in regions(args.world):
        for path in sorted(folder.glob("r.*.*.mca")):
            file_count += 1
            try:
                for records, error in read_region(path):
                    if error is not None:
                        skipped += 1
                        print(error, file=sys.stderr)
                    for x, y, z, kind in records:
                        if y <= args.max_y and kind.removeprefix("minecraft:") in selected_types:
                            sites[dimension][x, y, z] = kind
            except (OSError, ValueError) as exc:
                skipped += 1
                print(f"{path}: {exc}", file=sys.stderr)
    if file_count == 0:
        parser.error("no terrain region files found")
    rows = []
    for dimension, positions in sites.items():
        for group in group_sites(positions, args.radius):
            count = len(group)
            if count < args.min_storage:
                continue
            tx, ty, tz = map(sum, zip(*group))
            # Point at a real block nearest the center of the group.
            x, y, z = min(group, key=lambda p: sum((v * count - total) ** 2 for v, total in zip(p, (tx, ty, tz))))
            kinds = Counter(positions[pos].removeprefix("minecraft:") for pos in group)
            rows.append((dimension, x, y, z, count, min(p[1] for p in group), max(p[1] for p in group),
                         " ".join(f"{kind}={n}" for kind, n in sorted(kinds.items()))))

    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(("dimension", "x", "y", "z", "storage_blocks", "lowest_y", "highest_y", "types"))
    writer.writerows(sorted(rows, key=lambda row: (-row[4], *row[:4])))
    print(f"Read {file_count} region files; reported {len(rows)} groups; {skipped} files or chunks skipped.", file=sys.stderr)
    return 1 if skipped else 0


if __name__ == "__main__":
    raise SystemExit(main())
