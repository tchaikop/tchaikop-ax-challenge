package com.tchaikop.sbb.controller;

import java.security.Principal;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import com.tchaikop.sbb.entity.Answer;
import com.tchaikop.sbb.entity.Question;
import com.tchaikop.sbb.entity.SiteUser;
import com.tchaikop.sbb.service.AnswerService;
import com.tchaikop.sbb.service.QuestionService;
import com.tchaikop.sbb.service.TelegramNotifier;
import com.tchaikop.sbb.service.UserService;

@Controller
public class AnswerController {

    @Autowired
    private QuestionService questionService;

    @Autowired
    private AnswerService answerService;

    @Autowired
    private UserService userService;

    @Autowired
    private TelegramNotifier telegramNotifier;

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/answer/create/{id}")
    public String createAnswer(@PathVariable("id") Integer id,
                               @RequestParam(value = "content") String content,
                               Principal principal) {
        Question question = this.questionService.getQuestion(id);
        SiteUser siteUser = this.userService.getUser(principal.getName());
        if (question != null) {
            this.answerService.create(question, content, siteUser);
            String authorName = siteUser != null ? siteUser.getUsername() : principal.getName();
            this.telegramNotifier.notifyNewComment(question.getSubject(), authorName, content);
        }
        return String.format("redirect:/question/detail/%s", id);
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/answer/delete/{id}")
    public String answerDelete(Principal principal, Authentication authentication, @PathVariable("id") Integer id) {
        Answer answer = this.answerService.getAnswer(id);
        if (answer == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "답변을 찾을 수 없습니다.");
        }
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        boolean isAuthor = answer.getAuthor() != null && answer.getAuthor().getUsername().equals(principal.getName());

        if (!isAuthor && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "삭제 권한이 없습니다.");
        }
        Integer questionId = answer.getQuestion().getId();
        this.answerService.delete(answer);
        return String.format("redirect:/question/detail/%s", questionId);
    }
}
