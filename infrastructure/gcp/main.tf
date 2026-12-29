locals {
  services = toset([
    "container.googleapis.com",
    "iamcredentials.googleapis.com",
    "secretmanager.googleapis.com",
    "spanner.googleapis.com",
    "sts.googleapis.com",
  ])
}

resource "google_project_service" "required" {
  for_each           = local.services
  service            = each.value
  disable_on_destroy = false
}

# --- Network -------------------------------------------------------------------------------------

resource "google_compute_network" "pulse" {
  name                    = "pulse-loyalty"
  auto_create_subnetworks = false
}

resource "google_compute_subnetwork" "nodes" {
  name                     = "pulse-nodes"
  network                  = google_compute_network.pulse.id
  ip_cidr_range            = "10.10.0.0/20"
  private_ip_google_access = true

  secondary_ip_range {
    range_name    = "pods"
    ip_cidr_range = "10.32.0.0/14"
  }
  secondary_ip_range {
    range_name    = "services"
    ip_cidr_range = "10.36.0.0/20"
  }
}

# Used by the internal load balancer; k8s/gke/network-policies.yaml allows this range.
resource "google_compute_subnetwork" "proxy_only" {
  name          = "pulse-proxy-only"
  network       = google_compute_network.pulse.id
  ip_cidr_range = "10.20.0.0/23"
  purpose       = "REGIONAL_MANAGED_PROXY"
  role          = "ACTIVE"
}

resource "google_compute_router" "nat" {
  name    = "pulse-nat"
  network = google_compute_network.pulse.id
}

resource "google_compute_router_nat" "nat" {
  name                               = "pulse-nat"
  router                             = google_compute_router.nat.name
  nat_ip_allocate_option             = "AUTO_ONLY"
  source_subnetwork_ip_ranges_to_nat = "ALL_SUBNETWORKS_ALL_IP_RANGES"
}

# --- GKE -----------------------------------------------------------------------------------------

# Autopilot includes Workload Identity, Dataplane V2 network policies and managed Prometheus.
# trivy:ignore:GCP-0061 No IP range to authorise: the IP endpoints are off.
resource "google_container_cluster" "pulse" {
  name                = "pulse-loyalty"
  location            = var.region
  enable_autopilot    = true
  network             = google_compute_network.pulse.id
  subnetwork          = google_compute_subnetwork.nodes.id
  deletion_protection = var.deletion_protection

  ip_allocation_policy {
    cluster_secondary_range_name  = "pods"
    services_secondary_range_name = "services"
  }

  private_cluster_config {
    enable_private_nodes = true
  }

  # GitHub runners have no fixed addresses, so the API is reached through the DNS endpoint, which
  # checks IAM on every connection.
  control_plane_endpoints_config {
    dns_endpoint_config {
      allow_external_traffic = true
    }
    ip_endpoints_config {
      enabled = false
    }
  }

  release_channel {
    channel = "REGULAR"
  }

  depends_on = [google_project_service.required]
}

# --- Spanner -------------------------------------------------------------------------------------

resource "google_spanner_instance" "loyalty" {
  name             = "loyalty"
  display_name     = "Loyalty"
  config           = var.spanner_instance_config
  processing_units = var.spanner_processing_units

  depends_on = [google_project_service.required]
}

# The same schema file that the core service applies to the local emulator.
resource "google_spanner_database" "balances" {
  name                = "loyalty-balances"
  instance            = google_spanner_instance.loyalty.name
  ddl                 = [trimspace(file("${path.module}/../../loyalty-core-service/src/main/resources/spanner/schema.sql"))]
  deletion_protection = var.deletion_protection
}

# --- Identity ------------------------------------------------------------------------------------

resource "google_service_account" "core" {
  account_id   = "loyalty-core"
  display_name = "loyalty-core-service"
}

resource "google_spanner_database_iam_member" "core" {
  instance = google_spanner_instance.loyalty.name
  database = google_spanner_database.balances.name
  role     = "roles/spanner.databaseUser"
  member   = google_service_account.core.member
}

resource "google_service_account_iam_member" "core_workload_identity" {
  service_account_id = google_service_account.core.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "serviceAccount:${var.project_id}.svc.id.goog[pulse-loyalty/loyalty-core-service]"

  depends_on = [google_container_cluster.pulse]
}

# --- Secrets -------------------------------------------------------------------------------------

# Terraform creates the containers only. Add values with "gcloud secrets versions add", which keeps
# them out of the state file.
resource "google_secret_manager_secret" "credentials" {
  for_each = toset([
    "loyalty-oracle-username",
    "loyalty-oracle-password",
    "loyalty-rabbitmq-username",
    "loyalty-rabbitmq-password",
    "loyalty-mongodb-uri",
  ])
  secret_id = each.value

  replication {
    auto {}
  }

  depends_on = [google_project_service.required]
}

# --- Deployment from GitHub Actions, without a stored key ----------------------------------------

resource "google_iam_workload_identity_pool" "github" {
  workload_identity_pool_id = "github"
}

resource "google_iam_workload_identity_pool_provider" "github" {
  workload_identity_pool_id          = google_iam_workload_identity_pool.github.workload_identity_pool_id
  workload_identity_pool_provider_id = "github-actions"

  attribute_mapping = {
    "google.subject"       = "assertion.sub"
    "attribute.repository" = "assertion.repository"
    "attribute.ref"        = "assertion.ref"
  }
  attribute_condition = "assertion.repository == '${var.github_repository}' && assertion.ref == 'refs/heads/main'"

  oidc {
    issuer_uri = "https://token.actions.githubusercontent.com"
  }
}

resource "google_service_account" "deployer" {
  account_id   = "github-deployer"
  display_name = "GitHub Actions deployment"
}

resource "google_project_iam_member" "deployer" {
  project = var.project_id
  role    = "roles/container.developer"
  member  = google_service_account.deployer.member
}

resource "google_service_account_iam_member" "deployer_github" {
  service_account_id = google_service_account.deployer.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "principalSet://iam.googleapis.com/${google_iam_workload_identity_pool.github.name}/attribute.repository/${var.github_repository}"
}
