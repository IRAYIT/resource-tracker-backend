package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.entity.EmailOtp;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.exception.MailSendFailedException;
import com.ikonicit.resource.tracker.exception.TooManyRequestsException;
import com.ikonicit.resource.tracker.repository.EmailOtpRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class EmailOtpService {

    public enum Purpose { PASSWORD_RESET, EMAIL_VERIFY, EMAIL_CHANGE }

    private static final Logger log = LoggerFactory.getLogger(EmailOtpService.class);

    private static final Duration OTP_TTL = Duration.ofMinutes(10);
    private static final Duration TOKEN_TTL = Duration.ofMinutes(15);
    private static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    private static final Duration SEND_WINDOW = Duration.ofHours(1);
    private static final int MAX_SENDS_PER_WINDOW = 5;
    private static final int MAX_ATTEMPTS = 5;
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@,;<>\"]+@[^\\s@,;<>\"]+\\.[^\\s@,;<>\"]+$");

    private final EmailOtpRepository repository;
    private final JavaMailSender mailSender;
    private final byte[] pepper;
    private final SecureRandom random = new SecureRandom();

    public EmailOtpService(EmailOtpRepository repository,
                           JavaMailSender mailSender,
                           @Value("${app.security.otp-pepper:${app.security.jwt-secret}}") String pepper) {
        this.repository = repository;
        this.mailSender = mailSender;
        this.pepper = pepper.getBytes(StandardCharsets.UTF_8);
    }

    /** Trims, lower-cases and validates. Also rejects characters used for mail-header injection. */
    public static String normalize(String raw) {
        if (raw == null) {
            throw new BadRequestException("Email is required.");
        }
        String email = raw.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            throw new BadRequestException("Enter a valid email address.");
        }
        return email;
    }

    /** Creates and e-mails a new code. Throws TooManyRequestsException when limits are hit. */
    @Transactional
    public void sendOtp(String rawEmail, Purpose purpose) {
        String email = normalize(rawEmail);
        LocalDateTime now = LocalDateTime.now();

        EmailOtp row = repository.findByEmailAndPurpose(email, purpose.name()).orElseGet(() -> {
            EmailOtp fresh = new EmailOtp();
            fresh.setEmail(email);
            fresh.setPurpose(purpose.name());
            fresh.setWindowStartedAt(now);
            fresh.setSendCount(0);
            fresh.setLastSentAt(now.minusDays(1));
            return fresh;
        });

        if (row.getLastSentAt().plus(RESEND_COOLDOWN).isAfter(now)) {
            throw new TooManyRequestsException("Please wait a minute before requesting another code.");
        }
        if (row.getWindowStartedAt().plus(SEND_WINDOW).isBefore(now)) {
            row.setWindowStartedAt(now);
            row.setSendCount(0);
        }
        if (row.getSendCount() >= MAX_SENDS_PER_WINDOW) {
            throw new TooManyRequestsException("Too many codes requested. Please try again later.");
        }

        String otp = String.format("%06d", random.nextInt(1_000_000));
        row.setOtpHash(hash(email, purpose, otp));
        row.setExpiresAt(now.plus(OTP_TTL));
        row.setAttempts(0);
        row.setTokenHash(null);
        row.setTokenExpiresAt(null);
        row.setLastSentAt(now);
        row.setSendCount(row.getSendCount() + 1);
        repository.save(row);

        sendMail(email, purpose, otp);
    }

    /** @return a one-time verification token, or null if the code is wrong/expired/locked. */
    @Transactional
    public String verifyOtp(String rawEmail, Purpose purpose, String otp) {
        String email = normalize(rawEmail);
        LocalDateTime now = LocalDateTime.now();

        EmailOtp row = repository.findByEmailAndPurpose(email, purpose.name()).orElse(null);
        if (row == null || otp == null || !otp.matches("\\d{6}")
                || now.isAfter(row.getExpiresAt()) || row.getAttempts() >= MAX_ATTEMPTS) {
            return null;
        }

        if (!constantTimeEquals(hash(email, purpose, otp), row.getOtpHash())) {
            row.setAttempts(row.getAttempts() + 1);
            repository.save(row);
            return null;
        }

        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);

        row.setOtpHash("USED");              // the code cannot be used twice
        row.setExpiresAt(now);
        row.setTokenHash(hash(email, purpose, token));
        row.setTokenExpiresAt(now.plus(TOKEN_TTL));
        repository.save(row);
        return token;
    }

    /** Checks the token from verifyOtp and burns it (single use). */
    @Transactional
    public boolean consumeToken(String rawEmail, Purpose purpose, String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        String email = normalize(rawEmail);
        EmailOtp row = repository.findByEmailAndPurpose(email, purpose.name()).orElse(null);
        if (row == null || row.getTokenHash() == null || row.getTokenExpiresAt() == null
                || LocalDateTime.now().isAfter(row.getTokenExpiresAt())) {
            return false;
        }
        if (!constantTimeEquals(hash(email, purpose, token), row.getTokenHash())) {
            return false;
        }
        repository.delete(row);
        return true;
    }

    @Scheduled(cron = "0 30 * * * *")
    @Transactional
    public void purgeExpired() {
        repository.deleteExpired(LocalDateTime.now());
    }

    private void sendMail(String email, Purpose purpose, String otp) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(email);
        if (purpose == Purpose.PASSWORD_RESET) {
            message.setSubject("Password reset code - Candidate Tracker");
            message.setText("Your password reset code is: " + otp
                    + "\n\nIt is valid for 10 minutes and can be used once."
                    + "\nIf you did not request this, you can ignore this email.");
        } else {
            message.setSubject("Verify your email - Candidate Tracker");
            message.setText("Your email verification code is: " + otp
                    + "\n\nIt is valid for 10 minutes and can be used once."
                    + "\nIf you did not request this, you can ignore this email.");
        }
        try {
            mailSender.send(message);
        } catch (MailException e) {
            log.error("Could not send {} code email", purpose, e);
            throw new MailSendFailedException("We could not send the email. Please try again.");
        }
    }

    private String hash(String email, Purpose purpose, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(pepper, "HmacSHA256"));
            byte[] out = mac.doFinal((email + "|" + purpose.name() + "|" + value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC not available", e);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}