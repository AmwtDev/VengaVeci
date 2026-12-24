#!/usr/bin/env python3
"""Validate AM-19 route, schema, security, error-code, and example invariants."""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path
from typing import Any

import yaml
from jsonschema import Draft4Validator, FormatChecker


ROOT = Path(__file__).resolve().parents[1]
IDENTITY_FILE = "contracts/openapi/identity-tenant.yaml"
STORES_FILE = "contracts/openapi/store-config.yaml"
METHODS = {"get", "post", "put", "patch", "delete", "options", "head", "trace"}


def _object(properties: dict[str, Any], required: list[str] | None = None) -> dict[str, Any]:
    result: dict[str, Any] = {"type": "object", "properties": properties}
    if required is not None:
        result["required"] = required
    return result


def _scalar(value_type: str, **constraints: Any) -> dict[str, Any]:
    return {"type": value_type, **constraints}


def _array(items: dict[str, Any]) -> dict[str, Any]:
    return {"type": "array", "items": items}


STRING = _scalar("string")
IDENTIFIER = _scalar("string")
TIMESTAMP = _scalar("string", format="date-time")
EMAIL = _scalar("string", format="email")
INVITATION_ROLE = _scalar("string", enum=["OWNER", "CASHIER"])
TENANT = _object(
    {
        "tenantId": IDENTIFIER,
        "name": STRING,
        "status": _scalar("string", enum=["ACTIVE"]),
    },
    ["tenantId", "name", "status"],
)
INVITATION = _object(
    {
        "invitationId": IDENTIFIER,
        "email": EMAIL,
        "role": INVITATION_ROLE,
        "status": _scalar("string", enum=["PENDING", "REVOKED"]),
        "expiresAt": TIMESTAMP,
    },
    ["invitationId", "email", "role", "status", "expiresAt"],
)
MEMBERSHIP = _object(
    {
        "membershipId": IDENTIFIER,
        "userId": IDENTIFIER,
        "role": STRING,
        "status": STRING,
        "createdAt": TIMESTAMP,
    },
    ["membershipId", "userId", "role", "status", "createdAt"],
)
STORE = _object(
    {
        "storeId": IDENTIFIER,
        "tenantId": IDENTIFIER,
        "commercialName": STRING,
        "city": STRING,
        "neighborhood": STRING,
        "openingHours": STRING,
        "pickupEnabled": _scalar("boolean"),
        "status": _scalar("string", enum=["DRAFT", "ACTIVE"]),
        "createdAt": TIMESTAMP,
        "updatedAt": TIMESTAMP,
    },
    [
        "storeId",
        "tenantId",
        "commercialName",
        "city",
        "neighborhood",
        "openingHours",
        "pickupEnabled",
        "status",
        "createdAt",
        "updatedAt",
    ],
)
ERROR = _object(
    {
        "code": STRING,
        "message": STRING,
        "details": _array(STRING),
        "correlationId": IDENTIFIER,
        "timestamp": TIMESTAMP,
    },
    ["code", "message", "details", "correlationId", "timestamp"],
)

AUTH_ERRORS = {401: {"UNAUTHORIZED"}, 403: {"FORBIDDEN"}}
VALIDATION_ERROR = {400: {"VALIDATION_ERROR"}}
NOT_FOUND = {404: {"NOT_FOUND"}}


def _expected_operation(
    method: str,
    path: str,
    success_status: int,
    success_schema: dict[str, Any],
    errors: dict[int, set[str]],
    request_schema: dict[str, Any] | None = None,
    request_parameters: dict[str, dict[str, Any]] | None = None,
) -> dict[str, Any]:
    return {
        "method": method,
        "path": path,
        "success_status": success_status,
        "success_schema": success_schema,
        "errors": errors,
        "request_schema": request_schema,
        "request_parameters": request_parameters or {},
    }


