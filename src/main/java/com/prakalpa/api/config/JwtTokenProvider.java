package com.prakalpa.api.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Date;
import java.util.List;

@Component
public class JwtTokenProvider {
    private static final String DEFAULT_JWT_SECRET =
            "prakalpa-jira-tool-default-persistent-jwt-signing-secret-2026";

    private final SecretKey key;
    private final long jwtExpirationMs = 7L * 24 * 60 * 60 * 1000;

    public JwtTokenProvider(@Value("${app.jwt.secret:" + DEFAULT_JWT_SECRET + "}") String jwtSecret) {
        String effectiveSecret = (jwtSecret == null || jwtSecret.isBlank()) ? DEFAULT_JWT_SECRET : jwtSecret.trim();
        this.key = Keys.hmacShaKeyFor(sha256(effectiveSecret));
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    public String generateToken(Authentication authentication, List<String> roles) {
        String username = authentication.getName();
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + jwtExpirationMs);

        return Jwts.builder()
                .setSubject(username)
                .claim("roles", roles)
                .setIssuedAt(now)
                .setExpiration(expiryDate)
                .signWith(key)
                .compact();
    }


    public boolean validateToken(String authToken) {
        try {
            Jwts.parser().setSigningKey(key).build().parseClaimsJws(authToken);
            return true;
        } catch (Exception ex) {
            // Token is expired, invalid signature, or malformed
            return false;
        }
    }

    public String getUsernameFromJWT(String token) {
        Claims claims = Jwts.parser()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();

        return claims.getSubject();
    }
}
