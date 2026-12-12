# Multi-tenancy (2.0)

From 2.0 one backend and one database serve every masjid. Each masjid is a row
in `masjids`; every masjid-owned table carries a `masjid_id`.

## Which masjid a request is for

`TenantResolutionFilter` decides, first match wins:

| Source | Used by | Notes |
|---|---|---|
| `masjid_id` claim in the admin JWT | Console | Set at login. A header or subdomain naming another masjid gets `403 MASJID_MISMATCH`. A 1.0 token without the claim gets `401 TOKEN_WITHOUT_MASJID`. |
| `/webhooks/stripe/{masjidId}` | Stripe | Legacy: a masjid still on keys saved before Stripe Connect registered this URL in its own Stripe dashboard. |
| `/webhooks/stripe/connect` | Stripe Connect | Names no masjid: the controller finds it from the event's `account` (`masjid_settings.stripe_account_id`). |
| `X-Masjid-Id` header (id or slug) | Mobile, TV, website builds | |
| Host `{slug}.masjidguide.com` | Console and website on a masjid subdomain | Reserved labels (`www`, `api`, `admin`, ...) are not masjids. |
| `app.tenancy.default-slug` | 1.0 app builds | Empty by default: such requests get `400 MASJID_REQUIRED`. |

`/member/**`, `/admin/**` and `/webhooks/**` need a masjid. An unknown masjid is
`404 MASJID_NOT_FOUND`; a suspended one is `403 MASJID_SUSPENDED`.

Admins are global (`admin_users`) and linked to masjids through
`admin_masjid_memberships`. Login and refresh only succeed for a masjid the
admin belongs to, and the token is bound to it.

### The shared console (admin.masjidguide.com)

Every masjid's admins use one console at `admin.masjidguide.com` (`admin`
is a reserved subdomain, so the host names no masjid). Sign-in picks the
masjid from the admin's account:

- One active masjid: the admin lands on it.
- Several: `409 MASJID_CHOICE_REQUIRED` with `error.details.masjids`; the
  console asks which one and signs in again with `masjidId` in the body.
- The login, refresh, refresh-cookie and token all carry the masjid
  (`data.masjid` = id, slug, name). Refresh tokens store it (`refresh_tokens.masjid_id`).
- Login, refresh, logout, forgot and reset password need no masjid in the
  request. On a masjid's own address or with `X-Masjid-Id` they still work and
  are limited to that masjid.

### Apps and TVs on one platform address

The mobile app and the TV call one API address and name their masjid with
`X-Masjid-Id` (id or slug). Each masjid's mobile app is built with its masjid
id. A TV learns its masjid by pairing:

1. `POST /member/tv/pairing` (member API key, no masjid) returns a 6-character
   `code` to show on screen and a secret `pollToken`. The code lasts 10 minutes.
   Codes avoid look-alike characters (no 0/O, 1/I/L, 5/S).
2. An admin enters the code in the console: `POST /admin/tv/pair {code}` links
   it to their masjid (spaces, dots and lower case are accepted).
3. The TV polls `GET /member/tv/pairing/status` with `X-Pairing-Token: <pollToken>`
   until `paired` is true, then stores `masjid.id` and sends it as `X-Masjid-Id`.

Pairings live in `tv_pairings` (global, only a SHA-256 of the poll token).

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
- **2.0 starts with no masjids.** Every masjid is created through staff
  onboarding (below). V1 seeded "Masjid Abu Bakar"; V5 removes it again
  wherever nothing has been published for it.
- New settings: `APP_TENANCY_BASE_DOMAIN`, `APP_TENANCY_DEFAULT_SLUG` (empty
  by default: requests that name no masjid are refused), and the optional
  `APP_BOOTSTRAP_ADMIN_EMAIL` / `_PASSWORD` / `_MASJID_SLUG`, which add an
  admin to a masjid that already exists (all three must be set).

## Storage and jobs

- Uploaded files go under `masjids/{masjidId}/...` in the bucket, and deletes
  ignore keys outside the current masjid's prefix.
- `ScheduledAnnouncementJob` runs every minute and sends each masjid's due
  scheduled announcements, using the masjid's own time zone.

## Onboarding (MG-178)

iSquare staff onboard masjids through `/staff/**`:

| Call | What it does |
|---|---|
| `POST /staff/auth/login` | Staff token (30 minutes, no refresh). Only `admin_users.is_platform_staff` accounts. |
| `GET /staff/masjids` | Every masjid. |
| `POST /staff/masjids` | Creates the masjid, its settings, the default donation causes and its first admin, then emails the admin a 7-day link to choose a password. |
| `POST /staff/masjids/{id}/status` | `active` or `suspended`. |
| `POST /staff/masjids/{id}/invite` | Sends an admin a new invitation link. |

A staff token works only under `/staff/**`; on a masjid's admin pages it gets
`403 STAFF_TOKEN_NOT_FOR_MASJID`. A masjid admin's token gets 403 under
`/staff/**`. Staff actions on a masjid go to that masjid's audit log.