EXPECTED_OPERATIONS = {
    IDENTITY_FILE: [
        _expected_operation(
            "post",
            "/api/v1/tenants",
            201,
            TENANT,
            {
                **VALIDATION_ERROR,
                **AUTH_ERRORS,
                409: {"TENANT_NAME_ALREADY_EXISTS"},
            },
            _object(
                {
                    "name": _scalar("string", minLength=2, maxLength=100),
                    "ownerEmail": EMAIL,
                },
                ["name", "ownerEmail"],
            ),
        ),
        _expected_operation(
            "post",
            "/api/v1/tenants/{tenantId}/invitations",
            201,
            INVITATION,
            {
                **VALIDATION_ERROR,
                **AUTH_ERRORS,
                **NOT_FOUND,
                409: {"USER_ALREADY_HAS_MEMBERSHIP", "INVITATION_ALREADY_PENDING"},
            },
            _object(
                {"email": EMAIL, "role": INVITATION_ROLE},
                ["email", "role"],
            ),
        ),
        _expected_operation(
            "get",
            "/api/v1/tenants/{tenantId}/invitations",
            200,
            _object(
                {
                    "items": _array(INVITATION),
                    "nextCursor": _scalar("string", nullable=True),
                },
                ["items", "nextCursor"],
            ),
            {**AUTH_ERRORS, **NOT_FOUND},
            request_parameters={"status": STRING, "cursor": STRING},
        ),
        _expected_operation(
            "post",
            "/api/v1/tenants/{tenantId}/invitations/{invitationId}/revocation",
            200,
            _object(
                {
                    "invitationId": IDENTIFIER,
                    "status": _scalar("string", enum=["REVOKED"]),
                },
                ["invitationId", "status"],
            ),
            {
                **AUTH_ERRORS,
                **NOT_FOUND,
                409: {"INVITATION_NOT_PENDING"},
            },
        ),
        _expected_operation(
            "post",
            "/api/v1/invitations/accept",
            200,
            _object(
                {
                    "membershipId": IDENTIFIER,
                    "tenantId": IDENTIFIER,
                    "role": STRING,
                },
                ["membershipId", "tenantId", "role"],
            ),
            {
                **VALIDATION_ERROR,
                **NOT_FOUND,
                409: {"INVITATION_ALREADY_USED", "USER_ALREADY_HAS_MEMBERSHIP"},
                410: {"INVITATION_EXPIRED"},
            },
            _object({"token": STRING}, ["token"]),
        ),
        _expected_operation(
            "get",
            "/api/v1/tenants/{tenantId}/memberships",
            200,
            _object(
                {
                    "items": _array(MEMBERSHIP),
                    "nextCursor": _scalar("string", nullable=True),
                },
                ["items", "nextCursor"],
            ),
            {**AUTH_ERRORS, **NOT_FOUND},
            request_parameters={"status": STRING, "cursor": STRING},
        ),
        _expected_operation(
            "post",
            "/api/v1/tenants/{tenantId}/memberships/{membershipId}/deactivation",
            200,
            _object(
                {
                    "membershipId": IDENTIFIER,
                    "status": _scalar("string", enum=["INACTIVE"]),
                },
                ["membershipId", "status"],
            ),
            {
                **VALIDATION_ERROR,
                **AUTH_ERRORS,
                **NOT_FOUND,
                409: {"CANNOT_DEACTIVATE_SELF", "LAST_ACTIVE_OWNER"},
            },
            _object(
                {
                    "justification": {
                        "type": "string",
                        "description": "Required only when the caller is ADMIN_SAAS.",
                    }
                }
            ),
        ),
        _expected_operation(
            "get",
            "/api/v1/me",
            200,
            _object(
                {
                    "userId": IDENTIFIER,
                    "roles": _array(STRING),
                    "tenantId": IDENTIFIER,
                    "tenantName": STRING,
                    "membershipStatus": _scalar(
                        "string", enum=["ACTIVE", "INACTIVE"], nullable=True
                    ),
                },
                ["userId", "roles", "tenantId", "tenantName", "membershipStatus"],
            ),
            AUTH_ERRORS,
        ),
    ],
    STORES_FILE: [
        _expected_operation(
            "post",
            "/api/v1/owner/stores",
            201,
            STORE,
            {**VALIDATION_ERROR, **AUTH_ERRORS},
            _object(
                {
                    "commercialName": _scalar("string", minLength=1, maxLength=120),
                    "city": STRING,
                    "neighborhood": STRING,
                    "openingHours": STRING,
                    "pickupEnabled": _scalar("boolean", default=False),
                },
                ["commercialName", "city", "neighborhood", "openingHours"],
            ),
        ),
        _expected_operation(
            "get",
            "/api/v1/owner/stores/{storeId}",
            200,
            STORE,
            {**AUTH_ERRORS, **NOT_FOUND},
        ),
        _expected_operation(
            "patch",
            "/api/v1/owner/stores/{storeId}",
            200,
            STORE,
            {
                **VALIDATION_ERROR,
                **AUTH_ERRORS,
                **NOT_FOUND,
                409: {"INVALID_STATE_TRANSITION"},
            },
            _object(
                {
                    "commercialName": _scalar("string", minLength=1, maxLength=120),
                    "city": STRING,
                    "neighborhood": STRING,
                    "openingHours": STRING,
                    "pickupEnabled": _scalar("boolean"),
                },
            ),
        ),
        _expected_operation(
            "post",
            "/api/v1/owner/stores/{storeId}/activation",
            200,
            _object(
                {
                    "storeId": IDENTIFIER,
                    "status": _scalar("string", enum=["ACTIVE"]),
                },
                ["storeId", "status"],
            ),
            {
                **AUTH_ERRORS,
                **NOT_FOUND,
                409: {"INVALID_STATE_TRANSITION"},
                422: {"STORE_NOT_READY"},
            },
        ),
    ],
}

