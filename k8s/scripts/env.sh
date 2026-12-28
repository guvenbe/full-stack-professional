# Shared settings for the k8s/scripts (sourced, not executed).
# Everything can be overridden from the environment:
#   CLUSTER_NAME=fsp KUBECONFIG=/tmp/fsp.kubeconfig k8s/scripts/up.sh

CLUSTER_NAME="${CLUSTER_NAME:-fsp}"
NAMESPACE="${NAMESPACE:-amigoscode}"
# local = base + angular + autoscaling, full = + assistant + realtime (needs ~1.5-2 GB more)
COMPONENTS="${COMPONENTS:-local}"
IMAGE_TAG="${IMAGE_TAG:-local}"
GATEWAY_URL="${GATEWAY_URL:-http://localhost:8800}"

# Pinned versions of the cluster add-ons
ENVOY_GATEWAY_VERSION="${ENVOY_GATEWAY_VERSION:-v1.10.1}"
METRICS_SERVER_VERSION="${METRICS_SERVER_VERSION:-v0.9.2}"

K8S_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO_ROOT="$(cd "$K8S_DIR/.." && pwd)"

if [[ "$COMPONENTS" == "full" ]]; then
  OVERLAY="$K8S_DIR/overlays/local-full"
else
  OVERLAY="$K8S_DIR/overlays/local"
fi

# If KUBECONFIG is set we pass it on explicitly, so kind writes the cluster's credentials
# THERE and never touches ~/.kube/config (handy when you already have other clusters).
KIND_KUBECONFIG_ARGS=()
if [[ -n "${KUBECONFIG:-}" ]]; then
  export KUBECONFIG
  KIND_KUBECONFIG_ARGS=(--kubeconfig "$KUBECONFIG")
fi

# Always talk to OUR cluster, whatever the current context of the kubeconfig is.
k() { kubectl --context "kind-$CLUSTER_NAME" "$@"; }

log() { printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }
