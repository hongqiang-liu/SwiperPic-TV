from __future__ import annotations

import base64
import hashlib
import hmac
import json
import pathlib
from typing import Any

import yaml
from jsonschema import Draft202012Validator
from referencing import Registry, Resource


REPOSITORY_ROOT = pathlib.Path(__file__).resolve().parent.parent
CONTRACT_ROOT = REPOSITORY_ROOT / "contracts"
SCHEMA_ROOT = CONTRACT_ROOT / "schemas"
FIXTURE_ROOT = CONTRACT_ROOT / "fixtures"


def load_json(path: pathlib.Path) -> dict[str, Any]:
    return json.loads(path.read_text(encoding="utf-8"))


def validate_local_refs(document: Any, owner: pathlib.Path, cache: dict[pathlib.Path, Any]) -> None:
    if isinstance(document, dict):
        reference = document.get("$ref")
        if isinstance(reference, str) and not reference.startswith(("http://", "https://")):
            path_part, _, fragment = reference.partition("#")
            target_path = owner if not path_part else (owner.parent / path_part).resolve()
            if not target_path.is_file():
                raise AssertionError(f"Missing local reference {reference!r} from {owner}")
            target = cache.setdefault(
                target_path,
                load_json(target_path)
                if target_path.suffix == ".json"
                else yaml.safe_load(target_path.read_text(encoding="utf-8")),
            )
            if fragment:
                if not fragment.startswith("/"):
                    raise AssertionError(f"Unsupported JSON pointer in {reference!r}")
                for part in fragment[1:].split("/"):
                    target = target[part.replace("~1", "/").replace("~0", "~")]
            validate_local_refs(target, target_path, cache)
        for child in document.values():
            validate_local_refs(child, owner, cache)
    elif isinstance(document, list):
        for child in document:
            validate_local_refs(child, owner, cache)


def build_registry() -> Registry:
    registry = Registry()
    for path in sorted(SCHEMA_ROOT.glob("*.json")):
        schema = load_json(path)
        Draft202012Validator.check_schema(schema)
        registry = registry.with_resource(schema["$id"], Resource.from_contents(schema))
    return registry


def validate_fixtures(registry: Registry) -> int:
    manifest = load_json(FIXTURE_ROOT / "manifest.json")
    cases = manifest["cases"]
    seen_paths: set[str] = set()
    for case in cases:
        fixture_path = FIXTURE_ROOT / case["path"]
        if case["path"] in seen_paths:
            raise AssertionError(f"Duplicate fixture manifest entry: {case['path']}")
        seen_paths.add(case["path"])
        instance = load_json(fixture_path)
        path_part, _, fragment = case["schema"].partition("#")
        schema = load_json((FIXTURE_ROOT / path_part).resolve())
        target_ref = schema["$id"] + (("#" + fragment) if fragment else "")
        errors = list(Draft202012Validator({"$ref": target_ref}, registry=registry).iter_errors(instance))
        if bool(errors) == case["valid"]:
            details = "; ".join(error.message for error in errors[:3])
            raise AssertionError(f"Unexpected validation for {case['path']}: {details}")
        if not case["valid"] and not case.get("expectedError"):
            raise AssertionError(f"Invalid fixture lacks expectedError: {case['path']}")
    return len(cases)


def validate_vectors() -> tuple[int, int]:
    sha_fixture = load_json(FIXTURE_ROOT / "vectors" / "sha256.json")
    for vector in sha_fixture["vectors"]:
        raw = bytes.fromhex(vector["inputHex"])
        if raw.decode("utf-8") != vector["inputUtf8"]:
            raise AssertionError(f"UTF-8 mismatch in {vector['name']}")
        if hashlib.sha256(raw).hexdigest() != vector["expectedHex"]:
            raise AssertionError(f"SHA-256 mismatch in {vector['name']}")

    vector = load_json(FIXTURE_ROOT / "vectors" / "hmac-sha256.json")
    request = vector["request"]
    body = bytes.fromhex(request["bodyHex"])
    if body.decode("utf-8") != request["bodyUtf8"]:
        raise AssertionError("HMAC body UTF-8 mismatch")
    if hashlib.sha256(body).hexdigest() != request["contentSha256"]:
        raise AssertionError("HMAC body hash mismatch")
    canonical = "\n".join(
        [
            request["method"],
            request["pathWithSortedQuery"],
            request["keyId"],
            str(request["counter"]),
            request["nonce"],
            request["contentSha256"],
        ]
    )
    if canonical != vector["canonicalString"]:
        raise AssertionError("Canonical string mismatch")
    if canonical.encode().hex() != vector["canonicalUtf8Hex"]:
        raise AssertionError("Canonical UTF-8 bytes mismatch")
    signature = base64.b64encode(
        hmac.new(base64.b64decode(vector["secretBase64"]), canonical.encode(), hashlib.sha256).digest()
    ).decode()
    if signature != vector["expectedSignatureBase64"]:
        raise AssertionError("HMAC-SHA256 signature mismatch")
    return len(sha_fixture["vectors"]), 1


def main() -> None:
    openapi_path = CONTRACT_ROOT / "openapi.yaml"
    errors_path = CONTRACT_ROOT / "error-codes.yaml"
    openapi = yaml.safe_load(openapi_path.read_text(encoding="utf-8"))
    error_document = yaml.safe_load(errors_path.read_text(encoding="utf-8"))
    cache: dict[pathlib.Path, Any] = {openapi_path: openapi, errors_path: error_document}
    for path in [openapi_path, errors_path, *sorted(SCHEMA_ROOT.glob("*.json"))]:
        document = cache.setdefault(path, load_json(path) if path.suffix == ".json" else yaml.safe_load(path.read_text(encoding="utf-8")))
        validate_local_refs(document, path, cache)

    operations = [
        operation["operationId"]
        for path_item in openapi["paths"].values()
        for method, operation in path_item.items()
        if method in {"get", "post", "put", "delete", "patch"}
    ]
    if len(operations) != len(set(operations)):
        raise AssertionError("OpenAPI operationId values must be unique")

    error_names = [entry["code"] for entry in error_document["errors"]]
    if len(error_names) != len(set(error_names)):
        raise AssertionError("Error codes must be unique")
    error_schema = load_json(SCHEMA_ROOT / "error.schema.json")
    schema_names = error_schema["$defs"]["errorBody"]["properties"]["code"]["enum"]
    if set(error_names) != set(schema_names):
        raise AssertionError("error-codes.yaml and error.schema.json differ")

    registry = build_registry()
    fixture_count = validate_fixtures(registry)
    sha_count, hmac_count = validate_vectors()
    print(
        f"Contracts OK: {len(operations)} operations, {len(error_names)} errors, "
        f"{fixture_count} fixtures, {sha_count} SHA vectors, {hmac_count} HMAC vector."
    )


if __name__ == "__main__":
    main()
