# infra/ — Terraform for the full stack on AWS (LocalStack Pro)

Everything the apps need on AWS, as code: VPC, RDS PostgreSQL, S3, Secrets
Manager, SSM, IAM, (MSK), ECR, ECS Fargate, ALB, CloudWatch Logs and an S3
website for the React app. The same code targets **LocalStack** (free, local)
and **real AWS** (`envs/aws`, not applied in the course).

```
infra/
├── localstack/docker-compose.yml   LocalStack Pro + fallback Kafka (apache/kafka, KRaft)
├── scripts/
│   ├── up.sh                start containers, terraform init + apply
│   ├── smoke.sh             verify every resource (aws cli + psql + curl)
│   ├── test.sh              fmt -check, validate, terraform test (unit + stack; INTEGRATION=1 adds LocalStack test)
│   ├── run-apps-local.sh    run both Spring Boot jars on your machine against the LocalStack resources
│   ├── deploy-frontend.sh   build React against the ALB, upload to the S3 website bucket
│   └── down.sh              terraform destroy + stop containers
└── terraform/
    ├── modules/             small, reusable building blocks
    │   ├── network/         VPC, 2 public + 2 private subnets, IGW, (NAT), SG chain alb→app→db/kafka
    │   ├── rds/             subnet group, parameter group, aws_db_instance (password managed in Secrets Manager)
    │   ├── db-bootstrap/    postgresql provider: per-service roles, 2nd database, per-service secrets
    │   ├── s3/              private, versioned, encrypted profile-image bucket
    │   ├── secrets/         JWT secret (Secrets Manager) + config (SSM Parameter Store)
    │   ├── iam/             least-privilege task roles for api / notification (+ optional extra services)
    │   ├── msk/             MSK cluster + configuration
    │   ├── ecs/             ECR, ECS cluster, task defs, services, ALB + path rules, log groups
    │   └── frontend/        S3 static website bucket
    ├── stack/               wires all modules together = "the system" (tests/: optional services, mocked)
    └── envs/
        ├── localstack/      provider → LocalStack endpoints, local state, tfvars   (applied)
        └── aws/             provider → real AWS, S3 backend stub                    (validate only)
```

## Quick start

```bash
export LOCALSTACK_AUTH_TOKEN=...            # Pro: RDS, ECS, ECR, ELBv2
infra/scripts/up.sh                          # ~2-3 min (RDS is the slow part)
infra/scripts/smoke.sh                       # all checks should be ✔
infra/scripts/run-apps-local.sh              # api on :18080, notification-service on :18081
infra/scripts/deploy-frontend.sh             # React on http://fsp-localstack-frontend.s3-website.localhost.localstack.cloud:4566/
infra/scripts/test.sh                        # static checks + unit tests (no LocalStack needed)
infra/scripts/run-apps-local.sh stop
infra/scripts/down.sh                        # destroy + stop LocalStack and Kafka
```

Ports used on the host: 4566 + 4510-4559 (LocalStack), 19092 (Kafka),
18080/18081 (apps). Override the app ports with `API_PORT` / `NOTIFICATION_PORT`.

Use the AWS CLI against LocalStack with
`AWS_ENDPOINT_URL=http://localhost:4566 AWS_ACCESS_KEY_ID=test AWS_SECRET_ACCESS_KEY=test AWS_DEFAULT_REGION=eu-west-1 aws ...`
(or `awslocal ...`).

## What the apps need (no code changes)

| Setting | Source |
|---|---|
| `SPRING_DATASOURCE_URL` | output `jdbc_urls` / SSM `/fsp-localstack/db/<svc>/jdbc-url` |
| `SPRING_DATASOURCE_USERNAME` / `_PASSWORD` | secret `fsp-localstack/db/api` or `.../db/notification` (JSON: username, password, host, port, dbname) |
| `KAFKA_BOOTSTRAP_SERVERS` | SSM `/fsp-localstack/kafka/bootstrap-servers` |
| `JWT_SECRET` (both services, same value) | secret `fsp-localstack/jwt-secret` |
| `AWS_S3_MOCK=false`, `AWS_REGION`, `AWS_S3_BUCKETS_CUSTOMER` | backend only; bucket from SSM `/fsp-localstack/s3/customer-bucket` |
| `AWS_ENDPOINT_URL_S3=http://s3.localhost.localstack.cloud:4566` | backend, **LocalStack only** (AWS SDK v2 honours it) |

