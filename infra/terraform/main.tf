terraform {
  required_version = ">= 1.7.0"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.60"
    }
  }
}

provider "aws" {
  region = var.aws_region
  default_tags {
    tags = {
      Project     = "solvexa"
      Environment = var.environment
      ManagedBy   = "terraform"
    }
  }
}

# 1. KMS Keys for Database, Cache, Object Lock & Attestation Verification Custody
resource "aws_kms_key" "platform" {
  description             = "Solvexa ${var.environment} infrastructure encryption key"
  deletion_window_in_days = var.environment == "prod" ? 30 : 7
  enable_key_rotation     = true
}

resource "aws_kms_key" "bank_custody" {
  description             = "Solvexa ${var.environment} asymmetric/signing verification key custody"
  deletion_window_in_days = 30
  enable_key_rotation     = true
}

# 2. Private VPC & Isolated Data Subnets
resource "aws_vpc" "main" {
  cidr_block           = var.vpc_cidr
  enable_dns_hostnames = true
  enable_dns_support   = true
}

resource "aws_subnet" "private_app" {
  count             = 2
  vpc_id            = aws_vpc.main.id
  cidr_block        = cidrsubnet(var.vpc_cidr, 4, count.index)
  availability_zone = var.availability_zones[count.index]
}

resource "aws_subnet" "isolated_data" {
  count             = 2
  vpc_id            = aws_vpc.main.id
  cidr_block        = cidrsubnet(var.vpc_cidr, 4, count.index + 2)
  availability_zone = var.availability_zones[count.index]
}

# 3. Immutable S3 Object Lock WORM Bucket for Audit Checkpoints & Merkle Anchors
resource "aws_s3_bucket" "worm_anchors" {
  bucket              = "solvexa-${var.environment}-worm-anchors-${var.account_suffix}"
  object_lock_enabled = true
}

resource "aws_s3_bucket_versioning" "worm_anchors" {
  bucket = aws_s3_bucket.worm_anchors.id
  versioning_configuration {
    status = "Enabled"
  }
}

resource "aws_s3_bucket_object_lock_configuration" "worm_anchors" {
  bucket = aws_s3_bucket.worm_anchors.id
  rule {
    default_retention {
      mode = var.environment == "prod" ? "COMPLIANCE" : "GOVERNANCE"
      days = var.worm_retention_days
    }
  }
}

resource "aws_s3_bucket_server_side_encryption_configuration" "worm_anchors" {
  bucket = aws_s3_bucket.worm_anchors.id
  rule {
    apply_server_side_encryption_by_default {
      kms_master_key_id = aws_kms_key.platform.arn
      sse_algorithm     = "aws:kms"
    }
  }
}

resource "aws_s3_bucket_public_access_block" "worm_anchors" {
  bucket                  = aws_s3_bucket.worm_anchors.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# 4. PostgreSQL RDS (Multi-AZ + PITR + Encrypted Storage)
resource "aws_db_subnet_group" "postgres" {
  name       = "solvexa-${var.environment}-pg-subnets"
  subnet_ids = aws_subnet.isolated_data[*].id
}

resource "aws_security_group" "postgres" {
  name   = "solvexa-${var.environment}-pg-sg"
  vpc_id = aws_vpc.main.id
  ingress {
    from_port       = 5432
    to_port         = 5432
    protocol        = "tcp"
    security_groups = [aws_security_group.ecs_tasks.id]
  }
}

resource "aws_db_instance" "postgres" {
  identifier                  = "solvexa-${var.environment}-pg"
  engine                      = "postgres"
  engine_version              = "16.4"
  instance_class              = var.pg_instance_class
  allocated_storage           = var.pg_allocated_storage_gb
  max_allocated_storage       = var.pg_max_storage_gb
  storage_encrypted           = true
  kms_key_id                  = aws_kms_key.platform.arn
  db_name                     = "veriledger"
  username                    = "veriledger_app"
  manage_master_user_password = true
  multi_az                    = var.environment != "dev"
  backup_retention_period     = var.pg_backup_retention_days
  deletion_protection         = var.environment == "prod"
  db_subnet_group_name        = aws_db_subnet_group.postgres.name
  vpc_security_group_ids      = [aws_security_group.postgres.id]
  skip_final_snapshot         = var.environment == "dev"
}

# 5. ElastiCache Redis 7 Replication Group (In-Transit + At-Rest Encryption)
resource "aws_elasticache_subnet_group" "redis" {
  name       = "solvexa-${var.environment}-redis-subnets"
  subnet_ids = aws_subnet.isolated_data[*].id
}

resource "aws_elasticache_replication_group" "redis" {
  replication_group_id       = "solvexa-${var.environment}-redis"
  description                = "Solvexa ${var.environment} non-authoritative cache, rate limit & ZK job state"
  engine                     = "redis"
  engine_version             = "7.1"
  node_type                  = var.redis_node_type
  num_cache_clusters         = var.environment == "dev" ? 1 : 2
  port                       = 6379
  at_rest_encryption_enabled = true
  transit_encryption_enabled = true
  kms_key_id                 = aws_kms_key.platform.arn
  subnet_group_name          = aws_elasticache_subnet_group.redis.name
  automatic_failover_enabled = var.environment != "dev"
}

# 6. Amazon MSK (Managed Kafka Event Spine)
resource "aws_msk_cluster" "kafka" {
  cluster_name           = "solvexa-${var.environment}-msk"
  kafka_version          = "3.7.x"
  number_of_broker_nodes = var.environment == "dev" ? 2 : 3

  broker_node_group_info {
    instance_type   = var.msk_instance_type
    client_subnets  = aws_subnet.isolated_data[*].id
    security_groups = [aws_security_group.ecs_tasks.id]
  }

  encryption_info {
    encryption_at_rest_kms_key_arn = aws_kms_key.platform.arn
    encryption_in_transit {
      client_broker = "TLS"
      in_cluster    = true
    }
  }
}

# 7. ECS Fargate Cluster & Application Security Group
resource "aws_ecs_cluster" "main" {
  name = "solvexa-${var.environment}"
  setting {
    name  = "containerInsights"
    value = "enabled"
  }
}

resource "aws_security_group" "ecs_tasks" {
  name   = "solvexa-${var.environment}-ecs-sg"
  vpc_id = aws_vpc.main.id
  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }
}
