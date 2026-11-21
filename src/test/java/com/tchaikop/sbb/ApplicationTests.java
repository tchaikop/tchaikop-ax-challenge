package com.tchaikop.sbb;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.tchaikop.sbb.entity.Question;
import com.tchaikop.sbb.repository.QuestionRepository;

@SpringBootTest
class ApplicationTests {
	
	@Autowired
	private QuestionRepository questionRepository;

	@Test
	@DisplayName("insert 연습")
	void inserttest() {
		Question q1 = new Question();
		q1.setSubject("안녕");
		q1.setContent("집에서 복습을 하는 중");
		q1.setCreateDate(LocalDateTime.now());
		
		questionRepository.save(q1);
	}

}