## Optional services

The default stack is the Course 1 system (api + notification-service, 85
resources). The newer services are opt-in flags, `false` by default, in
`stack` and in both envs. With both flags off the plan is identical to the default one.

```bash
TF_VAR_enable_assistant=true infra/scripts/up.sh                              # + assistant-service
TF_VAR_enable_realtime=true  infra/scripts/up.sh                              # + Rust gateway/analytics
TF_VAR_enable_assistant=true TF_VAR_enable_realtime=true infra/scripts/up.sh  # both (125 resources)
# or: terraform -chdir=infra/terraform/envs/localstack apply -var enable_assistant=true
```

| Flag | Adds | Routing |
|---|---|---|
| `enable_assistant` (+21) | database `assistant` owned by role `assistant_svc`, its secret `<name>/db/assistant`, `CREATE EXTENSION vector` (pgvector, `enable_pgvector_extension`, default true), SSM `db/assistant/jdbc-url`, task role, **placeholder** secret `<name>/anthropic-api-key`, ECR repo + ECS service (1 vCPU / 2 GB) | ALB `/api/v1/assistant*` → 8082; ALB idle timeout raised to 180 s for `/ask/stream` |
| `enable_realtime` (+19) | ECR repos + ECS services `event-gateway` and `event-analytics`, Cloud Map namespace `<name>.internal`, SG rule app→app on 50051 | ALB `/ws/events*`, `/sse/events*` → 8083; `/api/stats*` → 8084. **gRPC 50051 is not on the ALB**: the gateway calls `http://event-analytics.<name>.internal:50051` |

* **Anthropic key**: Terraform creates the secret with a blank placeholder and
  `ignore_changes`. The assistant then answers retrieval-only. Set the real key yourself, and the
  next apply leaves it alone:
  `aws secretsmanager put-secret-value --secret-id fsp-localstack/anthropic-api-key --secret-string "$ANTHROPIC_API_KEY"`,
  then force a new deployment of the `assistant` service (`aws ecs update-service --force-new-deployment ...`).
* **pgvector** is created by Terraform as the RDS master user, because RDS only lets
  `rds_superuser` create it. The app's own `CREATE EXTENSION IF NOT EXISTS vector` then does nothing.
  Real RDS for PostgreSQL supports pgvector. Verified live on LocalStack RDS 18
  (pgvector 1.0.0). If it fails in your setup, set `TF_VAR_enable_pgvector_extension=false`.
* The assistant image has **no corpus** (compose mounts `./tutorial`). `ASSISTANT_CORPUS_PATH`
  (default `/corpus`) is missing in ECS, so the ingest is skipped with a warning. The embedding model (~300 MB)
  is downloaded to `/tmp` on every task start, so the tasks need internet egress.
* The Rust services get no task role (they never call AWS). Only `JWT_SECRET` is injected.
* `down.sh` destroys whatever is in the state, so it needs no flags.
* `smoke.sh` checks the optional services automatically when they are deployed.

## Known LocalStack limitations (see the tutorial notes for details)

* **MSK** is not part of every LocalStack license → `enable_msk = false` and the
  compose file's Kafka container is used instead (`kafka_bootstrap_servers`).
* **Cloud Map** (`servicediscovery`) is not part of every license either. Without it,
  an apply with `enable_realtime = true` fails with HTTP 501: leave the flag off on LocalStack.
* **Postgres 19** is not offered by RDS/LocalStack yet → engine 18.
* **ECS tasks** need Docker to pull the images from LocalStack ECR; with a full
  Docker Desktop disk the pull fails (`no space left on device`). Set
  `ecs_desired_count = 0` and use `run-apps-local.sh` instead.
* A second `terraform plan` shows a few emulator-only diffs (account-prefixed SG
  references, ALB listener port 4566, `max_allocated_storage`). They do not occur on real AWS.

## Linting (optional)

`tflint --recursive` (with the AWS ruleset) and `checkov -d infra/terraform`
catch things `validate` does not (deprecated instance types, missing
encryption, open security groups). Neither is required by the scripts.
