-- MG-189: "Local businesses — coming soon" on masjidguide.com. A business
-- leaves its details to hear when the Local tab opens near its masjid.
CREATE TABLE local_business_interest (
    id             uuid PRIMARY KEY,
    business_name  varchar(120) NOT NULL,
    email          varchar(160) NOT NULL,
    nearest_masjid varchar(120) NOT NULL,
    what_they_do   varchar(160),
    created_at     timestamptz  NOT NULL
);
