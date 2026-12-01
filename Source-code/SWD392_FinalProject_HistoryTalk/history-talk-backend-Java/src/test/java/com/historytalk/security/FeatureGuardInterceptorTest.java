package com.historytalk.security;

import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.service.payment.FeatureAccessService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;

import java.util.Collections;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class FeatureGuardInterceptorTest {

    @Mock private FeatureAccessService featureAccessService;
    @InjectMocks private FeatureGuardInterceptor interceptor;

    static class Sample {
        @RequiresFeature(FeatureCode.VOICE)
        public void voice() {}

        public void plain() {}
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void login(UUID uid) {
        AuthenticatedPrincipal principal = new AuthenticatedPrincipal("u@x.com", uid.toString(), "CUSTOMER");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, Collections.emptyList()));
    }

    private HandlerMethod handler(String name) throws Exception {
        return new HandlerMethod(new Sample(), Sample.class.getMethod(name));
    }

    @Test
    void annotatedHandlerChecked() throws Exception {
        UUID uid = UUID.randomUUID();
        login(uid);

        assertThat(interceptor.preHandle(null, null, handler("voice"))).isTrue();

        verify(featureAccessService).require(uid, FeatureCode.VOICE);
    }

    @Test
    void unannotatedHandlerPasses() throws Exception {
        login(UUID.randomUUID());

        assertThat(interceptor.preHandle(null, null, handler("plain"))).isTrue();

        verify(featureAccessService, never()).require(any(), any());
    }

    @Test
    void anonymousPasses() throws Exception {
        assertThat(interceptor.preHandle(null, null, handler("voice"))).isTrue();

        verify(featureAccessService, never()).require(any(), any());
    }
}
