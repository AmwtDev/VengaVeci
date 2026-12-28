#!/usr/bin/env bash
# Decides what a Deploy QA run has to do, from the files changed since the
# last successful QA deploy. Prints KEY=value lines for $GITHUB_ENV on stdout
# and a short Markdown summary on stderr.
#
# Usage: qa-deploy-plan.sh <last deployed sha or empty> <head sha> <force full: true|false>
set -euo pipefail

base="${1:-}"
head="${2:?head commit is required}"
force_full="${3:-false}"

all_services="service-registry identity-tenant store-config web-bff visual-catalog inventory-kardex pos-sales"

# Files that each service image is built from (see each Dockerfile).
java_shared='^(pom\.xml|services/[^/]+/pom\.xml)$'
service_paths() {
  case "$1" in
    service-registry) echo "^services/service-registry/|$java_shared" ;;
    identity-tenant) echo "^services/identity-tenant/|$java_shared" ;;
    store-config) echo "^services/store-config/|$java_shared" ;;
    visual-catalog) echo "^services/visual-catalog/|$java_shared" ;;
    inventory-kardex) echo "^services/inventory-kardex/|^contracts/proto/|$java_shared" ;;
    pos-sales) echo "^services/pos-sales/|^contracts/proto/|$java_shared" ;;
    web-bff) echo '^apps/web/|^(package\.json|package-lock\.json|services/[^/]+/package\.json)$' ;;
    *) echo "Unknown service $1" >&2; return 1 ;;
  esac
}
workflow_paths='^\.github/workflows/deploy-qa\.yml$|^scripts/ci/qa-deploy-plan\.sh$'
terraform_paths='^infra/terraform/'
database_bootstrap_paths='^infra/kubernetes/qa/(bootstrap-database-users\.sh|bootstrap-app-role\.sql|bootstrap-keycloak-role\.sql|database-bootstrap-job\.yaml)$'
keycloak_bootstrap_paths='^infra/keycloak/|^infra/kubernetes/qa/(bootstrap-keycloak\.py|keycloak-bootstrap-job\.yaml)$'
manifest_paths='^infra/kubernetes/qa/'

full_reason=''
if [[ "$force_full" == 'true' ]]; then
  full_reason='a full deploy was requested'
elif [[ -z "$base" ]]; then
  full_reason='no earlier successful QA deploy is recorded'
elif ! git cat-file -e "${base}^{commit}" 2>/dev/null; then
  full_reason="the last deployed commit ${base:0:12} is not in this checkout"
fi

changed=''
if [[ -z "$full_reason" ]]; then
  changed="$(git diff --name-only "$base" "$head")"
  if grep -Eq "$workflow_paths" <<< "$changed"; then
    full_reason='the deploy workflow itself changed'
  fi
fi

matches() { [[ -n "$changed" ]] && grep -Eq "$1" <<< "$changed"; }

if [[ -n "$full_reason" ]]; then
  mode=full
  run_terraform=true
  run_database_bootstrap=true
  run_keycloak_bootstrap=true
  build_services="$all_services"
else
  mode=fast
  run_terraform=false
  run_database_bootstrap=false
  run_keycloak_bootstrap=false
  build_services=''
  matches "$terraform_paths" && run_terraform=true
  matches "$database_bootstrap_paths" && run_database_bootstrap=true
  matches "$keycloak_bootstrap_paths" && run_keycloak_bootstrap=true
  for service in $all_services; do
    if matches "$(service_paths "$service")"; then
      build_services="${build_services:+$build_services }$service"
    fi
  done
fi

deploy_workloads=false
if [[ "$mode" == full || -n "$build_services" || "$run_terraform" == true || "$run_database_bootstrap" == true \
  || "$run_keycloak_bootstrap" == true ]] || matches "$manifest_paths"; then
  deploy_workloads=true
fi

cat <<OUT
QA_DEPLOY_MODE=$mode
QA_RUN_TERRAFORM=$run_terraform
QA_RUN_DB_BOOTSTRAP=$run_database_bootstrap
QA_RUN_KEYCLOAK_BOOTSTRAP=$run_keycloak_bootstrap
QA_DEPLOY_WORKLOADS=$deploy_workloads
QA_BUILD_SERVICES=$build_services
OUT

{
  echo '### QA deploy plan'
  echo
  if [[ "$mode" == full ]]; then
    echo "Full deploy: $full_reason."
  else
    echo "Fast deploy of the changes since \`${base:0:12}\`."
  fi
  echo
  echo "| Step | Runs |"
  echo "| --- | --- |"
  echo "| Terraform apply | $run_terraform |"
  echo "| Images to build | ${build_services:-none} |"
  echo "| Database bootstrap job | $run_database_bootstrap |"
  echo "| Keycloak bootstrap job | $run_keycloak_bootstrap |"
  echo "| Update workloads on EKS | $deploy_workloads |"
} >&2
