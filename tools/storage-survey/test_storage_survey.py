import csv
import gzip
import io
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
import zlib

SCRIPT = Path(__file__).with_name("storage_survey.py")


def string(value):
    return struct.pack(">H", len(value)) + value


def tag(kind, name, payload):
    return bytes([kind]) + string(name) + payload


def site(kind, x, y, z):
    coordinates = b"".join(tag(3, axis, struct.pack(">i", v)) for axis, v in zip((b"x", b"y", b"z"), (x, y, z)))
    unrelated = tag(9, b"Items", b"\x0a" + struct.pack(">i", 1) + tag(8, b"id", string(b"minecraft:diamond")) + b"\x00")
    return tag(8, b"id", string(kind)) + unrelated + coordinates + b"\x00"


def chunk(*records):
    # Actual modern save tag names, with a nested unrelated data section.
    sections = tag(9, b"sections", b"\x0a" + struct.pack(">i", 1) + tag(10, b"block_states", b"\x00") + b"\x00")
    return b"\x0a\x00\x00" + sections + tag(9, b"block_entities", b"\x0a" + struct.pack(">i", len(records)) + b"".join(records)) + b"\x00"


def region(path, entries):
    header = bytearray(8192)
    sectors = bytearray()
    for i, (slot, codec, payload) in enumerate(entries):
        struct.pack_into(">I", header, slot * 4, ((i + 2) << 8) | 1)
        data = struct.pack(">IB", len(payload) + 1, codec) + payload
        sectors.extend(data.ljust(4096, b"\x00"))
    path.write_bytes(header + sectors)


def survey(world, *arguments):
    result = subprocess.run([sys.executable, str(SCRIPT), str(world), *arguments], capture_output=True, text=True)
    return result, list(csv.DictReader(io.StringIO(result.stdout)))


class SurveyTest(unittest.TestCase):
    def test_report_across_negative_region_boundary(self):
        with tempfile.TemporaryDirectory() as directory:
            world = Path(directory)
            overworld = world / "dimensions" / "minecraft" / "overworld" / "region"
            nether = world / "dimensions" / "minecraft" / "the_nether" / "region"
            overworld.mkdir(parents=True)
            nether.mkdir(parents=True)
            # Adjacent x=-1 and x=0 straddle two files. No chunk stream or game needed.
            region(overworld / "r.-1.0.mca", [(31, 1, gzip.compress(chunk(site(b"minecraft:chest", -1, -40, 4))))])
            region(overworld / "r.0.0.mca", [(0, 2, zlib.compress(chunk(
                site(b"minecraft:barrel", 0, -39, 4), site(b"minecraft:hopper", 2, -41, 4),
                site(b"minecraft:chest", 2, 70, 4), site(b"minecraft:furnace", 2, -40, 4))))])
            (nether / "c.0.0.mcc").write_bytes(chunk(site(b"minecraft:shulker_box", 0, -39, 4)))
            region(nether / "r.0.0.mca", [(0, 128 | 3, b"")])
            originals = {p: p.read_bytes() for p in world.rglob("*") if p.is_file()}
            result, rows = survey(world)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(rows[0]["types"], "barrel=1 chest=1", "mechanisms should be excluded by default")
            result, rows = survey(world, "--types", "barrel,chest,hopper,shulker_box")
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual([(r["dimension"], r["storage_blocks"], r["lowest_y"], r["highest_y"], r["types"]) for r in rows], [
                ("minecraft:overworld", "3", "-41", "-39", "barrel=1 chest=1 hopper=1"),
                ("minecraft:the_nether", "1", "-39", "-39", "shulker_box=1"),
            ])
            result, rows = survey(world, "--max-y", "80", "--min-storage", "2", "--types", "barrel,chest,hopper")
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(len(rows), 1)
            self.assertEqual(rows[0]["storage_blocks"], "3", "storage far above the group must remain separate")
            for path, data in originals.items():
                self.assertEqual(path.read_bytes(), data)

    def test_reports_unsupported_compression_without_losing_good_chunk(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "region"
            path.mkdir()
            region(path / "r.0.0.mca", [
                (0, 4, b"unsupported"), (1, 3, chunk(site(b"minecraft:barrel", 17, -45, 4))),
                (2, 3, b"\x0a\x00"),
            ])
            result, rows = survey(path)
            self.assertEqual(result.returncode, 1)
            self.assertIn("unsupported region compression 4", result.stderr)
            self.assertIn("truncated NBT", result.stderr)
            self.assertEqual([(row["x"], row["y"]) for row in rows], [("17", "-45")])


if __name__ == "__main__":
    unittest.main()
