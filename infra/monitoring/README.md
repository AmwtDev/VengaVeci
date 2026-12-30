# Monitoring

Requirement 18 (AM-29): metrics with Prometheus, dashboards with Grafana, errors with Sentry.

## Metrics

Each of the ten services publishes its metrics at `/actuator/prometheus` (Micrometer). Every metric carries the
`application` tag with the service name, and `http.server.requests` has a histogram, so the p95 latency can be
computed per service. The endpoint needs no token, like health. It is not reachable from outside: in QA the services
only have cluster addresses, and the web BFF answers 404 to any `/api/<service>/actuator/...` path other than health.

## Local stack

```powershell
docker compose --env-file .env.local -f compose.local.yml --profile microservices --profile monitoring up -d
```

- Prometheus: `http://localhost:9090`. It scrapes the ten services every 15 s and keeps 3 days of data. Alert rules are
  in `prometheus/alerts.yml`: a service down for a minute, more than 5% of 5xx answers for 5 minutes, and a p95 over
  one second for 10 minutes. They show under Alerts; there is no Alertmanager yet.
- Grafana: `http://localhost:3001`, user `admin`, password `GRAFANA_ADMIN_PASSWORD` from `.env.local`. The
  "VengaVeci - Microservicios" dashboard shows services up, requests per second, 5xx rate, p95 latency, heap memory,
  active database connections and the storefront cache, with a filter by service.

## Errors (Sentry)

The services use `sentry-spring-boot-4-starter` and the web app `@sentry/react`. Nothing is sent unless a DSN is set:
`SENTRY_DSN` for the services (Compose passes it from `.env.local`; in QA it comes from the optional `QA_SENTRY_DSN`
key of the `qa-app-secrets` secret) and `VITE_SENTRY_DSN` when building the web app. Only errors are sent, with no
personal data, cookies, headers or bodies, and no performance traces (`SENTRY_TRACES_SAMPLE_RATE` is 0).

## Not yet

- Prometheus and Grafana in QA. The Java pods already carry the `prometheus.io/*` scrape annotations.
- Alertmanager to send the alerts by mail or to n8n.
