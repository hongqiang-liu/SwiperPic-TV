from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import pathlib


ASSET_NAMES = {
    "tvAndroid": "SwiperApp-TV-Android-{tag}.apk",
    "controllerAndroid": "SwiperApp-Controller-Android-{tag}.apk",
    "controllerWindows": "SwiperApp-Controller-Windows-{tag}.zip",
}


def sha256_file(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def build_manifest(
    directory: pathlib.Path,
    *,
    version: str,
    tag: str,
    notes: str,
    published_at: str,
) -> dict[str, object]:
    assets: dict[str, object] = {}
    for key, pattern in ASSET_NAMES.items():
        file_name = pattern.format(tag=tag)
        path = directory / file_name
        if not path.is_file() or path.stat().st_size <= 0:
            raise FileNotFoundError(f"Missing or empty release asset: {path}")
        assets[key] = {
            "fileName": file_name,
            "sha256": sha256_file(path),
            "sizeBytes": path.stat().st_size,
        }
    manifest: dict[str, object] = {
        "schemaVersion": 1,
        "version": version,
        "tag": tag,
        "publishedAt": published_at,
        "assets": assets,
    }
    if notes.strip():
        manifest["notes"] = notes.strip()[:4000]
    return manifest


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate SwiperApp latest.json update manifest")
    parser.add_argument("--directory", required=True, type=pathlib.Path)
    parser.add_argument("--version", required=True)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--output", required=True, type=pathlib.Path)
    parser.add_argument("--notes-file", type=pathlib.Path)
    parser.add_argument("--published-at")
    args = parser.parse_args()

    published_at = args.published_at or (
        dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    )
    notes = args.notes_file.read_text(encoding="utf-8") if args.notes_file else ""
    manifest = build_manifest(
        args.directory,
        version=args.version,
        tag=args.tag,
        notes=notes,
        published_at=published_at,
    )
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    print(f"Wrote {args.output} for {args.tag}")


if __name__ == "__main__":
    main()
