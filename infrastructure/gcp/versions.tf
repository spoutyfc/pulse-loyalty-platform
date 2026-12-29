terraform {
  required_version = ">= 1.9"

  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 8.12"
    }
  }

  # Configure per environment: terraform init -backend-config="bucket=<state bucket>"
  backend "gcs" {
    prefix = "pulse-loyalty"
  }
}

provider "google" {
  project = var.project_id
  region  = var.region
}
