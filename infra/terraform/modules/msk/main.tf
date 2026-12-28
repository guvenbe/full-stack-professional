# -----------------------------------------------------------------------------
# MSK module - managed Apache Kafka
#
# The topic itself (customer.events) is created by the backend at start-up via
# its NewTopic bean (OutboxConfig), so we keep auto.create.topics.enable=false:
# a typo in a topic name fails loudly instead of silently creating a new topic.
# -----------------------------------------------------------------------------

resource "aws_msk_configuration" "this" {
  name           = "${var.name}-kafka-config"
  kafka_versions = [var.kafka_version]

  server_properties = <<-PROPS
    auto.create.topics.enable=false
    default.replication.factor=${length(var.subnet_ids) >= 3 ? 3 : length(var.subnet_ids)}
    min.insync.replicas=${length(var.subnet_ids) >= 3 ? 2 : 1}
    num.partitions=3
  PROPS

  lifecycle {
    create_before_destroy = true
  }
}

resource "aws_cloudwatch_log_group" "broker" {
  name              = "/msk/${var.name}"
  retention_in_days = 7
  tags              = var.tags
}

resource "aws_msk_cluster" "this" {
  cluster_name           = "${var.name}-kafka"
  kafka_version          = var.kafka_version
  number_of_broker_nodes = length(var.subnet_ids)

  broker_node_group_info {
    instance_type   = var.broker_instance_type
    client_subnets  = var.subnet_ids
    security_groups = var.security_group_ids

    storage_info {
      ebs_storage_info {
        volume_size = var.ebs_volume_size
      }
    }
  }

  configuration_info {
    arn      = aws_msk_configuration.this.arn
    revision = aws_msk_configuration.this.latest_revision
  }

  encryption_info {
    encryption_in_transit {
      # TLS_PLAINTEXT keeps the apps' plaintext config working while allowing TLS.
      # For prod: client_broker = "TLS" + SASL/IAM auth.
      client_broker = "TLS_PLAINTEXT"
      in_cluster    = true
    }
  }

  client_authentication {
    unauthenticated = true
  }

  logging_info {
    broker_logs {
      cloudwatch_logs {
        enabled   = true
        log_group = aws_cloudwatch_log_group.broker.name
      }
    }
  }

  tags = var.tags
}
