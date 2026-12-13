package com.masjidapp.email;

import org.springframework.web.util.HtmlUtils;

import java.util.List;

/**
 * The Masjid Guide email layout: logo, a white card, and a footer. Built from
 * tables with inline styles, which is what Gmail, Outlook and Apple Mail all
 * render the same way. The logo is the inline image {@link #LOGO_CID}, which
 * {@link SmtpEmailService} attaches (SVG and remote images are often blocked).
 *
 * <p>Every value passed in is escaped here; callers pass plain text.
 */
public final class BrandedEmail {

    /** Content-ID of the inline logo, {@code cid:masjid-guide-logo}. */
    public static final String LOGO_CID = "masjid-guide-logo";
    /** Classpath location of the logo PNG (382 x 72, shown at half size). */
    public static final String LOGO_RESOURCE = "email/masjid-guide-logo.png";

    // Brand colours from the Masjid Guide lockup.
    private static final String TEAL = "#0E4F55";
    private static final String INK = "#14212B";
    private static final String GOLD = "#E8A33D";
    private static final String MUTED = "#5B6670";
    private static final String CANVAS = "#F4F6F7";
    private static final String LINE = "#E3E7EA";
    private static final String GOLD_TINT = "#FDF4E6";
    private static final String FONT = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif";

    private BrandedEmail() {
    }

    /** One labelled value in a details box; {@code code} shows it in a fixed-width font. */
    public record Detail(String label, String value, boolean code) {
    }

    // Why the reader got the email, shown in the footer.
    static final String WHY_LOGIN = "You are getting this email because the Masjid Guide team set up an admin login for you.";
    static final String WHY_ADMIN = "You are getting this email because you have an admin account on Masjid Guide.";
    static final String WHY_DEMO = "You are getting this email because you booked a call with the Masjid Guide team.";
    static final String WHY_TEAM = "Sent to the Masjid Guide team from the masjidguide.com website.";

    /** The login our team hands a new masjid admin (MG Console onboarding and password resets). */
    public static String loginDetails(String firstName, String masjidName, String signInUrl, String username,
                                      String temporaryPassword, int validDays) {
        String body = greeting(firstName)
                + paragraph(masjidName + " is now set up on Masjid Guide. Here is your admin login for MG Dashboard, "
                + "where you run your masjid's app, website and TV screens from one place.")
                + details(List.of(
                new Detail("Sign in at", stripScheme(signInUrl), false),
                new Detail("Username", username, true),
                new Detail("Temporary password", temporaryPassword, true)))
                + button("Sign in to MG Dashboard", signInUrl)
                + heading("What happens next")
                + steps(List.of(
                "Sign in with the username and temporary password above.",
                "Choose your own password. The temporary one then stops working.",
                "Follow the short set-up to get your app, website and TV screens ready."))
                + note("The temporary password works for " + validDays + " days. If it runs out, ask the Masjid Guide "
                + "team for a new one, or use Forgot password on the sign-in page.");
        return layout("Your admin login for " + masjidName + " is ready", body, WHY_LOGIN);
    }

    /** An invitation to a new admin: they choose a password from the link. */
    public static String invite(String name, String masjidName, String link, String signInUrl, int validDays) {
        String body = greeting(name)
                + paragraph("An admin account has been created for you to manage " + masjidName + " on Masjid Guide. "
                + "MG Dashboard is where you run your masjid's app, website and TV screens from one place.")
                + button("Choose your password", link)
                + linkFallback(link)
                + heading("What happens next")
                + steps(List.of(
                "Choose your password with the button above.",
                "Sign in at " + stripScheme(signInUrl) + " with your email and new password.",
                "Find " + masjidName + " ready for you in MG Dashboard."))
                + note("The link works for " + validDays + " days. If it runs out, open it anyway: you can send yourself a new one there.");
        return layout("You've been invited to manage " + masjidName, body, WHY_ADMIN);
    }

    /** An admin who already has a login was added to another masjid. */
    public static String addedToMasjid(String name, String addedBy, String masjidName, String signInUrl) {
        String body = greeting(name)
                + paragraph(addedBy + " added you as an admin of " + masjidName + " on Masjid Guide. "
                + "You already have a login, so there's no new password to choose.")
                + button("Sign in to MG Dashboard", signInUrl)
                + heading("Find " + masjidName)
                + steps(List.of(
                "Sign in with your usual email and password.",
                "Choose " + masjidName + " from the list of your masjids.",
                "Already signed in? Open the menu with your name and switch to " + masjidName + "."))
                + note("One login works for every masjid you manage.");
        return layout("You can now manage " + masjidName, body, WHY_ADMIN);
    }

