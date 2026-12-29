variable "project_id" {
  description = "Google Cloud project that hosts the platform"
  type        = string
}

variable "region" {
  description = "Region for GKE and the network"
  type        = string
  default     = "us-central1"
}

variable "spanner_instance_config" {
  description = "Spanner placement. Use a multi-region configuration such as nam3 for production."
  type        = string
  default     = "regional-us-central1"
}

variable "spanner_processing_units" {
  description = "Spanner capacity; 1000 units are one node"
  type        = number
  default     = 100
}

variable "github_repository" {
  description = "Repository (owner/name) whose main branch may deploy"
  type        = string
  default     = "spoutyfc/pulse-loyalty-platform"
}

variable "deletion_protection" {
  description = "Prevents Terraform from deleting the cluster and the database"
  type        = bool
  default     = true
}
