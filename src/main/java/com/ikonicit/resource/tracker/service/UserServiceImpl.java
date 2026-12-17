package com.ikonicit.resource.tracker.service;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import com.ikonicit.resource.tracker.dto.*;
import com.ikonicit.resource.tracker.entity.Credentials;
import com.ikonicit.resource.tracker.entity.Resource;
import com.ikonicit.resource.tracker.exception.BadRequestException;
import com.ikonicit.resource.tracker.exception.MailSendFailedException;
import com.ikonicit.resource.tracker.exception.ResourceNotFoundException;
import com.ikonicit.resource.tracker.exception.TooManyRequestsException;
import com.ikonicit.resource.tracker.repository.CredentialsRepository;
import com.ikonicit.resource.tracker.security.AttemptLimiter;
import com.ikonicit.resource.tracker.security.AuthUser;
import com.ikonicit.resource.tracker.security.CurrentUser;
import com.ikonicit.resource.tracker.security.JwtService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import com.ikonicit.resource.tracker.exception.AuthenticationFailedException;

import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
public class UserServiceImpl implements UserService {

    // Same value as ResourceServiceImpl.DEFAULT_PASSWORD (new users are created with it).
    private static final String DEFAULT_PASSWORD = "RESour$@!ce9";

    private static final int MAX_EMAIL_FAILURES = 5;
    private static final int MAX_IP_FAILURES = 30;
    private static final long LOGIN_WINDOW = 15 * AttemptLimiter.MINUTE;

    @Autowired
    private ObjectFactory<ResourceDTO> resourceDTOObjectFactory;

    @Autowired
    private ObjectFactory<PermissionDTO> permissionDTOObjectFactory;

    @Autowired
    CredentialsRepository credentialsRepository;

    @Autowired
    private EmailOtpService emailOtpService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private AttemptLimiter limiter;

    @Autowired
    private ResourceRepository resourceRepository;

    @Autowired
    private ActivityLogService activityLog;

    private String dummyHash;

