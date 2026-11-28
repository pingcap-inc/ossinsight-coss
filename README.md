# ossinsight-coss

COSS VC Data and OSSInsight Cross Analysis

## Update COSS VC Data

Just update [this table](src/main/resources/data/coss_invest.csv) in a PR. If this PR merged, data will update automatically.

The build validates the complete funding CSV before packaging. Keep the column header and use unique positive IDs. Quote fields containing commas, quotes or line breaks with standard CSV quoting. Dates use `yyyy-MM-dd HH:mm:ss`. A malformed or unavailable dataset disables funding import for that release. The config endpoint returns HTTP 503 and existing database-backed endpoints continue serving the last imported data.

Technically, we used some CD pipelines on a server. So, updating this table is enough to let data updated.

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
