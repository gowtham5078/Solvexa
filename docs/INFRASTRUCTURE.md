# Solvexa Cloud Infrastructure & Terraform Architecture

Production cloud infrastructure is codified under [`infra/terraform/`](../infra/terraform/) with per-environment parameter packs (`dev.tfvars`, `staging.tfvars`, `prod.tfvars`).

## 1. Provisioned AWS Resources (`infra/terraform/main.tf`)
- **Network Isolation:** Private VPC (`10.40.0.0/16`) split across private application subnets (`private_app`) and non-routable database/cache subnets (`isolated_data`), plus strict least-privilege Security Groups.
- **PostgreSQL 16 (Amazon RDS):** KMS-encrypted storage, Multi-AZ (`staging`/`prod`), deletion protection (`prod`), `35`-day automated backup retention for Point-in-Time Recovery (PITR) in `prod`, managed master secrets rotation.
- **Redis 7 (ElastiCache Replication Group):** At-rest KMS encryption, TLS in-transit encryption, multi-AZ automatic failover (`staging`/`prod`).
- **Apache Kafka (Amazon MSK):** Managed 3-broker (`staging`/`prod`) cluster with KMS encryption at rest and TLS client-to-broker encryption.
- **WORM External Anchors (Amazon S3 Object Lock):** Versioning enabled, KMS SSE, public access blocked, and `COMPLIANCE` mode Object Lock retention (`2555` days in `prod`) to replace local file anchoring (`LocalWormExternalAnchorClient`).
- **KMS Custody Keys (`aws_kms_key`):** Dedicated rotating CMKs for platform encryption and asymmetric key custody.
- **ECS Fargate Cluster:** Container Insights enabled for backend and web task orchestration.
