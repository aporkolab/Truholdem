package com.truholdem.security;

import com.truholdem.model.OAuthProvider;
import com.truholdem.model.User;
import com.truholdem.service.OAuthAccountService;
import com.truholdem.service.RefreshTokenService;
import com.truholdem.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Locale;

/**
 * Ends a Google or GitHub login: redirects to the web client with this application's own tokens.
 */
@Component
public class OAuth2AuthenticationSuccessHandler implements AuthenticationSuccessHandler {

    private static final Logger logger = LoggerFactory.getLogger(OAuth2AuthenticationSuccessHandler.class);

    private final OAuthAccountService accountService;
    private final UserService userService;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final String redirectUri;

    public OAuth2AuthenticationSuccessHandler(OAuthAccountService accountService,
                                              UserService userService,
                                              JwtService jwtService,
                                              RefreshTokenService refreshTokenService,
                                              @Value("${app.oauth2.redirect-uri}") String redirectUri) {
        this.accountService = accountService;
        this.userService = userService;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.redirectUri = redirectUri;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        endLoginSession(request);

        OAuth2AuthenticationToken login = (OAuth2AuthenticationToken) authentication;
        OAuthProvider provider = OAuthProvider.valueOf(
                login.getAuthorizedClientRegistrationId().toUpperCase(Locale.ROOT));
        User user = accountService.findOrCreateAccount(provider, login.getPrincipal().getAttributes()).orElse(null);

        if (user == null) {
            response.sendRedirect(redirectUri + "#error=account_exists");
        } else if (!user.isEnabled()) {
            response.sendRedirect(redirectUri + "#error=account_disabled");
        } else {
            userService.updateLastLogin(user);
            logger.info("User {} logged in with {}", user.getId(), provider);
            // The fragment never leaves the browser: it is missing from server logs and Referer headers
            response.sendRedirect(redirectUri
                    + "#token=" + jwtService.createAccessToken(user).getTokenValue()
                    + "&refreshToken=" + refreshTokenService.createRefreshToken(user).getToken());
        }
    }

    /** The session only carried the authorization request between the two redirects. */
    private static void endLoginSession(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }
}
