package com.tchaikop.sbb.controller;

import java.security.Principal;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import com.tchaikop.sbb.entity.Question;
import com.tchaikop.sbb.entity.SiteUser;
import com.tchaikop.sbb.service.QuestionService;
import com.tchaikop.sbb.service.UserService;

@Controller
public class QuestionController {

    @Autowired
    private QuestionService questionService;

    @Autowired
    private UserService userService;

    @GetMapping("/question/list")
    public String list(Model model, @RequestParam(value = "page", defaultValue = "0") int page) {
        Page<Question> paging = this.questionService.getList(page);
        model.addAttribute("paging", paging);
        return "question_list";
    }

    @GetMapping("/question/detail/{id}")
    public String detail(@PathVariable("id") Integer id, Model model) {
        Question question = questionService.getQuestion(id);
        if (question != null) {
            model.addAttribute("question", question);
        } else {
            model.addAttribute("errMsg", "선택하신글이 없다");
        }
        return "question_detail";
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/question/create")
    public String questionCreate() {
        return "question_form";
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/question/create")
    public String questionCreate(@RequestParam(value = "subject") String subject,
                                 @RequestParam(value = "content") String content,
                                 Principal principal) {
        SiteUser siteUser = this.userService.getUser(principal.getName());
        this.questionService.create(subject, content, siteUser);
        return "redirect:/question/list";
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/question/delete/{id}")
    public String questionDelete(Principal principal, Authentication authentication, @PathVariable("id") Integer id) {
        Question question = this.questionService.getQuestion(id);
        if (question == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다.");
        }
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        boolean isAuthor = question.getAuthor() != null && question.getAuthor().getUsername().equals(principal.getName());

        if (!isAuthor && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "삭제 권한이 없습니다.");
        }
        this.questionService.delete(question);
        return "redirect:/question/list";
    }
}