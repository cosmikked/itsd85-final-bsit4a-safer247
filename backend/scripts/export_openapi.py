"""Export the complete FastAPI OpenAPI 3 specification to `docs/03-api/openapi.yaml` (B7)."""

from __future__ import annotations

from pathlib import Path

import yaml

from app.core.config import REPO_ROOT
from app.main import create_app


def export_openapi_yaml(output_path: Path | None = None) -> Path:
    """Serialize `create_app().openapi()` into formatted YAML."""
    target = output_path or (REPO_ROOT / "docs" / "03-api" / "openapi.yaml")
    target.parent.mkdir(parents=True, exist_ok=True)
    spec = create_app().openapi()
    target.write_text(yaml.safe_dump(spec, sort_keys=False, allow_unicode=True), encoding="utf-8")
    return target


if __name__ == "__main__":
    written = export_openapi_yaml()
    print(f"Exported OpenAPI 3 spec to {written}")
