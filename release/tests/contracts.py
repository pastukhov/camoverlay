"""Check the published MQTT fixtures and Home Assistant metadata from the repo root."""
import json
import re
import runpy
import subprocess
from pathlib import Path
from string import Formatter

import yaml
from jsonschema import Draft202012Validator

HA = Path("custom_components/camoverlay")
PROTOCOL = Path("docs/protocol")


def unique(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"Duplicate JSON key {key}")
        result[key] = value
    return result


def read(path):
    try:
        return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique)
    except ValueError as exc:
        raise ValueError(f"{path}: {exc}") from exc


def translations(tree, prefix=""):
    if isinstance(tree, dict):
        for key, value in tree.items():
            yield from translations(value, f"{prefix}/{key}")
    else:
        if not isinstance(tree, str) or not tree.strip():
            raise ValueError(f"Missing text at {prefix}")
        yield prefix, sorted(field for _, field, _, _ in Formatter().parse(tree) if field)


def check_integration():
    constants = runpy.run_path(str(HA / "const.py"))
    manifest = read(HA / "manifest.json")
    assert manifest["domain"] == HA.name == constants["DOMAIN"]
    assert "mqtt" in manifest["dependencies"]
    for platform in constants["PLATFORMS"]:
        assert (HA / f"{platform}.py").is_file(), platform
    services = yaml.safe_load((HA / "services.yaml").read_text())
    assert set(services) == {v for k, v in constants.items() if k.startswith("SERVICE_")}
    fields = services["pip"]["fields"]
    for key in ("size", "corner"):
        assert fields[key]["default"] == constants[f"DEFAULT_{key.upper()}"]
        assert fields[key]["selector"]["select"]["options"] == constants[key.upper() + "S"]
    expected = dict(translations(read(HA / "strings.json")))
    locales = set((HA / "translations").glob("*.json"))
    assert {"en", "ru"} <= {path.stem for path in locales}
    for path in locales:
        actual = dict(translations(read(path)))
        for key in actual.keys() | expected.keys():
            assert actual.get(key) == expected.get(key), f"{path}: check {key}"


def check_protocol():
    examples = read(PROTOCOL / "examples-v2.json")
    for kind in ("command", "reply", "state", "capabilities"):
        schema = read(PROTOCOL / f"{kind}-v2.schema.json")
        Draft202012Validator.check_schema(schema)
        validator = Draft202012Validator(schema)
        example = examples[kind]
        validator.validate(example)
        assert not validator.is_valid({**example, "v": 1}), kind
        if kind == "command":
            patch = {**example, "action": "settings.patch"}
            patch.pop("expected_revision", None)
            assert not validator.is_valid(patch), "settings.patch must require expected_revision"
        if kind in ("reply", "state"):
            assert not validator.is_valid({**example, "revision": -1}), kind
        if kind == "capabilities":
            assert not validator.is_valid({**example, "device_id": "invalid/id"}), kind
    for key in ("request_id", "action"):
        assert examples["command"][key] == examples["reply"][key], key
    assert examples["reply"]["revision"] == examples["state"]["revision"]


def check_actions():
    workflows = Path(".github/workflows")
    for path in [*workflows.glob("*.yml"), *workflows.glob("*.yaml")]:
        workflow = yaml.safe_load(path.read_text())
        for name, job in workflow["jobs"].items():
            for item in [job, *job.get("steps", [])]:
                ref = item.get("uses")
                if not ref or ref.startswith("./"):
                    continue
                if ref.startswith("docker://"):
                    pinned = re.fullmatch(r"docker://[^@]+@sha256:[0-9a-f]{64}", ref)
                else:
                    pinned = re.fullmatch(r"[^@]+@[0-9a-f]{40}", ref)
                if not pinned:
                    raise ValueError(f"{path} / {name}: pin {ref} to a full commit or image digest")


if __name__ == "__main__":
    for name in subprocess.check_output(["git", "ls-files", "-z", "*.json"], text=True).split("\0"):
        if name:
            read(Path(name))
    check_actions()
    check_integration()
    check_protocol()
