import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request


KEYCLOAK = os.environ.get("KEYCLOAK_INTERNAL_URL", "http://keycloak:8080")
REALM = "vengaveci"


def request(path, method="GET", token=None, payload=None, form=None):
    headers = {}
    body = None
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if payload is not None:
        headers["Content-Type"] = "application/json"
        body = json.dumps(payload).encode()
    if form is not None:
        headers["Content-Type"] = "application/x-www-form-urlencoded"
        body = urllib.parse.urlencode(form).encode()
    req = urllib.request.Request(f"{KEYCLOAK}{path}", data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=10) as response:
            content = response.read()
            return response.status, response.headers, json.loads(content) if content else None
    except urllib.error.HTTPError as error:
        content = error.read()
        return error.code, error.headers, json.loads(content) if content else None


def wait_for_keycloak():
    deadline = time.time() + 300
    while time.time() < deadline:
        try:
            status, _, _ = request("/realms/vengaveci/.well-known/openid-configuration")
            if status == 200:
                return
        except Exception:
            pass
        time.sleep(5)
    raise RuntimeError("Keycloak realm did not become ready.")


def admin_token():
    status, _, payload = request(
        "/realms/master/protocol/openid-connect/token",
        method="POST",
        form={
            "client_id": "admin-cli",
            "grant_type": "password",
            "username": os.environ["QA_KEYCLOAK_ADMIN_USERNAME"],
            "password": os.environ["QA_KEYCLOAK_ADMIN_PASSWORD"],
        },
    )
    if status != 200 or not payload or not payload.get("access_token"):
        raise RuntimeError("Keycloak admin authentication failed.")
    return payload["access_token"]


def get_client(token, client_id):
    status, _, clients = request(
        f"/admin/realms/{REALM}/clients?clientId={urllib.parse.quote(client_id)}", token=token
    )
    if status != 200:
        raise RuntimeError(f"Cannot find Keycloak client {client_id}.")
    matches = [client for client in clients if client.get("clientId") == client_id]
    if len(matches) != 1:
        raise RuntimeError(f"Expected one Keycloak client {client_id}.")
    return matches[0]


def update_client(token, client, changes):
    client.update(changes)
    status, _, _ = request(
        f"/admin/realms/{REALM}/clients/{client['id']}", method="PUT", token=token, payload=client
    )
    if status not in (200, 204):
        raise RuntimeError(f"Could not configure Keycloak client {client['clientId']} (HTTP {status}).")


def ensure_test_user(token):
    username = os.environ["QA_TEST_USERNAME"]
    email = os.environ["QA_TEST_EMAIL"]
    status, _, users = request(
        f"/admin/realms/{REALM}/users?username={urllib.parse.quote(username)}&exact=true", token=token
    )
    if status != 200:
        raise RuntimeError("Could not query QA test users.")
    matches = [user for user in users if user.get("username") == username]
    if not matches:
        status, headers, _ = request(
            f"/admin/realms/{REALM}/users",
            method="POST",
            token=token,
            payload={
                "username": username,
                "email": email,
                "emailVerified": True,
                "enabled": True,
                "firstName": "QA",
                "lastName": "Test User",
                "credentials": [{"type": "password", "value": os.environ["QA_TEST_USER_PASSWORD"], "temporary": False}],
            },
        )
        if status != 201:
            raise RuntimeError(f"Could not create the QA test user (HTTP {status}).")
        user_id = headers.get("Location", "").rstrip("/").split("/")[-1]
    else:
        user_id = matches[0]["id"]

    role_status, _, role = request(f"/admin/realms/{REALM}/roles/CUSTOMER", token=token)
    if role_status != 200:
        raise RuntimeError("Could not find the CUSTOMER realm role.")
    status, _, _ = request(
        f"/admin/realms/{REALM}/users/{user_id}/role-mappings/realm",
        method="POST",
        token=token,
        payload=[role],
    )
    if status not in (200, 204):
        raise RuntimeError("Could not assign the CUSTOMER role to the QA test user.")
    return username


def main():
    wait_for_keycloak()
    token = admin_token()
    status, _, realm = request(f"/admin/realms/{REALM}", token=token)
    if status != 200:
        raise RuntimeError("Could not read the VengaVeci realm configuration.")
    realm["registrationAllowed"] = False
    status, _, _ = request(f"/admin/realms/{REALM}", method="PUT", token=token, payload=realm)
    if status not in (200, 204):
        raise RuntimeError("Could not disable public realm registration.")

    hostname = os.environ["QA_HOSTNAME"]
    web = get_client(token, "web")
    update_client(
        token,
        web,
        {
            "publicClient": False,
            "clientAuthenticatorType": "client-secret",
            "secret": os.environ["QA_WEB_CLIENT_SECRET"],
            "standardFlowEnabled": True,
            "implicitFlowEnabled": False,
            "directAccessGrantsEnabled": False,
            "redirectUris": [f"https://{hostname}/auth/callback"],
            "webOrigins": [f"https://{hostname}"],
        },
    )

    identity = get_client(token, "identity-tenant")
    update_client(token, identity, {"secret": os.environ["QA_IDENTITY_CLIENT_SECRET"]})
    username = ensure_test_user(token)
    print(f"QA Keycloak bootstrap completed for user {username}.")


if __name__ == "__main__":
    main()
