package com.tchaikop.sbb.controller;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.tchaikop.sbb.service.TelegramNotifier;
import com.tchaikop.sbb.service.UserService;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Controller
@RequestMapping("/user")
public class UserController {

    private final UserService userService;
    private final TelegramNotifier telegramNotifier;

    @GetMapping("/signup")
    public String signup() {
        return "signup_form";
    }

    @PostMapping("/signup")
    public String signup(@RequestParam("username") String username,
                         @RequestParam("email") String email,
                         @RequestParam("password1") String password1,
                         @RequestParam("password2") String password2,
                         Model model) {
        if (!password1.equals(password2)) {
            model.addAttribute("errorMsg", "2개의 비밀번호가 일치하지 않습니다.");
            return "signup_form";
        }
        try {
            userService.create(username, email, password1);
            telegramNotifier.notifyNewUser(username, "일반 회원가입");
        } catch (DataIntegrityViolationException e) {
            model.addAttribute("errorMsg", "이미 등록된 사용자 ID 또는 이메일입니다.");
            return "signup_form";
        } catch (Exception e) {
            model.addAttribute("errorMsg", e.getMessage());
            return "signup_form";
        }
        return "redirect:/user/login";
    }

    @GetMapping("/login")
    public String login() {
        return "login_form";
    }
}
