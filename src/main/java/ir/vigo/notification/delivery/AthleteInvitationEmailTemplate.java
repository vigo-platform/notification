package ir.vigo.notification.delivery;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.ResourceBundle;

import com.ibm.icu.text.SimpleDateFormat;
import com.ibm.icu.util.TimeZone;
import com.ibm.icu.util.ULocale;
import org.springframework.core.io.ClassPathResource;

import static ir.vigo.notification.delivery.BrandedEmailLayout.escape;

public final class AthleteInvitationEmailTemplate {
    private static final String WEBSITE_URL = "https://vigoapp.ir";
    private static final String INVITATION_URL = WEBSITE_URL + "/register/invitation";
    private static final String DETAILS = loadDetails();
    private static final ResourceBundle COPY = ResourceBundle.getBundle("mail.athlete-invitation", Locale.ROOT,
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));

    private AthleteInvitationEmailTemplate() {}

    public static EmailContent render(String code, Instant expiresAt) {
        // The invitation event has no locale; Vigo's default Persian copy is used.
        String subject = COPY.getString("subject");
        String title = COPY.getString("title");
        String body = COPY.getString("body");
        String codeLabel = COPY.getString("code-label");
        String deadlineLabel = COPY.getString("deadline");
        String deadline = deadline(expiresAt);
        String safety = COPY.getString("safety");
        String linkLabel = COPY.getString("link");
        String manualHeading = COPY.getString("manual-heading");
        String manualStepOne = COPY.getString("manual-step-one");
        String manualStepTwo = COPY.getString("manual-step-two");
        String manualStepThree = COPY.getString("manual-step-three");
        String completionHeading = COPY.getString("completion-heading");
        String completion = COPY.getString("completion");
        String invitationUrl = INVITATION_URL + "?invite_code=" + URLEncoder.encode(code, StandardCharsets.UTF_8);
        String websiteLink = """
                <a href="%s" dir="ltr" style="color:#28543d;font-weight:700;text-decoration:underline;">vigoapp.ir</a>"""
                .formatted(escape(WEBSITE_URL));
        String text = String.join("\n\n", title, body, codeLabel + "\n" + code,
                deadlineLabel + "\n" + deadline, linkLabel + "\n" + invitationUrl,
                manualHeading + "\n۱. " + manualStepOne.formatted(WEBSITE_URL)
                        + "\n۲. " + manualStepTwo + "\n۳. " + manualStepThree,
                completionHeading + "\n" + completion, safety);
        String details = DETAILS.formatted(escape(codeLabel), escape(code), escape(deadlineLabel),
                escape(deadline), escape(invitationUrl), escape(linkLabel), escape(manualHeading),
                escape(manualStepOne).formatted(websiteLink), escape(manualStepTwo), escape(manualStepThree),
                escape(completionHeading), escape(completion), escape(safety));
        return BrandedEmailLayout.render("fa", subject, COPY.getString("category"), title, body,
                text, details, COPY.getString("signature"));
    }

    private static String deadline(Instant expiresAt) {
        var format = new SimpleDateFormat("d MMMM y، HH:mm", ULocale.forLanguageTag("fa-IR-u-ca-persian-nu-arabext"));
        format.setTimeZone(TimeZone.getTimeZone("Asia/Tehran"));
        return format.format(Date.from(expiresAt));
    }

    private static String loadDetails() {
        try {
            return new ClassPathResource("mail/athlete-invitation.html").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Athlete invitation email layout could not be loaded", e);
        }
    }
}
