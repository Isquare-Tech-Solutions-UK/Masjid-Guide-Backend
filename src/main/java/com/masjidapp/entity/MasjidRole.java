package com.masjidapp.entity;

/**
 * An admin's role at one masjid (MG-223). Owners alone connect Stripe, change
 * the bank details and manage the masjid's admins; admins run everything else.
 */
public enum MasjidRole {
    owner,
    admin
}
