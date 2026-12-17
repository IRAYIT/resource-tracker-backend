package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.entity.Credentials;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.exception.ResourceNotFoundException;
import com.ikonicit.resource.tracker.repository.CredentialsRepository;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.security.SecureRandom;

/** Gives a new user a random temporary password and e-mails it ("your account is ready"). */
@Service
public class WelcomeEmailService {

    private static final Logger log = LoggerFactory.getLogger(WelcomeEmailService.class);

    // The old shared default (ResourceServiceImpl.DEFAULT_PASSWORD). New users are created with it for a
    // split second and it is replaced right away; it is only recognised here for users created before.
    private static final String LEGACY_DEFAULT_PASSWORD = "RESour$@!ce9";

    // no 0/O, 1/l/I so the password is easy to type from an email
    private static final String LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz";
    private static final String DIGITS = "23456789";
    private static final String ALPHABET = LETTERS + DIGITS;
    private static final int TEMPORARY_PASSWORD_LENGTH = 14;

    private final JavaMailSender mailSender;
    private final CredentialsRepository credentialsRepository;
    private final PasswordEncoder passwordEncoder;
    private final String loginUrl;
    private final SecureRandom random = new SecureRandom();

    public WelcomeEmailService(JavaMailSender mailSender,
                               CredentialsRepository credentialsRepository,
                               PasswordEncoder passwordEncoder,
                               @Value("${app.frontend-url:http://localhost:3000}") String frontendUrl) {
        this.mailSender = mailSender;
        this.credentialsRepository = credentialsRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
    }

    /** Used right after a user is created. Never throws; false means "the email was not sent". */
    public boolean sendInitialCredentials(Integer resourceId) {
        try {
            return issueAndSend(resourceId);
        } catch (RuntimeException e) {
            log.error("Could not prepare the welcome email ({})", e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * "Resend": creates a NEW temporary password (the previous one stops working) and e-mails it.
     * Refused once the user has chosen their own password.
     */
    public boolean resend(Integer resourceId) {
        return issueAndSend(resourceId);
    }

    private boolean issueAndSend(Integer resourceId) {
        Credentials credentials = credentialsRepository.findById(resourceId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (credentials.getResource() != null
                && "TERMINATED".equalsIgnoreCase(credentials.getResource().getStatus())) {
            throw new BadRequestException("This user is deleted. Restore the user first.");
        }

        boolean stillTemporary = Boolean.TRUE.equals(credentials.getPasswordChangeRequired())
                || passwordEncoder.matches(LEGACY_DEFAULT_PASSWORD, credentials.getPassword());
        if (!stillTemporary) {
            throw new BadRequestException(
                    "This user has already chosen their own password, so a new temporary password cannot be sent.");
        }

        String temporary = generateTemporaryPassword();
        credentials.setPassword(passwordEncoder.encode(temporary));
        credentials.setPasswordChangeRequired(true);
        credentialsRepository.save(credentials);

        String firstName = credentials.getResource() != null ? credentials.getResource().getFirstName() : null;
        return sendWelcome(credentials.getEmail(), firstName, temporary);
    }

    private String generateTemporaryPassword() {
        while (true) {
            StringBuilder sb = new StringBuilder(TEMPORARY_PASSWORD_LENGTH);
            for (int i = 0; i < TEMPORARY_PASSWORD_LENGTH; i++) {
                sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            String candidate = sb.toString();
            boolean hasLetter = candidate.chars().anyMatch(c -> LETTERS.indexOf(c) >= 0);
            boolean hasDigit = candidate.chars().anyMatch(c -> DIGITS.indexOf(c) >= 0);
            if (hasLetter && hasDigit) {
                return candidate;
            }
        }
    }

    private boolean sendWelcome(String toEmail, String firstName, String temporaryPassword) {
        if (toEmail == null || toEmail.isBlank()) {
            return false;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setTo(toEmail.trim());
            helper.setSubject("Welcome to Candidate Tracker - your account is ready");
            helper.setText(buildBody(toEmail.trim(), firstName, temporaryPassword), true);
            mailSender.send(message);
            return true;
        } catch (MessagingException | MailException e) {
            // log the type only: the full exception text can contain the recipient's address
            log.error("Welcome email could not be sent ({})", e.getClass().getSimpleName());
            return false;
        }
    }

    private String buildBody(String email, String firstName, String temporaryPassword) {
        String name = (firstName == null || firstName.isBlank()) ? "there" : HtmlUtils.htmlEscape(firstName.trim());
        String url = HtmlUtils.htmlEscape(loginUrl);
        return "<div style=\"font-family:Arial,Helvetica,sans-serif;max-width:560px;color:#1f2937;line-height:1.5\">"
                + "<h2 style=\"color:#2563eb;margin-bottom:4px\">Welcome to Candidate Tracker</h2>"
                + "<p>Hello " + name + ",</p>"
                + "<p>Your account has been created, so your registration is complete. "
                + "You can sign in with the details below.</p>"
                + "<table style=\"border-collapse:collapse;margin:12px 0\">"
                + "<tr><td style=\"padding:6px 16px 6px 0\"><b>Login page</b></td>"
                + "<td><a href=\"" + url + "\">" + url + "</a></td></tr>"
                + "<tr><td style=\"padding:6px 16px 6px 0\"><b>Username</b></td>"
                + "<td>" + HtmlUtils.htmlEscape(email) + "</td></tr>"
                + "<tr><td style=\"padding:6px 16px 6px 0\"><b>Temporary password</b></td>"
                + "<td><code style=\"background:#f3f4f6;padding:2px 6px;border-radius:4px\">"
                + HtmlUtils.htmlEscape(temporaryPassword) + "</code></td></tr>"
                + "</table>"
                + "<p><b>First sign-in</b></p>"
                + "<ol>"
                + "<li>Open the login page and sign in with the details above.</li>"
                + "<li>We email you a 6-digit code to confirm this address. Enter it.</li>"
                + "<li>Choose your own new password.</li>"
                + "</ol>"
                + "<p style=\"color:#6b7280;font-size:12px\">The temporary password works only for your first "
                + "sign-in and was created just for you. Do not share it with anyone. "
                + "If you were not expecting this email, please contact HR.</p>"
                + "</div>";
    }
}