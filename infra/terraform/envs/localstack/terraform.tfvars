# Values for the LocalStack lab. Variables not listed keep their defaults.
name               = "fsp-localstack"
region             = "eu-west-1"
rds_engine_version = "18"

# The LocalStack license used while writing the course has no MSK ("kafka")
# service -> use the plain Kafka container from infra/localstack instead.
enable_msk              = false
kafka_bootstrap_servers = "localhost:19092"

enable_ecs      = true
enable_frontend = true
