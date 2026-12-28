# Kubernetes (k8s/)

The whole app on Kubernetes, locally on [kind](https://kind.sigs.k8s.io/) (Kubernetes in Docker).
Plain YAML plus Kustomize, which is built into `kubectl`. No Helm needed.

```
k8s/
├── kind-config.yaml        1 control-plane + 2 workers, localhost:8800 -> the Gateway
├── base/                   what every cluster gets
│   ├── namespace.yaml      namespace "amigoscode", Pod Security level "restricted"
│   ├── postgres/           StatefulSet + PVC, init.sql (customer, notification, assistant DBs), NetworkPolicy
│   ├── kafka/              single-node KRaft StatefulSet + headless Service
│   ├── api/                amigoscode-api Deployment (2 replicas) + Service
│   ├── notification/       notification-service Deployment + Service
│   ├── react/              React app (static files, unprivileged nginx) + Service
│   ├── gateway/            Gateway + HTTPRoutes (same path rules as the AWS ALB)
│   └── kustomization.yaml  ConfigMap + Secret generators (dev values only!)
├── components/             opt-in pieces (Kustomize components)
│   ├── angular/            Angular app at /angular/
│   ├── autoscaling/        HPA for the api (CPU) + PodDisruptionBudget
│   ├── assistant/          assistant-service (retrieval-only without an API key) + corpus image
│   └── realtime/           event-gateway + event-analytics (gRPC 50051 internal only)
├── overlays/
│   ├── local/              base + angular + autoscaling  (default)
│   └── local-full/         base + all four components     (needs ~1.5-2 GB more memory)
├── platform/               GatewayClass + EnvoyProxy settings for kind (cluster-level)
├── scripts/                up.sh, down.sh, smoke.sh, load.sh, build-images.sh
└── tests/                  policy test (probes, limits, pinned images, non-root) + validate.sh
```

## Quick start

Needs Docker (give it enough memory, see below), kind, kubectl, JDK 25 and Maven (for Jib), curl and jq.

```bash
k8s/scripts/up.sh       # cluster + Envoy Gateway + metrics-server + images + apply + wait
k8s/scripts/smoke.sh    # sign up, log in, wait for the WELCOME notification, all through the Gateway
open http://localhost:8800           # React
open http://localhost:8800/angular/  # Angular
k8s/scripts/down.sh     # delete the cluster
```

Already have other clusters? Keep this one separate:

```bash
export CLUSTER_NAME=fsp KUBECONFIG=$PWD/fsp.kubeconfig
k8s/scripts/up.sh       # kind writes the credentials to $KUBECONFIG, ~/.kube/config is not touched
kubectl get pods -n amigoscode
```

Other switches: `COMPONENTS=full` (assistant + Rust pipeline), `SKIP_BUILD=1` (reuse the images),
`IMAGE_TAG=...`.

## Memory

kind runs every node as a container inside Docker's VM. Measured on a 16 GB Docker Desktop VM with
`overlays/local` running: the VM's used memory went from 1.4 GB to 5.2 GB (~3.8 GB for the cluster).
Per pod (`kubectl top`): each Spring service ~350-380 MiB, Kafka ~380 MiB, Postgres ~110 MiB, the nginx
frontends ~8 MiB; the three nodes themselves (API server, etcd, kubelets, Envoy Gateway, metrics-server)
make up the rest. `overlays/local-full` adds ~1.5 GB (the assistant alone uses ~1.4 GiB after indexing
the course; the Rust services use a few MiB).

Plan for **4 GB free in the Docker VM for `local`, 6 GB for `local-full`** (Docker Desktop: Settings,
Resources, Memory). With too little, the nodes start swapping and the API server stops answering
(`TLS handshake timeout`).

## Routing (Gateway API)

| Path                                   | Service              | Where             |
|----------------------------------------|----------------------|-------------------|
| `/api/v1/customers*`, `/api/v1/auth*`  | amigoscode-api:8080  | base              |
| `/api/v1/notifications*`               | notification-service | base              |
| `/`                                    | amigoscode-react     | base              |
| `/angular/`                            | amigoscode-angular   | components/angular |
| `/api/v1/assistant*`                   | assistant-service    | components/assistant |
| `/ws/events*`, `/sse/events*`          | event-gateway        | components/realtime |
| `/api/stats*`                          | event-analytics      | components/realtime |

Why Gateway API and not Ingress: the Kubernetes project retired ingress-nginx in March 2026 and points
to Gateway API as the successor. The implementation here is **Envoy Gateway** (CNCF, Envoy-based,
installs from one pinned YAML, works on kind with a NodePort). The manifests only name the class
(`gatewayClassName: eg`), so NGINX Gateway Fabric, Traefik, Istio or a cloud controller can replace it.

kind has no cloud load balancer, so `platform/envoy-gateway-kind.yaml` tells Envoy Gateway to expose
Envoy on NodePort 30080, which `kind-config.yaml` maps to `127.0.0.1:8800`.

## Configuration and secrets

- Non-secret settings: `configMapGenerator` in `base/kustomization.yaml`.
- Secrets: `secretGenerator` with **the same dev defaults docker-compose.yml already commits**
  (`password`, the default `JWT_SECRET`). Never put real values there. For a real cluster create the
  Secret out of band (External Secrets Operator, Sealed Secrets, SOPS) and drop the generator.
- The generators add a content hash to the names (`amigoscode-secrets-7h2c...`): change a value,
  re-apply, and every Deployment that uses it rolls out automatically.
- The assistant uses Claude only if you create `assistant-anthropic` yourself:
  `kubectl -n amigoscode create secret generic assistant-anthropic --from-literal=ANTHROPIC_API_KEY=...`

## Health checks

Every container has three probes:

- **startupProbe**: "has it finished starting?" The other probes wait for it (JVMs get up to 5 min).
- **readinessProbe**: "may it get traffic?" Failing removes the pod from the Service endpoints.
  The api counts its database in readiness (`MANAGEMENT_ENDPOINT_HEALTH_GROUP_READINESS_INCLUDE=readinessState,db`),
  so a pod that loses Postgres stops getting requests instead of answering 500s.
- **livenessProbe**: "is it stuck?" Failing restarts the container. It never checks the database.

The Spring services use `/actuator/health/liveness` and `/actuator/health/readiness`. Spring Boot 4.2
enables these probe groups by default.

## Tests

```bash
python3 -m unittest discover -s k8s/tests -v   # policy unit tests (renders the overlays with kubectl)
k8s/tests/validate.sh                          # render + policy + kubeconform (needs kubeconform)
kubectl apply -k k8s/overlays/local --dry-run=server   # against a running cluster
```

The policy test fails if any Deployment/StatefulSet container lacks readiness/liveness/startup
probes, CPU or memory requests/limits, a pinned image tag (no `latest`), `allowPrivilegeEscalation:
false` or `runAsNonRoot`, or runs privileged. CI: `.github/workflows/k8s-ci.yml`.

## Handy commands

```bash
kubectl -n amigoscode get pods -o wide -w
kubectl -n amigoscode get endpointslices -l kubernetes.io/service-name=amigoscode-api
kubectl -n amigoscode scale deployment/notification-service --replicas=5
kubectl -n amigoscode exec kafka-0 -- /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server localhost:9092 --describe --group notification-service
kubectl -n amigoscode rollout history deployment/amigoscode-api
kubectl -n amigoscode port-forward svc/postgres 15432:5432
k8s/scripts/load.sh && kubectl -n amigoscode get hpa -w
kubectl drain fsp-worker --ignore-daemonsets --delete-emptydir-data   # the /tmp emptyDirs need the flag
kubectl uncordon fsp-worker
```

Images: Jib builds the Spring images (`eclipse-temurin:25`, no Dockerfile); the React and Angular
images are static builds served by `nginxinc/nginx-unprivileged`; the Rust images use their
existing Dockerfiles. `kind load docker-image` copies them into the nodes, so no registry is needed.