PENDING_OPERATIONS = {
    ("post", "/api/v1/tenants/{tenantId}/invitations"),
    ("get", "/api/v1/tenants/{tenantId}/invitations"),
    ("post", "/api/v1/tenants/{tenantId}/invitations/{invitationId}/revocation"),
    ("post", "/api/v1/invitations/accept"),
    ("get", "/api/v1/tenants/{tenantId}/memberships"),
    ("post", "/api/v1/tenants/{tenantId}/memberships/{membershipId}/deactivation"),
    ("get", "/api/v1/me"),
}
PUBLIC_OPERATIONS = {("post", "/api/v1/invitations/accept")}
CAMEL_CASE = re.compile(r"^[a-z][A-Za-z0-9]*$")


def _load_yaml(path: Path) -> dict[str, Any]:
    with path.open(encoding="utf-8") as file:
        data = yaml.safe_load(file)
    if not isinstance(data, dict):
        raise ValueError(f"{path} must contain a YAML object")
    return data


def _resolve_pointer(document: dict[str, Any], reference: str) -> Any:
    if not reference.startswith("#/"):
        raise ValueError(f"Only local JSON pointers are supported, got {reference!r}")
    value: Any = document
    for token in reference[2:].split("/"):
        token = token.replace("~1", "/").replace("~0", "~")
        value = value[token]
    return value


def _resolve_object(document: dict[str, Any], value: Any) -> Any:
    while isinstance(value, dict) and "$ref" in value:
        value = _resolve_pointer(document, value["$ref"])
    return value


def _inline_references(
    document: dict[str, Any], value: Any, references: tuple[str, ...] = ()
) -> Any:
    if isinstance(value, dict):
        if "$ref" in value:
            reference = value["$ref"]
            if reference in references:
                raise ValueError(f"Circular schema reference: {reference}")
            return _inline_references(
                document, _resolve_pointer(document, reference), references + (reference,)
            )
        return {
            key: _inline_references(document, child, references)
            for key, child in value.items()
        }
    if isinstance(value, list):
        return [_inline_references(document, child, references) for child in value]
    return value


def _schema_snapshot(document: dict[str, Any], schema: dict[str, Any]) -> dict[str, Any]:
    schema = _resolve_object(document, schema)
    snapshot: dict[str, Any] = {}
    for key in ("type", "format", "enum", "minLength", "maxLength", "default", "nullable", "required"):
        if key in schema:
            snapshot[key] = schema[key]
    if "properties" in schema:
        snapshot["properties"] = {
            name: _schema_snapshot(document, child)
            for name, child in schema["properties"].items()
        }
    if "items" in schema:
        snapshot["items"] = _schema_snapshot(document, schema["items"])
    return snapshot