Admins reset their own password with `POST /admin/auth/forgot-password` and
`POST /admin/auth/reset-password` on their masjid's address. Links are
one-time, last one hour (reset) or 7 days (invite), and only their SHA-256
is stored. Setting a password signs out every session.

Email goes through any SMTP provider (`SPRING_MAIL_*`). Without
`SPRING_MAIL_HOST` emails are only logged. Links point at
`APP_CONSOLE_URL` (default `https://admin.masjidguide.com`).
`APP_BOOTSTRAP_STAFF_EMAIL` / `_PASSWORD` create the first staff account.

Open-session-in-view stays on except under `/staff/**`
(`OpenSessionInViewConfig`): Hibernate fixes a session's masjid when it opens,
and staff work needs fresh root sessions.

## Not in this change

- Push topics are still global (`announcements`, `events`): per-masjid topics
  come with read counts in MG-180, together with the app change.
- The staff screen in the Console comes with MG-182.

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

## Push notifications and read counts (MG-180)

Every push goes to a masjid's own topics, `m-{masjidId}-announcements`,
`m-{masjidId}-events` and `m-{masjidId}-prayer-updates` (`PushTopic`), so a
send never reaches another masjid's app.

| Call | What it does |
|---|---|
| `PUT /member/devices/{installationId}` | Body `{fcmToken, platform: android\|ios, appVersion}`. Saves the install's token for the masjid (call again when the token changes) and answers with the topics to subscribe to. |
| `DELETE /member/devices/{installationId}` | Forgets the install. |
| `GET /member/devices/topics` | The masjid's topics. |
| `POST /member/announcements/{id}/open` | Header `X-Installation-Id`. Records that the install opened a sent announcement; counted once per install. |

`installationId` is a random id (8 to 64 letters, digits, `-`, `_`) that the
app creates once and keeps. Admin announcement responses carry `readCount`,
the number of installs that opened it; member responses never do.
## Donations per masjid (MG-181, Stripe Connect MG-223)

Each masjid takes donations on its own Stripe account, connected to the
Masjid Guide platform with **Stripe Connect** (Standard accounts, OAuth).
We store only the account id (`acct_...`), never a masjid's keys, and
donations are **direct charges** on that account: Stripe's fee comes out of
the masjid's account and there is no platform fee.

1. An owner presses Connect with Stripe: `POST /admin/settings/stripe/connect`
   answers with Stripe's page (`url`), carrying a one-time `state` (30 minutes,
   only its SHA-256 is kept on `masjid_settings`).
2. They sign in to their existing Stripe account, or create one, and Stripe
   sends them back to `{APP_CONSOLE_URL}/stripe/callback?code=...&state=...`
   (or `STRIPE_CONNECT_REDIRECT_URL`).
3. The dashboard posts both to `POST /admin/settings/stripe/connect/complete`,
   which exchanges the code for the account id, reads whether the account can
   take payments (`charges_enabled`) and its name, and **deletes any keys
   saved before Connect**. An account already connected to another masjid is
   refused.
4. `DELETE /admin/settings/stripe` disconnects (and deauthorizes the account).

`GET /admin/settings/stripe` gives `method` (`connect`, `keys` or null),
`accountId`, `accountName`, `chargesEnabled`, `reconnectNeeded` and
`canManage` (owners). No endpoint takes keys any more.

The app and website get the platform's publishable key and the masjid's
`stripeAccountId` (from `GET /member/stripe/publishable-key` and the donate
response) and must start Stripe with that account
(`Stripe.stripeAccountId` in Flutter, `loadStripe(pk, { stripeAccount })`).

One platform webhook endpoint, `{APP_PUBLIC_API_URL}/webhooks/stripe/connect`,
listens to "events on connected accounts": the three `payment_intent.*`
events, `account.updated` (keeps `charges_enabled` and the name up to date)
and `account.application.deauthorized` (forgets the account).

**Masjids still on saved keys** (from before MG-223) keep taking donations
with them, and their own `/webhooks/stripe/{masjidId}` endpoint, until an
owner connects with Stripe; Donations & bank asks them to.

Every intent names its masjid in its metadata (`masjidId`), and a webhook
ignores intents of another masjid.

