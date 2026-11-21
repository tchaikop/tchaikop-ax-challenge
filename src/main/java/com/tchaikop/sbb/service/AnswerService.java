package com.tchaikop.sbb.service;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.tchaikop.sbb.entity.Answer;
import com.tchaikop.sbb.entity.Question;
import com.tchaikop.sbb.entity.SiteUser;
import com.tchaikop.sbb.repository.AnswerRepository;

@Service
public class AnswerService {

    @Autowired
    private AnswerRepository answerRepository;

    public void create(Question question, String content, SiteUser author) {
        Answer answer = new Answer();
        answer.setContent(content);
        answer.setCreateDate(LocalDateTime.now());
        answer.setQuestion(question);
        answer.setAuthor(author);
        this.answerRepository.save(answer);
    }

    public Answer getAnswer(Integer id) {
        Optional<Answer> answer = this.answerRepository.findById(id);
        return answer.orElse(null);
    }

    public void delete(Answer answer) {
        this.answerRepository.delete(answer);
    }
}