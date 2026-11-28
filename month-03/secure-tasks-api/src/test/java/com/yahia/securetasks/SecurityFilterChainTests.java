package com.yahia.securetasks;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFilter;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Pins the actual filter chain and the authentication manager wiring, so a configuration change
 * that adds a filter or reconnects the two mechanisms fails here. Two assertions read private
 * framework fields with ReflectionTestUtils because Spring Security exposes no getter for them;
 * a framework upgrade may require updating those field names.
 */
@SpringBootTest
class SecurityFilterChainTests {

    @Autowired
    private FilterChainProxy filterChainProxy;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private AuthenticationConfiguration authenticationConfiguration;

    @Autowired
    private AuthenticationManager loginAuthenticationManager;

    @Test
    void singleChainWithExactlyTheExpectedFilters() {
        List<SecurityFilterChain> chains = filterChainProxy.getFilterChains();

        assertThat(chains).hasSize(1);
        assertThat(chains.get(0).getFilters()).extracting(filter -> filter.getClass().getSimpleName()).containsExactly(
                "DisableEncodeUrlFilter",
                "WebAsyncManagerIntegrationFilter",
                "SecurityContextHolderFilter",
                "HeaderWriterFilter",
                // Answers every "Authorization: DPoP ..." request with 401 before the DPoP filter below.
                "RejectDPoPRequestFilter",
                "BearerTokenAuthenticationFilter",
                // Added by the resource server configurer in Spring Security 6.5 for DPoP-bound
                // tokens and impossible to switch off. It matches exactly the requests that
                // RejectDPoPRequestFilter has already answered, so it never runs.
                "AuthenticationFilter",
                "RequestCacheAwareFilter",
                "SecurityContextHolderAwareRequestFilter",
                "AnonymousAuthenticationFilter",
                "SessionManagementFilter",
                "ExceptionTranslationFilter",
                "AuthorizationFilter");
    }

    @Test
    void bearerFilterUsesAJwtOnlyManagerWithNoPasswordFallback() {
        BearerTokenAuthenticationFilter filter = bearerTokenFilter();
        @SuppressWarnings("unchecked")
        AuthenticationManagerResolver<HttpServletRequest> resolver = (AuthenticationManagerResolver<HttpServletRequest>)
                ReflectionTestUtils.getField(filter, "authenticationManagerResolver");
        AuthenticationManager bearerManager = resolver.resolve(new MockHttpServletRequest());

        assertThat(bearerManager).isInstanceOf(ProviderManager.class).isNotSameAs(loginAuthenticationManager);
        assertThat(((ProviderManager) bearerManager).getProviders())
                .singleElement().isInstanceOf(JwtAuthenticationProvider.class);
        assertThat(ReflectionTestUtils.getField(bearerManager, "parent")).as("parent manager").isNull();
        JwtAuthenticationProvider provider = (JwtAuthenticationProvider) ((ProviderManager) bearerManager).getProviders().get(0);
        assertThat(ReflectionTestUtils.getField(provider, "jwtDecoder")).isSameAs(context.getBean(JwtDecoder.class));
    }

    @Test
    void dpopFilterUsesTheJwtOnlyManager() {
        AuthenticationFilter dpopFilter = filterChainProxy.getFilterChains().get(0).getFilters().stream()
                .filter(AuthenticationFilter.class::isInstance).map(AuthenticationFilter.class::cast)
                .findFirst().orElseThrow();
        @SuppressWarnings("unchecked")
        AuthenticationManagerResolver<HttpServletRequest> resolver = (AuthenticationManagerResolver<HttpServletRequest>)
                ReflectionTestUtils.getField(dpopFilter, "authenticationManagerResolver");
        AuthenticationManager manager = resolver.resolve(new MockHttpServletRequest());

        assertThat(manager).isNotSameAs(loginAuthenticationManager);
        assertThat(((ProviderManager) manager).getProviders()).singleElement().isInstanceOf(JwtAuthenticationProvider.class);
    }

    @Test
    void loginManagerIsTheOnlyAuthenticationManagerBeanAndTheGlobalManager() throws Exception {
        assertThat(context.getBeansOfType(AuthenticationManager.class)).hasSize(1);
        // No UserDetailsService bean, so Spring Security does not build a second password manager.
        assertThat(context.getBeanNamesForType(UserDetailsService.class)).isEmpty();
        assertThat(((ProviderManager) loginAuthenticationManager).getProviders())
                .singleElement().isInstanceOf(DaoAuthenticationProvider.class);

        AuthenticationManager global = authenticationConfiguration.getAuthenticationManager();
        assertThat(AopUtils.isAopProxy(global)).as("lazy proxy to the bean").isTrue();
        assertThat(((Advised) global).getTargetSource().getTarget()).isSameAs(loginAuthenticationManager);
    }

    @Test
    void usernamePasswordBasicLogoutAndCsrfFiltersAreAbsent() {
        List<String> filters = filterChainProxy.getFilterChains().get(0).getFilters().stream()
                .map(Filter::getClass).map(Class::getSimpleName).toList();

        assertThat(filters).doesNotContain("UsernamePasswordAuthenticationFilter", "BasicAuthenticationFilter",
                "LogoutFilter", "CsrfFilter", "DefaultLoginPageGeneratingFilter", "DefaultLogoutPageGeneratingFilter");
    }

    private BearerTokenAuthenticationFilter bearerTokenFilter() {
        return filterChainProxy.getFilterChains().get(0).getFilters().stream()
                .filter(BearerTokenAuthenticationFilter.class::isInstance)
                .map(BearerTokenAuthenticationFilter.class::cast)
                .findFirst().orElseThrow();
    }
}
