-- MG-189: "Book a demo" on masjidguide.com. A masjid books a 20-minute call
-- in one of the offered slots; a slot can be booked once.
CREATE TABLE demo_bookings (
    id          uuid PRIMARY KEY,
    starts_at   timestamptz NOT NULL UNIQUE,
    name        varchar(80)  NOT NULL,
    email       varchar(160) NOT NULL,
    masjid_name varchar(120) NOT NULL,
    town        varchar(80)  NOT NULL,
    phone       varchar(40),
    topics      varchar(300),
    created_at  timestamptz NOT NULL
);
