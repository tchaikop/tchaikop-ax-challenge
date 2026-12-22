package com.tchaikop.sbb.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.tchaikop.sbb.entity.Question;

public interface QuestionRepository extends JpaRepository<Question, Integer> {
    Page<Question> findAll(Pageable pageable);
    Page<Question> findByBoardType(String boardType, Pageable pageable);
    Page<Question> findByBoardTypeOrBoardTypeIsNull(String boardType, Pageable pageable);
}
