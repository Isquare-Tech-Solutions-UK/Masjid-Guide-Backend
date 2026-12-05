# Multi-tenancy (2.0)

From 2.0 one backend and one database serve every masjid. Each masjid is a row
in `masjids`; every masjid-owned table carries a `masjid_id`.

## Which masjid a request is for

`TenantResolutionFilter` decides, first match wins:

| Source | Used by | Notes |
|---|---|---|
| `masjid_id` claim in the admin JWT | Console | Set at login. A header or subdomain naming another masjid gets `403 MASJID_MISMATCH`. A 1.0 token without the claim gets `401 TOKEN_WITHOUT_MASJID`. |
| `/webhooks/stripe/{masjidId}` | Stripe | Each masjid registers this URL in its own Stripe dashboard. |
| `X-Masjid-Id` header (id or slug) | Mobile, TV, website builds | |
| Host `{slug}.masjidguide.com` | Console and website on a masjid subdomain | Reserved labels (`www`, `api`, `admin`, ...) are not masjids. |
| `app.tenancy.default-slug` | 1.0 app builds | Empty by default: such requests get `400 MASJID_REQUIRED`. |

`/member/**`, `/admin/**` and `/webhooks/**` need a masjid. An unknown masjid is
`404 MASJID_NOT_FOUND`; a suspended one is `403 MASJID_SUSPENDED`.

Admins are global (`admin_users`) and linked to masjids through
`admin_masjid_memberships`. Login and refresh only succeed for a masjid the
admin belongs to, and the token is bound to it.

## How the data is kept apart

Two layers, so one mistake does not leak data:

1. **Hibernate** - every masjid-owned entity has a `@TenantId masjidId`.
   Hibernate fills it on insert and adds `masjid_id = ?` to every query.
2. **Postgres row-level security** - the baseline migration forces RLS on all
   masjid-owned tables. The app sets `app.masjid_id` (and `app.rls_bypass`
   for root work) on every connection it hands out, so native SQL and
   anything Hibernate misses are filtered too.

`TenantContext` holds the current masjid per thread:

- `runAs(masjidId, work)` - work for one masjid (schedulers use it per masjid).
- `runAsRoot(work)` - platform-wide work with no filter (migrations, listing
  masjids). Keep it small.
- Nothing set - masjid-owned tables return nothing and writes fail.

## Deployment requirements

- **The database user must not be a superuser.** Superusers skip RLS. Create
  an owner role for the app, for example:

  ```sql
  CREATE ROLE masjidguide LOGIN PASSWORD '...';
  CREATE DATABASE masjid_app OWNER masjidguide;
  ```

- **The 2.0 baseline replaces all 1.0 migrations.** The 1.0 data is test data
  and is not migrated: drop and recreate the database (or its `public`
  schema) before the first 2.0 deploy, or Flyway will refuse to start.
- `DDL_AUTO` defaults to `validate`. Do not set it to `update`.
- New settings: `APP_TENANCY_BASE_DOMAIN`, `APP_TENANCY_DEFAULT_SLUG`, and the
  optional `APP_BOOTSTRAP_ADMIN_EMAIL` / `_PASSWORD` / `_MASJID_SLUG`, which
  create a first admin on a fresh database.

## Storage and jobs

- Uploaded files go under `masjids/{masjidId}/...` in the bucket, and deletes
  ignore keys outside the current masjid's prefix.
- `ScheduledAnnouncementJob` runs every minute and sends each masjid's due
  scheduled announcements, using the masjid's own time zone.

## Not in this change

- Push topics are still global (`announcements`, `events`): per-masjid topics
  come with read counts in MG-180, together with the app change.
- Creating masjids and their admins from a staff tool is MG-178.

## Tests

`MultiTenancyIntegrationTest` runs against a real Postgres as a non-superuser
role (see `src/test/resources/application-test.yml`):

```sql
CREATE ROLE app LOGIN PASSWORD 'app';
CREATE DATABASE masjid_app_test OWNER app;
```

```bash
mvn verify
```
