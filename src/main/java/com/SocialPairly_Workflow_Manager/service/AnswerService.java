package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.AnswerRequest;
import com.SocialPairly_Workflow_Manager.entity.Question;
import com.SocialPairly_Workflow_Manager.entity.QuestionType;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserAnswer;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.exception.ResourceNotFoundException;
import com.SocialPairly_Workflow_Manager.repository.QuestionRepository;
import com.SocialPairly_Workflow_Manager.repository.UserAnswerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;

@Service
public class AnswerService {

    private static final Logger log = LoggerFactory.getLogger(AnswerService.class);
    private static final Pattern NUMBER_ANSWER = Pattern.compile("^\\d+$");
    private final UserAnswerRepository answerRepository;
    private final QuestionRepository questionRepository;

    public AnswerService(UserAnswerRepository answerRepository, QuestionRepository questionRepository) {
        this.answerRepository = answerRepository;
        this.questionRepository = questionRepository;
    }

    @Transactional
    public void saveAnswers(User user, List<AnswerRequest> answers) {
        log.info("Saving {} answers for userId={}", answers.size(), user.getId());
        for (AnswerRequest req : answers) {
            Question question = questionRepository.findById(req.questionId())
                    .orElseThrow(() -> new ResourceNotFoundException("Question not found: " + req.questionId()));

            String value = normalizeAnswer(question.getType(), req.answerValue());
            validateAnswer(question, value);

            UserAnswer answer = answerRepository
                    .findByUserIdAndQuestionId(user.getId(), question.getId())
                    .orElseGet(() -> {
                        UserAnswer a = new UserAnswer();
                        a.setUser(user);
                        a.setQuestion(question);
                        return a;
                    });

            answer.setAnswerValue(value);
            answerRepository.save(answer);
        }
    }

    static String normalizeAnswer(QuestionType type, String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (type == QuestionType.NUMBER) {
            return trimmed.replaceAll("\\D", "");
        }
        return trimmed;
    }

    static void validateAnswer(Question question, String value) {
        if (value == null || value.isBlank()) {
            if (question.isRequired()) {
                throw new BadRequestException("Answer is required for: " + question.getQuestionText());
            }
            return;
        }
        if (question.getType() == QuestionType.NUMBER && !NUMBER_ANSWER.matcher(value).matches()) {
            throw new BadRequestException("NUMBER answers may contain digits only");
        }
    }
}