def _operation_map(document: dict[str, Any]) -> dict[tuple[str, str], dict[str, Any]]:
    operations: dict[tuple[str, str], dict[str, Any]] = {}
    for path, path_item in document.get("paths", {}).items():
        if not isinstance(path_item, dict):
            continue
        for method, operation in path_item.items():
            if method.lower() in METHODS and isinstance(operation, dict):
                operations[(method.lower(), path)] = operation
    return operations


def _all_response_schemas(document: dict[str, Any], operation: dict[str, Any]) -> list[dict[str, Any]]:
    schemas: list[dict[str, Any]] = []
    for response in operation.get("responses", {}).values():
        response = _resolve_object(document, response)
        for media in response.get("content", {}).values():
            if isinstance(media, dict) and isinstance(media.get("schema"), dict):
                schemas.append(media["schema"])
    return schemas


def _contains_property(document: dict[str, Any], schema: dict[str, Any], name: str) -> bool:
    schema = _resolve_object(document, schema)
    properties = schema.get("properties", {})
    if name in properties:
        return True
    if any(_contains_property(document, child, name) for child in properties.values()):
        return True
    if isinstance(schema.get("items"), dict) and _contains_property(document, schema["items"], name):
        return True
    return any(
        _contains_property(document, child, name)
        for child in schema.get("allOf", [])
        if isinstance(child, dict)
    )


def _examples(media: dict[str, Any]) -> list[tuple[str, Any]]:
    found: list[tuple[str, Any]] = []
    if "example" in media:
        found.append(("example", media["example"]))
    for name, example in media.get("examples", {}).items():
        if isinstance(example, dict) and "value" in example:
            found.append((name, example["value"]))
    return found


def _validate_examples(
    document: dict[str, Any],
    operation: dict[str, Any],
    location: str,
    errors: list[str],
) -> bool:
    has_request_example = False

    def check(value: Any, schema: dict[str, Any], context: str) -> None:
        validator = Draft4Validator(
            _inline_references(document, schema),
            format_checker=FormatChecker(),
        )
        for problem in validator.iter_errors(value):
            errors.append(f"{context}: example {problem.message}")

    for parameter in operation.get("parameters", []):
        parameter = _resolve_object(document, parameter)
        schema = parameter.get("schema")
        if not isinstance(schema, dict):
            continue
        parameter_examples = _examples(parameter)
        if parameter.get("in") == "header" and parameter.get("name") == "X-Correlation-Id":
            has_request_example = bool(parameter_examples) or has_request_example
        for name, value in parameter_examples:
            has_request_example = True
            check(value, schema, f"{location} parameter {parameter.get('name')} ({name})")

    request_body = operation.get("requestBody")
    if request_body:
        request_body = _resolve_object(document, request_body)
        for media_type, media in request_body.get("content", {}).items():
            schema = media.get("schema")
            for name, value in _examples(media):
                has_request_example = True
                if isinstance(schema, dict):
                    check(value, schema, f"{location} request {media_type} ({name})")

    for status, response in operation.get("responses", {}).items():
        response = _resolve_object(document, response)
        for media_type, media in response.get("content", {}).items():
            schema = media.get("schema")
            for name, value in _examples(media):
                if isinstance(schema, dict):
                    check(value, schema, f"{location} response {status} {media_type} ({name})")

    if not has_request_example:
        errors.append(f"{location}: missing a request example")
    return has_request_example


