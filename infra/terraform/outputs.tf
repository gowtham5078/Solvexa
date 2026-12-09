output "vpc_id" {
  value = aws_vpc.main.id
}

output "worm_anchors_bucket" {
  value = aws_s3_bucket.worm_anchors.bucket
}

output "postgres_endpoint" {
  value     = aws_db_instance.postgres.endpoint
  sensitive = true
}

output "redis_primary_endpoint" {
  value     = aws_elasticache_replication_group.redis.primary_endpoint_address
  sensitive = true
}

output "msk_bootstrap_brokers_tls" {
  value     = aws_msk_cluster.kafka.bootstrap_brokers_tls
  sensitive = true
}

output "ecs_cluster_arn" {
  value = aws_ecs_cluster.main.arn
}

output "platform_kms_key_arn" {
  value = aws_kms_key.platform.arn
}
