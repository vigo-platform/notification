package ir.vigo.notification.delivery;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.springframework.core.io.ClassPathResource;
import org.springframework.web.util.HtmlUtils;

/** Shared Vigo layout for user-service emails. */
final class BrandedEmailLayout {
    private static final String HTML = loadLayout();
    private static final String LATIN_FONT = "'Avenir Next','Segoe UI',Arial,sans-serif";
    private static final String PERSIAN_FONT = "Vazirmatn,'Geeza Pro',Tahoma,'Segoe UI',Arial,sans-serif";
    private static final String VAZIRMATN = loadFont();
    private static final EmailContent.InlineImage LOGO = new EmailContent.InlineImage(
            "vigo-logo", new ClassPathResource("mail/vigo-logo.png"));

    private BrandedEmailLayout() {}

    static EmailContent render(String locale, String subject, String category, String title, String body,
            String text, String details, String signature) {
        boolean english = "en".equals(locale);
        String html = HTML.formatted(locale, english ? "ltr" : "rtl", english ? "left" : "right",
                escape(category), escape(title), escape(body), english ? "" : VAZIRMATN,
                english ? LATIN_FONT : PERSIAN_FONT, details, escape(signature), LOGO.contentId(),
                english ? "right" : "left");
        return new EmailContent(locale, subject, text + "\n\n" + signature, html, LOGO);
    }

    static String escape(String value) {
        return HtmlUtils.htmlEscape(value, StandardCharsets.UTF_8.name());
    }

    private static String loadLayout() {
        try {
            return new ClassPathResource("mail/coach-application.html").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Vigo email layout could not be loaded", e);
        }
    }

    private static String loadFont() {
        try {
            var font = new ClassPathResource("mail/fonts/vazirmatn-arabic-wght-normal.woff2");
            return """
                    @font-face {
                      font-family: Vazirmatn;
                      src: url('data:font/woff2;base64,%s') format('woff2');
                      font-weight: 100 900;
                      font-display: swap;
                    }
                    """.formatted(Base64.getEncoder().encodeToString(font.getContentAsByteArray()));
        } catch (IOException e) {
            throw new IllegalStateException("Vigo email font could not be loaded", e);
        }
    }
}
