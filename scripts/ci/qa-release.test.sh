#!/usr/bin/env bash
# Tests qa-release.sh with fake aws and kubectl commands. Needs only bash and jq.
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/qa-release.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/bin" "$work/s3"
export WORK="$work" PATH="$work/bin:$PATH" QA_RELEASES_URI='s3://state/vengaveci/qa'

cat > "$work/bin/aws" <<'FAKE'
#!/usr/bin/env bash
set -euo pipefail
echo "aws $*" >> "$WORK/calls"
case "$1 $2" in
  's3 cp')
    if [[ "$3" == '-' ]]; then
      cat > "$WORK/s3/$(basename "$4")"
    elif [[ -f "$WORK/s3-error" ]]; then
      cat "$WORK/s3-error" >&2; exit 1
    elif [[ -f "$WORK/s3/$(basename "$3")" ]]; then
      cat "$WORK/s3/$(basename "$3")"
    else
      echo 'fatal error: An error occurred (404) when calling the HeadObject operation: Key does not exist' >&2; exit 1
    fi ;;
  'ecr describe-images') ! grep -qsF -- "$6" "$WORK/expired-images" ;;
esac
FAKE
cat > "$work/bin/kubectl" <<'FAKE'
#!/usr/bin/env bash
set -euo pipefail
echo "kubectl $*" >> "$WORK/calls"
case "$1 $2" in
  'get deployments') cat "$WORK/cluster.json" ;;
  'set image')
    name="${4%%=*}" image="${4#*=}"
    jq --arg name "$name" --arg image "$image" \
      '(.items[] | select(.metadata.name == $name) | .spec.template.spec.containers[0].image) = $image' \
      "$WORK/cluster.json" > "$WORK/cluster.tmp"
    mv "$WORK/cluster.tmp" "$WORK/cluster.json" ;;
esac
FAKE
chmod +x "$work/bin/aws" "$work/bin/kubectl"

registry='123456789012.dkr.ecr.us-east-1.amazonaws.com'
cluster() { # <version of web> <version of store>
  jq -n --arg web "$registry/web@sha256:$1" --arg store "$registry/store:$2" '
    [["web-bff", $web], ["store-config", $store], ["keycloak", "quay.io/keycloak/keycloak:24.0.5"]]
    | {items: map({metadata: {name: .[0]}, spec: {template: {spec: {containers: [{name: .[0], image: .[1]}]}}}})}' \
    > "$work/cluster.json"
}
release() { # <commit>
  bash "$script" images > "$work/images.json"
  jq -n --arg commit "$1" --slurpfile images "$work/images.json" '{commit: $commit, images: $images[0]}' > "$work/release.json"
}
recorded() { jq -r .commit "$work/s3/$1-release.json" 2> /dev/null || echo none; }
rollback_target() { bash "$script" images > "$work/images.json"; bash "$script" target "$work/images.json" 2> "$work/stderr"; }
reset() { rm -rf "$work"/s3/* "$work"/expired-images "$work"/s3-error "$work"/calls; }

expect() { # <name> <expected> <actual>
  if [[ "$2" == "$3" ]]; then echo "ok   $1"; else echo "FAIL $1: expected '$2', got '$3'"; exit 1; fi
}
expect_failure() { # <name> <command...>
  local name="$1"
  shift
  if "$@" > /dev/null 2>&1; then echo "FAIL $name: the command succeeded"; exit 1; else echo "ok   $name"; fi
}

cluster a 1
expect 'images lists only the services built here' 'store-config web-bff' "$(bash "$script" images | jq -r 'keys | join(" ")')"
expect_failure 'no rollback without a recorded release' rollback_target

release commit-a
bash "$script" record "$work/release.json"
expect 'the first release becomes the current one' commit-a "$(recorded current)"
expect_failure 'no rollback with a single release' rollback_target

cluster b 1
expect 'a failed deployment returns to the current release' commit-a "$(rollback_target | jq -r .commit)"
release commit-b
bash "$script" record "$work/release.json"
expect 'a new release keeps the old one' 'commit-b commit-a' "$(recorded current) $(recorded previous)"
expect 'a good deployment returns to the previous release' commit-a "$(rollback_target | jq -r .commit)"

release commit-c
bash "$script" record "$work/release.json"
expect 'a release with the same images does not lose the previous one' 'commit-c commit-a' "$(recorded current) $(recorded previous)"

rollback_target > "$work/target.json"
bash "$script" apply "$work/target.json" > /dev/null
expect 'apply redeploys the previous images' "$registry/web@sha256:a" "$(bash "$script" images | jq -r '."web-bff"')"
expect 'apply leaves the services that did not change' "$registry/store:1" "$(bash "$script" images | jq -r '."store-config"')"
expect 'apply waits for each rollout' 2 "$(grep -c 'kubectl rollout status' "$work/calls")"
bash "$script" record "$work/target.json"
expect 'a rollback swaps both releases' 'commit-a commit-c' "$(recorded current) $(recorded previous)"

echo 'imageTag=1' > "$work/expired-images"
rm "$work/calls"
expect_failure 'apply stops when an image is gone' bash "$script" apply "$work/target.json"
expect 'apply changes nothing when an image is gone' 0 "$(grep -c 'kubectl set image' "$work/calls" || true)"

echo 'An error occurred (ExpiredToken)' > "$work/s3-error"
expect_failure 'an S3 error is not read as a missing release' bash "$script" record "$work/release.json"
expect 'an S3 error leaves the releases alone' 'commit-a commit-c' "$(recorded current) $(recorded previous)"

reset
cluster a 1
release commit-a
jq '.images["pos-sales"] = "r/pos-sales:1" | del(.images["store-config"])' "$work/release.json" > "$work/target.json"
bash "$script" apply "$work/target.json" > /dev/null 2> "$work/stderr"
expect 'apply warns about services on one side only' 2 "$(grep -c '::warning::' "$work/stderr")"

echo 'All qa-release tests passed.'
