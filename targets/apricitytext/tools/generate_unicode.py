"""Rebuild the runtime property table and test vectors. Only needed for UCD upgrades."""

import argparse
import gzip
import hashlib
from pathlib import Path
import struct
import urllib.request

VERSION = "17.0.0"
ROOT = Path(__file__).resolve().parents[1]
COUNT = 0x110000


def read_ucd(directory):
    files = {}
    manifest = ROOT / "tools" / f"unicode-{VERSION}.sha256"
    for row in manifest.read_text(encoding="ascii").splitlines():
        digest, name = row.split()
        if directory:
            data = (directory / name).read_bytes()
        else:
            url = f"https://www.unicode.org/Public/{VERSION}/ucd/{name}"
            with urllib.request.urlopen(url, timeout=60) as response:
                data = response.read()
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError(f"UCD checksum mismatch for {name}")
        files[Path(name).stem] = data.decode("utf-8").splitlines()
    return files


def records(lines):
    for line in lines:
        raw = line.partition("#")[0].strip()
        if raw:
            yield raw


def column(lines, default, prop=None):
    values = [default] * COUNT
    for row in records(lines):
        fields = [s.strip() for s in row.split(";")]
        if prop and fields[1] != prop:
            continue
        span = fields[0].split("..")
        start, end = int(span[0], 16), int(span[-1], 16) + 1
        values[start:end] = [fields[-1]] * (end - start)
    return values


def table(files):
    # The versioned UCD files include explicit ranges for non-default reserved code points.
    columns = [
        column(files["GraphemeBreakProperty"], "Other"),
        column(files["WordBreakProperty"], "Other"),
        column(files["LineBreak"], "XX"),
        column(files["DerivedCoreProperties"], "None", "InCB"),
        column(files["DerivedGeneralCategory"], "Cn"),
        column(files["EastAsianWidth"], "N"),
        column(files["emoji-data"], "", "Extended_Pictographic"),
    ]
    # Intern property tuples. Each range stores just a code point and a tuple index.
    dictionary = {}
    ranges = bytearray()
    last = None
    for cp, (g, w, lb, incb, gc, ea, ep) in enumerate(zip(*columns)):
        category = gc if gc in ("Pi", "Pf", "Mn", "Mc", "Cn") else "Other"
        key = (g, w, lb, incb, category, ea in ("F", "W", "H"), bool(ep))
        if key != last:
            ranges += struct.pack(">IH", cp, dictionary.setdefault(key, len(dictionary)))
            last = key
    data = bytearray(b"ATU1" + VERSION.encode("ascii") + b"\0")
    data += struct.pack(">H", len(dictionary))
    for item in dictionary:
        for name in item[:5]:
            data += struct.pack(">H", len(name)) + name.encode("ascii")
        data += bytes(item[5:])
    data += struct.pack(">I", len(ranges) // 6) + ranges
    return data + hashlib.sha256(data).digest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--ucd", type=Path, help="Unpacked Unicode 17.0.0 UCD directory")
    files = read_ucd(parser.parse_args().ucd)
    output = ROOT / "src/main/resources/com/sighs/apricitytext"
    output.mkdir(parents=True, exist_ok=True)
    (output / "unicode.bin").write_bytes(table(files))
    tests = ROOT / "src/test/resources/unicode"
    tests.mkdir(parents=True, exist_ok=True)
    for name in ("GraphemeBreakTest", "WordBreakTest", "LineBreakTest"):
        # Preserve the official boundaries and code points, omit explanatory comments.
        data = ("\n".join(records(files[name])) + "\n").encode("utf-8")
        with (tests / (name + ".txt.gz")).open("wb") as out:
            with gzip.GzipFile(filename="", fileobj=out, mode="wb", mtime=0) as gz:
                gz.write(data)


if __name__ == "__main__":
    main()
