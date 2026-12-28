#!/usr/bin/env bash
# One command from nothing to the whole app on a local kind cluster:
#   1. create the kind cluster (1 control-plane + 2 workers)
#   2. install Envoy Gateway (Gateway API) and metrics-server, pinned versions
#   3. build the images (Jib for Spring, docker build for the frontends/Rust)
#   4. `kind load` them into the nodes (no registry needed)
#   5. kubectl apply -k the overlay and wait until everything is Ready
#
#   k8s/scripts/up.sh                                   # cluster "fsp", your default kubeconfig
#   CLUSTER_NAME=fsp KUBECONFIG=$PWD/fsp.kubeconfig k8s/scripts/up.sh
#   COMPONENTS=full k8s/scripts/up.sh                   # + assistant + Rust pipeline
#   SKIP_BUILD=1 k8s/scripts/up.sh                      # reuse images already built
# Needs: docker, kind, kubectl, JDK 25 + Maven (Jib), curl.
set -euo pipefail
source "$(dirname "$0")/env.sh"

for tool in docker kind kubectl curl; do
  command -v "$tool" >/dev/null || { echo "missing: $tool" >&2; exit 1; }
done

# ---------------------------------------------------------------- 1. cluster
if kind get clusters 2>/dev/null | grep -qx "$CLUSTER_NAME"; then
  log "kind cluster '$CLUSTER_NAME' already exists"
  kind export kubeconfig --name "$CLUSTER_NAME" ${KIND_KUBECONFIG_ARGS[@]+"${KIND_KUBECONFIG_ARGS[@]}"} >/dev/null
else
  log "creating kind cluster '$CLUSTER_NAME'"
  kind create cluster --name "$CLUSTER_NAME" --config "$K8S_DIR/kind-config.yaml" \
    ${KIND_KUBECONFIG_ARGS[@]+"${KIND_KUBECONFIG_ARGS[@]}"} --wait 120s
fi
k get nodes -o wide

# ---------------------------------------------------------------- 2. add-ons
log "Envoy Gateway $ENVOY_GATEWAY_VERSION (Gateway API CRDs + controller)"
# server-side apply: the CRDs are too big for the client-side "last-applied" annotation
k apply --server-side --force-conflicts \
  -f "https://github.com/envoyproxy/gateway/releases/download/$ENVOY_GATEWAY_VERSION/install.yaml" >/dev/null
k -n envoy-gateway-system rollout status deployment/envoy-gateway --timeout=180s
k apply -f "$K8S_DIR/platform/envoy-gateway-kind.yaml"

log "metrics-server $METRICS_SERVER_VERSION"
k apply -f "https://github.com/kubernetes-sigs/metrics-server/releases/download/$METRICS_SERVER_VERSION/components.yaml" >/dev/null
# kind's kubelets serve self-signed certificates: tell metrics-server to accept them
if ! k -n kube-system get deployment metrics-server -o jsonpath='{.spec.template.spec.containers[0].args}' | grep -q kubelet-insecure-tls; then
  k -n kube-system patch deployment metrics-server --type=json \
    -p '[{"op":"add","path":"/spec/template/spec/containers/0/args/-","value":"--kubelet-insecure-tls"}]'
fi

# ---------------------------------------------------------------- 3. images
images=(amigoscode-api notification-service amigoscode-react amigoscode-angular)
[[ "$COMPONENTS" == "full" ]] && images+=(assistant-service assistant-corpus event-gateway event-analytics)

if [[ -z "${SKIP_BUILD:-}" ]]; then
  "$K8S_DIR/scripts/build-images.sh" "${images[@]}"
fi

# ---------------------------------------------------------------- 4. load
log "kind load (copies each image into every node's containerd)"
for img in "${images[@]}"; do
  start=$SECONDS
  kind load docker-image "amigoscode/$img:$IMAGE_TAG" --name "$CLUSTER_NAME" >/dev/null
  echo "    amigoscode/$img:$IMAGE_TAG loaded in $((SECONDS - start))s"
done

# ---------------------------------------------------------------- 5. apply + wait
log "kubectl apply -k ${OVERLAY#"$REPO_ROOT"/}"
k apply -k "$OVERLAY"

log "waiting for the stateful services"
k -n "$NAMESPACE" rollout status statefulset/postgres --timeout=300s
k -n "$NAMESPACE" rollout status statefulset/kafka --timeout=300s
log "waiting for the deployments"
for d in $(k -n "$NAMESPACE" get deployments -o name); do
  k -n "$NAMESPACE" rollout status "$d" --timeout=600s
done
k -n "$NAMESPACE" wait gateway/amigoscode --for=condition=Programmed --timeout=180s
k -n kube-system rollout status deployment/metrics-server --timeout=180s

log "ready: $GATEWAY_URL  (Angular: $GATEWAY_URL/angular/)"
k -n "$NAMESPACE" get pods -o wide
echo
echo "Smoke test:  CLUSTER_NAME=$CLUSTER_NAME ${KUBECONFIG:+KUBECONFIG=$KUBECONFIG }k8s/scripts/smoke.sh"
