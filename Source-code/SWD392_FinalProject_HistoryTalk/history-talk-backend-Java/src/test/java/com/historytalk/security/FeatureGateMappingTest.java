package com.historytalk.security;

import com.historytalk.controller.chat.ChatController;
import com.historytalk.controller.map.MapFocusController;
import com.historytalk.controller.map.MapPinController;
import com.historytalk.controller.quiz.QuizController;
import com.historytalk.entity.enums.FeatureCode;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/** The interceptor only sees the annotation, so the controller mapping is the thing to pin. */
class FeatureGateMappingTest {

    @Test
    void ttsRequiresVoice() {
        assertThat(featureOf(ChatController.class, "synthesizeSpeech")).isEqualTo(FeatureCode.VOICE);
        assertThat(featureOf(ChatController.class, "streamSpeech")).isEqualTo(FeatureCode.VOICE);
    }

    @Test
    void quizPlayRequiresQuiz() {
        assertThat(featureOf(QuizController.class, "startQuiz")).isEqualTo(FeatureCode.QUIZ);
        assertThat(featureOf(QuizController.class, "submitQuiz")).isEqualTo(FeatureCode.QUIZ);
        assertThat(featureOf(QuizController.class, "getAllQuizzes")).isNull();
        assertThat(featureOf(QuizController.class, "getMyQuizHistory")).isNull();
    }

    @Test
    void mapHandlersRequireMap() {
        for (Class<?> c : new Class<?>[] {MapPinController.class, MapFocusController.class}) {
            Method[] handlers = Arrays.stream(c.getDeclaredMethods())
                    .filter(m -> Modifier.isPublic(m.getModifiers()))
                    .toArray(Method[]::new);
            assertThat(handlers).as(c.getSimpleName()).isNotEmpty();
            for (Method m : handlers) {
                RequiresFeature rf = m.getAnnotation(RequiresFeature.class);
                assertThat(rf).as(c.getSimpleName() + "." + m.getName()).isNotNull();
                assertThat(rf.value()).isEqualTo(FeatureCode.MAP);
            }
        }
    }

    private static FeatureCode featureOf(Class<?> c, String name) {
        Method m = Arrays.stream(c.getDeclaredMethods()).filter(x -> x.getName().equals(name)).findFirst().orElseThrow();
        RequiresFeature rf = m.getAnnotation(RequiresFeature.class);
        return rf == null ? null : rf.value();
    }
}
