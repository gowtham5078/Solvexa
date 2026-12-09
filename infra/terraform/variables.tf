variable "aws_region" {
  type    = string
  default = "ap-south-1"
}

variable "environment" {
  type = string
  validation {
    condition     = contains(["dev", "staging", "prod"], var.environment)
    error_message = "environment must be one of dev, staging, prod"
  }
}

variable "account_suffix" {
  type    = string
  default = "000000"
}

variable "vpc_cidr" {
  type    = string
  default = "10.40.0.0/16"
}

variable "availability_zones" {
  type    = list(string)
  default = ["ap-south-1a", "ap-south-1b"]
}

variable "worm_retention_days" {
  type    = number
  default = 2555 # 7 years financial audit retention
}

variable "pg_instance_class" {
  type    = string
  default = "db.t4g.medium"
}

variable "pg_allocated_storage_gb" {
  type    = number
  default = 50
}

variable "pg_max_storage_gb" {
  type    = number
  default = 250
}

variable "pg_backup_retention_days" {
  type    = number
  default = 35
}

variable "redis_node_type" {
  type    = string
  default = "cache.t4g.small"
}

variable "msk_instance_type" {
  type    = string
  default = "kafka.t3.small"
}
