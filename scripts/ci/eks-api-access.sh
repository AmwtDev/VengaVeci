#!/usr/bin/env bash
# Opens the EKS API to this runner's IPv4 /32, or closes public access again.
# Usage: eks-api-access.sh open|close <cluster>
set -euo pipefail

action="${1:?open or close is required}"
cluster="${2:?cluster name is required}"

case "$action" in
  open)
    runner_ip="$(curl -4fsS https://checkip.amazonaws.com | tr -d '\r\n')"
    config="$(jq -cn --arg cidr "$runner_ip/32" '{endpointPublicAccess: true, endpointPrivateAccess: true, publicAccessCidrs: [$cidr]}')"
    ;;
  close) config='{"endpointPublicAccess":false,"endpointPrivateAccess":true}' ;;
  *) echo 'Usage: eks-api-access.sh open|close <cluster>' >&2; exit 2 ;;
esac

update_id="$(aws eks update-cluster-config --name "$cluster" --resources-vpc-config "$config" --query 'update.id' --output text)"
for (( try = 1; try <= 60; try++ )); do
  status="$(aws eks describe-update --name "$cluster" --update-id "$update_id" --query 'update.status' --output text)"
  case "$status" in
    Successful) exit 0 ;;
    Failed | Cancelled) echo "EKS API access update ended with $status." >&2; exit 1 ;;
  esac
  sleep 10
done
echo 'Timed out waiting for the EKS API access update.' >&2
exit 1