    /** A forgotten-password link. */
    public static String resetPassword(String name, String accountName, String link, int validMinutes) {
        String body = greeting(name)
                + paragraph("Someone asked to reset the password for your " + accountName + " account.")
                + button("Choose a new password", link)
                + linkFallback(link)
                + note("The link works for " + validMinutes + " minutes. If this wasn't you, ignore this email: "
                + "your password stays the same.");
        return layout("Reset your " + accountName + " password", body, WHY_ADMIN);
    }

    /** Confirms a password change made from My account. */
    public static String passwordChanged(String name, String signInUrl) {
        String body = greeting(name)
                + paragraph("Your Masjid Guide password was just changed, and you were signed out on your other devices.")
                + callout("If this wasn't you, reset your password straight away from the sign-in page and contact us.")
                + button("Go to the sign-in page", signInUrl);
        return layout("Your password was changed", body, WHY_ADMIN);
    }

    /** Sent to a new address: the admin confirms it before it replaces the old one. */
    public static String confirmNewEmail(String name, String link, String currentEmail, int validHours) {
        String body = greeting(name)
                + paragraph("Please confirm this is your new email for signing in to Masjid Guide.")
                + button("Confirm my new email", link)
                + linkFallback(link)
                + note("The link works for " + validHours + " hours. Until you confirm, keep signing in with "
                + currentEmail + ".");
        return layout("Confirm your new email for Masjid Guide", body, WHY_ADMIN);
    }

    /** Sent to the old address once the new one is confirmed. */
    public static String emailChanged(String name, String newEmail) {
        String body = greeting(name)
                + paragraph("The email you sign in to Masjid Guide with has changed.")
                + details(List.of(new Detail("New sign-in email", newEmail, false)))
                + callout("If this wasn't you, contact us straight away.");
        return layout("Your Masjid Guide email has changed", body, WHY_ADMIN);
    }

    /** The morning check found days with no prayer times. */
    public static String prayerTimesMissing(String name, String masjidName, String title, String text,
                                            String dashboardUrl) {
        String body = greeting(name)
                + heading(title + " at " + masjidName)
                + paragraph(text)
                + button("Open MG Dashboard", dashboardUrl);
        return layout(title, body, WHY_ADMIN);
    }

    /** Confirms a demo call to the person who booked it. */
    public static String demoBooked(String name, String when, int minutes) {
        String body = greeting(name)
                + paragraph("Your call with the Masjid Guide team is booked.")
                + details(List.of(
                new Detail("When", when + " (UK time)", false),
                new Detail("How long", "About " + minutes + " minutes", false)))
                + heading("Before the call")
                + steps(List.of(
                "We'll email you the video link before the call.",
                "Bring your questions, and your committee."))
                + note("If the time no longer suits, reply to this email and we'll find another.");
        return layout("Your Masjid Guide call is booked for " + when, body, WHY_DEMO);
    }

    /** A notice for the Masjid Guide team (a demo booking, a sign-up from the website). */
    public static String teamNotice(String title, String intro, List<Detail> rows) {
        String body = heading(title) + paragraph(intro) + details(rows);
        return layout(title, body, WHY_TEAM);
    }

    // ------------------------------------------------------------------ layout

