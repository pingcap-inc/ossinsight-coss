# ossinsight-coss

COSS VC Data and OSSInsight Cross Analysis

## Update COSS VC Data

Submit changes to [the funding CSV](src/main/resources/data/coss_invest.csv) in a reviewed PR. Startup imports new IDs. Corrections and withdrawals require the reconciliation step below.

The build validates the complete funding CSV before packaging. Keep the column header and use unique positive IDs. Quote fields containing commas, quotes or line breaks with standard CSV quoting. Dates use `yyyy-MM-dd HH:mm:ss`. A malformed or unavailable dataset disables funding import for that release. The config endpoint returns HTTP 503 and existing database-backed endpoints continue serving the last imported data.

### Reconcile a reviewed funding change

Use the funding CSV from the last reconciled release as BEFORE.csv and the reviewed target release as AFTER.csv. Check their commit IDs against the deployment record. Drain older application versions before applying a withdrawal so they cannot restore a removed row at startup. Take a recoverable database backup. Use the same JVM timezone as the importer. The maintenance command opens its own connection without starting HTTP or scheduled imports.

Set `COSS_DB_HOST`, `COSS_DB_PORT` (default 4000), `COSS_DB_NAME`, `COSS_DB_USERNAME` and `COSS_DB_PASSWORD`. The JDBC client requires verified TLS using the JVM trust store. Plan needs SELECT. Apply needs SELECT, INSERT, UPDATE and DELETE on the funding table. Scope these privileges to the maintenance account.

```bash
java -jar target/ossinsight-coss-0.0.1-SNAPSHOT.jar reconcile-funding plan BEFORE.csv AFTER.csv
# After reviewing the IDs and actions:
java -jar target/ossinsight-coss-0.0.1-SNAPSHOT.jar reconcile-funding apply BEFORE.csv AFTER.csv
```

The plan prints proposed actions and IDs. Apply rechecks the live values while holding row locks and commits one transaction. A conflicting row aborts all changes. An already-applied change is skipped. Rows outside the reviewed change remain untouched. Preserve the command output with the release record and rerun the plan to verify zero changes. To revert, review a plan with the two snapshots reversed.

## Configuration

Copy [application.example.yaml](application.example.yaml) and provide secrets through environment variables:

- `COSS_GITHUB_TOKEN`: GitHub token used to fetch repository metadata
- `COSS_ADMIN_TOKEN`: enables the manual refresh endpoint
- `COSS_DB_USERNAME` / `COSS_DB_PASSWORD`: database credentials

Do not commit `application.yaml` or any token.

HTTP access and committed funding imports are written to the `coss.audit` logger. An HTTP event includes the server route, method, peer address, operator authentication outcome and HTTP status. Unknown paths share the label `unmatched`. Keep the standard log timestamp enabled and forward these logs to the deployment’s access-controlled log store. The peer may be the reverse proxy, and the configured shared operator credential identifies a role. Restrict access and retention according to the deployment’s policy.

The PM2 launcher requires HTTPS on port 8443. Install a certificate chain valid for the service hostname and its matching PKCS#8 key in `/home/ubuntu/config/tls/fullchain.pem` and `privkey.pem`. Restrict key access to the service account. Restart after renewal. Both PM2 and direct launches bind to loopback by default. Set `server.address` in the external application configuration only when a dedicated public HTTPS listener is intended. Before moving consumers from the previous HTTP listener, validate the certificate and a normal export from the new endpoint. Missing TLS material aborts production startup.

Set `COSS_BASE_URL` to the verified HTTPS service URL. To trigger a monthly data refresh manually:

```bash
curl --proto '=https' -X POST -H "X-Admin-Token: $COSS_ADMIN_TOKEN" "${COSS_BASE_URL:?Set the HTTPS service URL}/manually"
```

## Data Visualize and Output

- [Dashboard](https://meta.gharchive.live/public/dashboard/edb8aa5b-2c4e-465d-8aec-541594df5b83)
- Funding (JSON) at `/coss/all`
- Daily GitHub data (CSV) at `/daily/csv`
- Monthly GitHub data (CSV) at `/monthly/csv`

The funding JSON and daily/monthly CSV exports accept zero-based `page` and
`size` parameters. The default is 500 rows and the maximum is 1,000. Follow
the HTTP `Link` header with relation `next` to retrieve subsequent pages.
Rows are ordered by their primary key. Each CSV page includes its header.

The three paginated exports include a SHA-256 `Content-Digest` for the response body. Compare the digest after fetching through authenticated HTTPS. Keep response transformations disabled in downstream proxies or recompute the digest for the bytes the proxy sends.
