#!/usr/bin/env bash
# Smoke tests for a deployed web BFF: health of the edge and the services, the
# Keycloak issuer, and one complete sign-in and sign-out with the QA test user.
# Writes one {check, result} entry per check to the results file and stops at
# the first failure. It never prints a response body, a cookie, or the password.
#
# Usage: qa-smoke.sh <base url> <results.json>
#   SMOKE_USERNAME, SMOKE_PASSWORD  test user
#   SMOKE_SERVICES                  BFF prefixes to check (default: identity stores catalog)
#   SMOKE_ISSUER                    Keycloak realm URL (default: the realm behind the base URL)
#   SMOKE_CONNECT_TO                curl --connect-to value, while DNS does not point to QA
#   SMOKE_ATTEMPTS, SMOKE_DELAY     retries of each health check (default: 18 every 10 seconds)
set -euo pipefail

base_url="${1:?base URL is required}"
results="${2:?results file is required}"
: "${SMOKE_USERNAME:?}" "${SMOKE_PASSWORD:?}"
services="${SMOKE_SERVICES:-identity stores catalog}"
attempts="${SMOKE_ATTEMPTS:-18}"
delay="${SMOKE_DELAY:-10}"
issuer="${SMOKE_ISSUER:-$base_url/realms/vengaveci}"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
echo '[]' > "$results"

request() {
  curl --silent --show-error --fail --max-time 20 --cookie "$work/cookies" --cookie-jar "$work/cookies" \
    ${SMOKE_CONNECT_TO:+--connect-to "$SMOKE_CONNECT_TO"} "$@"
}

report() {
  jq --arg check "$1" --arg result "$2" '. + [{check: $check, result: $result}]' "$results" > "$work/results"
  cp "$work/results" "$results"
  echo "$2: $1"
}

check() {
  local name="$1"
  shift
  if "$@"; then
    report "$name" passed
  else
    report "$name" failed
    exit 1
  fi
}

# Right after a rollout the load balancer can answer 502 until the new pods are in rotation.
healthy() {
  local try
  for (( try = 1; try <= attempts; try++ )); do
    if [[ "$(request "$base_url$1" 2> /dev/null | jq -r '.status' 2> /dev/null)" == 'UP' ]]; then
      return 0
    fi
    if (( try < attempts )); then
      echo "$1 is not ready (attempt $try of $attempts); retrying in $delay seconds."
      sleep "$delay"
    fi
  done
  return 1
}

web_page() {
  request --output "$work/index.html" "$base_url/" && grep -qi '<html' "$work/index.html"
}

issuer_matches() {
  [[ "$(request "$issuer/.well-known/openid-configuration" | jq -r .issuer)" == "$issuer" ]]
}

login_page() {
  request --location --output "$work/login.html" "$base_url/auth/login" || return 1
  grep -o 'action="[^"]*"' "$work/login.html" | head -n 1 | sed 's/^action="//; s/"$//; s/&amp;/\&/g' > "$work/action"
  [[ "$(cat "$work/action")" == */login-actions/authenticate?* ]]
}

session_is() {
  [[ "$(request "$base_url/auth/session" | jq -r '[.authenticated, .user.username // ""] | map(tostring) | join(" ")')" == "$1" ]]
}

sign_in() {
  # The password goes through stdin, so it is not in the process list.
  printf '%s' "$SMOKE_PASSWORD" | request --location --output /dev/null \
    --data-urlencode "username=$SMOKE_USERNAME" --data-urlencode 'password@-' "$(cat "$work/action")" || return 1
  session_is "true $SMOKE_USERNAME"
}

sign_out() {
  request --output /dev/null --request POST --header "Origin: $base_url" "$base_url/auth/logout" || return 1
  session_is 'false '
}

check 'Web health' healthy /healthz
check 'Web page' web_page
for service in $services; do
  check "Health of $service" healthy "/api/$service/actuator/health/readiness"
done
check 'Keycloak issuer' issuer_matches
check 'Login page' login_page
check 'Sign in and read the session' sign_in
check 'Sign out' sign_out
