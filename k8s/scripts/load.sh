#!/usr/bin/env bash
# CPU load on the api for the HorizontalPodAutoscaler demo.
# Runs a load-generator pod INSIDE the cluster (no tools needed on the laptop) that logs in
# once, then hammers GET /api/v1/customers (JWT check + database query) in parallel.
#
#   k8s/scripts/load.sh                 # 3 minutes, 20 parallel workers
#   DURATION=300 WORKERS=40 k8s/scripts/load.sh
#   k8s/scripts/load.sh stop            # delete the load pod early
# Watch it in another terminal:
#   kubectl -n amigoscode get hpa amigoscode-api -w
#   kubectl -n amigoscode top pods
set -euo pipefail
source "$(dirname "$0")/env.sh"

DURATION="${DURATION:-180}"
WORKERS="${WORKERS:-20}"
POD=load-generator

if [[ "${1:-}" == "stop" ]]; then
  k -n "$NAMESPACE" delete pod "$POD" --ignore-not-found --wait=false
  exit 0
fi

k -n "$NAMESPACE" delete pod "$POD" --ignore-not-found --wait=true >/dev/null

# curlimages/curl runs as uid 100 (non-root), so it passes the namespace's
# "restricted" Pod Security level with the securityContext below.
k -n "$NAMESPACE" apply -f - <<EOF
apiVersion: v1
kind: Pod
metadata:
  name: $POD
  labels:
    app.kubernetes.io/name: load-generator
spec:
  restartPolicy: Never
  securityContext:
    runAsNonRoot: true
    runAsUser: 100
    seccompProfile:
      type: RuntimeDefault
  containers:
    - name: load
      image: curlimages/curl:8.24.0
      resources:
        requests: {cpu: 100m, memory: 32Mi}
        limits: {cpu: "1", memory: 128Mi}
      securityContext:
        allowPrivilegeEscalation: false
        capabilities: {drop: ["ALL"]}
      env:
        - {name: DURATION, value: "$DURATION"}
        - {name: WORKERS, value: "$WORKERS"}
      command: ["/bin/sh", "-c"]
      args:
        - |
          api=http://amigoscode-api:8080
          email="load-\$(date +%s)@amigoscode.com"
          curl -s -o /dev/null -X POST \$api/api/v1/customers -H 'Content-Type: application/json' \
            -d "{\"name\":\"Load\",\"email\":\"\$email\",\"password\":\"password123\",\"age\":30,\"gender\":\"FEMALE\"}"
          token=\$(curl -s -X POST \$api/api/v1/auth/login -H 'Content-Type: application/json' \
            -d "{\"username\":\"\$email\",\"password\":\"password123\"}" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
          [ -n "\$token" ] || { echo "login failed"; exit 1; }
          echo "load: \$WORKERS workers for \${DURATION}s against \$api/api/v1/customers"
          end=\$(( \$(date +%s) + DURATION ))
          for w in \$(seq "\$WORKERS"); do
            ( n=0; while [ \$(date +%s) -lt \$end ]; do
                curl -s -o /dev/null -H "Authorization: Bearer \$token" \$api/api/v1/customers; n=\$((n+1))
              done; echo "worker \$w: \$n requests" ) &
          done
          wait
          echo "load: done"
EOF
echo "load generator started for ${DURATION}s (k8s/scripts/load.sh stop to end early)"
echo "follow it:  kubectl -n $NAMESPACE logs -f $POD"