Settings (all needed for Connect; without them Connect is offered as "not
switched on yet"): `STRIPE_SECRET_KEY`, `STRIPE_PUBLISHABLE_KEY`,
`STRIPE_CONNECT_CLIENT_ID` (`ca_...`, Connect → Settings → OAuth, with the
callback URL above added as a redirect URI), `STRIPE_CONNECT_WEBHOOK_SECRET`.

## Owner and admin roles (MG-223)

`admin_masjid_memberships.role` is `owner` or `admin`. Only owners connect or
disconnect Stripe, change the bank details (`POST /admin/settings/payment`),
invite, re-invite and remove admins, and change roles
(`PUT /admin/account/admins/{id}/role {role}`); anyone else gets
`403 OWNER_ONLY`. A masjid always keeps at least one owner: the last owner
can't be removed or step down. The admin our team creates with a masjid is
its owner, and V34 made the first admin of every existing masjid its owner.
Invites take an optional `role` (default `admin`). Login, `/admin/auth/me`
(`masjidRole`) and `/admin/account` (`me.role`, `admins[].role`) say who is
what.

## Prayer timetable import (MG-186)

An admin fills in one row per day and uploads the CSV:

- `GET /admin/prayer-times/import/template` downloads the columns and one
  example day: `date`, `fajr_start`, `fajr_jamaah`, `sunrise`, then start and
  Jama'ah for zuhr, asr, maghrib and isha, `hijri_date`, and up to three
  Jumu'ah slots (`jumuah_N_khutbah`, `jumuah_N_jamaah`). Sunrise, the Hijri
  date and Jumu'ah are optional.
- Dates may be `2026-12-05` or `05/12/2026`; times `13:15` or `1:15 pm`.
  Headers are matched loosely (Dhuhr, Jamat, Athan and so on), a semicolon file
  from Excel works, and a file holds at most 1,100 days.
- `POST /admin/prayer-times/import/preview` (multipart `file`) checks every row
  and answers with the problems by row number, the first and last date, and how
  many days are new or would be overwritten. It saves nothing.
- `POST /admin/prayer-times/import` saves every day, overwriting days already
  saved (past and future), in one transaction, and sends one push on the
  masjid's prayer-updates topic. If any row has a problem nothing is saved and
  the answer is 400 `TIMETABLE_INVALID` with `error.details.problems`.

## Repeating events (MG-186)

`POST /admin/events` takes a repeat rule: `repeat` (none, daily, weekly,
monthly), `repeatInterval` (every N, up to 12), `repeatDays` (weekly, e.g.
`MON,FRI`, must include the event's own weekday), `repeatMonthlyBy` (`date`
for the 15th, `weekday` for the first Friday; the 5th means last), and an
optional end: `repeatUntil` (at most two years ahead) or `repeatCount` (2 to
200, including the first). With no end it repeats until deleted.

The rule is an `event_series` row. Every occurrence is an ordinary `events`
row with `series_id`, so lists, channels, notifications and the TV need no
change, and each occurrence can be edited, cancelled or notified on its own.
Occurrences are made about six months ahead (`EventSeriesService.HORIZON_DAYS`);
`EventSeriesJob` runs daily (`app.scheduler.event-series-cron`) and copies the
series' latest occurrence onto each new day, at the same time and length.

- `PUT /admin/events/{id}` changes one occurrence; with `applyToFollowing=true`
  it also changes every later one. A new time moves each to that time on its
  own day.
- `DELETE /admin/events/{id}?andFollowing=true` deletes it and every later
  occurrence and ends the series.
- Occurrences share image files, so a replaced image is deleted only when no
  event shows it any more.
- Responses carry `repeat` (`seriesId`, `frequency`, `interval`, `days`,
  `monthlyBy`, `until`, `count`), null for a one-off event.

## Cancelling an event (MG-186)

`POST /admin/events/{id}/cancel` with an optional JSON body
`{"reason": "...", "notifyMembers": true, "andFollowing": false}` marks the
event `cancelled` with `cancelledAt` and `cancelReason` (at most 500
characters). The event is kept. A published event shown in the app gets one
push on the masjid's events topic: "Cancelled: {title}", with data
`type=event_cancelled` and `id`. With `andFollowing` on an occurrence of a
repeating event, it and every later occurrence are cancelled with one push,
and the series ends. An event already cancelled, completed or over answers 400.

Member lists include events cancelled after publishing, with their status and
reason (`includeCancelled=false` leaves them out); `GET /member/events/{id}`
shows them too. Upcoming lists now come soonest first and past
lists latest first. They were sorted by creation time, which put a repeating
event's later occurrences first.

## Jumu'ah times (MG-186)

A Friday can have up to five Jumu'ah slots,
`[{"khutbah":"12:45","jamah":"13:15","label":"English"}, ...]`: Jama'ah is
required, khutbah and a label (at most 40 characters) are optional. Slots are
checked and sorted by Jama'ah on every prayer-times write, and only Fridays may
have them. `begins` is accepted as another name for `khutbah` (the console
sent it before). The CSV import drops them from other days, since many timetables
repeat the columns on every row.

`GET/PUT /admin/settings/jumuah` holds the masjid's standing times
(`masjids.jumuah_times`, `{"slots": [...]}`), used for any Friday whose own
row has none. Member responses show a Friday's own times, else the standing
ones. `GET /member/prayer-times/today` adds `nextJumuah`: this Friday (today
when it is Friday) or the next, with `slots` and `source` (`timetable` or
`standing`), so the app and the TV can show the Jumu'ah line every day.

## Event reminders (MG-186)

`EventReminderJob` runs every five minutes (`app.scheduler.event-reminders-cron`)
and, for each active masjid in its own time zone, finds published events
starting within the next 12 hours that have had no reminder
(`events.reminder_sent_at`). Each gets one push on the masjid's events topic:
the event title, "Today at 7:00 pm · Main hall", and data
`type=event_reminder`, `id`. Events not shown in the app, and events whose
notification went out in the last 12 hours, are marked without a push. Moving
an event to a new time clears the mark, so members are reminded of the new
time. Occurrences of a repeating event are each reminded.
