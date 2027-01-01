package com.tchaikop.sbb.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import com.tchaikop.sbb.entity.Question;
import com.tchaikop.sbb.entity.SiteUser;
import com.tchaikop.sbb.repository.QuestionRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class QuestionService {

    @Autowired
    private QuestionRepository questionRepository;

    @Autowired
    private PostEmojiService postEmojiService;

    public Page<Question> getList(int page) {
        List<Sort.Order> sorts = new ArrayList<>();
        sorts.add(Sort.Order.desc("createDate"));
        Pageable pageable = PageRequest.of(page, 10, Sort.by(sorts));
        return this.questionRepository.findAll(pageable);
    }

    public Page<Question> getList(int page, String boardType) {
        List<Sort.Order> sorts = new ArrayList<>();
        sorts.add(Sort.Order.desc("createDate"));
        Pageable pageable = PageRequest.of(page, 10, Sort.by(sorts));
        if ("notice".equalsIgnoreCase(boardType)) {
            return this.questionRepository.findByBoardType("notice", pageable);
        }
        return this.questionRepository.findByBoardTypeOrBoardTypeIsNull("free", pageable);
    }

    public Question getQuestion(Integer id) {
        Optional<Question> op = questionRepository.findById(id);
        return op.orElse(null);
    }

    public void create(String subject, String content, SiteUser user) {
        create(subject, content, user, "free");
    }

    public void create(String subject, String content, SiteUser user, String boardType) {
        Question q = new Question();
        q.setSubject(subject);
        q.setContent(content);
        q.setCreateDate(LocalDateTime.now());
        q.setAuthor(user);
        q.setBoardType("notice".equalsIgnoreCase(boardType) ? "notice" : "free");
        Question saved = this.questionRepository.save(q);
        this.postEmojiService.assignEmojiAsync(saved.getId(), subject, content, q.getBoardType());
    }

    public void delete(Question question) {
        this.questionRepository.delete(question);
    }
}
