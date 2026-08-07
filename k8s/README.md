# shipment-service on Kubernetes: web/worker split

Same pattern as oms-main's own `k8s/` (see that directory's README for the
fuller write-up of the reasoning — this file only covers what's different
here). Two `Deployment`s built from the same image: `shipment-service-web`
behind a `Service` with an HPA, `shipment-service-worker` with no `Service`,
scaled by KEDA on Kafka consumer lag and outbox queue depth.

> **No Ingress anywhere in this directory.** Unlike oms-main (which used to
> have one before oms-gateway became the edge), this service was never
> externally reachable in the first place — oms-gateway is the only caller,
> routing here in-cluster by `shipment-service-web`'s Service name.

## Files

| File | What it is |
|---|---|
| `00-configmap.yaml` | Non-secret env vars shared by both roles |
| `01-secret.example.yaml` | **Template only** — copy it, fill in real values out of band, don't apply as-is |
| `02-deployment-web.yaml` | `APP_PROCESS_ROLE=web` — HTTP API only |
| `03-service-web.yaml` | ClusterIP in front of the web pods only |
| `05-hpa-web.yaml` | Scales web on CPU utilization |
| `06-deployment-worker.yaml` | `APP_PROCESS_ROLE=worker` — `OrderConfirmedShipmentConsumer` + outbox poller, no Service |
| `07-scaledobject-worker.yaml` | KEDA: scales worker on Kafka consumer lag + outbox depth |
| `08-pdb.yaml` | PodDisruptionBudgets for both roles |
| `09-podmonitor.yaml` | Optional — Prometheus Operator scrape config (not in `kustomization.yaml` by default; see below) |
| `10-grafana-dashboard.yaml` | Optional — this service's own Grafana dashboard ConfigMap (not in `kustomization.yaml` by default; see below) |
| `12-serviceaccount.yaml` | Dedicated ServiceAccount, not currently bound to a Vault role (see below) |
| `kustomization.yaml` | Ties it all together; `kustomize edit set image` to point at your build |

## Prerequisites

Same as oms-main's own: **metrics-server** (for the HPA), **[KEDA](https://keda.sh)**
(for the ScaledObject), and Postgres/Kafka reachable from the cluster —
`00-configmap.yaml` points at `shipment-db` / `kafka` as in-cluster Service
names by default.

## No Vault integration yet

Unlike oms-main, this service doesn't resolve secrets from Vault — see
`00-configmap.yaml`'s note. `DB_USERNAME`/`DB_PASSWORD` are a plain
Kubernetes `Secret` for now (`01-secret.example.yaml`), matching how
`docker-compose.yml` already runs this service locally. Revisit alongside
oms-main's own Vault setup (`vault/README.md` in that repo) if/when this
service's real deployment needs it — `12-serviceaccount.yaml`'s dedicated
ServiceAccount is already in place for that, just not bound to a role yet.

## Applying

```bash
cp 01-secret.example.yaml 01-secret.yaml
# edit 01-secret.yaml with real values, then either:
kubectl apply -f 01-secret.yaml
# ...or add it to kustomization.yaml's resources list once filled in.

kustomize edit set image your-registry.example.com/shipment-service=your-registry.example.com/shipment-service:$GIT_SHA

kubectl apply -k .
```

## What scales on what

- **`shipment-service-web`**: CPU utilization, `minReplicas: 2` /
  `maxReplicas: 10` — same shape as oms-main's own web HPA.
- **`shipment-service-worker`**: KEDA, `minReplicaCount: 1` /
  `maxReplicaCount: 8`, on whichever of 2 triggers asks for more replicas:
  - Consumer lag on the `oms-shipment-service` group (the same group this
    consumer ran under inside oms-main, before Stage 5 of the
    microservices-prep plan moved it here) on the `oms.order.events` topic.
  - Row count in this service's own `outbox_events` table (no schema
    qualifier — unlike oms-main's `oms_messaging.outbox_events`, this is a
    single-purpose database) where `status = 'PENDING'`.

  Never scales to zero, same reasoning as oms-main's own worker.

## Metrics — shared Prometheus, dedicated dashboard

Both Deployments expose `metrics` (8081) the same way oms-main's do —
`/actuator/prometheus`, `/actuator/health/*`, scraped via
`09-podmonitor.yaml` (Prometheus Operator) or the `prometheus.io/*` pod
annotations (plain Prometheus), whichever matches your setup.

**This service does not provision its own Prometheus/Loki/Tempo — it's
scraped into the same shared monitoring stack oms-main's own
`k8s/README.md` sets up** (`kube-prometheus-stack` + `loki-stack`, see that
document for the full Helm-based walkthrough). Add this service as an
additional scrape target there rather than standing up a parallel stack:

- **Local docker-compose**: already done — see `monitoring/prometheus/prometheus.yml`
  in oms-main, which has a `shipment-service` job pointed at
  `shipment-service:8081`.
- **Grafana (local docker-compose)**: its own dashboard file —
  `monitoring/grafana/dashboards/shipment-service-overview.json` in
  oms-main, auto-loaded the same way every dashboard in that folder is (see
  oms-main's `monitoring/grafana/provisioning/dashboards/dashboards.yml`).
  Deliberately a standalone file rather than a row bolted onto
  `oms-overview.json` — matches the pattern `product-service-overview.json`
  already established there: no shared-JSON grid-position surgery needed to
  add or change a panel, and a self-contained file is the one that's ready
  to travel with this repo later if that dashboard ever moves out of
  oms-main, the same way this service itself already has. Unlike
  product-service's dashboard, this one also has a Kafka consumer-lag panel
  and filters its HTTP panels by `role="web"` — see that dashboard's own
  `description` field for why (this service, unlike product-service, has a
  real web/worker split).
- **Grafana (Kubernetes)**: `10-grafana-dashboard.yaml` — the same JSON
  above, wrapped in a ConfigMap with the `grafana_dashboard: '1'` label
  kube-prometheus-stack's Grafana sidecar watches for, mirroring
  product-service's own `k8s/07-grafana-dashboard.yaml` exactly (numbered
  differently only because this repo's own files already run through `09`).
  Commented out of `kustomization.yaml` by default, same reasoning as
  `09-podmonitor.yaml` — depends on that sidecar chart being installed.
  Generated from the same source JSON as the docker-compose copy above;
  edit that file and re-copy here rather than hand-editing this ConfigMap,
  so the two don't drift apart.

## Tuning before production use

Same caveat as oms-main's own manifests — every value below is a starting
point, not a recommendation:

- `resources.requests`/`limits` on both Deployments
- `lagThreshold` on the Kafka trigger and `targetQueryValue` on the
  Postgres trigger (tune against real throughput and `KAFKA_NUM_PARTITIONS`)
- HPA `averageUtilization: 70` and KEDA `pollingInterval`/`cooldownPeriod`
- `maxReplicas`/`maxReplicaCount` ceilings on both