def _validate_contract(
    root: Path,
    relative_path: str,
    expected: list[dict[str, Any]],
    errors: list[str],
) -> None:
    path = root / relative_path
    if not path.is_file():
        errors.append(f"Required contract file does not exist: {relative_path}")
        return
    try:
        document = _load_yaml(path)
    except (OSError, yaml.YAMLError, ValueError) as error:
        errors.append(f"{relative_path}: unable to parse YAML: {error}")
        return

    operations = _operation_map(document)
    expected_keys = {(item["method"], item["path"]) for item in expected}
    actual_keys = set(operations)
    if actual_keys != expected_keys:
        missing = sorted(expected_keys - actual_keys)
        extra = sorted(actual_keys - expected_keys)
        if missing:
            errors.append(f"{relative_path}: missing operations {missing}")
        if extra:
            errors.append(f"{relative_path}: unexpected operations {extra}")

    if relative_path == STORES_FILE:
        for route in document.get("paths", {}):
            if not route.startswith("/api/v1/owner/stores"):
                errors.append(f"{relative_path}: path outside owner store prefix: {route}")

    schemas = document.get("components", {}).get("schemas", {})
    shared_error = schemas.get("Error")
    if not isinstance(shared_error, dict):
        errors.append(f"{relative_path}: missing components.schemas.Error")
    else:
        expected_error = _schema_snapshot(document, ERROR)
        actual_error = _schema_snapshot(document, shared_error)
        if actual_error != expected_error:
            errors.append(f"{relative_path}: Error schema does not match DEC-37")

    for item in expected:
        key = (item["method"], item["path"])
        operation = operations.get(key)
        if operation is None:
            continue
        location = f"{relative_path} {key[0].upper()} {key[1]}"
        is_public = key in PUBLIC_OPERATIONS
        security = operation.get("security", document.get("security", []))
        if is_public:
            if security != []:
                errors.append(f"{location}: public operation must set security: []")
        else:
            if not any("bearerAuth" in requirement for requirement in security):
                errors.append(f"{location}: bearerAuth is required")

        responses = operation.get("responses", {})
        expected_statuses = {str(item["success_status"])} | {str(code) for code in item["errors"]}
        actual_statuses = set(responses)
        if actual_statuses != expected_statuses:
            errors.append(
                f"{location}: response statuses {sorted(actual_statuses)} do not match "
                f"DEC-37/contract requirements {sorted(expected_statuses)}"
            )

        if not is_public and not {"401", "403"}.issubset(responses):
            errors.append(f"{location}: protected operations must declare 401 and 403")

        request_schema = item["request_schema"]
        actual_body = operation.get("requestBody")
        if request_schema is None:
            if actual_body is not None:
                errors.append(f"{location}: DEC-37 defines no request body")
        elif not isinstance(actual_body, dict):
            errors.append(f"{location}: request body is missing")
        else:
            actual_body = _resolve_object(document, actual_body)
            media = actual_body.get("content", {}).get("application/json", {})
            actual_schema = media.get("schema")
            if not isinstance(actual_schema, dict):
                errors.append(f"{location}: application/json request schema is missing")
            elif _schema_snapshot(document, actual_schema) != _schema_snapshot(
                document, request_schema
            ):
                errors.append(f"{location}: request schema fields/types/required flags differ from DEC-37")

        expected_query = set(item["request_parameters"])
        actual_query_parameters: dict[str, dict[str, Any]] = {}
        correlation_parameter = False
        for parameter in operation.get("parameters", []):
            parameter = _resolve_object(document, parameter)
            name = parameter.get("name")
            if parameter.get("in") == "query":
                actual_query_parameters[name] = parameter
            if parameter.get("in") == "header" and name == "X-Correlation-Id":
                correlation_parameter = True
            if parameter.get("in") in {"path", "query"}:
                if not CAMEL_CASE.fullmatch(name or ""):
                    errors.append(f"{location}: non-camelCase parameter name {name!r}")
                if parameter.get("in") == "path" and parameter.get("required") is not True:
                    errors.append(f"{location}: path parameter {name} must be required")
        if set(actual_query_parameters) != expected_query:
            errors.append(
                f"{location}: query parameters {sorted(actual_query_parameters)} do not match "
                f"DEC-37 {sorted(expected_query)}"
            )
        for name, expected_schema in item["request_parameters"].items():
            parameter = actual_query_parameters.get(name)
            actual_schema = parameter.get("schema") if parameter else None
            if not isinstance(actual_schema, dict) or _schema_snapshot(
                document, actual_schema
            ) != _schema_snapshot(document, expected_schema):
                errors.append(f"{location}: query parameter {name} does not match DEC-37")
        expected_path_parameters = set(re.findall(r"{([^}]+)}", key[1]))
        actual_path_parameters = set()
        for parameter in operation.get("parameters", []):
            parameter = _resolve_object(document, parameter)
            if parameter.get("in") == "path":
                actual_path_parameters.add(parameter.get("name"))
        if actual_path_parameters != expected_path_parameters:
            errors.append(
                f"{location}: path parameters {sorted(actual_path_parameters)} do not match "
                f"the route {sorted(expected_path_parameters)}"
            )
        for parameter in operation.get("parameters", []):
            parameter = _resolve_object(document, parameter)
            if parameter.get("in") != "path":
                continue
            actual_schema = parameter.get("schema")
            if not isinstance(actual_schema, dict) or _schema_snapshot(
                document, actual_schema
            ) != _schema_snapshot(document, IDENTIFIER):
                errors.append(f"{location}: path parameter {parameter.get('name')} must be a string ID")
        if not correlation_parameter:
            errors.append(f"{location}: X-Correlation-Id header parameter is missing")

        success = responses.get(str(item["success_status"]))
        if isinstance(success, dict):
            success = _resolve_object(document, success)
            success_schema = (
                success.get("content", {})
                .get("application/json", {})
                .get("schema")
            )
            if not isinstance(success_schema, dict) or _schema_snapshot(
                document, success_schema
            ) != _schema_snapshot(document, item["success_schema"]):
                errors.append(f"{location}: success schema fields/types differ from DEC-37")

        actual_error_codes: dict[int, set[str]] = {}
        for status, response in responses.items():
            status_number = int(status) if status.isdigit() else 0
            if not 400 <= status_number <= 599:
                continue
            response = _resolve_object(document, response)
            schema = (
                response.get("content", {})
                .get("application/json", {})
                .get("schema")
            )
            if not isinstance(schema, dict) or schema.get("$ref") != "#/components/schemas/Error":
                errors.append(f"{location}: error response {status} must reference shared Error")
            codes = {
                example.get("value", {}).get("code")
                for example in response.get("content", {})
                .get("application/json", {})
                .get("examples", {})
                .values()
                if isinstance(example, dict) and isinstance(example.get("value"), dict)
            }
            actual_error_codes[status_number] = {code for code in codes if isinstance(code, str)}
        if actual_error_codes != item["errors"]:
            errors.append(
                f"{location}: error codes {actual_error_codes} do not match DEC-37 "
                f"{item['errors']}"
            )

        pending = key in PENDING_OPERATIONS
        if pending:
            if operation.get("x-status") != "pending-instructor-approval":
                errors.append(f"{location}: pending operation has incorrect x-status")
            if "pending instructor approval" not in operation.get("description", "").lower():
                errors.append(f"{location}: pending approval must be stated in the description")
        elif "x-status" in operation:
            errors.append(f"{location}: x-status is only allowed for pending operations")

        for schema in _all_response_schemas(document, operation):
            if _contains_property(document, schema, "token"):
                errors.append(f"{location}: response schema must not expose a token property")

        _validate_examples(document, operation, location, errors)


def validate_contracts(root: Path = ROOT) -> list[str]:
    errors: list[str] = []
    documents: dict[str, dict[str, Any]] = {}
    for relative_path, expected in EXPECTED_OPERATIONS.items():
        path = root / relative_path
        if path.is_file():
            try:
                documents[relative_path] = _load_yaml(path)
            except (OSError, yaml.YAMLError, ValueError):
                pass
        _validate_contract(root, relative_path, expected, errors)

    for relative_path, document in documents.items():
        if "/api/v1/auth/login" in (root / relative_path).read_text(encoding="utf-8"):
            errors.append(f"{relative_path}: forbidden login route is present")

    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT, help="repository root")
    args = parser.parse_args()
    errors = validate_contracts(args.root.resolve())
    if errors:
        for error in errors:
            print(f"ERROR: {error}")
        print(f"Contract validation failed with {len(errors)} error(s).")
        return 1

    for relative_path, operations in EXPECTED_OPERATIONS.items():
        print(f"PASS: {relative_path}: {len(operations)} operations")
    print("PASS: route inventory, schemas, security, error codes, statuses, and examples")
    return 0


if __name__ == "__main__":
    sys.exit(main())
