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
│   ├── test.sh              fmt -check, validate, terraform test (unit; INTEGRATION=1 adds LocalStack test)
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
    │   ├── iam/             least-privilege task roles for api / notification
    │   ├── msk/             MSK cluster + configuration
    │   ├── ecs/             ECR, ECS cluster, task defs, services, ALB + path rules, log groups
    │   └── frontend/        S3 static website bucket
    ├── stack/               wires all modules together = "the system"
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

## Known LocalStack limitations (see the tutorial notes for details)

* **MSK** is not part of every LocalStack license → `enable_msk = false` and the
  compose file's Kafka container is used instead (`kafka_bootstrap_servers`).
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
