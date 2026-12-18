package ir.vigo.notification.delivery;

import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.ResourceBundle;

import com.ibm.icu.text.SimpleDateFormat;
import com.ibm.icu.util.TimeZone;
import com.ibm.icu.util.ULocale;

import static ir.vigo.notification.delivery.BrandedEmailLayout.escape;

public final class CoachApplicationEmailTemplate {
    private static final ResourceBundle.Control NO_LOCALE_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private CoachApplicationEmailTemplate() {}

    public static EmailContent render(String locale, Instant expiresAt, String registrationUrl, String rejectionReason) {
        boolean english = "en".equals(locale);
        boolean approved = expiresAt != null;
        var copy = ResourceBundle.getBundle("mail.coach-application",
                english ? Locale.ENGLISH : Locale.ROOT, NO_LOCALE_FALLBACK);
        String outcome = approved ? "approved" : "rejected";
        String subject = copy.getString(outcome + ".subject");
        String title = copy.getString(outcome + ".title");
        String body = copy.getString(outcome + ".body");
        String signature = copy.getString("signature");
        String text = title + "\n\n" + body;
        String details = "";
        if (approved) {
            String deadlineLabel = copy.getString("approved.deadline");
            String solar = deadline(expiresAt, english, "persian");
            String gregorian = deadline(expiresAt, english, "gregory");
            String linkLabel = copy.getString("approved.link");
            text += "\n\n" + deadlineLabel + "\n" + solar + " · " + gregorian + "\n\n" + linkLabel + "\n" + registrationUrl;
            details = approvalDetails(deadlineLabel, solar, gregorian, linkLabel, registrationUrl, english);
        } else if (!rejectionReason.isBlank()) {
            String reasonLabel = copy.getString("rejected.reason");
            String reason = rejectionReason.replace("\r\n", "\n").replace('\r', '\n');
            text += "\n\n" + reasonLabel + "\n" + reason;
            details = rejectionDetails(reasonLabel, reason);
        }

        return BrandedEmailLayout.render(locale, subject, copy.getString("category"), title, body,
                text, details, signature);
    }

    private static String deadline(Instant expiresAt, boolean english, String calendar) {
        var locale = ULocale.forLanguageTag((english ? "en" : "fa-IR") + "-u-ca-" + calendar
                + "-nu-" + (english ? "latn" : "arabext"));
        var format = new SimpleDateFormat("d MMMM y", locale);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Tehran"));
        return format.format(Date.from(expiresAt));
    }

    private static String approvalDetails(String label, String solar, String gregorian, String linkLabel,
            String url, boolean english) {
        return """
                <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" bgcolor="#f4f7ef" style="background-color:#f4f7ef;border:1px solid #dde6d5;border-radius:10px;">
                  <tr><td class="date-pad" style="padding:13px 16px 14px;">
                    <p style="margin:0 0 4px;color:#53634a;font-size:13px;line-height:1.6;font-weight:600;">%s</p>
                    <p class="dates" style="margin:0;color:#24321e;font-size:18px;line-height:1.6;font-weight:700;"><span style="white-space:nowrap;">%s</span> <span aria-hidden="true" style="color:#829370;">·</span> <span style="white-space:nowrap;">%s</span></p>
                  </td></tr>
                </table>
                <table role="presentation" cellspacing="0" cellpadding="0" style="margin-top:20px;">
                  <tr><td align="center" bgcolor="#1f4436" style="border-radius:9px;">
                    <a href="%s" style="display:inline-block;padding:11px 22px;border-radius:9px;color:#ffffff;background-color:#1f4436;font-size:15px;line-height:1.6;font-weight:700;text-decoration:none;">%s&nbsp;&nbsp;<span aria-hidden="true" style="color:#cfef98;">%s</span></a>
                  </td></tr>
                </table>
                """.formatted(escape(label), escape(solar), escape(gregorian), escape(url), escape(linkLabel),
                        english ? "→" : "←");
    }

    private static String rejectionDetails(String label, String reason) {
        return """
                <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" bgcolor="#fbf5f1" style="width:100%%;table-layout:fixed;background-color:#fbf5f1;border:1px solid #e9d9cf;border-radius:10px;">
                  <tr><td style="padding:16px 18px;">
                    <p style="margin:0 0 6px;color:#804b39;font-size:13px;line-height:1.7;font-weight:700;">%s</p>
                    <p dir="auto" style="margin:0;color:#3b2d26;font-size:15px;line-height:1.9;overflow-wrap:anywhere;word-break:break-word;">%s</p>
                  </td></tr>
                </table>
                """.formatted(escape(label), escape(reason).replace("\n", "<br>"));
    }
}
