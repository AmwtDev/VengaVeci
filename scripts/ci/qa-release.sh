#!/usr/bin/env bash
# Keeps the running QA release and the one before it, so that Rollback QA can
# redeploy the previous images. The two files live next to the Terraform state:
#   $QA_RELEASES_URI/current-release.json    last release that passed its smoke tests
#   $QA_RELEASES_URI/previous-release.json   the release that ran before it
#
# A release is {kind, commit, run_url, actor, recorded_at, images, environment}.
#
# Usage:
#   qa-release.sh images                     images of the deployed services, as JSON
#   qa-release.sh record <release.json>      make it the current release and keep the old one
#   qa-release.sh current                    print the current release, or nothing
#   qa-release.sh target <images.json>       print the release a rollback has to return to
#   qa-release.sh apply <release.json>       redeploy the images of a release
set -euo pipefail

namespace="${QA_NAMESPACE:-vengaveci-qa}"
rollout_timeout="${QA_ROLLOUT_TIMEOUT:-15m}"
services="service-registry identity-tenant store-config visual-catalog web-bff inventory-kardex pos-sales"

# A missing file is a normal answer; any other S3 error must stop the caller.
read_release() {
  local error_file content
  error_file="$(mktemp)"
  if content="$(aws s3 cp "$QA_RELEASES_URI/$1-release.json" - 2> "$error_file")"; then
    rm -f "$error_file"
    printf '%s' "$content"
    return
  fi
  if grep -Eq '404|NoSuchKey|Not Found' "$error_file"; then
    rm -f "$error_file"
    return
  fi
  cat "$error_file" >&2
  rm -f "$error_file"
  return 1
}

write_release() {
  aws s3 cp - "$QA_RELEASES_URI/$1-release.json" --content-type application/json > /dev/null
}

deployed_images() {
  kubectl get deployments -n "$namespace" -o json | jq -S --arg services "$services" '
    ($services | split(" ")) as $names
    | [.items[] | .metadata.name as $name | select($names | index($name))
       | {key: $name, value: (.spec.template.spec.containers[] | select(.name == $name) | .image)}]
    | from_entries'
}

same_images() {
  [[ "$(jq -cS . <<< "$1")" == "$(jq -cS . <<< "$2")" ]]
}

check_release() {
  jq -e '(.commit | type == "string" and length > 0) and (.images | type == "object" and length > 0)' \
    <<< "$1" > /dev/null || { echo 'The release has no commit or no images.' >&2; return 1; }
}

record() {
  local release current
  release="$(cat "$1")"
  check_release "$release"
  current="$(read_release current)"
  if [[ -n "$current" ]] && ! same_images "$(jq .images <<< "$current")" "$(jq .images <<< "$release")"; then
    write_release previous <<< "$current"
  fi
  write_release current <<< "$release"
}

target() {
  local running current previous
  running="$(cat "$1")"
  current="$(read_release current)"
  if [[ -z "$current" ]]; then
    echo 'No QA release is recorded yet, so there is nothing to roll back to.' >&2
    return 1
  fi
  # A deployment that failed after its rollout is running but was never recorded.
  if ! same_images "$(jq .images <<< "$current")" "$running"; then
    echo 'QA runs images that never passed their checks; returning to the last good release.' >&2
    printf '%s\n' "$current"
    return
  fi
  previous="$(read_release previous)"
  if [[ -z "$previous" ]]; then
    echo 'QA has only one recorded release, so there is no previous one to return to.' >&2
    return 1
  fi
  echo 'Returning to the release before the current one.' >&2
  printf '%s\n' "$previous"
}

apply() {
  local release running name image repository reference changed=()
  release="$(cat "$1")"
  check_release "$release"
  running="$(deployed_images)"
  while IFS=$'\t' read -r name image; do
    if [[ -z "$(jq -r --arg name "$name" '.[$name] // empty' <<< "$running")" ]]; then
      echo "::warning::$name is in the release but is not deployed in QA; skipping it." >&2
      continue
    fi
    # Check every image first: web-bff stops its old pod before it starts the new one.
    repository="${image#*/}"
    if [[ "$repository" == *@* ]]; then
      reference="imageDigest=${repository#*@}"
      repository="${repository%@*}"
    else
      reference="imageTag=${repository##*:}"
      repository="${repository%:*}"
    fi
    aws ecr describe-images --repository-name "$repository" --image-ids "$reference" > /dev/null \
      || { echo "The image of $name is no longer in ECR; nothing was changed." >&2; return 1; }
    changed+=("$name=$image")
  done < <(jq -r '.images | to_entries[] | [.key, .value] | @tsv' <<< "$release")

  for name in $(jq -r --argjson release "$release" 'keys[] | select($release.images[.] == null)' <<< "$running"); do
    echo "::warning::$name is deployed but is not in the release; it keeps its image." >&2
  done
  if (( ${#changed[@]} == 0 )); then
    echo 'None of the services in the release is deployed.' >&2
    return 1
  fi
  for image in "${changed[@]}"; do
    kubectl set image "deployment/${image%%=*}" "$image" -n "$namespace"
  done
  for image in "${changed[@]}"; do
    kubectl rollout status "deployment/${image%%=*}" -n "$namespace" --timeout="$rollout_timeout"
  done
}

case "${1:-}" in
  images) deployed_images ;;
  current) read_release current ;;
  record) record "${2:?release file is required}" ;;
  target) target "${2:?running images file is required}" ;;
  apply) apply "${2:?release file is required}" ;;
  *) echo 'Usage: qa-release.sh images|current|record|target|apply [file]' >&2; exit 2 ;;
esac
