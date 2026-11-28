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

To trigger a monthly data refresh manually:

```bash
curl -X POST -H "X-Admin-Token: $COSS_ADMIN_TOKEN" http://localhost:8080/manually
```

## Data Visualize and Output

- [Dashboard](https://meta.gharchive.live/public/dashboard/edb8aa5b-2c4e-465d-8aec-541594df5b83)
- [COSS VC Data (JSON)](http://50.112.156.107:8080/coss/all)
- [COSS Daily GitHub Data (CSV)](http://50.112.156.107:8080/daily/csv)
- [COSS Monthly GitHub Data (CSV)](http://50.112.156.107:8080/monthly/csv)

The funding JSON and daily/monthly CSV exports accept zero-based `page` and
`size` parameters. The default is 500 rows and the maximum is 1,000. Follow
the HTTP `Link` header with relation `next` to retrieve subsequent pages.
Rows are ordered by their primary key. Each CSV page includes its header.
