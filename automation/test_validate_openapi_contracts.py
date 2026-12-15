from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import yaml

from automation.validate_openapi_contracts import ROOT, validate_contracts


class ValidateOpenApiContractsTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temporary_directory = tempfile.TemporaryDirectory()
        self.root = Path(self.temporary_directory.name)
        for relative_path in (
            "contracts/openapi/identity-tenant.yaml",
            "contracts/openapi/store-config.yaml",
        ):
            target = self.root / relative_path
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes((ROOT / relative_path).read_bytes())

    def tearDown(self) -> None:
        self.temporary_directory.cleanup()

    def _document(self, relative_path: str) -> dict:
        path = self.root / relative_path
        return yaml.safe_load(path.read_text(encoding="utf-8"))

    def _write_document(self, relative_path: str, document: dict) -> None:
        path = self.root / relative_path
        path.write_text(yaml.safe_dump(document, sort_keys=False), encoding="utf-8")

    def test_checked_in_contracts_pass_inventory_and_schema_validation(self) -> None:
        self.assertEqual(validate_contracts(ROOT), [])

    def test_rejects_missing_or_unexpected_routes(self) -> None:
        document = self._document("contracts/openapi/identity-tenant.yaml")
        del document["paths"]["/api/v1/me"]
        document["paths"]["/api/v1/auth/login"] = {"post": {"responses": {"200": {}}}}
        self._write_document("contracts/openapi/identity-tenant.yaml", document)

        errors = validate_contracts(self.root)

        self.assertTrue(any("missing operations" in error for error in errors))
        self.assertTrue(any("unexpected operations" in error for error in errors))
        self.assertTrue(any("forbidden login route" in error for error in errors))

    def test_rejects_token_in_response_schema(self) -> None:
        document = self._document("contracts/openapi/identity-tenant.yaml")
        response = document["components"]["schemas"]["Invitation"]
        response["properties"]["token"] = {"type": "string"}
        self._write_document("contracts/openapi/identity-tenant.yaml", document)

        errors = validate_contracts(self.root)

        self.assertTrue(
            any("response schema must not expose a token property" in error for error in errors)
        )

    def test_rejects_an_error_code_not_defined_for_the_operation(self) -> None:
        document = self._document("contracts/openapi/identity-tenant.yaml")
        examples = document["paths"]["/api/v1/tenants"]["post"]["responses"]["409"]["content"][
            "application/json"
        ]["examples"]
        examples["tenantNameAlreadyExists"]["value"]["code"] = "NOT_FOUND"
        self._write_document("contracts/openapi/identity-tenant.yaml", document)

        errors = validate_contracts(self.root)

        self.assertTrue(any("error codes" in error for error in errors))

    def test_rejects_schema_field_and_required_flag_drift(self) -> None:
        document = self._document("contracts/openapi/identity-tenant.yaml")
        schema = document["components"]["schemas"]["CreateTenantRequest"]
        del schema["properties"]["ownerEmail"]
        schema["required"].remove("ownerEmail")
        self._write_document("contracts/openapi/identity-tenant.yaml", document)

        errors = validate_contracts(self.root)

        self.assertTrue(
            any("request schema fields/types/required flags" in error for error in errors)
        )

    def test_rejects_invalid_examples(self) -> None:
        document = self._document("contracts/openapi/identity-tenant.yaml")
        example = document["paths"]["/api/v1/tenants"]["post"]["responses"]["201"]["content"][
            "application/json"
        ]["examples"]["created"]["value"]
        example["tenantId"] = 17
        self._write_document("contracts/openapi/identity-tenant.yaml", document)

        errors = validate_contracts(self.root)

        self.assertTrue(any("example" in error for error in errors))


if __name__ == "__main__":
    unittest.main()
