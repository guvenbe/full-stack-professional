#!/usr/bin/env bash
# Delete the kind cluster (all its pods, volumes and loaded images go with it).
#   CLUSTER_NAME=fsp KUBECONFIG=$PWD/fsp.kubeconfig k8s/scripts/down.sh
# Your built images stay in the local Docker daemon; remove them with
#   docker image rm amigoscode/<name>:local
set -euo pipefail
source "$(dirname "$0")/env.sh"

if kind get clusters 2>/dev/null | grep -qx "$CLUSTER_NAME"; then
  log "deleting kind cluster '$CLUSTER_NAME'"
  kind delete cluster --name "$CLUSTER_NAME" ${KIND_KUBECONFIG_ARGS[@]+"${KIND_KUBECONFIG_ARGS[@]}"}
else
  echo "no kind cluster named '$CLUSTER_NAME'"
fi
