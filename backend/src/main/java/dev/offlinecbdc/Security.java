package dev.offlinecbdc;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
class Security {
    private static final Set<String> LOGIN=Set.of("/api/register","/api/login","/api/mobile/register","/api/mobile/login");
    static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, JdbcTemplate db,
            @org.springframework.beans.factory.annotation.Value("${relay.mode}") String mode) throws Exception {
        return http.csrf(c -> c.disable())
            .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.requestMatchers(LOGIN.toArray(String[]::new)).permitAll().requestMatchers("/api/mode",
                "/api/checkout/webhook","/internal/metrics",
                "/swagger-ui/**","/swagger-ui.html","/v3/api-docs/**").permitAll()
                .anyRequest().authenticated())
            .exceptionHandling(e -> e.authenticationEntryPoint((req,res,ex) -> error(res,401,"SIGN_IN")))
            .addFilterBefore(new OncePerRequestFilter() {
                long window;
                int count,lookups;
                private synchronized boolean overLimit(boolean mobile) {
                    long minute = System.currentTimeMillis()/60000;
                    if (minute != window) { window=minute; count=0; lookups=0; }
                    return mobile ? ++lookups>90 : ++count>30;
                }
                protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain next)
                        throws IOException, ServletException {
                    res.setHeader("X-Request-Id",UUID.randomUUID().toString());
                    try (var span=LabTelemetry.start(req,res)) {
                        inspect(req,res,next);
                    }
                }
                private void inspect(HttpServletRequest req,HttpServletResponse res,FilterChain next)
                        throws IOException, ServletException {
                    if ("POST".equals(req.getMethod()) &&
                        (req.getRequestURI().startsWith("/api/peer/") || req.getRequestURI().startsWith("/api/mobile/") ||
                            LOGIN.contains(req.getRequestURI())) &&
                        (req.getContentLengthLong()<0 || req.getContentLengthLong()>
                            ("/api/peer/devices".equals(req.getRequestURI())?32768:4096))) {
                        error(res,413,"BOUNDED_BODY_REQUIRED");
                        return;
                    }
                    if (LOGIN.contains(req.getRequestURI()) && overLimit(false)) {
                        error(res,429,"SLOW_DOWN");
                        return;
                    }
                    String token=req.getHeader("Authorization");
                    if (token != null && token.matches("Bearer [0-9a-f]{64}") &&
                        Collections.list(req.getHeaders("Authorization")).size()==1) {
                        db.queryForList("select owner from sessions s join users u on u.id=s.owner where token_hash=? and expires>now() and u.mode=?",
                            UUID.class,digest(token.substring(7)),mode).stream().findFirst().ifPresent(owner ->
                            SecurityContextHolder.getContext().setAuthentication(
                                UsernamePasswordAuthenticationToken.authenticated(owner,null,List.of())));
                    }
                    if (SecurityContextHolder.getContext().getAuthentication()!=null &&
                        Set.of("/api/mobile/recipient","/api/mobile/transfers").contains(req.getRequestURI())
                        && overLimit(true)) {
                        error(res,429,"SLOW_DOWN");
                        return;
                    }
                    next.doFilter(req,res);
                }
            },UsernamePasswordAuthenticationFilter.class).build();
    }

    static void error(HttpServletResponse res,int status,String code) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.getWriter().write("{\"error\":\""+code+"\"}");
    }
}
