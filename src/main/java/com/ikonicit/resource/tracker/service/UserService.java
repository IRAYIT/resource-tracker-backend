package com.ikonicit.resource.tracker.service;

import com.ikonicit.resource.tracker.dto.*;
import java.util.Map;

public interface UserService {

    public String changePassword(ChangePasswordDTO changePasswordDTO);

    public ResourceDTO login(LoginDTO loginDTO, String clientIp);

    String sendVerificationEmail();

    Map<String, Object> verifyEmail(String otp);

    public String forgotPassword(ForgotPasswordDTO forgotPasswordDTO);


    Boolean checkEmail(String email);

    String sendOtp(String email);

    String verifyOtp(String email, String otp);

    String setNewPassword(NewPasswordDTO dto);

    String sendEmailChangeCode(String newEmail);

    String confirmEmailChange(String otp);
}
