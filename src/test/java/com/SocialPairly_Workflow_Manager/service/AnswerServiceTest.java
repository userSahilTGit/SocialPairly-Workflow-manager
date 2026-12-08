package com.SocialPairly_Workflow_Manager.service;

import com.SocialPairly_Workflow_Manager.dto.AnswerRequest;
import com.SocialPairly_Workflow_Manager.entity.Question;
import com.SocialPairly_Workflow_Manager.entity.QuestionType;
import com.SocialPairly_Workflow_Manager.entity.User;
import com.SocialPairly_Workflow_Manager.entity.UserAnswer;
import com.SocialPairly_Workflow_Manager.exception.BadRequestException;
import com.SocialPairly_Workflow_Manager.repository.QuestionRepository;
import com.SocialPairly_Workflow_Manager.repository.UserAnswerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnswerServiceTest {

    @Mock
    private UserAnswerRepository answerRepository;

    @Mock
    private QuestionRepository questionRepository;

    @InjectMocks
    private AnswerService answerService;

    @Test
    void shouldSaveNewAnswerWhenMissing() {
        User user = new User();
        user.setId(42L);

        Question question = new Question();
        question.setId(100L);

        AnswerRequest request = new AnswerRequest(100L, "Spring Boot");

        when(questionRepository.findById(eq(100L))).thenReturn(Optional.of(question));
        when(answerRepository.findByUserIdAndQuestionId(eq(42L), eq(100L))).thenReturn(Optional.empty());
        when(answerRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        answerService.saveAnswers(user, List.of(request));

        verify(answerRepository).save(any());
    }

    @Test
    void numberAnswersKeepDigitsOnly() {
        User user = new User();
        user.setId(7L);
        Question question = new Question();
        question.setId(9L);
        question.setType(QuestionType.NUMBER);
        question.setQuestionText("How many pets?");

        when(questionRepository.findById(eq(9L))).thenReturn(Optional.of(question));
        when(answerRepository.findByUserIdAndQuestionId(eq(7L), eq(9L))).thenReturn(Optional.empty());
        when(answerRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        answerService.saveAnswers(user, List.of(new AnswerRequest(9L, "12abc")));

        ArgumentCaptor<UserAnswer> captor = ArgumentCaptor.forClass(UserAnswer.class);
        verify(answerRepository).save(captor.capture());
        assertEquals("12", captor.getValue().getAnswerValue());
    }

    @Test
    void requiredNumberRejectsEmptyAfterStrip() {
        User user = new User();
        user.setId(7L);
        Question question = new Question();
        question.setId(9L);
        question.setType(QuestionType.NUMBER);
        question.setRequired(true);
        question.setQuestionText("Age");

        when(questionRepository.findById(eq(9L))).thenReturn(Optional.of(question));

        assertThrows(BadRequestException.class,
                () -> answerService.saveAnswers(user, List.of(new AnswerRequest(9L, "abc"))));
    }
}