    static String layout(String preheader, String bodyHtml, String why) {
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="color-scheme" content="light">
                <title>Masjid Guide</title>
                </head>
                <body style="margin:0;padding:0;background:%1$s;">
                <div style="display:none;max-height:0;overflow:hidden;opacity:0;color:transparent;">%2$s</div>
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="background:%1$s;">
                  <tr><td align="center" style="padding:32px 16px;">
                    <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="max-width:560px;">
                      <tr><td style="padding:0 4px 20px;">
                        <img src="cid:%3$s" width="191" height="36" alt="Masjid Guide" style="display:block;border:0;outline:none;">
                      </td></tr>
                      <tr><td style="background:#FFFFFF;border-radius:16px;border-top:4px solid %4$s;padding:32px;font-family:%5$s;color:%6$s;">
                        %7$s
                      </td></tr>
                      <tr><td style="padding:20px 4px 0;font-family:%5$s;font-size:12px;line-height:18px;color:%8$s;">
                        Masjid Guide helps masjids run their app, website and TV screens from one place.<br>
                        %9$s
                        <br><br>&copy; Masjid Guide &middot; iSquare Tech Solutions
                      </td></tr>
                    </table>
                  </td></tr>
                </table>
                </body>
                </html>
                """.formatted(CANVAS, esc(preheader), LOGO_CID, GOLD, FONT, INK, bodyHtml, MUTED, esc(why));
    }

    static String paragraph(String text) {
        return "<p style=\"margin:0 0 16px;font-size:15px;line-height:24px;\">" + esc(text) + "</p>";
    }

    static String greeting(String name) {
        String first = firstName(name);
        return paragraph(first.isEmpty() ? "Assalamu alaikum," : "Assalamu alaikum " + first + ",");
    }

    static String heading(String text) {
        return "<p style=\"margin:28px 0 8px;font-size:15px;line-height:22px;font-weight:600;color:" + INK + ";\">"
                + esc(text) + "</p>";
    }

    static String note(String text) {
        return "<p style=\"margin:24px 0 0;padding-top:16px;border-top:1px solid " + LINE + ";font-size:13px;"
                + "line-height:20px;color:" + MUTED + ";\">" + esc(text) + "</p>";
    }

    /** A highlighted line for something the reader must act on (a change they didn't make). */
    static String callout(String text) {
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" "
                + "style=\"margin:8px 0 24px;\"><tr><td style=\"padding:14px 16px;background:" + GOLD_TINT + ";"
                + "border-left:4px solid " + GOLD + ";border-radius:8px;font-size:14px;line-height:22px;color:" + INK + ";\">"
                + esc(text) + "</td></tr></table>";
    }

    /** The link as text under a button, for mail apps that block buttons. */
    static String linkFallback(String url) {
        return "<p style=\"margin:12px 0 0;font-size:12px;line-height:18px;color:" + MUTED + ";\">"
                + "If the button doesn't work, copy this link into your browser:<br>"
                + "<a href=\"" + esc(url) + "\" style=\"color:" + TEAL + ";word-break:break-all;\">" + esc(url) + "</a></p>";
    }

    static String details(List<Detail> rows) {
        StringBuilder html = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" "
                + "cellspacing=\"0\" border=\"0\" style=\"margin:8px 0 24px;background:" + CANVAS + ";border-radius:12px;\">");
        for (int i = 0; i < rows.size(); i++) {
            Detail row = rows.get(i);
            String border = i == 0 ? "" : "border-top:1px solid " + LINE + ";";
            String valueStyle = row.code()
                    ? "font-family:'SFMono-Regular',Menlo,Consolas,monospace;font-size:15px;font-weight:600;letter-spacing:0.3px;"
                    : "font-size:15px;font-weight:600;";
            html.append("<tr><td style=\"padding:14px 16px;").append(border).append("\">")
                    .append("<div style=\"font-size:12px;line-height:16px;color:").append(MUTED).append(";\">")
                    .append(esc(row.label())).append("</div>")
                    .append("<div style=\"margin-top:4px;line-height:22px;color:").append(INK).append(";")
                    .append(valueStyle).append("\">").append(esc(row.value())).append("</div>")
                    .append("</td></tr>");
        }
        return html.append("</table>").toString();
    }

    static String button(String label, String url) {
        return "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 0 8px;\">"
                + "<tr><td style=\"border-radius:10px;background:" + TEAL + ";\">"
                + "<a href=\"" + esc(url) + "\" style=\"display:inline-block;padding:13px 24px;font-size:15px;"
                + "font-weight:600;line-height:20px;color:#FFFFFF;text-decoration:none;border-radius:10px;\">"
                + esc(label) + "</a></td></tr></table>";
    }

    static String steps(List<String> items) {
        StringBuilder html = new StringBuilder("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\">");
        for (int i = 0; i < items.size(); i++) {
            html.append("<tr><td valign=\"top\" style=\"padding:4px 12px 4px 0;\">")
                    .append("<div style=\"width:22px;height:22px;border-radius:11px;background:").append(TEAL)
                    .append(";color:#FFFFFF;font-size:12px;font-weight:600;line-height:22px;text-align:center;\">")
                    .append(i + 1).append("</div></td>")
                    .append("<td valign=\"top\" style=\"padding:4px 0;font-size:14px;line-height:22px;color:").append(INK)
                    .append(";\">").append(esc(items.get(i))).append("</td></tr>");
        }
        return html.append("</table>").toString();
    }

    /** "Yasir Ahmed" -> "Yasir"; blank stays blank. */
    static String firstName(String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        return name.trim().split("\\s+")[0];
    }

    private static String stripScheme(String url) {
        return url.replaceFirst("^https?://", "");
    }

    private static String esc(String text) {
        return text == null ? "" : HtmlUtils.htmlEscape(text);
    }
}
