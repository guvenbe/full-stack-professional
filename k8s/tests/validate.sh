#!/usr/bin/env bash
# Offline-ish manifest checks (no cluster needed):
#   1. render every kustomization (base, overlays)
#   2. policy test (probes, requests/limits, pinned images, no privileged, non-root)
#   3. schema validation with kubeconform (Kubernetes schemas + the CRD catalog for Gateway API)
#
#   k8s/tests/validate.sh
#   KUBECONFORM=/path/to/kubeconform k8s/tests/validate.sh
# Needs kubectl (for kustomize), python3 + PyYAML, kubeconform (downloads JSON schemas).
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
k8s="$(cd "$here/.." && pwd)"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT

KUBECONFORM="${KUBECONFORM:-kubeconform}"
K8S_VERSION="${K8S_VERSION:-1.37.0}"

echo "==> render"
for k in base overlays/local overlays/local-full; do
  name="${k//\//-}"
  kubectl kustomize "$k8s/$k" > "$out/$name.yaml"
  echo "    $k -> $(grep -c '^kind:' "$out/$name.yaml") objects"
done

echo "==> policy"
python3 "$here/policy_check.py" "$out"/*.yaml

echo "==> kubeconform (Kubernetes $K8S_VERSION, strict)"
"$KUBECONFORM" -strict -summary -kubernetes-version "$K8S_VERSION" \
  -schema-location default \
  -schema-location 'https://raw.githubusercontent.com/datreeio/CRDs-catalog/main/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}.json' \
  "$out"/*.yaml "$k8s/platform/envoy-gateway-kind.yaml"
