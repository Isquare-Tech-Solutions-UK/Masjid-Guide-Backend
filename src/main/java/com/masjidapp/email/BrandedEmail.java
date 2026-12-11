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
    private static final String FONT = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif";

    private BrandedEmail() {
    }

    /** One labelled value in a details box; {@code code} shows it in a fixed-width font. */
    public record Detail(String label, String value, boolean code) {
    }

    /** The login our team hands a new masjid admin (MG Console onboarding and password resets). */
    public static String loginDetails(String firstName, String masjidName, String signInUrl, String username,
                                      String temporaryPassword, int validDays) {
        String body = paragraph("Assalamu alaikum " + firstName + ",")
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
        return layout("Your admin login for " + masjidName + " is ready", body);
    }

    // ------------------------------------------------------------------ layout

    static String layout(String preheader, String bodyHtml) {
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
                        You are getting this email because the Masjid Guide team set up an admin login for you.
                        <br><br>&copy; Masjid Guide &middot; iSquare Tech Solutions
                      </td></tr>
                    </table>
                  </td></tr>
                </table>
                </body>
                </html>
                """.formatted(CANVAS, esc(preheader), LOGO_CID, GOLD, FONT, INK, bodyHtml, MUTED);
    }

    static String paragraph(String text) {
        return "<p style=\"margin:0 0 16px;font-size:15px;line-height:24px;\">" + esc(text) + "</p>";
    }

    static String heading(String text) {
        return "<p style=\"margin:28px 0 8px;font-size:15px;line-height:22px;font-weight:600;color:" + INK + ";\">"
                + esc(text) + "</p>";
    }

    static String note(String text) {
        return "<p style=\"margin:24px 0 0;padding-top:16px;border-top:1px solid " + LINE + ";font-size:13px;"
                + "line-height:20px;color:" + MUTED + ";\">" + esc(text) + "</p>";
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

    private static String stripScheme(String url) {
        return url.replaceFirst("^https?://", "");
    }

    private static String esc(String text) {
        return text == null ? "" : HtmlUtils.htmlEscape(text);
    }
}
