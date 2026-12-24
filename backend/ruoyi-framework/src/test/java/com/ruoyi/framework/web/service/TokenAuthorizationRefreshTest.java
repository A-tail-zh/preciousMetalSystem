package com.ruoyi.framework.web.service;

import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.framework.security.filter.JwtAuthenticationTokenFilter;
import com.ruoyi.metal.security.FactoryScope;
import jakarta.servlet.FilterChain;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TokenAuthorizationRefreshTest {
    private final TokenService tokens = mock(TokenService.class);
    private final FactoryScope factories = mock(FactoryScope.class);
    private final JwtAuthenticationTokenFilter filter = new JwtAuthenticationTokenFilter();
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final FilterChain chain = mock(FilterChain.class);
    private LoginUser login;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(filter, "tokenService", tokens);
        ReflectionTestUtils.setField(filter, "factoryScope", factories);
        var user = new SysUser();
        user.setUserId(9L);
        user.setAuthVersion(7);
        login = new LoginUser(9L, null, user, Set.of("metal:product:query"));
        when(tokens.getLoginUser(request)).thenReturn(login);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void activeVersionAuthenticatesWithCachedPermissions() throws Exception {
        when(factories.activeSession(9L, 7L)).thenReturn(true);
        filter.doFilter(request, response, chain);
        assertSame(login, SecurityContextHolder.getContext().getAuthentication().getPrincipal());
        assertEquals(Set.of("metal:product:query"), login.getPermissions());
        verify(tokens).verifyToken(login);
        verify(chain).doFilter(request, response);
    }

    @Test
    void inactiveVersionContinuesWithoutAuthenticatingOrRenewingTheToken() throws Exception {
        when(factories.activeSession(9L, 7L)).thenReturn(false);
        filter.doFilter(request, response, chain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(factories).activeSession(9L, 7L);
        verify(tokens, never()).verifyToken(login);
        verify(chain).doFilter(request, response);
    }
}
