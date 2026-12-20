from __future__ import annotations

import argparse
import hashlib
import json
import pathlib
import shutil
from typing import Any

from PIL import Image, ImageDraw


REPOSITORY_ROOT = pathlib.Path(__file__).resolve().parent.parent
DEFAULT_OUTPUT = REPOSITORY_ROOT / "test-output" / "test-assets"


def create_pattern(index: int, size: tuple[int, int] = (320, 180)) -> Image.Image:
    image = Image.new(
        "RGB",
        size,
        ((index * 37) % 256, (index * 67) % 256, (index * 97) % 256),
    )
    draw = ImageDraw.Draw(image)
    width, height = size
    draw.rectangle(
        (width // 8, height // 8, width * 7 // 8, height * 7 // 8),
        outline=((index * 17 + 80) % 256, (index * 29 + 100) % 256, (index * 43 + 120) % 256),
        width=max(2, min(size) // 90),
    )
    draw.text((12, 12), f"SwiperApp fixture {index:03d}", fill="white")
    return image


def sha256_file(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(64 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def describe(path: pathlib.Path, root: pathlib.Path, expected: str) -> dict[str, Any]:
    return {
        "path": path.relative_to(root).as_posix(),
        "sizeBytes": path.stat().st_size,
        "sha256": sha256_file(path),
        "expected": expected,
    }


def generate(output: pathlib.Path) -> dict[str, Any]:
    galleries = output / "galleries"
    special = output / "special"
    galleries.mkdir(parents=True, exist_ok=True)
    special.mkdir(parents=True, exist_ok=True)

    gallery_paths: list[str] = []
    for index in range(200):
        path = galleries / f"gallery_{index:03d}.jpg"
        create_pattern(index).save(path, format="JPEG", quality=82, optimize=False, progressive=False)
        gallery_paths.append(path.relative_to(output).as_posix())

    files: list[dict[str, Any]] = []

    landscape = special / "landscape.jpg"
    create_pattern(201, (1920, 1080)).save(landscape, format="JPEG", quality=85, progressive=False)
    files.append(describe(landscape, output, "accept"))

    portrait = special / "portrait-exif-rotate-90.jpg"
    exif = Image.Exif()
    exif[274] = 6
    create_pattern(202, (720, 1280)).save(portrait, format="JPEG", quality=85, exif=exif)
    files.append(describe(portrait, output, "accept-and-honor-exif-orientation"))

    transparent = special / "transparent.png"
    rgba = Image.new("RGBA", (800, 600), (0, 0, 0, 0))
    draw = ImageDraw.Draw(rgba)
    draw.ellipse((100, 50, 700, 550), fill=(77, 163, 255, 150))
    rgba.save(transparent, format="PNG", optimize=False)
    files.append(describe(transparent, output, "accept-with-configured-background"))

    webp = special / "static.webp"
    create_pattern(203, (1280, 720)).save(webp, format="WEBP", quality=80, method=0)
    files.append(describe(webp, output, "accept-if-capability-advertised"))

    progressive = special / "progressive.jpg"
    create_pattern(204, (1600, 900)).save(progressive, format="JPEG", quality=85, progressive=True)
    files.append(describe(progressive, output, "accept-if-minimum-decode-succeeds"))

    cmyk = special / "cmyk.jpg"
    create_pattern(205, (1024, 768)).convert("CMYK").save(cmyk, format="JPEG", quality=85)
    files.append(describe(cmyk, output, "transcode-or-reject-with-stable-error"))

    four_k = special / "4k.jpg"
    create_pattern(206, (3840, 2160)).save(four_k, format="JPEG", quality=82, progressive=False)
    files.append(describe(four_k, output, "accept-with-sampled-decode"))

    duplicate = special / "duplicate-of-landscape.jpg"
    shutil.copyfile(landscape, duplicate)
    files.append(describe(duplicate, output, "deduplicate-by-content-hash"))

    corrupt = special / "corrupt.jpg"
    corrupt.write_bytes(b"not-a-jpeg\x00swiper-fixture")
    files.append(describe(corrupt, output, "reject-image-decode-failed"))

    truncated = special / "truncated.jpg"
    source_bytes = landscape.read_bytes()
    truncated.write_bytes(source_bytes[: max(32, len(source_bytes) // 4)])
    files.append(describe(truncated, output, "reject-image-decode-failed"))

    spoofed = special / "png-content-named-jpeg.jpg"
    shutil.copyfile(transparent, spoofed)
    files.append(describe(spoofed, output, "reject-mime-or-normalize-before-upload"))

    oversized = special / "oversized-placeholder.bin"
    with oversized.open("wb") as stream:
        stream.seek(30 * 1024 * 1024)
        stream.write(b"\x00")
    files.append(describe(oversized, output, "reject-before-decode-as-asset-too-large"))

    manifest = {
        "formatVersion": 1,
        "generator": "tools/generate_test_assets.py",
        "pillowVersion": Image.__version__,
        "galleries": {
            "gallery-1": gallery_paths[:1],
            "gallery-50": gallery_paths[:50],
            "gallery-200": gallery_paths,
        },
        "special": files,
    }
    (output / "manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    return manifest


def verify(output: pathlib.Path, manifest: dict[str, Any]) -> None:
    expected_counts = {"gallery-1": 1, "gallery-50": 50, "gallery-200": 200}
    for name, expected_count in expected_counts.items():
        paths = manifest["galleries"][name]
        if len(paths) != expected_count or len(paths) != len(set(paths)):
            raise AssertionError(f"{name} must contain {expected_count} unique entries")
        for relative_path in paths:
            if not (output / relative_path).is_file():
                raise AssertionError(f"Missing generated gallery asset: {relative_path}")

    special = manifest["special"]
    if len(special) != 12:
        raise AssertionError("Expected 12 special image and boundary fixtures")
    for entry in special:
        path = output / entry["path"]
        if sha256_file(path) != entry["sha256"] or path.stat().st_size != entry["sizeBytes"]:
            raise AssertionError(f"Generated asset changed after manifest creation: {path}")
    if sha256_file(output / "special/landscape.jpg") != sha256_file(
        output / "special/duplicate-of-landscape.jpg"
    ):
        raise AssertionError("Duplicate fixture does not have identical content")
    if (output / "special/oversized-placeholder.bin").stat().st_size <= 30 * 1024 * 1024:
        raise AssertionError("Oversized fixture must exceed the 30 MiB protocol limit")


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate deterministic SwiperApp image test assets")
    parser.add_argument("--output", type=pathlib.Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--verify", action="store_true")
    arguments = parser.parse_args()
    output = arguments.output.resolve()
    manifest = generate(output)
    if arguments.verify:
        verify(output, manifest)
    print(
        f"Generated {len(manifest['galleries']['gallery-200'])} gallery images and "
        f"{len(manifest['special'])} special fixtures at {output}"
    )


if __name__ == "__main__":
    main()
