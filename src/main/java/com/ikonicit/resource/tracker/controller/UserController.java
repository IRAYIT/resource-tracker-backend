package com.ikonicit.resource.tracker.controller;

import com.ikonicit.resource.tracker.dto.*;
import com.ikonicit.resource.tracker.entity.Credentials;
import com.ikonicit.resource.tracker.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.ikonicit.resource.tracker.exception.TooManyRequestsException;
import com.ikonicit.resource.tracker.security.AttemptLimiter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;


@Slf4j
@RestController
@RequestMapping("api/v1/user")
@CrossOrigin(origins = "*", allowedHeaders = "*")
/**
 * Implementation of an User rest services includes changePassword,login and
 * forgotPassword methods. method.
 *
 * @author Parasuram
 * @since 12-12-2020
 */
public class UserController {

    /**
     * Change Password for User.
     * @param changePasswordDTO of the User
     * @return ResponseEntity<String> returns String
     */   @Operation(summary = " Change Password for User")
    @io.swagger.v3.oas.annotations.responses.ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
                    description = "String",
                    content = {@Content(mediaType = "application/json")}),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404",
                    description = "Page not found",
                    content = @Content)
    })

    @PutMapping(path = "changePassword", consumes = "application/json")
    public ResponseEntity<String> changePassword(@RequestBody final ChangePasswordDTO changePasswordDTO) {
        log.info("Change Password");
        return ResponseEntity.ok(userService.changePassword(changePasswordDTO));
    }

    @Autowired
    UserService userService;

    @Autowired
    AttemptLimiter limiter;

    /**
     * Login for User.
     * @param loginDTO of the user
     * @return ResponseEntity<String> returns String
     */
    @Operation(summary = " Login for User")
    @io.swagger.v3.oas.annotations.responses.ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
                    description = "String",
                    content = {@Content(mediaType = "application/json")}),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404",
                    description = "Page not found",
                    content = @Content)
    })
    @PostMapping(path = "login")
    public ResponseEntity<ResourceDTO> login(@RequestBody final LoginDTO loginDTO,
                                             HttpServletRequest request) {
        log.info("Employee Login");
        return ResponseEntity.ok(userService.login(loginDTO, request.getRemoteAddr()));
    }

    /**
     * Forgot Password for User.
     * @param forgotPasswordDTO of the user
     * @return ResponseEntity<String> returns String
     */
    @Operation(summary = "  Forgot Password for User")
    @io.swagger.v3.oas.annotations.responses.ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
                    description = " String",
                    content = {@Content(mediaType = "application/json")}),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404",
                    description = "Page not found",
                    content = @Content)
    })
    @PostMapping(path = "/forgotPassword")
    public ResponseEntity<String> forgotPassword(@Valid @RequestBody final ForgotPasswordDTO forgotPasswordDTO) {
        log.info("Forgot Password");
        return ResponseEntity.ok(userService.forgotPassword(forgotPasswordDTO));
    }
    @GetMapping("/checkEmail")
    public ResponseEntity<Boolean> checkEmail(@RequestParam String email) {
        return ResponseEntity.ok(userService.checkEmail(email));
    }

    @PostMapping("/sendOtp")
    public ResponseEntity<String> sendOtp(@RequestBody Map<String, String> body, HttpServletRequest request) {
        log.info("Send OTP");
        if (!limiter.tryAcquire("pwd-otp-send:ip:" + request.getRemoteAddr(), 10, AttemptLimiter.HOUR)) {
            throw new TooManyRequestsException("Too many requests. Please try again later.");
        }
        return ResponseEntity.ok(userService.sendOtp(body.get("email")));
    }

    @PostMapping("/verifyOtp")
    public ResponseEntity<Map<String, String>> verifyOtp(@RequestBody Map<String, String> body, HttpServletRequest request) {
        log.info("Verify OTP");
        if (!limiter.tryAcquire("pwd-otp-verify:ip:" + request.getRemoteAddr(), 30, AttemptLimiter.HOUR)) {
            throw new TooManyRequestsException("Too many requests. Please try again later.");
        }
        String resetToken = userService.verifyOtp(body.get("email"), body.get("otp"));
        return ResponseEntity.ok(Map.of("resetToken", resetToken));
    }

    @PostMapping("/setNewPassword")
    public ResponseEntity<String> setNewPassword(@RequestBody NewPasswordDTO dto) {
        return ResponseEntity.ok(userService.setNewPassword(dto));
    }

    @PostMapping("/email/send")
    public ResponseEntity<String> sendVerificationEmail() {
        return ResponseEntity.ok(userService.sendVerificationEmail());
    }

    @PostMapping("/email/verify")
    public ResponseEntity<Map<String, Object>> verifyEmail(@RequestBody Map<String, String> body) {
        return ResponseEntity.ok(userService.verifyEmail(body.get("otp")));
    }

    @PostMapping("/email-change/send")
    public ResponseEntity<String> sendEmailChangeCode(@RequestBody Map<String, String> body) {
        return ResponseEntity.ok(userService.sendEmailChangeCode(body.get("newEmail")));
    }

    @PostMapping("/email-change/verify")
    public ResponseEntity<String> confirmEmailChange(@RequestBody Map<String, String> body) {
        return ResponseEntity.ok(userService.confirmEmailChange(body.get("otp")));
    }

}
