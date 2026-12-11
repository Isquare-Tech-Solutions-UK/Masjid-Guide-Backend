# Deploying MasjidGuide 2.0 with Portainer (GitOps)

Everything the server runs for masjidguide.com is defined in this folder. Portainer pulls it
from Git; a change is a pull request, then **Pull and redeploy** on the stack, by hand. No scripts on
the server.

| Portainer stack | Branch | Compose file | Env vars |
| --- | --- | --- | --- |
| `masjid-guide-proxy` | `main` | `deploy/proxy/docker-compose.yml` | `CLOUDFLARE_API_TOKEN`, `CERT_EMAIL` |
| `masjid-guide-uat` | `dev` | `deploy/app/docker-compose.yml` | `deploy/app/uat.env.example` (fill in the blanks) |
| `masjid-guide-prod` | `main` | `deploy/app/docker-compose.yml` | `deploy/app/prod.env.example` (fill in the blanks) |

Every stack updates **manually only** (no GitOps polling): nothing changes on the server until
someone clicks **Pull and redeploy**.

### Release flow

1. Merge work into `dev`. To try it on UAT: wait for the Dev build images, then redeploy
   `masjid-guide-uat` with **Re-pull image** on.
2. When UAT is good, run each repo's **Release** workflow for versioned images, then open a
   `dev` -> `main` PR that sets the PROD `*_TAG` values to those versions.
3. Merge it and **Pull and redeploy** `masjid-guide-prod`. Roll back by setting the old tags.

Proxy route changes take the same path (`dev` -> `main`, then redeploy the proxy), since one
bad route can take PROD down too.

`masjid-guide-storage` (MinIO) and `masjid-guide-secrets` (Infisical) are unchanged.

## Hostnames

| Host | UAT | PROD | Goes to |
| --- | --- | --- | --- |
| API (apps, TV, Stripe) | `api.uat.masjidguide.com` | `api.masjidguide.com` | backend |
| Admin console | `admin.uat.masjidguide.com` | `admin.masjidguide.com` | admin (`/api/` to backend) |
| MG Console (our team) | `console.uat.masjidguide.com` | `console.masjidguide.com` | console (`/api/` to backend) |
| Product site | `uat.masjidguide.com` | `masjidguide.com` (`www` redirects) | branding |
| Masjid websites | `{slug}.uat.masjidguide.com` | `{slug}.masjidguide.com` | pages (`/api/` to backend) |
| Images | `s3.masjidguide.com` | same | shared MinIO |

DNS is on Cloudflare (nameservers changed from GoDaddy; the domain is still registered there),
all records **DNS only**: `@`, `*` and `*.uat` point at the server, `www` is a CNAME to `@`.
A new masjid needs no DNS, certificate or nginx change.

## Certificates

The `certbot` service in the proxy stack holds one certificate, `masjidguide-wildcard`, for
`masjidguide.com`, `*.masjidguide.com` and `*.uat.masjidguide.com`, in the Docker volume
`masjidguide-letsencrypt`. It checks twice a day and renews 30 days before expiry, proving
ownership with a temporary TXT record it creates through the Cloudflare API. nginx reloads every
6 hours to pick up a renewed certificate. To add a name, edit `CERT_DOMAINS` and redeploy.

Check it: Portainer > Containers > `masjidguide-certbot` > Logs.

## Creating a Git stack in Portainer

1. Stacks > **Add stack** > **Repository**.
2. Repository URL `https://github.com/Isquare-Tech-Solutions-UK/Masjid-Guide-Backend`,
   reference `refs/heads/<branch>` and compose path from the table above.
3. **Authentication** on: a GitHub fine-grained token with read-only *Contents* on this repo.
4. For the proxy stack only: turn on **Enable relative path volumes** (it mounts `./nginx`).
5. Leave **GitOps updates** off.
6. Environment variables: paste the stack's env from the table, then **Deploy the stack**.


## First start of an app stack

The database starts empty. Its first start creates the app's own role `masjidguide` (not a
superuser, so Postgres row-level security applies) with `SPRING_DATASOURCE_PASSWORD`.

Each stack has its own Infisical project, so neither can read the other's secrets:
`masjidguide-uat` (environment `uat`) and `masjidguide-prod` (environment `prod`), path `/`.
Each has a machine identity of the same name with the Viewer role on its project only; its
client ID and a client secret go in the stack's `INFISICAL_CLIENT_ID` / `INFISICAL_CLIENT_SECRET`.

Every secret lives in Infisical. The stack's own variables hold only settings and the
identity's client ID and secret. On each deploy the one-shot `secrets` service copies the three
values the database and pages need (`DB_ROOT_PASSWORD`, `SPRING_DATASOURCE_PASSWORD`,
`MEMBER_API_KEY`) into private volumes; the backend reads Infisical itself. The two database
passwords are only applied when the database is first created: changing them later in Infisical
also needs `ALTER ROLE` in the database. In the project, set:

- `SPRING_DATASOURCE_URL=jdbc:postgresql://masjid-<STACK_NAME>-db:5432/masjid_app`
- `SPRING_DATASOURCE_USERNAME=masjidguide`, `SPRING_DATASOURCE_PASSWORD`
- `DB_ROOT_PASSWORD`: the `postgres` superuser, used only by the database container
- `JWT_SECRET`, `MEMBER_API_KEY`, `ENCRYPTION_MASTER_KEY`,
  `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`, `FIREBASE_SERVICE_ACCOUNT_JSON`, `SPRING_MAIL_*`
- `APP_BOOTSTRAP_STAFF_EMAIL`, `APP_BOOTSTRAP_STAFF_PASSWORD`: the first iSquare staff login,
  created on first start if missing

### Email (Brevo)

Password resets, admin invitations and account notices go out over SMTP through
Brevo (free plan: 300 emails a day). `application.yml` already sets port 587,
SMTP login and STARTTLS, so each Infisical environment needs only:

- `SPRING_MAIL_HOST=smtp-relay.brevo.com`
- `SPRING_MAIL_USERNAME`: the SMTP login from Brevo's **SMTP & API** settings, **SMTP** tab
- `SPRING_MAIL_PASSWORD`: an SMTP key from the same tab (not an API key)
- `APP_EMAIL_FROM` (optional): defaults to `Masjid Guide <no-reply@masjidguide.com>`

Before the first send, authenticate `masjidguide.com` under Brevo's **Senders, Domains &
Dedicated IPs** by adding the DNS records it lists (DKIM, and a DMARC record if there is none),
so mail isn't sent to spam. Without `SPRING_MAIL_HOST` the backend only logs each email, which
is what local and CI runs do. Any other SMTP provider works the same way.

Secrets from Infisical override the stack's own environment, so don't put `MINIO_BUCKET`,
`FRONTEND_URL` or other per-stack settings there.

Create the stack's MinIO bucket (`masjid-uat` / `masjid-prod`) with anonymous download.