    @PostConstruct
    void init() {
        // Used so a login for an unknown e-mail takes as long as a real one
        dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    @Override
    public String changePassword(ChangePasswordDTO changePasswordDTO) {
        AuthUser me = CurrentUser.get();

        Credentials credentials = credentialsRepository.findById(me.id())
                .orElseThrow(() -> new ResourceNotFoundException("Given credentials not found"));

        if (changePasswordDTO.getOldPassword() == null
                || !passwordEncoder.matches(changePasswordDTO.getOldPassword(), credentials.getPassword())) {
            return "Old Password Doesn't Match";
        }
        assertPasswordPolicy(changePasswordDTO.getNewPassword());

        credentials.setPassword(passwordEncoder.encode(changePasswordDTO.getNewPassword()));
        credentials.setPasswordChangeRequired(false);
        credentialsRepository.saveAndFlush(credentials);
        log.info("Password changed for user id {}", me.id());
        activityLog.log(ActivityLogService.AUTH, ActivityLogService.PASSWORD_CHANGED, me.id(), null, "Changed their password");
        return "Password Changed Successfully";
    }

    @Override
    public ResourceDTO login(LoginDTO loginDTO, String clientIp) {
        String email = loginDTO.getEmail() == null ? "" : loginDTO.getEmail().trim();
        String entered = loginDTO.getPassword() == null ? "" : loginDTO.getPassword();
        String emailKey = "login:email:" + email.toLowerCase(Locale.ROOT);
        String ipKey = "login:ip:" + clientIp;

        if (limiter.isBlocked(emailKey, MAX_EMAIL_FAILURES, LOGIN_WINDOW)
                || limiter.isBlocked(ipKey, MAX_IP_FAILURES, LOGIN_WINDOW)) {
            throw new TooManyRequestsException("Too many failed attempts. Please try again in 15 minutes.");
        }

        Credentials credentials = email.isEmpty() ? null : credentialsRepository.findByEmail(email);
        String stored = credentials == null ? dummyHash : credentials.getPassword();

        boolean passwordOk = stored != null && passwordEncoder.matches(entered, stored);
        Resource employee = credentials == null ? null : credentials.getResource();
        boolean active = employee != null
                && employee.getPermission() != null
                && !"TERMINATED".equalsIgnoreCase(employee.getStatus());

        if (credentials == null || !passwordOk || !active) {
            limiter.recordFailure(emailKey, LOGIN_WINDOW);
            limiter.recordFailure(ipKey, LOGIN_WINDOW);
            String why = credentials == null ? "unknown email" : (!passwordOk ? "wrong password" : "account inactive");
            if (employee != null) {
                activityLog.logAs(employee, ActivityLogService.AUTH, ActivityLogService.LOGIN_FAILED,
                        "Failed sign-in attempt (" + why + ")", clientIp);
            } else {
                activityLog.logPublic(ActivityLogService.AUTH, ActivityLogService.LOGIN_FAILED, null, null,
                        null, email, "Unknown", "Failed sign-in attempt (" + why + ")", clientIp);
            }
            // Same message for every failure (wrong password, unknown email, inactive account)
            // so the response can't be used to find out which emails are registered.
            throw new AuthenticationFailedException("Invalid email or password.");
        }
        limiter.reset(emailKey);

        ResourceDTO employeeDTO = resourceDTOObjectFactory.getObject();
        BeanUtils.copyProperties(employee, employeeDTO);
        PermissionDTO permission = permissionDTOObjectFactory.getObject();
        BeanUtils.copyProperties(employee.getPermission(), permission);
        employeeDTO.setPermission(permission);

        // Email not verified yet  -> token that may ONLY verify the email
        // Default password        -> token that may ONLY set a new password
        // Existing users have no value stored (null) and count as verified.
        boolean unverified = Boolean.FALSE.equals(credentials.getEmailVerified());
        // temporary password (new flag) or the old shared default (users created before this change)
        boolean mustChangePassword = Boolean.TRUE.equals(credentials.getPasswordChangeRequired())
                || DEFAULT_PASSWORD.equals(entered);
        String scope = unverified ? JwtService.SCOPE_VERIFY_EMAIL
                : (mustChangePassword ? JwtService.SCOPE_PASSWORD : JwtService.SCOPE_FULL);
        employeeDTO.setToken(jwtService.issue(employee.getId(), scope));
        if (unverified) {
            employeeDTO.setEmailVerificationRequired(true);
        }
        if (mustChangePassword) {
            employeeDTO.setPasswordChangeRequired(true);
        }
        activityLog.logAs(employee, ActivityLogService.AUTH, ActivityLogService.LOGIN, "Signed in", clientIp);
        return employeeDTO;
    }

    /** Step 3 of "forgot password": needs the one-time token returned by verifyOtp. */
    @Override
    public String forgotPassword(ForgotPasswordDTO forgotPasswordDTO) {
        boolean tokenOk = emailOtpService.consumeToken(
                forgotPasswordDTO.getEmail(),
                EmailOtpService.Purpose.PASSWORD_RESET,
                forgotPasswordDTO.getResetToken());
        if (!tokenOk) {
            throw new BadRequestException("Your reset session has expired. Please request a new code.");
        }
        assertPasswordPolicy(forgotPasswordDTO.getPassword());

        Credentials credentials = credentialsRepository.findByEmail(forgotPasswordDTO.getEmail().trim());
        if (credentials == null
                || credentials.getResource() == null
                || "TERMINATED".equalsIgnoreCase(credentials.getResource().getStatus())) {
            throw new BadRequestException("Your reset session has expired. Please request a new code.");
        }
        credentials.setPassword(passwordEncoder.encode(forgotPasswordDTO.getPassword()));
        credentials.setEmailVerified(true);   // receiving the OTP email proves the address is theirs
        credentials.setPasswordChangeRequired(false);
        credentialsRepository.save(credentials);
        return "Password Changed Successfully";
    }

    @Override
    public Boolean checkEmail(String email) {
        Credentials credentials = credentialsRepository.findByEmail(email);
        return credentials != null;
    }

    @Override
    public String sendOtp(String email) {
        // validate the format first so garbage input gets a 400
        EmailOtpService.normalize(email);

        Credentials credentials = credentialsRepository.findByEmail(email.trim());
        Resource owner = credentials == null ? null : credentials.getResource();
        boolean active = owner != null && !"TERMINATED".equalsIgnoreCase(owner.getStatus());
        if (!active) {
            throw new BadRequestException("No account found with this email");
        }

        // only existing, active users get a code
        emailOtpService.sendOtp(email, EmailOtpService.Purpose.PASSWORD_RESET);
        return "OTP sent to your email";
    }

    /** @return one-time reset token */
    @Override
    public String verifyOtp(String email, String otp) {
        String token = emailOtpService.verifyOtp(email, EmailOtpService.Purpose.PASSWORD_RESET, otp);
        if (token == null) {
            throw new BadRequestException("Invalid or expired OTP.");
        }
        return token;
    }

    /** First-login password change. Works only with the "default password" token and only for that user. */
    @Override
    public String setNewPassword(NewPasswordDTO dto) {
        AuthUser me = CurrentUser.get();
        if (!me.passwordChangeOnly()) {
            throw new AccessDeniedException("Use the change password option instead");
        }
        assertPasswordPolicy(dto.getNewPassword());

        Credentials credentials = credentialsRepository.findById(me.id())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (passwordEncoder.matches(dto.getNewPassword(), credentials.getPassword())) {
            throw new BadRequestException("Please choose a password different from the temporary one.");
        }
        credentials.setPassword(passwordEncoder.encode(dto.getNewPassword()));
        credentials.setPasswordChangeRequired(false);
        credentialsRepository.save(credentials);
        activityLog.log(ActivityLogService.AUTH, ActivityLogService.PASSWORD_CHANGED, me.id(), null,
                "Set a new password after first sign-in");
        return "Password set successfully";
    }

    /** Step 1 of first-login verification: e-mails a code to the signed-in (unverified) user. */
    @Override
    public String sendVerificationEmail() {
        AuthUser me = CurrentUser.get();
        if (!me.emailVerifyOnly()) {
            throw new AccessDeniedException("Email is already verified");
        }
        Credentials credentials = credentialsRepository.findById(me.id())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        emailOtpService.sendOtp(credentials.getEmail(), EmailOtpService.Purpose.EMAIL_VERIFY);
        return "Verification code sent";
    }

    /** Step 2: checks the code, marks the email verified and returns a new (wider) token. */
    @Override
    public Map<String, Object> verifyEmail(String otp) {
        AuthUser me = CurrentUser.get();
        if (!me.emailVerifyOnly()) {
            throw new AccessDeniedException("Email is already verified");
        }
        Credentials credentials = credentialsRepository.findById(me.id())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String proof = emailOtpService.verifyOtp(credentials.getEmail(), EmailOtpService.Purpose.EMAIL_VERIFY, otp);
        if (proof == null || !emailOtpService.consumeToken(
                credentials.getEmail(), EmailOtpService.Purpose.EMAIL_VERIFY, proof)) {
            throw new BadRequestException("Invalid or expired verification code.");
        }

        credentials.setEmailVerified(true);
        credentialsRepository.save(credentials);

        boolean mustChangePassword = Boolean.TRUE.equals(credentials.getPasswordChangeRequired())
                || passwordEncoder.matches(DEFAULT_PASSWORD, credentials.getPassword());
        String scope = mustChangePassword ? JwtService.SCOPE_PASSWORD : JwtService.SCOPE_FULL;
        return Map.of("token", jwtService.issue(me.id(), scope),
                "passwordChangeRequired", mustChangePassword);
    }

    private void assertPasswordPolicy(String password) {
        if (password == null || password.length() < 8 || password.length() > 72) {
            throw new BadRequestException("Password must be between 8 and 72 characters.");
        }
        if (!password.matches(".*[A-Za-z].*") || !password.matches(".*\\d.*")) {
            throw new BadRequestException("Password must contain at least one letter and one number.");
        }
        if (DEFAULT_PASSWORD.equals(password)) {
            throw new BadRequestException("Please choose a password different from the default one.");
        }
    }

    /** Edit Profile, step 1: sends a code to the NEW address. Nothing changes yet. */
    @Override
    public String sendEmailChangeCode(String newEmail) {
        AuthUser me = CurrentUser.get();
        String email = EmailOtpService.normalize(newEmail);      // validates the format
        String typed = newEmail.trim();                          // keep exactly what the user typed (login is case-sensitive)

        Credentials credentials = credentialsRepository.findById(me.id())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (typed.equalsIgnoreCase(credentials.getEmail())) {
            throw new BadRequestException("This is already your email address.");
        }
        if (credentialsRepository.existsByEmailIgnoreCase(typed)) {
            throw new BadRequestException("This email address is already in use.");
        }

        credentials.setPendingEmail(typed);
        credentialsRepository.save(credentials);
        emailOtpService.sendOtp(email, EmailOtpService.Purpose.EMAIL_CHANGE);
        return "Verification code sent";
    }

    /** Edit Profile, step 2: checks the code and only then switches the login email. */
    @Override
    // The profile email changes in the database here, so cached copies of the
    // user must be dropped or Edit Profile loads the OLD email and the save is
    // rejected as an "unverified email change".
    @Caching(evict = {@CacheEvict(value = "resource", allEntries = true),
            @CacheEvict(value = "resourceByName", allEntries = true),
            @CacheEvict(value = "resources", allEntries = true),
            @CacheEvict(value = "managers", allEntries = true),
            @CacheEvict(value = "managerResources", allEntries = true)})
    public String confirmEmailChange(String otp) {
        AuthUser me = CurrentUser.get();
        Credentials credentials = credentialsRepository.findById(me.id())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String pending = credentials.getPendingEmail();
        if (pending == null || pending.isBlank()) {
            throw new BadRequestException("There is no email change waiting for verification.");
        }

        String proof = emailOtpService.verifyOtp(pending, EmailOtpService.Purpose.EMAIL_CHANGE, otp);
        if (proof == null || !emailOtpService.consumeToken(pending, EmailOtpService.Purpose.EMAIL_CHANGE, proof)) {
            throw new BadRequestException("Invalid or expired verification code.");
        }

        credentials.setEmail(pending);
        credentials.setPendingEmail(null);
        credentials.setEmailVerified(true);
        credentialsRepository.save(credentials);
        resourceRepository.updateEmail(me.id(), pending);   // the profile record shows the same address
        return "Email updated";
    }
}