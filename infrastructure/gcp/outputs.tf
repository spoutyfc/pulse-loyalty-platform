output "gke_cluster" {
  description = "Value for the GitHub variable GKE_CLUSTER"
  value       = google_container_cluster.pulse.name
}

output "workload_identity_provider" {
  description = "Value for the GitHub variable GCP_WORKLOAD_IDENTITY_PROVIDER"
  value       = google_iam_workload_identity_pool_provider.github.name
}

output "deployer_service_account" {
  description = "Value for the GitHub variable GCP_DEPLOYER_SERVICE_ACCOUNT"
  value       = google_service_account.deployer.email
}

output "gke_location" {
  description = "Value for the GitHub variable GKE_LOCATION"
  value       = google_container_cluster.pulse.location
}
